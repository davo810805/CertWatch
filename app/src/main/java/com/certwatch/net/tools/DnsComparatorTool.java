
package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

public class DnsComparatorTool extends NetTool {

    private static final int DNS_PORT = 53;
    private static final int DNS_TYPE_A = 1;
    private static final int DNS_CLASS_IN = 1;

    private static final String[][] PROVIDERS = {
            {"Google DNS", "8.8.8.8"},
            {"Cloudflare DNS", "1.1.1.1"},
            {"Quad9 DNS", "9.9.9.9"}
    };

    @Override
    public String id() {
        return "dns_comparator";
    }

    @Override
    public String title() {
        return "Comparador DNS";
    }

    @Override
    public String shortDesc() {
        return "Compara proveedores DNS y sus tiempos de respuesta";
    }

    @Override
    public String help() {
        return "Consulta directamente varios servidores DNS mediante UDP. "
                + "Compara sus tiempos de respuesta, códigos DNS y direcciones "
                + "IPv4 obtenidas. El proveedor más rápido se determina por "
                + "el promedio de las consultas exitosas.";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_dns_comparator;
    }

    @Override
    public List<Field> fields() {

        List<Field> fields = new ArrayList<>();

        fields.add(Field.text(
                "domain",
                "Dominio que deseas consultar",
                "google.com"
        ));

        fields.add(Field.number(
                "samples",
                "Número de consultas por proveedor (1-10)",
                "3"
        ));

        fields.add(Field.number(
                "timeout",
                "Timeout por consulta (ms)",
                "3000"
        ));

        return fields;
    }

    @Override
    public void run(
            Context context,
            Map<String, String> input,
            Output out
    ) {

        String domain = get(input, "domain")
                .trim()
                .toLowerCase(Locale.US);

        int samples = parseNumber(
                get(input, "samples"),
                3
        );

        int timeout = parseNumber(
                get(input, "timeout"),
                3000
        );

        if (domain.isEmpty() || !isValidDomain(domain)) {
            out.println("Error: introduce un dominio válido.");
            return;
        }

        if (samples < 1 || samples > 10) {
            out.println("Error: utiliza entre 1 y 10 consultas.");
            return;
        }

        if (timeout < 500 || timeout > 10000) {
            out.println("Error: el timeout debe estar entre 500 y 10000 ms.");
            return;
        }

        out.println("================================");
        out.println("         COMPARADOR DNS");
        out.println("================================");
        out.println("Dominio: " + domain);
        out.println("Consultas por proveedor: " + samples);
        out.println("Timeout: " + timeout + " ms");
        out.println("Protocolo: DNS sobre UDP");
        out.println("--------------------------------");

        List<ProviderResult> results = new ArrayList<>();

        for (String[] provider : PROVIDERS) {

            if (out.isCancelled()) {
                out.println("Comparación cancelada.");
                return;
            }

            String name = provider[0];
            String server = provider[1];

            ProviderResult result = new ProviderResult(name, server);

            out.println("");
            out.println("================================");
            out.println(name);
            out.println("Servidor: " + server);
            out.println("================================");

            for (int i = 1; i <= samples; i++) {

                if (out.isCancelled()) {
                    out.println("Comparación cancelada.");
                    return;
                }

                out.println("Consulta " + i + "/" + samples + "...");

                DnsResult dns = queryDns(
                        server,
                        domain,
                        timeout
                );

                if (dns.success) {

                    result.successful++;
                    result.totalTime += dns.elapsed;
                    result.times.add(dns.elapsed);

                    out.println("  Respuesta recibida: "
                            + dns.elapsed + " ms");

                    out.println("  Código DNS: "
                            + dns.responseCode);

                    if (!dns.addresses.isEmpty()) {

                        for (String address : dns.addresses) {
                            out.println("  Dirección IPv4: " + address);
                        }

                    } else {
                        out.println("  Sin registros IPv4 (A).");
                    }

                } else {

                    result.failed++;

                    out.println("  Consulta fallida: " + dns.message);
                }
            }

            if (result.successful > 0) {

                result.average =
                        (double) result.totalTime / result.successful;

                out.println("--------------------------------");
                out.println(String.format(
                        Locale.US,
                        "Tiempo promedio: %.2f ms",
                        result.average
                ));

            } else {
                out.println("No se obtuvieron respuestas exitosas.");
            }

            out.println("Exitosas: " + result.successful);
            out.println("Fallidas: " + result.failed);

            results.add(result);
        }

        if (out.isCancelled()) {
            out.println("Comparación cancelada.");
            return;
        }

        printSummary(results, out);
    }

