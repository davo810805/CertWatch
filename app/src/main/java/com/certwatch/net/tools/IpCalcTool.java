package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Calculadora de redes IPv4 e IPv6 (máscara, red, broadcast, rango de hosts, subredes). */
public class IpCalcTool extends NetTool {
    @Override public String id() { return "ipcalc"; }
    @Override public String title() { return "Calculadora IP"; }
    @Override public String shortDesc() { return "IPv4 / IPv6, subredes"; }
    @Override public int iconRes() { return R.drawable.ic_calc; }

    @Override public String help() {
        return "Ingrese una IP con prefijo o máscara. Ejemplos: 192.168.1.10/24 · 10.0.0.5 255.255.255.0 · "
                + "172.16.4.9/20 · 2001:db8::1/64. Opcionalmente indique un prefijo para dividir la red en subredes.";
    }

    @Override public List<Field> fields() {
        List<Field> f = new ArrayList<>();
        f.add(Field.text("addr", "IP/prefijo o IP máscara", "192.168.1.10/24"));
        f.add(Field.number("split", "Dividir en subredes /N (opcional)", ""));
        return f;
    }

    @Override
    public void run(Context ctx, Map<String, String> in, Output out) throws Exception {
        String raw = get(in, "addr");
        if (raw.isEmpty()) throw new IllegalArgumentException("Ingrese una dirección, p. ej. 192.168.1.10/24");
        String[] parts = raw.split("[\\s/]+");
        String ip = parts[0];
        if (NetUtil.isIpv4(ip)) v4(parts, in, out);
        else if (NetUtil.isIpv6(ip)) v6(parts, out);
        else throw new IllegalArgumentException("Dirección IP no válida: " + ip);
    }

    private static void row(Output o, String k, String v) {
        o.println(String.format(Locale.ROOT, "%-20s %s", k + ":", v));
    }

    private void v4(String[] parts, Map<String, String> in, Output out) {
        long ip = NetUtil.ipv4ToLong(parts[0]);
        int prefix = 24;
        boolean given = false;
        if (parts.length > 1 && !parts[1].isEmpty()) {
            String p = parts[1];
            if (p.contains(".")) {
                if (!NetUtil.isIpv4(p)) throw new IllegalArgumentException("Máscara no válida: " + p);
                long m = NetUtil.ipv4ToLong(p);
                prefix = Long.bitCount(m);
                long expected = prefix == 0 ? 0 : (0xFFFFFFFFL << (32 - prefix)) & 0xFFFFFFFFL;
                if (m != expected) throw new IllegalArgumentException("La máscara no es contigua: " + p);
            } else {
                try {
                    prefix = Integer.parseInt(p);
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("Prefijo no válido: " + p);
                }
                if (prefix < 0 || prefix > 32) throw new IllegalArgumentException("El prefijo debe estar entre 0 y 32");
            }
            given = true;
        }
        long mask = prefix == 0 ? 0 : (0xFFFFFFFFL << (32 - prefix)) & 0xFFFFFFFFL;
        long wild = ~mask & 0xFFFFFFFFL;
        long net = ip & mask;
        long bc = net | wild;
        long total = 1L << (32 - prefix);
        long hosts = prefix >= 31 ? (prefix == 31 ? 2 : 1) : total - 2;
        long first = prefix >= 31 ? net : net + 1;
        long last = prefix >= 31 ? bc : bc - 1;

        out.println("═══ IPv4 ═══");
        if (!given) out.println("(Sin prefijo: se asumió /24)");
        row(out, "Dirección", NetUtil.longToIpv4(ip));
        row(out, "Máscara", NetUtil.longToIpv4(mask) + "  (/" + prefix + ")");
        row(out, "Wildcard", NetUtil.longToIpv4(wild));
        row(out, "Red", NetUtil.longToIpv4(net) + "/" + prefix);
        row(out, "Broadcast", prefix >= 31 ? "— (sin broadcast en /" + prefix + ")" : NetUtil.longToIpv4(bc));
        row(out, "Primer host", NetUtil.longToIpv4(first));
        row(out, "Último host", NetUtil.longToIpv4(last));
        row(out, "Hosts útiles", String.valueOf(hosts));
        row(out, "Direcciones", String.valueOf(total));
        row(out, "Clase", NetUtil.classOfV4(ip));
        row(out, "Tipo", NetUtil.describeV4(ip));
        out.println("");
        row(out, "IP (binario)", NetUtil.binary32(ip));
        row(out, "Máscara (binario)", NetUtil.binary32(mask));
        row(out, "Red (binario)", NetUtil.binary32(net));
        row(out, "IP (decimal)", String.valueOf(ip));
        row(out, "IP (hex)", String.format(Locale.ROOT, "0x%08X", ip));

        int split = getInt(in, "split", 0, 0, 32);
        if (split > 0) {
            out.println("");
            if (split <= prefix) {
                out.println("El prefijo de subred (/" + split + ") debe ser mayor que /" + prefix + ".");
                return;
            }
            long count = 1L << (split - prefix);
            long size = 1L << (32 - split);
            out.println("═══ Subredes /" + split + " (" + count + ") — " + Math.max(0, split >= 31 ? (split == 31 ? 2 : 1) : size - 2) + " hosts c/u ═══");
            for (long i = 0; i < Math.min(count, 64); i++) {
                long n = net + i * size;
                long b = n + size - 1;
                out.println(String.format(Locale.ROOT, "%3d. %s/%d   %s – %s", i + 1,
                        NetUtil.longToIpv4(n), split, NetUtil.longToIpv4(split >= 31 ? n : n + 1),
                        NetUtil.longToIpv4(split >= 31 ? b : b - 1)));
            }
            if (count > 64) out.println("… y " + (count - 64) + " subredes más");
        }
    }

