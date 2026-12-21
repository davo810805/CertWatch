
package com.certwatch.net.tools;

import java.math.BigInteger;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Utilidades de direcciones IP compartidas por varias herramientas.
 *
 * Incluye validación, extracción de hosts, conversiones IPv4/IPv6,
 * clasificación de direcciones y resolución de nombres.
 */
final class NetUtil {

    private NetUtil() {
    }

    static final Pattern IPV4 = Pattern.compile(
            "^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$"
    );

    static final Pattern IPV6_CHARS = Pattern.compile(
            "^[0-9a-fA-F:.]+(%[\\w.-]+)?$"
    );

    private static final Pattern IPV6_ZONE = Pattern.compile(
            "^[\\w.-]+$"
    );

    // =========================================================
    // Validación de direcciones
    // =========================================================

    static boolean isIpv4(String s) {

        if (s == null || s.isEmpty()) {
            return false;
        }

        Matcher matcher = IPV4.matcher(s);

        if (!matcher.matches()) {
            return false;
        }

        for (int i = 1; i <= 4; i++) {

            try {

                int value = Integer.parseInt(matcher.group(i));

                if (value < 0 || value > 255) {
                    return false;
                }

            } catch (NumberFormatException e) {

                return false;
            }
        }

        return true;
    }

    /**
     * Valida una dirección IPv6.
     *
     * También admite direcciones IPv4-mapped IPv6, por ejemplo:
     * ::ffff:192.0.2.1
     *
     * La dirección se valida como literal numérico; no se utiliza
     * una resolución DNS de nombres de dominio.
     */
    static boolean isIpv6(String s) {

        if (s == null || s.isEmpty()) {
            return false;
        }

        if (!IPV6_CHARS.matcher(s).matches()) {
            return false;
        }

        int colons = 0;

        for (int i = 0; i < s.length(); i++) {

            if (s.charAt(i) == ':') {
                colons++;
            }
        }

        if (colons < 2) {
            return false;
        }

        // Validar identificador de zona.
        int percent = s.indexOf('%');

        if (percent >= 0) {

            if (percent != s.lastIndexOf('%')) {
                return false;
            }

            String zone = s.substring(percent + 1);

            if (zone.isEmpty()
                    || !IPV6_ZONE.matcher(zone).matches()) {

                return false;
            }
        }

        String address = stripZone(s);

        if (address.isEmpty()) {
            return false;
        }

        try {

            InetAddress parsed = InetAddress.getByName(address);

            /*
             * Android/Java puede representar una IPv4-mapped IPv6
             * como Inet4Address. Por eso también aceptamos cuatro
             * bytes cuando la entrada contiene sintaxis IPv6.
             */
            byte[] bytes = parsed.getAddress();

            return parsed instanceof Inet6Address
                    || bytes.length == 4;

        } catch (Exception e) {

            return false;
        }
    }

    static boolean isIp(String s) {

        return isIpv4(s) || isIpv6(s);
    }

    /**
     * Elimina el identificador de zona de una dirección IPv6.
     *
     * Ejemplo:
     * fe80::1%wlan0 -> fe80::1
     */
    static String stripZone(String s) {

        if (s == null) {
            return "";
        }

        int index = s.indexOf('%');

        return index >= 0
                ? s.substring(0, index)
                : s;
    }

    // =========================================================
    // Extracción de host
    // =========================================================

    /**
     * Extrae un host desde:
     *
     * https://example.com:443/ruta
     * example.com:443
     * 192.168.1.1
     * [2001:db8::1]:443
     * 2001:db8::1
     */
    static String hostOf(String input) {

        if (input == null) {
            return "";
        }

        String s = input.trim();

        if (s.isEmpty()) {
            return "";
        }

        String lower = s.toLowerCase(Locale.ROOT);

        if (lower.startsWith("https://")) {

            s = s.substring(8);

        } else if (lower.startsWith("http://")) {

            s = s.substring(7);

        } else {

            int scheme = s.indexOf("://");

            if (scheme >= 0) {
                s = s.substring(scheme + 3);
            }
        }

        // Eliminar ruta, consulta y fragmento.
        int end = s.length();

        for (char separator : new char[]{'/', '?', '#'}) {

            int index = s.indexOf(separator);

            if (index >= 0 && index < end) {
                end = index;
            }
        }

        s = s.substring(0, end);

        // Eliminar credenciales.
        int at = s.lastIndexOf('@');

        if (at >= 0) {
            s = s.substring(at + 1);
        }

        if (s.isEmpty()) {
            return "";
        }

        // IPv6 entre corchetes.
        if (s.startsWith("[")) {

            int close = s.indexOf(']');

            if (close < 0) {
                return "";
            }

            String address = s.substring(1, close);

            String remainder = s.substring(close + 1);

            if (!remainder.isEmpty()) {

                if (!remainder.startsWith(":")) {
                    return "";
                }

                String port = remainder.substring(1);

                if (!validPort(port)) {
                    return "";
                }
            }

            return isIpv6(address)
                    ? address
                    : "";
        }

        // IPv6 sin corchetes.
        if (isIpv6(s)) {
            return s;
        }

        // Host o IPv4 con puerto.
        int colon = s.lastIndexOf(':');

        if (colon >= 0 && s.indexOf(':') == colon) {

            String port = s.substring(colon + 1);

            if (validPort(port)) {
                s = s.substring(0, colon);
            }
        }

        return s.trim();
    }