    private DnsResult queryDns(
            String server,
            String domain,
            int timeout
    ) {

        long start = System.nanoTime();

        try {

            int transactionId = new Random().nextInt(65536);

            byte[] request = buildDnsQuery(
                    domain,
                    transactionId
            );

            InetAddress dnsServer = InetAddress.getByName(server);

            try (DatagramSocket socket = new DatagramSocket()) {

                socket.setSoTimeout(timeout);

                DatagramPacket outgoing = new DatagramPacket(
                        request,
                        request.length,
                        dnsServer,
                        DNS_PORT
                );

                socket.send(outgoing);

                byte[] buffer = new byte[4096];

                DatagramPacket incoming = new DatagramPacket(
                        buffer,
                        buffer.length
                );

                socket.receive(incoming);

                long elapsed =
                        (System.nanoTime() - start) / 1_000_000;

                DnsResult result = parseDnsResponse(
                        incoming.getData(),
                        incoming.getLength(),
                        transactionId
                );

                result.elapsed = elapsed;

                return result;
            }

        } catch (SocketTimeoutException e) {

            return DnsResult.failure("Tiempo de espera agotado.");

        } catch (IOException | IllegalArgumentException e) {

            return DnsResult.failure(
                    e.getMessage() != null
                            ? e.getMessage()
                            : "Error de comunicación DNS."
            );
        }
    }

    private byte[] buildDnsQuery(
            String domain,
            int transactionId
    ) throws IOException {

        java.io.ByteArrayOutputStream output =
                new java.io.ByteArrayOutputStream();

        writeShort(output, transactionId);

        writeShort(output, 0x0100); // Consulta estándar, recursión solicitada.
        writeShort(output, 1);      // Una pregunta.
        writeShort(output, 0);      // Respuestas.
        writeShort(output, 0);      // Autoridad.
        writeShort(output, 0);      // Información adicional.

        String[] labels = domain.split("\\.");

        for (String label : labels) {

            byte[] bytes = label.getBytes(StandardCharsets.US_ASCII);

            if (bytes.length == 0 || bytes.length > 63) {
                throw new IOException("Etiqueta DNS no válida.");
            }

            output.write(bytes.length);
            output.write(bytes);
        }

        output.write(0);

        writeShort(output, DNS_TYPE_A);
        writeShort(output, DNS_CLASS_IN);

        return output.toByteArray();
    }

    private void writeShort(
            java.io.ByteArrayOutputStream output,
            int value
    ) {

        output.write((value >> 8) & 0xFF);
        output.write(value & 0xFF);
    }

    private DnsResult parseDnsResponse(
            byte[] data,
            int length,
            int expectedId
    ) throws IOException {

        if (length < 12) {
            throw new IOException("Respuesta DNS incompleta.");
        }

        int transactionId = readShort(data, 0);

        if (transactionId != expectedId) {
            throw new IOException("Identificador DNS incorrecto.");
        }

        int flags = readShort(data, 2);

        if ((flags & 0x8000) == 0) {
            throw new IOException("Respuesta DNS no válida.");
        }

        int responseCode = flags & 0x000F;

        int questionCount = readShort(data, 4);
        int answerCount = readShort(data, 6);

        if (responseCode != 0) {
            return DnsResult.failure(
                    getDnsError(responseCode)
            );
        }

        if (answerCount > 100) {
            throw new IOException("Demasiados registros DNS.");
        }

        int position = 12;

        for (int i = 0; i < questionCount; i++) {

            position = skipName(data, position, length);

            if (position + 4 > length) {
                throw new IOException("Pregunta DNS incompleta.");
            }

            position += 4;
        }

        DnsResult result = new DnsResult();

        for (int i = 0; i < answerCount; i++) {

            position = skipName(data, position, length);

            if (position + 10 > length) {
                throw new IOException("Registro DNS incompleto.");
            }

            int type = readShort(data, position);
            int recordClass = readShort(data, position + 2);

            position += 4;

            position += 4; // TTL.

            int dataLength = readShort(data, position);
            position += 2;

            if (position + dataLength > length) {
                throw new IOException("Datos DNS incompletos.");
            }

            if (type == DNS_TYPE_A
                    && recordClass == DNS_CLASS_IN
                    && dataLength == 4) {

                String address =
                        (data[position] & 0xFF) + "."
                        + (data[position + 1] & 0xFF) + "."
                        + (data[position + 2] & 0xFF) + "."
                        + (data[position + 3] & 0xFF);

                if (!result.addresses.contains(address)) {
                    result.addresses.add(address);
                }
            }

            position += dataLength;
        }

        result.success = true;
        result.responseCode = "NOERROR";

        return result;
    }