    private void v6(String[] parts, Output out) throws Exception {
        byte[] b = NetUtil.ipv6Bytes(parts[0]);
        int prefix = 64;
        if (parts.length > 1 && !parts[1].isEmpty()) {
            try {
                prefix = Integer.parseInt(parts[1]);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Prefijo no válido: " + parts[1]);
            }
            if (prefix < 0 || prefix > 128) throw new IllegalArgumentException("El prefijo debe estar entre 0 y 128");
        }
        BigInteger all = BigInteger.ONE.shiftLeft(128).subtract(BigInteger.ONE);
        BigInteger ip = NetUtil.toBig(b);
        BigInteger host = BigInteger.ONE.shiftLeft(128 - prefix).subtract(BigInteger.ONE);
        BigInteger net = ip.and(all.xor(host));
        BigInteger last = net.or(host);

        out.println("═══ IPv6 ═══");
        row(out, "Dirección", NetUtil.ipv6Compressed(b));
        row(out, "Expandida", NetUtil.ipv6Expanded(b));
        row(out, "Prefijo", "/" + prefix);
        row(out, "Red", NetUtil.ipv6Compressed(NetUtil.fromBig(net, 16)) + "/" + prefix);
        row(out, "Primera", NetUtil.ipv6Compressed(NetUtil.fromBig(net, 16)));
        row(out, "Última", NetUtil.ipv6Compressed(NetUtil.fromBig(last, 16)));
        row(out, "Direcciones", "2^" + (128 - prefix) + " = " + BigInteger.ONE.shiftLeft(128 - prefix));
        if (prefix <= 64) row(out, "Subredes /64", "2^" + (64 - prefix) + " = " + BigInteger.ONE.shiftLeft(64 - prefix));
        row(out, "Tipo", describeV6(b));
        row(out, "Entero", ip.toString());
    }

    private static String describeV6(byte[] b) {
        boolean zeros15 = true;
        for (int i = 0; i < 15; i++) if (b[i] != 0) { zeros15 = false; break; }
        if (zeros15 && b[15] == 1) return "Loopback (::1)";
        if (zeros15 && b[15] == 0) return "No especificada (::)";
        int b0 = b[0] & 255, b1 = b[1] & 255;
        if (b0 == 0xFE && (b1 & 0xC0) == 0x80) return "Link-local (fe80::/10)";
        if ((b0 & 0xFE) == 0xFC) return "Local única ULA (fc00::/7)";
        if (b0 == 0xFF) return "Multicast (ff00::/8)";
        if (b0 == 0x20 && b1 == 0x01 && (b[2] & 255) == 0x0D && (b[3] & 255) == 0xB8) return "Documentación (2001:db8::/32)";
        if ((b0 & 0xE0) == 0x20) return "Unicast global (2000::/3)";
        return "Otro / reservada";
    }
}