    /**
     * Comprueba que un puerto esté entre 1 y 65535.
     */
    private static boolean validPort(String value) {

        if (value == null || value.isEmpty()) {
            return false;
        }

        if (!value.matches("\\d{1,5}")) {
            return false;
        }

        try {

            int port = Integer.parseInt(value);

            return port >= 1 && port <= 65535;

        } catch (NumberFormatException e) {

            return false;
        }
    }

    // =========================================================
    // Conversión IPv4
    // =========================================================

    static long ipv4ToLong(String ip) {

        if (!isIpv4(ip)) {

            throw new IllegalArgumentException(
                    "Dirección IPv4 no válida: " + ip
            );
        }

        String[] parts = ip.split("\\.");

        long value = 0;

        for (String part : parts) {

            value = (value << 8)
                    | Integer.parseInt(part);
        }

        return value & 0xFFFFFFFFL;
    }

    static String longToIpv4(long value) {

        value &= 0xFFFFFFFFL;

        return ((value >> 24) & 255)
                + "." + ((value >> 16) & 255)
                + "." + ((value >> 8) & 255)
                + "." + (value & 255);
    }

    static String binary32(long value) {

        String binary = String.format(
                Locale.ROOT,
                "%32s",
                Long.toBinaryString(value & 0xFFFFFFFFL)
        ).replace(' ', '0');

        return binary.substring(0, 8)
                + "." + binary.substring(8, 16)
                + "." + binary.substring(16, 24)
                + "." + binary.substring(24);
    }

    // =========================================================
    // Conversión IPv6
    // =========================================================

    /**
     * Convierte una dirección IPv6 a 16 bytes.
     *
     * Para direcciones IPv4-mapped IPv6 que Android represente
     * internamente como IPv4, construye la representación
     * equivalente de 16 bytes.
     */
    static byte[] ipv6Bytes(String s) throws Exception {

        if (!isIpv6(s)) {

            throw new IllegalArgumentException(
                    "Dirección IPv6 no válida: " + s
            );
        }

        InetAddress address =
                InetAddress.getByName(stripZone(s));

        byte[] bytes = address.getAddress();

        if (bytes.length == 4) {

            byte[] result = new byte[16];

            // Prefijo IPv4-mapped IPv6: ::ffff:0:0/96
            result[10] = (byte) 0xFF;
            result[11] = (byte) 0xFF;

            System.arraycopy(
                    bytes,
                    0,
                    result,
                    12,
                    4
            );

            return result;
        }

        if (bytes.length != 16) {

            throw new IllegalArgumentException(
                    "Longitud IPv6 incorrecta."
            );
        }

        return bytes;
    }

    /**
     * Convierte una dirección IPv6 a su representación expandida.
     */
    static String ipv6Expanded(byte[] bytes) {

        if (bytes == null || bytes.length != 16) {

            throw new IllegalArgumentException(
                    "Se necesitan exactamente 16 bytes IPv6."
            );
        }

        StringBuilder result = new StringBuilder();

        for (int i = 0; i < 16; i += 2) {

            if (i > 0) {
                result.append(':');
            }

            result.append(
                    String.format(
                            Locale.ROOT,
                            "%02x%02x",
                            bytes[i] & 255,
                            bytes[i + 1] & 255
                    )
            );
        }

        return result.toString();
    }

