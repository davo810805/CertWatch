package com.certwatch.net.tools;

import java.math.BigInteger;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.Locale;
import java.util.regex.Pattern;

/** Utilidades de direcciones IP compartidas por varias herramientas. */
final class NetUtil {
    private NetUtil() {}

    static final Pattern IPV4 = Pattern.compile("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$");
    static final Pattern IPV6_CHARS = Pattern.compile("^[0-9a-fA-F:.]+(%[\\w.-]+)?$");

    static boolean isIpv4(String s) {
        java.util.regex.Matcher m = IPV4.matcher(s);
        if (!m.matches()) return false;
        for (int i = 1; i <= 4; i++) if (Integer.parseInt(m.group(i)) > 255) return false;
        return true;
    }

    static boolean isIpv6(String s) {
        int colons = 0;
        for (char c : s.toCharArray()) if (c == ':') colons++;
        if (colons < 2 || !IPV6_CHARS.matcher(s).matches()) return false;
        try {
            return InetAddress.getByName(stripZone(s)) instanceof Inet6Address;
        } catch (Exception e) {
            return false;
        }
    }

    static boolean isIp(String s) { return isIpv4(s) || isIpv6(s); }

    static String stripZone(String s) {
        int i = s.indexOf('%');
        return i >= 0 ? s.substring(0, i) : s;
    }

    /** Quita esquema, usuario, ruta y puerto de una URL u "host:puerto". */
    static String hostOf(String in) {
        String s = in.trim();
        String l = s.toLowerCase(Locale.ROOT);
        if (l.startsWith("https://")) s = s.substring(8);
        else if (l.startsWith("http://")) s = s.substring(7);
        else if (l.contains("://")) s = s.substring(l.indexOf("://") + 3);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '/' || c == '?' || c == '#') { s = s.substring(0, i); break; }
        }
        int at = s.lastIndexOf('@');
        if (at >= 0) s = s.substring(at + 1);
        if (s.startsWith("[")) {
            int e = s.indexOf(']');
            if (e > 0) return s.substring(1, e);
        }
        if (isIpv6(s)) return s;
        int c = s.lastIndexOf(':');
        if (c >= 0 && s.indexOf(':') == c) s = s.substring(0, c);
        return s;
    }

    static long ipv4ToLong(String ip) {
        String[] p = ip.split("\\.");
        long v = 0;
        for (String x : p) v = (v << 8) | Integer.parseInt(x);
        return v;
    }

    static String longToIpv4(long v) {
        return ((v >> 24) & 255) + "." + ((v >> 16) & 255) + "." + ((v >> 8) & 255) + "." + (v & 255);
    }

    static String binary32(long v) {
        String b = String.format(Locale.ROOT, "%32s", Long.toBinaryString(v & 0xFFFFFFFFL)).replace(' ', '0');
        return b.substring(0, 8) + "." + b.substring(8, 16) + "." + b.substring(16, 24) + "." + b.substring(24);
    }

    static byte[] ipv6Bytes(String s) throws Exception {
        InetAddress a = InetAddress.getByName(stripZone(s));
        byte[] b = a.getAddress();
        if (b.length == 4) { // IPv4-mapped
            byte[] o = new byte[16];
            o[10] = (byte) 0xff; o[11] = (byte) 0xff;
            System.arraycopy(b, 0, o, 12, 4);
            return o;
        }
        return b;
    }

    static String ipv6Expanded(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 16; i += 2) {
            if (i > 0) sb.append(':');
            sb.append(String.format(Locale.ROOT, "%02x%02x", b[i] & 255, b[i + 1] & 255));
        }
        return sb.toString();
    }

    /** Forma comprimida RFC 5952 (la mayor secuencia de ceros ≥ 2 grupos se reemplaza por ::). */
    static String ipv6Compressed(byte[] b) {
        int[] g = new int[8];
        for (int i = 0; i < 8; i++) g[i] = ((b[2 * i] & 255) << 8) | (b[2 * i + 1] & 255);
        int bestStart = -1, bestLen = 0;
        for (int i = 0; i < 8; ) {
            if (g[i] == 0) {
                int j = i;
                while (j < 8 && g[j] == 0) j++;
                if (j - i > bestLen) { bestLen = j - i; bestStart = i; }
                i = j;
            } else i++;
        }
        if (bestLen < 2) bestStart = -1;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            if (i == bestStart) { sb.append(i == 0 ? "::" : ":"); i += bestLen - 1; continue; }
            sb.append(Integer.toHexString(g[i]));
            if (i < 7) sb.append(':');
        }
        return sb.toString();
    }

    static BigInteger toBig(byte[] b) { return new BigInteger(1, b); }

    static byte[] fromBig(BigInteger v, int len) {
        byte[] raw = v.toByteArray();
        byte[] out = new byte[len];
        int copy = Math.min(raw.length, len);
        System.arraycopy(raw, raw.length - copy, out, len - copy, copy);
        return out;
    }

    static boolean isPrivateV4(long ip) {
        return (ip >> 24) == 10 || (ip >> 20) == 0xAC1 || (ip >> 16) == 0xC0A8;
    }

    static String describeV4(long ip) {
        if ((ip >> 24) == 127) return "Loopback (127.0.0.0/8)";
        if ((ip >> 24) == 10) return "Privada (RFC 1918, 10.0.0.0/8)";
        if ((ip >> 20) == 0xAC1) return "Privada (RFC 1918, 172.16.0.0/12)";
        if ((ip >> 16) == 0xC0A8) return "Privada (RFC 1918, 192.168.0.0/16)";
        if ((ip >> 16) == 0xA9FE) return "Link-local / APIPA (169.254.0.0/16)";
        if ((ip >> 22) == 0x191) return "CGNAT (100.64.0.0/10)";
        if ((ip >> 28) == 0xE) return "Multicast (224.0.0.0/4)";
        if ((ip >> 28) == 0xF) return "Reservada (240.0.0.0/4)";
        if (ip == 0) return "Red por defecto / no especificada";
        if ((ip >> 8) == 0xC00002 || (ip >> 8) == 0xC63364 || (ip >> 8) == 0xCB0071) return "Documentación (TEST-NET)";
        return "Pública";
    }

    static String classOfV4(long ip) {
        int f = (int) (ip >> 24);
        if (f < 128) return "A";
        if (f < 192) return "B";
        if (f < 224) return "C";
        if (f < 240) return "D (multicast)";
        return "E (reservada)";
    }

    static InetAddress[] resolveAll(String host) throws Exception {
        return InetAddress.getAllByName(host);
    }

    static String family(InetAddress a) {
        return a instanceof Inet4Address ? "IPv4" : "IPv6";
    }
}
