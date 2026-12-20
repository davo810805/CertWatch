package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;

import java.math.BigInteger;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Convertidor IP ⇄ host: resolución directa/inversa y conversión entre decimal, hex, octal y binario. */
public class ConvertTool extends NetTool {
    @Override public String id() { return "convert"; }
    @Override public String title() { return "IP ⇄ Host"; }
    @Override public String shortDesc() { return "Resolver y convertir"; }
    @Override public int iconRes() { return R.drawable.ic_swap; }

    @Override public String help() {
        return "Acepta: dominio o URL (→ IPs), IPv4/IPv6 (→ nombre de host y formatos decimal/hex/binario) "
                + "o un número (decimal 3232235777 o hex 0xC0A80101 → IP).";
    }

    @Override public List<Field> fields() {
        List<Field> f = new ArrayList<>();
        f.add(Field.text("input", "Dominio, IP o número", "192.168.1.1"));
        return f;
    }

    private static void row(Output o, String k, String v) {
        o.println(String.format(Locale.ROOT, "%-16s %s", k + ":", v));
    }

    @Override
    public void run(Context ctx, Map<String, String> in, Output out) throws Exception {
        String raw = get(in, "input");
        if (raw.isEmpty()) throw new IllegalArgumentException("Ingrese un dominio, una IP o un número");
        String s = NetUtil.hostOf(raw);

        if (NetUtil.isIpv4(s)) { ipv4(s, out); return; }
        if (NetUtil.isIpv6(s)) { ipv6(s, out); return; }

        BigInteger num = parseNumber(s);
        if (num != null) {
            if (num.bitLength() <= 32) {
                out.println("Número interpretado como IPv4:");
                ipv4(NetUtil.longToIpv4(num.longValue()), out);
            } else if (num.bitLength() <= 128) {
                out.println("Número interpretado como IPv6:");
                ipv6(NetUtil.ipv6Compressed(NetUtil.fromBig(num, 16)), out);
            } else {
                throw new IllegalArgumentException("El número excede 128 bits");
            }
            return;
        }

        out.println("Resolviendo " + s + " …");
        InetAddress[] all = NetUtil.resolveAll(s);
        for (InetAddress a : all) {
            out.println("");
            row(out, a instanceof Inet4Address ? "IPv4" : "IPv6", a.getHostAddress());
            if (a instanceof Inet4Address) {
                long v = NetUtil.ipv4ToLong(a.getHostAddress());
                row(out, "  decimal", String.valueOf(v));
                row(out, "  hex", String.format(Locale.ROOT, "0x%08X", v));
            } else {
                byte[] b = a.getAddress();
                row(out, "  expandida", NetUtil.ipv6Expanded(b));
                row(out, "  entero", NetUtil.toBig(b).toString());
            }
        }
    }

    private static BigInteger parseNumber(String s) {
        try {
            String t = s.toLowerCase(Locale.ROOT);
            if (t.startsWith("0x")) return new BigInteger(t.substring(2), 16);
            if (t.matches("\\d{6,}")) return new BigInteger(t);
        } catch (Exception ignored) {
        }
        return null;
    }

    private void ipv4(String ip, Output out) {
        long v = NetUtil.ipv4ToLong(ip);
        out.println("═══ IPv4 " + ip + " ═══");
        row(out, "Decimal", String.valueOf(v));
        row(out, "Hexadecimal", String.format(Locale.ROOT, "0x%08X", v));
        row(out, "Octal", "0" + Long.toOctalString(v));
        row(out, "Binario", NetUtil.binary32(v));
        row(out, "Tipo", NetUtil.describeV4(v));
        row(out, "IPv6 mapeada", "::ffff:" + String.format(Locale.ROOT, "%x:%x", (v >> 16) & 0xFFFF, v & 0xFFFF));
        reverse(ip, out);
    }

    private void ipv6(String ip, Output out) throws Exception {
        byte[] b = NetUtil.ipv6Bytes(ip);
        out.println("═══ IPv6 ═══");
        row(out, "Comprimida", NetUtil.ipv6Compressed(b));
        row(out, "Expandida", NetUtil.ipv6Expanded(b));
        row(out, "Entero", NetUtil.toBig(b).toString());
        row(out, "Hexadecimal", "0x" + NetUtil.toBig(b).toString(16));
        row(out, "Inversa (PTR)", DnsClient.reverseName(ip));
        reverse(NetUtil.ipv6Compressed(b), out);
    }

    private void reverse(String ip, Output out) {
        try {
            String h = InetAddress.getByName(NetUtil.stripZone(ip)).getCanonicalHostName();
            row(out, "Host (inversa)", (h.equals(ip) || NetUtil.isIp(h)) ? "(sin registro PTR)" : h);
        } catch (Exception e) {
            row(out, "Host (inversa)", "(no disponible)");
        }
    }
}