    /**
     * Compresión IPv6 según RFC 5952.
     *
     * Reemplaza la secuencia más larga de dos o más grupos cero.
     * En caso de empate utiliza la primera secuencia.
     */
    static String ipv6Compressed(byte[] bytes) {

        if (bytes == null || bytes.length != 16) {

            throw new IllegalArgumentException(
                    "Se necesitan exactamente 16 bytes IPv6."
            );
        }

        int[] groups = new int[8];

        for (int i = 0; i < 8; i++) {

            groups[i] =
                    ((bytes[2 * i] & 255) << 8)
                            | (bytes[2 * i + 1] & 255);
        }

        int bestStart = -1;
        int bestLength = 0;

        // Buscar la secuencia más larga de grupos cero.
        for (int i = 0; i < 8; ) {

            if (groups[i] == 0) {

                int j = i;

                while (j < 8 && groups[j] == 0) {
                    j++;
                }

                int length = j - i;

                if (length > bestLength) {

                    bestLength = length;
                    bestStart = i;
                }

                i = j;

            } else {

                i++;
            }
        }

        // RFC 5952: no comprimir un único grupo cero.
        if (bestLength < 2) {

            bestStart = -1;
        }

        StringBuilder result = new StringBuilder();

        for (int i = 0; i < 8; ) {

            if (i == bestStart) {

                result.append("::");

                i += bestLength;

                if (i >= 8) {
                    break;
                }

            } else {

                if (result.length() > 0
                        && result.charAt(result.length() - 1) != ':') {

                    result.append(':');
                }

                result.append(
                        Integer.toHexString(groups[i])
                );

                i++;
            }
        }

        return result.toString();
    }

    // =========================================================
    // BigInteger para IPv6
    // =========================================================

    static BigInteger toBig(byte[] bytes) {

        if (bytes == null || bytes.length == 0) {

            throw new IllegalArgumentException(
                    "No se puede convertir una dirección vacía."
            );
        }

        return new BigInteger(1, bytes);
    }

    static byte[] fromBig(
            BigInteger value,
            int length
    ) {

        if (value == null) {

            throw new IllegalArgumentException(
                    "El valor BigInteger no puede ser null."
            );
        }

        if (length <= 0) {

            throw new IllegalArgumentException(
                    "La longitud debe ser mayor que cero."
            );
        }

        if (value.signum() < 0
                || value.bitLength() > (long) length * 8L) {

            throw new IllegalArgumentException(
                    "El valor no cabe en la longitud indicada."
            );
        }

        byte[] raw = value.toByteArray();

        byte[] result = new byte[length];

        int copy = Math.min(raw.length, length);

        System.arraycopy(
                raw,
                raw.length - copy,
                result,
                length - copy,
                copy
        );

        return result;
    }

    // =========================================================
    // Clasificación IPv4
    // =========================================================

    static boolean isPrivateV4(long ip) {

        ip &= 0xFFFFFFFFL;

        return (ip >> 24) == 10
                || (ip >> 20) == 0xAC1
                || (ip >> 16) == 0xC0A8;
    }

    static String describeV4(long ip) {

        ip &= 0xFFFFFFFFL;

        if ((ip >> 24) == 127) {
            return "Loopback (127.0.0.0/8)";
        }

        if ((ip >> 24) == 10) {
            return "Privada (RFC 1918, 10.0.0.0/8)";
        }

        if ((ip >> 20) == 0xAC1) {
            return "Privada (RFC 1918, 172.16.0.0/12)";
        }

        if ((ip >> 16) == 0xC0A8) {
            return "Privada (RFC 1918, 192.168.0.0/16)";
        }

        if ((ip >> 16) == 0xA9FE) {
            return "Link-local / APIPA (169.254.0.0/16)";
        }

        if ((ip >> 22) == 0x191) {
            return "CGNAT (100.64.0.0/10)";
        }

        if ((ip >> 28) == 0xE) {
            return "Multicast (224.0.0.0/4)";
        }

        if ((ip >> 28) == 0xF) {
            return "Reservada (240.0.0.0/4)";
        }

        if (ip == 0) {
            return "Red por defecto / no especificada";
        }

        if ((ip >> 8) == 0xC00002
                || (ip >> 8) == 0xC63364
                || (ip >> 8) == 0xCB0071) {

            return "Documentación (TEST-NET)";
        }

        return "Pública";
    }

    static String classOfV4(long ip) {

        ip &= 0xFFFFFFFFL;

        int first = (int) (ip >> 24);

        if (first < 128) {
            return "A";
        }

        if (first < 192) {
            return "B";
        }

        if (first < 224) {
            return "C";
        }

        if (first < 240) {
            return "D (multicast)";
        }

        return "E (reservada)";
    }

    // =========================================================
    // Resolución de nombres
    // =========================================================

    static InetAddress[] resolveAll(String host) throws Exception {

        if (host == null || host.trim().isEmpty()) {

            throw new IllegalArgumentException(
                    "Debe indicar un dominio o una dirección IP."
            );
        }

        String value = host.trim();

        if (isIp(value)) {

            return new InetAddress[]{
                    InetAddress.getByName(stripZone(value))
            };
        }

        return InetAddress.getAllByName(value);
    }

    static String family(InetAddress address) {

        if (address == null) {
            return "Desconocida";
        }

        return address instanceof Inet4Address
                ? "IPv4"
                : "IPv6";
    }
}
