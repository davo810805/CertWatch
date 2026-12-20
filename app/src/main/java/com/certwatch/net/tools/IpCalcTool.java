package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Calculadora de redes IPv4 e IPv6:
 * máscara, red, broadcast, rango de direcciones y subredes.
 */
public class IpCalcTool extends NetTool {

    private static final int MAX_SUBNETS_DISPLAY = 64;

    @Override
    public String id() {
        return "ipcalc";
    }

    @Override
    public String title() {
        return "Calculadora IP";
    }

    @Override
    public String shortDesc() {
        return "IPv4 / IPv6, subredes";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_calc;
    }

    @Override
    public String help() {
        return "Ingrese una IP con prefijo o máscara. "
                + "Ejemplos: 192.168.1.10/24 · "
                + "10.0.0.5 255.255.255.0 · "
                + "172.16.4.9/20 · 2001:db8::1/64. "
                + "Opcionalmente indique un prefijo mayor para dividir "
                + "la red en subredes.";
    }

    @Override
    public List<Field> fields() {
        List<Field> f = new ArrayList<>();

        f.add(Field.text(
                "addr",
                "IP/prefijo o IP máscara",
                "192.168.1.10/24"
        ));

        f.add(Field.number(
                "split",
                "Dividir en subredes /N (opcional)",
                ""
        ));

        return f;
    }

    @Override
    public void run(Context ctx, Map<String, String> in, Output out)
            throws Exception {

        String raw = get(in, "addr");

        if (raw == null || raw.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Ingrese una dirección IP, por ejemplo 192.168.1.10/24"
            );
        }

        String[] parts = raw.trim().split("[\\s/]+", -1);

        if (parts.length == 0
                || parts[0].isEmpty()
                || parts.length > 2
                || (parts.length == 2 && parts[1].isEmpty())) {

            throw new IllegalArgumentException(
                    "Formato incorrecto. Use IP/prefijo o IP máscara."
            );
        }

        String ip = parts[0];

