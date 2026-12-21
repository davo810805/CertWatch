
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
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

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

    private static final long DNS_TIMEOUT_MS = 8000;
    private static final long REVERSE_TIMEOUT_MS = 2000;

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

        List<Field> fields = new ArrayList<>();

        fields.add(
                Field.text(
                        "input",
                        "Dominio, IP o número",
                        "192.168.1.1"
                )
        );

        return fields;
    }

    private static void row(
            Output out,
            String key,
            String value
    ) {

        out.println(
                String.format(
                        Locale.ROOT,
                        "%-16s %s",
                        key + ":",
                        value == null ? "" : value
                )
        );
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
                    "Ingrese un dominio, una IP o un número."
            );
        }

        if (isCancelled(out)) {
            return;
        }

        String s = NetUtil.hostOf(raw);

        if (s == null || s.trim().isEmpty()) {

            throw new IllegalArgumentException(
                    "No se pudo interpretar la entrada."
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

        // Detectar prefijos numéricos mal escritos.
        if (looksLikePrefixedNumber(s)) {

            BigInteger num = parseNumber(s);

            if (num == null) {

                throw new IllegalArgumentException(
                        "Número no válido. Compruebe el prefijo y sus dígitos."
                );
            }

            convertNumber(num, out);

            return;
        }

        // Números decimales.
        if (s.matches("-[0-9]+")) {

            throw new IllegalArgumentException(
                    "No se admiten números negativos."
            );
        }

        if (s.matches("[0-9]+")) {

            BigInteger num = parseNumber(s);

            if (num == null) {

                throw new IllegalArgumentException(
                        "Número decimal no válido."
                );
            }

            convertNumber(num, out);

            return;
        }

        // Resolución DNS.
        out.println(
                "Resolviendo " + s + " …"
        );

        InetAddress[] all = resolveWithTimeout(
                s,
                out
        );

        if (isCancelled(out)) {
            return;
        }

        if (all == null || all.length == 0) {

            throw new IllegalArgumentException(
                    "No se encontraron direcciones IP para " + s
            );
        }

        for (InetAddress address : all) {

            if (isCancelled(out)) {
                break;
            }

            if (address == null) {
                continue;
            }

            out.println("");

            if (address instanceof Inet4Address) {

                showResolvedIpv4(
                        address,
                        out
                );

            } else {

                showResolvedIpv6(
                        address,
                        out
                );
            }
        }
    }

    /**
     * Comprueba si la entrada intenta utilizar un prefijo numérico.
     */
    private static boolean looksLikePrefixedNumber(String value) {

        String s = value.toLowerCase(Locale.ROOT);

        return s.startsWith("0x")
                || s.startsWith("0o")
                || s.startsWith("0b");
    }

    /**
     * Convierte un número decimal, hexadecimal, octal o binario
     * en una dirección IPv4 o IPv6.
     */
    private void convertNumber(
            BigInteger num,
            Output out
    ) {

        if (num.signum() < 0) {

            throw new IllegalArgumentException(
                    "No se admiten números negativos."
            );
        }

        if (num.compareTo(MAX_IPV4) <= 0) {

            out.println(
                    "Número interpretado como IPv4:"
            );

            ipv4(
                    NetUtil.longToIpv4(
                            num.longValue()
                    ),
                    out
            );

        } else if (num.compareTo(MAX_IPV6) <= 0) {

            out.println(
                    "Número interpretado como IPv6:"
            );

            try {

                ipv6(
                        NetUtil.ipv6Compressed(
                                NetUtil.fromBig(num, 16)
                        ),
                        out
                );

            } catch (Exception e) {

                throw new IllegalArgumentException(
                        "No se pudo convertir el número en IPv6."
                );
            }

        } else {

            throw new IllegalArgumentException(
                    "El número excede los 128 bits permitidos."
            );
        }
    }

    /**
     * Resuelve un dominio en un hilo independiente.
     *
     * El tiempo máximo de espera evita que la herramienta
     * quede bloqueada indefinidamente por una consulta DNS.
     */
    private InetAddress[] resolveWithTimeout(
            final String host,
            Output out
    ) throws Exception {

        FutureTask<InetAddress[]> task = new FutureTask<>(
                () -> NetUtil.resolveAll(host)
        );

        Thread thread = new Thread(
                task,
                "CertWatch-Convert-DNS"
        );

        thread.setDaemon(true);
        thread.start();

        long deadline = System.nanoTime()
                + TimeUnit.MILLISECONDS.toNanos(DNS_TIMEOUT_MS);

        while (!isCancelled(out)) {

            long remaining = deadline - System.nanoTime();

            if (remaining <= 0) {

                task.cancel(true);

                throw new IllegalArgumentException(
                        "La consulta DNS superó el tiempo máximo de espera."
                );
            }

            try {

                return task.get(
                        Math.min(
                                200,
                                Math.max(
                                        1,
                                        TimeUnit.NANOSECONDS.toMillis(remaining)
                                )
                        ),
                        TimeUnit.MILLISECONDS
                );

            } catch (TimeoutException ignored) {

                // Continuar comprobando cancelación y tiempo.
            } catch (ExecutionException e) {

                Throwable cause = e.getCause();

                throw new IllegalArgumentException(
                        "Error al resolver el dominio: "
                                + (cause == null
                                ? "error DNS"
                                : cause.getMessage())
                );
            }
        }

        task.cancel(true);

        return null;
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

        if (s == null || s.trim().isEmpty()) {
            return null;
        }

        try {

            String value = s.trim().toLowerCase(Locale.ROOT);

            if (value.startsWith("0x")) {

                if (value.length() == 2) {
                    return null;
                }

                return new BigInteger(
                        value.substring(2),
                        16
                );
            }

            if (value.startsWith("0o")) {

                if (value.length() == 2) {
                    return null;
                }

                return new BigInteger(
                        value.substring(2),
                        8
                );
            }

            if (value.startsWith("0b")) {

                if (value.length() == 2) {
                    return null;
                }

                return new BigInteger(
                        value.substring(2),
                        2
                );
            }

            if (value.matches("[0-9]+")) {

                return new BigInteger(
                        value,
                        10
                );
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
     * Muestra las conversiones de una dirección IPv4.
     */
    private void ipv4(
            String ip,
            Output out
    ) {

        long value = NetUtil.ipv4ToLong(ip);

        out.println(
                "═══ IPv4 " + ip + " ═══"
        );

        row(
                out,
                "Decimal",
                String.valueOf(value)
        );

        row(
                out,
                "Hexadecimal",
                String.format(
                        Locale.ROOT,
                        "0x%08X",
                        value
                )
        );

        row(
                out,
                "Octal",
                "0o" + Long.toOctalString(value)
        );

        row(
                out,
                "Binario",
                NetUtil.binary32(value)
        );

        row(
                out,
                "Tipo",
                NetUtil.describeV4(value)
        );

        row(
                out,
                "IPv6 mapeada",
                "::ffff:"
                        + String.format(
                        Locale.ROOT,
                        "%x:%x",
                        (value >> 16) & 0xFFFF,
                        value & 0xFFFF
                )
        );

        reverse(ip, out);
    }

    /**
     * Muestra las conversiones de una dirección IPv6.
     */
    private void ipv6(
            String ip,
            Output out
    ) throws Exception {

        byte[] bytes = NetUtil.ipv6Bytes(ip);

        BigInteger value = NetUtil.toBig(bytes);

        out.println("═══ IPv6 ═══");

        row(
                out,
                "Comprimida",
                NetUtil.ipv6Compressed(bytes)
        );

        row(
                out,
                "Expandida",
                NetUtil.ipv6Expanded(bytes)
        );

        row(
                out,
                "Decimal",
                value.toString()
        );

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
                DnsClient.reverseName(
                        NetUtil.stripZone(ip)
                )
        );

        reverse(
                NetUtil.ipv6Compressed(bytes),
                out
        );
    }

    /**
     * Muestra los datos de una dirección IPv4 resuelta.
     */
    private void showResolvedIpv4(
            InetAddress address,
            Output out
    ) {

        String ip = address.getHostAddress();

        long value = NetUtil.ipv4ToLong(ip);

        row(out, "IPv4", ip);

        row(
                out,
                "Decimal",
                String.valueOf(value)
        );

        row(
                out,
                "Hexadecimal",
                String.format(
                        Locale.ROOT,
                        "0x%08X",
                        value
                )
        );

        row(
                out,
                "Octal",
                "0o" + Long.toOctalString(value)
        );

        row(
                out,
                "Binario",
                NetUtil.binary32(value)
        );
    }

    /**
     * Muestra los datos de una dirección IPv6 resuelta.
     */
    private void showResolvedIpv6(
            InetAddress address,
            Output out
    ) {

        byte[] bytes = address.getAddress();

        BigInteger value = NetUtil.toBig(bytes);

        row(
                out,
                "IPv6",
                address.getHostAddress()
        );

        row(
                out,
                "Expandida",
                NetUtil.ipv6Expanded(bytes)
        );

        row(
                out,
                "Decimal",
                value.toString()
        );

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

    /**
     * Obtiene el nombre de host mediante DNS inverso.
     *
     * La consulta se ejecuta en un hilo independiente
     * y tiene un límite de espera de dos segundos.
     */
    private void reverse(
            final String ip,
            Output out
    ) {

        if (isCancelled(out)) {
            return;
        }

        FutureTask<String> task = new FutureTask<>(
                () -> InetAddress.getByName(
                        NetUtil.stripZone(ip)
                ).getCanonicalHostName()
        );

        Thread thread = new Thread(
                task,
                "CertWatch-Convert-Reverse"
        );

        thread.setDaemon(true);
        thread.start();

        long deadline = System.nanoTime()
                + TimeUnit.MILLISECONDS.toNanos(REVERSE_TIMEOUT_MS);

        String hostname = null;

        while (!isCancelled(out)) {

            long remaining = deadline - System.nanoTime();

            if (remaining <= 0) {
                task.cancel(true);
                break;
            }

            try {

                hostname = task.get(
                        Math.min(
                                200,
                                Math.max(
                                        1,
                                        TimeUnit.NANOSECONDS.toMillis(remaining)
                                )
                        ),
                        TimeUnit.MILLISECONDS
                );

                break;

            } catch (TimeoutException ignored) {

                // Continuar hasta obtener respuesta o agotar el tiempo.

            } catch (Exception e) {

                break;
            }
        }

        if (isCancelled(out)) {
            task.cancel(true);
            return;
        }

        if (hostname == null
                || hostname.trim().isEmpty()
                || hostname.equalsIgnoreCase(ip)
                || NetUtil.isIp(hostname)) {

            row(
                    out,
                    "Host (inversa)",
                    "(sin registro PTR o tiempo agotado)"
            );

        } else {

            row(
                    out,
                    "Host (inversa)",
                    hostname
            );
        }
    }

    /**
     * Comprueba cancelación e interrupción.
     */
    private static boolean isCancelled(Output out) {

        return out == null
                || out.isCancelled()
                || Thread.currentThread().isInterrupted();
    }
}
