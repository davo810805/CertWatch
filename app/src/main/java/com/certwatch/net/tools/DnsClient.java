package com.certwatch.net.tools;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.IDN;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Cliente DNS propio (UDP con reintento TCP) que permite elegir el servidor DNS a consultar. */
final class DnsClient {
    private DnsClient() {}

    static class Rec {
        String name;
        int type;
        long ttl;
        String data;
    }

    static class Resp {
        int rcode;
        boolean aa, tc, ra;
        long ms;
        boolean viaTcp;
        final List<Rec> answers = new ArrayList<>();
        final List<Rec> authority = new ArrayList<>();
        final List<Rec> additional = new ArrayList<>();
    }

    static int typeCode(String n) {
        switch (n.toUpperCase(Locale.ROOT)) {
            case "A": return 1;
            case "NS": return 2;
            case "CNAME": return 5;
            case "SOA": return 6;
            case "PTR": return 12;
            case "MX": return 15;
            case "TXT": return 16;
            case "AAAA": return 28;
            case "SRV": return 33;
            case "CAA": return 257;
            default: throw new IllegalArgumentException("Tipo de registro no soportado: " + n);
        }
    }

    static String typeName(int t) {
        switch (t) {
            case 1: return "A";
            case 2: return "NS";
            case 5: return "CNAME";
            case 6: return "SOA";
            case 12: return "PTR";
            case 15: return "MX";
            case 16: return "TXT";
            case 28: return "AAAA";
            case 33: return "SRV";
            case 41: return "OPT";
            case 257: return "CAA";
            default: return "TYPE" + t;
        }
    }

    static String rcodeName(int r) {
        switch (r) {
            case 0: return "NOERROR";
            case 1: return "FORMERR (consulta mal formada)";
            case 2: return "SERVFAIL (fallo del servidor)";
            case 3: return "NXDOMAIN (el dominio no existe)";
            case 4: return "NOTIMP (no implementado)";
            case 5: return "REFUSED (consulta rechazada)";
            default: return "RCODE " + r;
        }
    }

    static String reverseName(String ip) throws Exception {
        if (NetUtil.isIpv4(ip)) {
            String[] p = ip.split("\\.");
            return p[3] + "." + p[2] + "." + p[1] + "." + p[0] + ".in-addr.arpa";
        }
        byte[] b = NetUtil.ipv6Bytes(ip);
        StringBuilder sb = new StringBuilder();
        for (int i = 15; i >= 0; i--) {
            sb.append(Integer.toHexString(b[i] & 0xF)).append('.').append(Integer.toHexString((b[i] >> 4) & 0xF)).append('.');
        }
        return sb.append("ip6.arpa").toString();
    }