        if (NetUtil.isIpv4(ip)) {
            v4(parts, in, out);

        } else if (NetUtil.isIpv6(ip)) {
            v6(parts, in, out);

        } else {
            throw new IllegalArgumentException(
                    "Dirección IP no válida: " + ip
            );
        }
    }

    private static void row(Output out, String key, String value) {
        out.println(
                String.format(
                        Locale.ROOT,
                        "%-20s %s",
                        key + ":",
                        value
                )
        );
    }

    // =========================================================
    // IPv4
    // =========================================================

    private void v4(
            String[] parts,
            Map<String, String> in,
            Output out
    ) {

        long ip = NetUtil.ipv4ToLong(parts[0]);

        int prefix = 24;
        boolean given = false;

        if (parts.length > 1) {

            String p = parts[1];

            if (p.contains(".")) {

                if (!NetUtil.isIpv4(p)) {
                    throw new IllegalArgumentException(
                            "Máscara no válida: " + p
                    );
                }

                long maskValue = NetUtil.ipv4ToLong(p);

                prefix = Long.bitCount(maskValue);

                long expected = prefix == 0
                        ? 0
                        : (0xFFFFFFFFL << (32 - prefix))
                        & 0xFFFFFFFFL;

                if (maskValue != expected) {
                    throw new IllegalArgumentException(
                            "La máscara no es contigua: " + p
                    );
                }

            } else {

                try {
                    prefix = Integer.parseInt(p);

                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException(
                            "Prefijo no válido: " + p
                    );
                }

                if (prefix < 0 || prefix > 32) {
                    throw new IllegalArgumentException(
                            "El prefijo IPv4 debe estar entre 0 y 32."
                    );
                }
            }

            given = true;
        }

        long mask = prefix == 0
                ? 0
                : (0xFFFFFFFFL << (32 - prefix)) & 0xFFFFFFFFL;

        long wildcard = (~mask) & 0xFFFFFFFFL;

        long network = ip & mask;
        long broadcast = network | wildcard;

        long total = 1L << (32 - prefix);

        // En /31 ambas direcciones son utilizables en enlaces
        // punto a punto. En /32 solo existe una dirección.
        long hosts;

        if (prefix == 31) {
            hosts = 2;
        } else if (prefix == 32) {
            hosts = 1;
        } else {
            hosts = total - 2;
        }

        long first = prefix >= 31
                ? network
                : network + 1;

        long last = prefix >= 31
                ? broadcast
                : broadcast - 1;

        out.println("═══ IPv4 ═══");

        if (!given) {
            out.println("(Sin prefijo: se asumió /24)");
        }

        row(out, "Dirección", NetUtil.longToIpv4(ip));

        row(
                out,
                "Máscara",
                NetUtil.longToIpv4(mask) + "  (/" + prefix + ")"
        );

        row(out, "Wildcard", NetUtil.longToIpv4(wildcard));

        row(
                out,
                "Red",
                NetUtil.longToIpv4(network) + "/" + prefix
        );

        row(
                out,
                "Broadcast",
                prefix >= 31
                        ? "— (no aplicable en /" + prefix + ")"
                        : NetUtil.longToIpv4(broadcast)
        );

        row(out, "Primera dirección", NetUtil.longToIpv4(first));
        row(out, "Última dirección", NetUtil.longToIpv4(last));
        row(out, "Hosts utilizables", String.valueOf(hosts));
        row(out, "Direcciones totales", String.valueOf(total));
        row(out, "Clase", NetUtil.classOfV4(ip));
        row(out, "Tipo", NetUtil.describeV4(ip));

        out.println("");

        row(out, "IP (binario)", NetUtil.binary32(ip));
        row(out, "Máscara (binario)", NetUtil.binary32(mask));
        row(out, "Red (binario)", NetUtil.binary32(network));

        row(out, "IP (decimal)", String.valueOf(ip));

        row(
                out,
                "IP (hex)",
                String.format(Locale.ROOT, "0x%08X", ip)
        );

        // División en subredes IPv4.
        int split = getInt(in, "split", 0, 0, 32);

        if (split > 0) {

            out.println("");

            if (split <= prefix) {
                out.println(
                        "El prefijo de subred (/" + split
                                + ") debe ser mayor que /" + prefix + "."
                );
                return;
            }

            long count = 1L << (split - prefix);
            long size = 1L << (32 - split);

            long subnetHosts;

            if (split == 31) {
                subnetHosts = 2;
            } else if (split == 32) {
                subnetHosts = 1;
            } else {
                subnetHosts = size - 2;
            }

            out.println(
                    "═══ Subredes /" + split
                            + " (" + count + ") — "
                            + subnetHosts + " hosts c/u ═══"
            );

            long displayed = Math.min(count, MAX_SUBNETS_DISPLAY);

            for (long i = 0; i < displayed; i++) {

                long subnetNetwork = network + (i * size);
                long subnetBroadcast = subnetNetwork + size - 1;

                long subnetFirst = split >= 31
                        ? subnetNetwork
                        : subnetNetwork + 1;

                long subnetLast = split >= 31
                        ? subnetBroadcast
                        : subnetBroadcast - 1;

                out.println(
                        String.format(
                                Locale.ROOT,
                                "%3d. %s/%d   %s – %s",
                                i + 1,
                                NetUtil.longToIpv4(subnetNetwork),
                                split,
                                NetUtil.longToIpv4(subnetFirst),
                                NetUtil.longToIpv4(subnetLast)
                        )
                );
            }

            if (count > MAX_SUBNETS_DISPLAY) {
                out.println(
                        "… y " + (count - MAX_SUBNETS_DISPLAY)
                                + " subredes más."
                );
            }
        }
    }

    // =========================================================
    // IPv6
    // =========================================================

    private void v6(
            String[] parts,
            Map<String, String> in,
            Output out
    ) throws Exception {

        byte[] bytes = NetUtil.ipv6Bytes(parts[0]);

        int prefix = 64;

        if (parts.length > 1) {

            try {
                prefix = Integer.parseInt(parts[1]);

            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(
                        "Prefijo IPv6 no válido: " + parts[1]
                );
            }

            if (prefix < 0 || prefix > 128) {
                throw new IllegalArgumentException(
                        "El prefijo IPv6 debe estar entre 0 y 128."
                );
            }
        }

        BigInteger all = BigInteger.ONE
                .shiftLeft(128)
                .subtract(BigInteger.ONE);

        BigInteger ip = NetUtil.toBig(bytes);

        BigInteger host = BigInteger.ONE
                .shiftLeft(128 - prefix)
                .subtract(BigInteger.ONE);

        BigInteger network = ip.and(all.xor(host));
        BigInteger last = network.or(host);

        byte[] networkBytes = NetUtil.fromBig(network, 16);
        byte[] lastBytes = NetUtil.fromBig(last, 16);

        out.println("═══ IPv6 ═══");

        row(
                out,
                "Dirección",
                NetUtil.ipv6Compressed(bytes)
        );

        row(
                out,
                "Expandida",
                NetUtil.ipv6Expanded(bytes)
        );

        row(out, "Prefijo", "/" + prefix);

        row(
                out,
                "Red",
                NetUtil.ipv6Compressed(networkBytes) + "/" + prefix
        );

        row(
                out,
                "Primera dirección",
                NetUtil.ipv6Compressed(networkBytes)
        );

        row(
                out,
                "Última dirección",
                NetUtil.ipv6Compressed(lastBytes)
        );

        row(
                out,
                "Direcciones",
                "2^" + (128 - prefix)
                        + " = "
                        + BigInteger.ONE.shiftLeft(128 - prefix)
        );

        if (prefix <= 64) {

            row(
                    out,
                    "Subredes /64",
                    "2^" + (64 - prefix)
                            + " = "
                            + BigInteger.ONE.shiftLeft(64 - prefix)
            );
        }

        row(out, "Tipo", describeV6(bytes));
        row(out, "Entero", ip.toString());

        // División en subredes IPv6.
        int split = getInt(in, "split", 0, 0, 128);

        if (split > 0) {

            out.println("");

            if (split <= prefix) {
                out.println(
                        "El prefijo de subred (/" + split
                                + ") debe ser mayor que /" + prefix + "."
                );
                return;
            }

            BigInteger count = BigInteger.ONE
                    .shiftLeft(split - prefix);

            BigInteger subnetSize = BigInteger.ONE
                    .shiftLeft(128 - split);

            out.println(
                    "═══ Subredes IPv6 /" + split
                            + " (" + count + ") ═══"
            );

            out.println(
                    "Direcciones por subred: " + subnetSize
            );

            int displayed = count.compareTo(
                    BigInteger.valueOf(MAX_SUBNETS_DISPLAY)
            ) > 0
                    ? MAX_SUBNETS_DISPLAY
                    : count.intValue();

            for (int i = 0; i < displayed; i++) {

                BigInteger offset = subnetSize.multiply(
                        BigInteger.valueOf(i)
                );

                BigInteger subnetNetwork = network.add(offset);

                BigInteger subnetLast = subnetNetwork
                        .add(subnetSize)
                        .subtract(BigInteger.ONE);

                byte[] subnetNetworkBytes =
                        NetUtil.fromBig(subnetNetwork, 16);

                byte[] subnetLastBytes =
                        NetUtil.fromBig(subnetLast, 16);

                out.println(
                        String.format(
                                Locale.ROOT,
                                "%3d. %s/%d   %s – %s",
                                i + 1,
                                NetUtil.ipv6Compressed(subnetNetworkBytes),
                                split,
                                NetUtil.ipv6Compressed(subnetNetworkBytes),
                                NetUtil.ipv6Compressed(subnetLastBytes)
                        )
                );
            }

            if (count.compareTo(
                    BigInteger.valueOf(MAX_SUBNETS_DISPLAY)
            ) > 0) {

                BigInteger remaining = count.subtract(
                        BigInteger.valueOf(MAX_SUBNETS_DISPLAY)
                );

                out.println(
                        "… y " + remaining + " subredes más."
                );
            }
        }
    }

    // =========================================================
    // Clasificación IPv6
    // =========================================================

    private static String describeV6(byte[] bytes) {

        boolean zeros15 = true;

        for (int i = 0; i < 15; i++) {
            if (bytes[i] != 0) {
                zeros15 = false;
                break;
            }
        }

        if (zeros15 && bytes[15] == 1) {
            return "Loopback (::1)";
        }

        if (zeros15 && bytes[15] == 0) {
            return "No especificada (::)";
        }

        int b0 = bytes[0] & 255;
        int b1 = bytes[1] & 255;

        if (b0 == 0xFE && (b1 & 0xC0) == 0x80) {
            return "Link-local (fe80::/10)";
        }

        if ((b0 & 0xFE) == 0xFC) {
            return "Local única ULA (fc00::/7)";
        }

        if (b0 == 0xFF) {
            return "Multicast (ff00::/8)";
        }

        if (b0 == 0x20
                && b1 == 0x01
                && (bytes[2] & 255) == 0x0D
                && (bytes[3] & 255) == 0xB8) {

            return "Documentación (2001:db8::/32)";
        }

        if ((b0 & 0xE0) == 0x20) {
            return "Unicast global (2000::/3)";
        }

        return "Otro / reservada";
    }
}
