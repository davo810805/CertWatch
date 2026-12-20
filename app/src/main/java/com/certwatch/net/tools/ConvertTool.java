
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

/**
 * Convertidor IP ⇄ host.
 *
 * Permite:
 * - Resolver dominios y URL.
 * - Obtener resolución inversa de IP.
 * - Convertir IPv4 e IPv6 a diferentes formatos numéricos.
 * - Convertir números decimales, hexadecimales, octales y binarios
 *   en direcciones IP.
 */
public class ConvertTool extends NetTool {

    private static final BigInteger MAX_IPV4 =
            new BigInteger("FFFFFFFF", 16);

    private static final BigInteger MAX_IPV6 =
            BigInteger.ONE.shiftLeft(128).subtract(BigInteger.ONE);

    @Override
    public String id() {
        return "convert";
    }

    @Override
    public String title() {
        return "IP ⇄ Host";
    }

    @Override
    public String shortDesc() {
        return "Resolver y convertir";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_swap;
    }

    @Override
    public String help() {
        return "Acepta dominios o URL para obtener sus IP, IPv4/IPv6 "
                + "para consultar sus formatos numéricos, o números "
                + "decimales, hexadecimales (0x), octales (0o) "
                + "y binarios (0b) para convertirlos en IP.";
    }

    @Override
    public List<Field> fields() {

        List<Field> f = new ArrayList<>();

        f.add(Field.text(
                "input",
                "Dominio, IP o número",
                "192.168.1.1"
        ));

        return f;
    }

    private static void row(Output o, String k, String v) {

        o.println(String.format(
                Locale.ROOT,
                "%-16s %s",
                k + ":",
                v
        ));
    }

    @Override
    public void run(
            Context ctx,
            Map<String, String> in,
            Output out
    ) throws Exception {

        String raw = get(in, "input");

        if (raw == null || raw.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Ingrese un dominio, una IP o un número"
            );
        }

        String s = NetUtil.hostOf(raw);