    private int skipName(
            byte[] data,
            int position,
            int length
    ) throws IOException {

        int jumps = 0;

        while (position < length) {

            int value = data[position] & 0xFF;

            if (value == 0) {
                return position + 1;
            }

            if ((value & 0xC0) == 0xC0) {

                if (position + 1 >= length) {
                    throw new IOException("Puntero DNS incompleto.");
                }

                return position + 2;
            }

            if ((value & 0xC0) != 0 || value > 63) {
                throw new IOException("Nombre DNS no válido.");
            }

            position += value + 1;

            jumps++;

            if (jumps > 128) {
                throw new IOException("Nombre DNS demasiado largo.");
            }
        }

        throw new IOException("Nombre DNS incompleto.");
    }

    private int readShort(byte[] data, int position) {

        return ((data[position] & 0xFF) << 8)
                | (data[position + 1] & 0xFF);
    }

    private String getDnsError(int code) {

        switch (code) {
            case 1:
                return "FORMERR: consulta mal formada.";
            case 2:
                return "SERVFAIL: error del servidor DNS.";
            case 3:
                return "NXDOMAIN: dominio inexistente.";
            case 4:
                return "NOTIMP: operación no soportada.";
            case 5:
                return "REFUSED: consulta rechazada.";
            default:
                return "Código de respuesta DNS: " + code;
        }
    }

    private void printSummary(
            List<ProviderResult> results,
            Output out
    ) {

        out.println("");
        out.println("================================");
        out.println("       RESUMEN COMPARATIVO");
        out.println("================================");

        ProviderResult fastest = null;

        for (ProviderResult result : results) {

            out.println("--------------------------------");
            out.println(result.name + " (" + result.server + ")");

            out.println("Consultas exitosas: " + result.successful);
            out.println("Consultas fallidas: " + result.failed);

            double loss = (
                    result.successful + result.failed
            ) > 0
                    ? result.failed * 100.0
                    / (result.successful + result.failed)
                    : 0;

            out.println(String.format(
                    Locale.US,
                    "Fallos: %.2f%%",
                    loss
            ));

            if (result.successful > 0) {

                Collections.sort(result.times);

                out.println(String.format(
                        Locale.US,
                        "Promedio: %.2f ms",
                        result.average
                ));

                out.println("Mínimo: "
                        + result.times.get(0) + " ms");

                out.println("Máximo: "
                        + result.times.get(result.times.size() - 1)
                        + " ms");

                if (fastest == null
                        || result.average < fastest.average) {
                    fastest = result;
                }

            } else {
                out.println("Promedio: Sin datos.");
            }
        }

        out.println("--------------------------------");

        if (fastest != null) {

            out.println("DNS MÁS RÁPIDO EN ESTA PRUEBA:");

            out.println(fastest.name
                    + " (" + fastest.server + ")");

            out.println(String.format(
                    Locale.US,
                    "Promedio: %.2f ms",
                    fastest.average
            ));

        } else {

            out.println("No se pudo determinar un proveedor ganador.");
        }

        out.println("--------------------------------");
        out.println("Nota: se realizan consultas DNS");
        out.println("directas mediante UDP al puerto 53.");
        out.println("Los resultados pueden variar según");
        out.println("la ubicación, ruta y carga de la red.");
    }

    private boolean isValidDomain(String domain) {

        if (domain.length() > 253
                || domain.startsWith(".")
                || domain.endsWith(".")) {
            return false;
        }

        String[] labels = domain.split("\\.");

        for (String label : labels) {

            if (label.isEmpty()
                    || label.length() > 63
                    || !label.matches("[a-z0-9-]+")
                    || label.startsWith("-")
                    || label.endsWith("-")) {

                return false;
            }
        }

        return true;
    }

    private int parseNumber(
            String value,
            int defaultValue
    ) {

        try {
            return Integer.parseInt(value.trim());
        } catch (Exception e) {
            return defaultValue;
        }
    }

    private static class DnsResult {

        boolean success;
        long elapsed;
        String responseCode = "";
        String message = "";
        List<String> addresses = new ArrayList<>();

        static DnsResult failure(String message) {

            DnsResult result = new DnsResult();

            result.success = false;
            result.message = message;

            return result;
        }
    }

    private static class ProviderResult {

        final String name;
        final String server;

        int successful;
        int failed;

        long totalTime;
        double average;

        List<Long> times = new ArrayList<>();

        ProviderResult(String name, String server) {
            this.name = name;
            this.server = server;
        }
    }
}