    static Resp query(String server, String name, int type, int timeoutMs) throws IOException {
        String ascii;
        try {
            ascii = IDN.toASCII(name);
        } catch (Exception e) {
            throw new IOException("Nombre de dominio no válido");
        }
        int id = new SecureRandom().nextInt(65536);
        byte[] q = build(id, ascii, type);
        InetAddress sa = InetAddress.getByName(server);
        long t0 = System.nanoTime();
        byte[] resp;
        boolean tcp = false;
        try (DatagramSocket ds = new DatagramSocket()) {
            ds.setSoTimeout(timeoutMs);
            ds.send(new DatagramPacket(q, q.length, sa, 53));
            byte[] buf = new byte[4096];
            DatagramPacket p = new DatagramPacket(buf, buf.length);
            while (true) {
                ds.receive(p);
                if (p.getLength() >= 12 && (((buf[0] & 255) << 8) | (buf[1] & 255)) == id) break;
            }
            resp = java.util.Arrays.copyOf(buf, p.getLength());
        }
        if ((resp[2] & 0x02) != 0) { // TC: respuesta truncada → reintentar por TCP
            tcp = true;
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(sa, 53), timeoutMs);
                s.setSoTimeout(timeoutMs);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                bo.write(q.length >> 8);
                bo.write(q.length & 255);
                bo.write(q);
                s.getOutputStream().write(bo.toByteArray());
                DataInputStream in = new DataInputStream(s.getInputStream());
                int len = in.readUnsignedShort();
                resp = new byte[len];
                in.readFully(resp);
            }
        }
        Resp r = parse(resp);
        r.ms = (System.nanoTime() - t0) / 1_000_000L;
        r.viaTcp = tcp;
        return r;
    }

    private static byte[] build(int id, String name, int type) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(id >> 8); o.write(id & 255);
        o.write(0x01); o.write(0x00);       // flags: RD
        o.write(0); o.write(1);             // QDCOUNT
        o.write(0); o.write(0); o.write(0); o.write(0); o.write(0); o.write(0);
        String n = name.endsWith(".") ? name.substring(0, name.length() - 1) : name;
        if (!n.isEmpty()) {
            for (String label : n.split("\\.")) {
                byte[] lb = label.getBytes(StandardCharsets.US_ASCII);
                if (lb.length == 0 || lb.length > 63) throw new IOException("Etiqueta DNS no válida: " + label);
                o.write(lb.length);
                o.write(lb);
            }
        }
        o.write(0);
        o.write(type >> 8); o.write(type & 255);
        o.write(0); o.write(1);             // CLASS IN
        return o.toByteArray();
    }

    private static int u16(byte[] m, int p) { return ((m[p] & 255) << 8) | (m[p + 1] & 255); }

    private static long u32(byte[] m, int p) {
        return ((long) (m[p] & 255) << 24) | ((m[p + 1] & 255) << 16) | ((m[p + 2] & 255) << 8) | (m[p + 3] & 255);
    }

    private static Resp parse(byte[] m) throws IOException {
        if (m.length < 12) throw new IOException("Respuesta DNS demasiado corta");
        Resp r = new Resp();
        int flags = u16(m, 2);
        r.rcode = flags & 0xF;
        r.aa = (flags & 0x0400) != 0;
        r.tc = (flags & 0x0200) != 0;
        r.ra = (flags & 0x0080) != 0;
        int qd = u16(m, 4), an = u16(m, 6), ns = u16(m, 8), ar = u16(m, 10);
        int[] pos = {12};
        for (int i = 0; i < qd; i++) { readName(m, pos); pos[0] += 4; }
        for (int i = 0; i < an; i++) r.answers.add(readRec(m, pos));
        for (int i = 0; i < ns; i++) r.authority.add(readRec(m, pos));
        for (int i = 0; i < ar; i++) {
            Rec x = readRec(m, pos);
            if (x.type != 41) r.additional.add(x);
        }
        return r;
    }

    private static String readName(byte[] m, int[] ref) throws IOException {
        StringBuilder sb = new StringBuilder();
        int pos = ref[0];
        boolean jumped = false;
        int guard = 0;
        while (true) {
            if (pos >= m.length || guard++ > 128) throw new IOException("Nombre DNS inválido");
            int len = m[pos] & 255;
            if (len == 0) { pos++; break; }
            if ((len & 0xC0) == 0xC0) {
                if (pos + 1 >= m.length) throw new IOException("Puntero DNS inválido");
                int ptr = ((len & 0x3F) << 8) | (m[pos + 1] & 255);
                if (!jumped) { ref[0] = pos + 2; jumped = true; }
                pos = ptr;
                continue;
            }
            pos++;
            if (pos + len > m.length) throw new IOException("Etiqueta DNS inválida");
            sb.append(new String(m, pos, len, StandardCharsets.ISO_8859_1)).append('.');
            pos += len;
        }
        if (!jumped) ref[0] = pos;
        return sb.length() == 0 ? "." : sb.toString();
    }

    private static Rec readRec(byte[] m, int[] pos) throws IOException {
        Rec r = new Rec();
        r.name = readName(m, pos);
        int p = pos[0];
        if (p + 10 > m.length) throw new IOException("Registro DNS truncado");
        r.type = u16(m, p);
        r.ttl = u32(m, p + 4);
        int rdlen = u16(m, p + 8);
        int rd = p + 10;
        if (rd + rdlen > m.length) throw new IOException("Datos DNS truncados");
        pos[0] = rd + rdlen;
        int[] ref = {rd};
        switch (r.type) {
            case 1:
                r.data = (m[rd] & 255) + "." + (m[rd + 1] & 255) + "." + (m[rd + 2] & 255) + "." + (m[rd + 3] & 255);
                break;
            case 28: {
                byte[] b = new byte[16];
                System.arraycopy(m, rd, b, 0, 16);
                r.data = NetUtil.ipv6Compressed(b);
                break;
            }
            case 2: case 5: case 12:
                r.data = readName(m, ref);
                break;
            case 15: {
                int pref = u16(m, rd);
                ref[0] = rd + 2;
                r.data = pref + " " + readName(m, ref);
                break;
            }
            case 16: {
                StringBuilder sb = new StringBuilder();
                int i = rd;
                while (i < rd + rdlen) {
                    int l = m[i] & 255;
                    i++;
                    if (i + l > rd + rdlen) break;
                    sb.append('"').append(new String(m, i, l, StandardCharsets.UTF_8)).append('"');
                    i += l;
                    if (i < rd + rdlen) sb.append(' ');
                }
                r.data = sb.toString();
                break;
            }
            case 6: {
                String mname = readName(m, ref);
                String rname = readName(m, ref);
                int q = ref[0];
                r.data = mname + " " + rname + " (serie " + u32(m, q) + ", refresco " + u32(m, q + 4) + ", reintento "
                        + u32(m, q + 8) + ", expira " + u32(m, q + 12) + ", mínimo " + u32(m, q + 16) + ")";
                break;
            }
            case 33: {
                int prio = u16(m, rd), w = u16(m, rd + 2), port = u16(m, rd + 4);
                ref[0] = rd + 6;
                r.data = prio + " " + w + " " + port + " " + readName(m, ref);
                break;
            }
            case 257: {
                int flags = m[rd] & 255;
                int tl = m[rd + 1] & 255;
                String tag = new String(m, rd + 2, tl, StandardCharsets.US_ASCII);
                String val = new String(m, rd + 2 + tl, rdlen - 2 - tl, StandardCharsets.UTF_8);
                r.data = flags + " " + tag + " \"" + val + "\"";
                break;
            }
            default: {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < Math.min(rdlen, 48); i++) sb.append(String.format("%02x", m[rd + i] & 255));
                r.data = "\\# " + rdlen + " " + sb;
            }
        }
        return r;
    }
}