        if (s == null || s.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "No se pudo interpretar la entrada"
            );
        }

        s = s.trim();

        // Dirección IPv4.
        if (NetUtil.isIpv4(s)) {
            ipv4(s, out);
            return;
        }

        // Dirección IPv6.
        if (NetUtil.isIpv6(s)) {
            ipv6(s, out);
            return;
        }

        // Conversión numérica.
        BigInteger num = parseNumber(s);

        if (num != null) {

            if (num.signum() < 0) {
                throw new IllegalArgumentException(
                        "No se admiten números negativos"
                );
            }

            if (num.compareTo(MAX_IPV4) <= 0) {

                out.println("Número interpretado como IPv4:");

                ipv4(
                        NetUtil.longToIpv4(num.longValue()),
                        out
                );

            } else if (num.compareTo(MAX_IPV6) <= 0) {

                out.println("Número interpretado como IPv6:");

                ipv6(
                        NetUtil.ipv6Compressed(
                                NetUtil.fromBig(num, 16)
                        ),
                        out
                );

            } else {

                throw new IllegalArgumentException(
                        "El número excede los 128 bits permitidos"
                );
            }

            return;
        }

        // Resolución DNS.
        out.println("Resolviendo " + s + " …");

        InetAddress[] all = NetUtil.resolveAll(s);

        if (all == null || all.length == 0) {
            throw new IllegalArgumentException(
                    "No se encontraron direcciones IP para " + s
            );
        }

        for (InetAddress a : all) {

            if (a == null) continue;

            out.println("");

            if (a instanceof Inet4Address) {

                long v = NetUtil.ipv4ToLong(a.getHostAddress());

                row(out, "IPv4", a.getHostAddress());

                row(out, "Decimal", String.valueOf(v));

                row(
                        out,
                        "Hexadecimal",
                        String.format(Locale.ROOT, "0x%08X", v)
                );

                row(
                        out,
                        "Octal",
                        "0o" + Long.toOctalString(v)
                );

                row(
                        out,
                        "Binario",
                        NetUtil.binary32(v)
                );

            } else {

                byte[] b = a.getAddress();

                BigInteger value = NetUtil.toBig(b);

                row(out, "IPv6", a.getHostAddress());

                row(
                        out,
                        "Expandida",
                        NetUtil.ipv6Expanded(b)
                );

                row(out, "Decimal", value.toString());

                row(
                        out,
                        "Hexadecimal",
                        "0x" + value.toString(16).toUpperCase(Locale.ROOT)
                );

                row(
                        out,
                        "Octal",
                        "0o" + value.toString(8)
                );

                row(
                        out,
                        "Binario",
                        formatBits(value, 128)
                );
            }
        }
    }

    /**
     * Interpreta números decimales, hexadecimales,
     * octales y binarios.
     *
     * Prefijos:
     * 0x = hexadecimal
     * 0o = octal
     * 0b = binario
     *
     * Los números sin prefijo se interpretan como decimales.
     */
    private static BigInteger parseNumber(String s) {

        if (s == null || s.isEmpty()) {
            return null;
        }

        try {

            String t = s.trim().toLowerCase(Locale.ROOT);

            if (t.isEmpty()) return null;

            if (t.startsWith("0x")) {

                if (t.length() == 2) return null;

                return new BigInteger(t.substring(2), 16);
            }

            if (t.startsWith("0o")) {

                if (t.length() == 2) return null;

                return new BigInteger(t.substring(2), 8);
            }

            if (t.startsWith("0b")) {

                if (t.length() == 2) return null;

                return new BigInteger(t.substring(2), 2);
            }

            if (t.matches("[0-9]+")) {
                return new BigInteger(t, 10);
            }

        } catch (NumberFormatException ignored) {
            return null;
        }

        return null;
    }

    /**
     * Convierte un entero a una cadena binaria
     * con una cantidad fija de bits.
     */
    private static String formatBits(
            BigInteger value,
            int bits
    ) {

        String binary = value.toString(2);

        if (binary.length() >= bits) {
            return binary;
        }

        StringBuilder result = new StringBuilder(bits);

        for (int i = binary.length(); i < bits; i++) {
            result.append('0');
        }

        result.append(binary);

        return result.toString();
    }

    /**
     * Información y conversiones IPv4.
     */
    private void ipv4(String ip, Output out) {

        long v = NetUtil.ipv4ToLong(ip);

        out.println("═══ IPv4 " + ip + " ═══");

        row(out, "Decimal", String.valueOf(v));

        row(
                out,
                "Hexadecimal",
                String.format(Locale.ROOT, "0x%08X", v)
        );

        row(
                out,
                "Octal",
                "0o" + Long.toOctalString(v)
        );

        row(
                out,
                "Binario",
                NetUtil.binary32(v)
        );

        row(out, "Tipo", NetUtil.describeV4(v));

        row(
                out,
                "IPv6 mapeada",
                "::ffff:" + String.format(
                        Locale.ROOT,
                        "%x:%x",
                        (v >> 16) & 0xFFFF,
                        v & 0xFFFF
                )
        );

        reverse(ip, out);
    }

    /**
     * Información y conversiones IPv6.
     */
    private void ipv6(
            String ip,
            Output out
    ) throws Exception {

        byte[] b = NetUtil.ipv6Bytes(ip);

        BigInteger value = NetUtil.toBig(b);

        out.println("═══ IPv6 ═══");

        row(out, "Comprimida", NetUtil.ipv6Compressed(b));

        row(out, "Expandida", NetUtil.ipv6Expanded(b));

        row(out, "Decimal", value.toString());

        row(
                out,
                "Hexadecimal",
                "0x" + value.toString(16).toUpperCase(Locale.ROOT)
        );

        row(
                out,
                "Octal",
                "0o" + value.toString(8)
        );

        row(
                out,
                "Binario",
                formatBits(value, 128)
        );

        row(
                out,
                "Inversa (PTR)",
                DnsClient.reverseName(ip)
        );

        reverse(NetUtil.ipv6Compressed(b), out);
    }

    /**
     * Intenta obtener el nombre de host mediante DNS inverso.
     */
    private void reverse(
            String ip,
            Output out
    ) {

        try {

            String h = InetAddress.getByName(
                    NetUtil.stripZone(ip)
            ).getCanonicalHostName();

            row(
                    out,
                    "Host (inversa)",
                    (h.equalsIgnoreCase(ip) || NetUtil.isIp(h))
                            ? "(sin registro PTR)"
                            : h
            );

        } catch (Exception e) {

            row(
                    out,
                    "Host (inversa)",
                    "(no disponible)"
            );
        }
    }
}
