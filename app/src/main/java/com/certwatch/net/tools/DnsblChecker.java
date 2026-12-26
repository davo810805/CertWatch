
package com.certwatch.net.tools;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.IDN;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Comprobador DNSBL para CertWatch.
 * Consultas DNS directas mediante UDP y TCP.
 * Compatible con Java 8 y Android API 24+.
 */
public final class DnsblChecker {

    private static final AtomicInteger IDS = new AtomicInteger(1000);

    private static final int DNS_PORT = 53;
    private static final int DNS_TYPE_A = 1;
    private static final int DNS_TYPE_CNAME = 5;
    private static final int DNS_TYPE_MX = 15;
    private static final int DNS_CLASS_IN = 1;

    private static final int MAX_ADDRESSES = 8;
    private static final int MAX_CNAME_DEPTH = 5;
    private static final int MAX_DNS_PACKET = 4096;

    private DnsblChecker() {
    }

    public enum Status {
        LISTED,
        NOT_LISTED,
        INCONCLUSIVE
    }

    private static final Blacklist[] BLACKLISTS = {
            new Blacklist("SpamCop", "bl.spamcop.net"),
            new Blacklist("PSBL", "psbl.surriel.com"),
            new Blacklist("UCEPROTECT L1", "dnsbl-1.uceprotect.net"),
            new Blacklist("DroneBL", "dnsbl.dronebl.org"),
            new Blacklist("Mailspike", "bl.mailspike.net"),
            new Blacklist("S5H", "all.s5h.net")
    };

    public static final class Blacklist {

        public final String name;
        public final String zone;

        Blacklist(String name, String zone) {
            this.name = name;
            this.zone = zone;
        }
    }

    public static final class Entry {

        public final String provider;
        public final String zone;
        public final String ip;
        public final Status status;
        public final String response;
        public final String detail;

        Entry(
                String provider,
                String zone,
                String ip,
                Status status,
                String response,
                String detail
        ) {
            this.provider = provider;
            this.zone = zone;
            this.ip = ip;
            this.status = status;
            this.response = response;
            this.detail = detail;
        }
    }

    public static final class Result {

        public final String target;
        public final String resolver;
        public final List<String> addresses;
        public final List<Entry> entries;

        public final int listed;
        public final int notListed;
        public final int inconclusive;

        Result(
                String target,
                String resolver,
                List<String> addresses,
                List<Entry> entries
        ) {
            this.target = target;
            this.resolver = resolver;

            this.addresses = new ArrayList<>(addresses);
            this.entries = new ArrayList<>(entries);

            int positive = 0;
            int negative = 0;
            int unknown = 0;

            for (Entry entry : entries) {
                if (entry.status == Status.LISTED) {
                    positive++;
                } else if (entry.status == Status.NOT_LISTED) {
                    negative++;
                } else {
                    unknown++;
                }
            }

            listed = positive;
            notListed = negative;
            inconclusive = unknown;
        }

        public boolean hasListings() {
            return listed > 0;
        }

        public boolean isConclusive() {
            return inconclusive == 0;
        }

        public String getSummary() {

            if (listed > 0) {
                return "Se encontraron registros en listas negras.";
            }

            if (inconclusive > 0) {
                return "Comprobación incompleta. Hay consultas no concluyentes.";
            }

            if (notListed > 0) {
                return "No se encontraron registros en las listas consultadas.";
            }

            return "No hay resultados suficientes para emitir un diagnóstico.";
        }

        public String toText() {

            StringBuilder out = new StringBuilder();

            out.append("COMPROBACIÓN DE LISTAS NEGRAS\n");
            out.append("==============================\n\n");

            out.append("Objetivo: ").append(target).append('\n');
            out.append("Servidor DNS: ").append(resolver).append('\n');
            out.append("Direcciones comprobadas: ")
                    .append(addresses.size()).append("\n\n");

            if (!addresses.isEmpty()) {
                out.append("DIRECCIONES IP\n");
                out.append("--------------\n");

                for (String ip : addresses) {
                    out.append("- ").append(ip).append('\n');
                }

                out.append('\n');
            }

            out.append("RESUMEN\n");
            out.append("-------\n");
            out.append("En lista negra: ").append(listed).append('\n');
            out.append("No en lista negra: ").append(notListed).append('\n');
            out.append("No concluyente: ").append(inconclusive).append('\n');

            out.append("\nRESULTADOS POR PROVEEDOR\n");
            out.append("------------------------\n");

            for (Entry entry : entries) {

                out.append('\n');
                out.append(entry.provider).append('\n');
                out.append("IP: ").append(entry.ip).append('\n');
                out.append("Zona: ").append(entry.zone).append('\n');

                if (entry.status == Status.LISTED) {
                    out.append("Estado: EN LISTA NEGRA\n");
                } else if (entry.status == Status.NOT_LISTED) {
                    out.append("Estado: NO EN LISTA NEGRA\n");
                } else {
                    out.append("Estado: NO CONCLUYENTE\n");
                }

                if (entry.response != null && !entry.response.isEmpty()) {
                    out.append("Respuesta: ").append(entry.response).append('\n');
                }

                if (entry.detail != null && !entry.detail.isEmpty()) {
                    out.append("Detalle: ").append(entry.detail).append('\n');
                }
            }

            out.append("\nDIAGNÓSTICO\n");
            out.append("-----------\n");
            out.append(getSummary()).append('\n');

            out.append("\nIMPORTANTE\n");
            out.append("Cada resultado corresponde a una IP y un proveedor.");
            out.append("\nUna consulta fallida nunca se considera un resultado negativo.");
            out.append("\nLas listas consultadas no representan todas las DNSBL existentes.");
            out.append("\nAlgunos proveedores restringen consultas desde resolvers públicos.");
            out.append("\nUn resultado negativo no garantiza que una IP esté libre de bloqueos.");

            return out.toString();
        }
    }

    /**
     * Ejecuta la comprobación DNSBL.
     */
    public static Result check(
            String target,
            String resolver,
            int timeoutMs
    ) throws IOException {

        if (target == null || target.trim().isEmpty()) {
            throw new IllegalArgumentException("Introduce una IP o dominio.");
        }

        if (resolver == null || resolver.trim().isEmpty()) {
            resolver = "8.8.8.8";
        }

        if (timeoutMs < 1000) {
            timeoutMs = 5000;
        }

        timeoutMs = Math.min(timeoutMs, 15000);

        String cleanTarget = normalizeTarget(target);

        if (!isIPv4(cleanTarget) && !isValidDomain(cleanTarget)) {
            throw new IllegalArgumentException(
                    "La IP o el dominio introducido no es válido."
            );
        }

        InetAddress dnsServer;

        try {
            dnsServer = InetAddress.getByName(resolver.trim());
        } catch (Exception e) {
            throw new IllegalArgumentException(
                    "El servidor DNS introducido no es válido."
            );
        }

        List<String> addresses = new ArrayList<>();
        List<Entry> entries = new ArrayList<>();

        if (isIPv4(cleanTarget)) {
            addresses.add(cleanTarget);
        } else {
            discoverDomainAddresses(
                    cleanTarget,
                    dnsServer,
                    timeoutMs,
                    addresses
            );
        }

        if (addresses.isEmpty()) {

            for (Blacklist blacklist : BLACKLISTS) {
                entries.add(new Entry(
                        blacklist.name,
                        blacklist.zone,
                        "No resuelta",
                        Status.INCONCLUSIVE,
                        "",
                        "No se pudo obtener una dirección IPv4 para consultar esta lista."
                ));
            }

            return new Result(
                    cleanTarget,
                    resolver.trim(),
                    addresses,
                    entries
            );
        }

        for (String ip : addresses) {

            for (Blacklist blacklist : BLACKLISTS) {

                entries.add(checkBlacklist(
                        ip,
                        blacklist,
                        dnsServer,
                        timeoutMs
                ));
            }
        }

        return new Result(
                cleanTarget,
                resolver.trim(),
                addresses,
                entries
        );
    }

    private static Entry checkBlacklist(
            String ip,
            Blacklist blacklist,
            InetAddress resolver,
            int timeoutMs
    ) {

        try {

            String query = reverseIPv4(ip) + "." + blacklist.zone;

            DnsResponse response = dnsQuery(
                    query,
                    DNS_TYPE_A,
                    resolver,
                    timeoutMs
            );

            if (response.rcode == 3) {
                return new Entry(
                        blacklist.name,
                        blacklist.zone,
                        ip,
                        Status.NOT_LISTED,
                        "NXDOMAIN",
                        "El registro consultado no existe. Algunos resolvers públicos pueden alterar las respuestas DNSBL."
                );
            }

            if (response.rcode != 0) {
                return new Entry(
                        blacklist.name,
                        blacklist.zone,
                        ip,
                        Status.INCONCLUSIVE,
                        "RCODE " + response.rcode,
                        "El servidor DNS no pudo completar la consulta."
                );
            }

            List<String> answers = response.ipAnswers();

            if (answers.isEmpty()) {
                return new Entry(
                        blacklist.name,
                        blacklist.zone,
                        ip,
                        Status.INCONCLUSIVE,
                        "Sin respuesta A",
                        "La respuesta DNS no permite determinar el estado."
                );
            }

            boolean validListing = false;
            boolean refused = false;

            for (String answer : answers) {

                if (!isIPv4(answer)) {
                    continue;
                }

                if (answer.startsWith("127.255.255.")) {
                    refused = true;
                } else if (answer.startsWith("127.")) {
                    validListing = true;
                }
            }

            if (refused) {
                return new Entry(
                        blacklist.name,
                        blacklist.zone,
                        ip,
                        Status.INCONCLUSIVE,
                        join(answers),
                        "El proveedor puede estar rechazando o limitando la consulta."
                );
            }

            if (validListing) {
                return new Entry(
                        blacklist.name,
                        blacklist.zone,
                        ip,
                        Status.LISTED,
                        join(answers),
                        "El proveedor ha devuelto una respuesta de listado."
                );
            }

            return new Entry(
                    blacklist.name,
                    blacklist.zone,
                    ip,
                    Status.INCONCLUSIVE,
                    join(answers),
                    "Respuesta DNS no reconocida como resultado válido."
            );

        } catch (SocketTimeoutException e) {

            return new Entry(
                    blacklist.name,
                    blacklist.zone,
                    ip,
                    Status.INCONCLUSIVE,
                    "",
                    "Tiempo de espera agotado."
            );

        } catch (Exception e) {

            return new Entry(
                    blacklist.name,
                    blacklist.zone,
                    ip,
                    Status.INCONCLUSIVE,
                    "",
                    safeMessage(e)
            );
        }
    }

    /**
     * Obtiene las direcciones A del dominio y de sus servidores MX.
     */
    private static void discoverDomainAddresses(
            String domain,
            InetAddress resolver,
            int timeoutMs,
            List<String> addresses
    ) {

        Set<String> found = new LinkedHashSet<>();

        try {
            resolveA(domain, resolver, timeoutMs, found, 0);
        } catch (Exception ignored) {
            // Se intenta también obtener las direcciones de los MX.
        }

        try {

            DnsResponse mxResponse = dnsQuery(
                    domain,
                    DNS_TYPE_MX,
                    resolver,
                    timeoutMs
            );

            if (mxResponse.rcode == 0) {

                List<String> mxHosts = mxResponse.mxAnswers();

                for (String mxHost : mxHosts) {

                    if (found.size() >= MAX_ADDRESSES) {
                        break;
                    }

                    try {
                        resolveA(
                                mxHost,
                                resolver,
                                timeoutMs,
                                found,
                                0
                        );
                    } catch (Exception ignored) {
                        // Se continúa con los demás servidores MX.
                    }
                }
            }

        } catch (Exception ignored) {
            // Se conservan las direcciones A obtenidas.
        }

        for (String ip : found) {

            if (addresses.size() >= MAX_ADDRESSES) {
                break;
            }

            if (isIPv4(ip) && !addresses.contains(ip)) {
                addresses.add(ip);
            }
        }
    }

    private static void resolveA(
            String hostname,
            InetAddress resolver,
            int timeoutMs,
            Set<String> found,
            int depth
    ) throws IOException {

        if (depth > MAX_CNAME_DEPTH || found.size() >= MAX_ADDRESSES) {
            return;
        }

        DnsResponse response = dnsQuery(
                hostname,
                DNS_TYPE_A,
                resolver,
                timeoutMs
        );

        if (response.rcode != 0) {
            return;
        }

        for (String ip : response.ipAnswers()) {

            if (isIPv4(ip)) {
                found.add(ip);

                if (found.size() >= MAX_ADDRESSES) {
                    return;
                }
            }
        }

        for (String cname : response.cnameAnswers()) {

            if (found.size() >= MAX_ADDRESSES) {
                return;
            }

            resolveA(
                    cname,
                    resolver,
                    timeoutMs,
                    found,
                    depth + 1
            );
        }
    }

    private static final class DnsResponse {

        final byte[] packet;
        final int rcode;
        final int answerCount;

        DnsResponse(
                byte[] packet,
                int expectedId,
                String expectedName,
                int expectedType
        ) throws IOException {

            this.packet = packet;

            if (packet.length < 12) {
                throw new IOException("Respuesta DNS incompleta.");
            }

            if (readUnsignedShort(packet, 0) != expectedId) {
                throw new IOException("Identificador DNS incorrecto.");
            }

            int flags = readUnsignedShort(packet, 2);

            if ((flags & 0x8000) == 0) {
                throw new IOException("La respuesta recibida no es DNS.");
            }

            if ((flags & 0x7800) != 0) {
                throw new IOException("Tipo de respuesta DNS inesperado.");
            }

            if ((flags & 0x0200) != 0) {
                throw new IOException("Respuesta DNS truncada.");
            }

            int questionCount = readUnsignedShort(packet, 4);

            if (questionCount != 1) {
                throw new IOException("Pregunta DNS no válida.");
            }

            NameResult question = readName(packet, 12);
            int position = question.nextPosition;

            ensure(packet, position, 4);

            int questionType = readUnsignedShort(packet, position);
            int questionClass = readUnsignedShort(packet, position + 2);

            if (!question.name.equalsIgnoreCase(expectedName)
                    || questionType != expectedType
                    || questionClass != DNS_CLASS_IN) {
                throw new IOException("La respuesta no corresponde a la consulta enviada.");
            }

            rcode = flags & 0x000F;
            answerCount = readUnsignedShort(packet, 6);
        }

        List<String> ipAnswers() throws IOException {

            List<String> result = new ArrayList<>();
            int position = skipQuestions(packet, 12);

            for (int i = 0; i < answerCount; i++) {

                NameResult name = readName(packet, position);
                position = name.nextPosition;

                ensure(packet, position, 10);

                int type = readUnsignedShort(packet, position);
                int dnsClass = readUnsignedShort(packet, position + 2);
                int length = readUnsignedShort(packet, position + 8);

                position += 10;
                ensure(packet, position, length);

                if (type == DNS_TYPE_A
                        && dnsClass == DNS_CLASS_IN
                        && length == 4) {

                    String ip = (packet[position] & 255) + "."
                            + (packet[position + 1] & 255) + "."
                            + (packet[position + 2] & 255) + "."
                            + (packet[position + 3] & 255);

                    result.add(ip);
                }

                position += length;
            }

            return result;
        }

        List<String> cnameAnswers() throws IOException {

            List<String> result = new ArrayList<>();
            int position = skipQuestions(packet, 12);

            for (int i = 0; i < answerCount; i++) {

                NameResult name = readName(packet, position);
                position = name.nextPosition;

                ensure(packet, position, 10);

                int type = readUnsignedShort(packet, position);
                int dnsClass = readUnsignedShort(packet, position + 2);
                int length = readUnsignedShort(packet, position + 8);

                position += 10;
                ensure(packet, position, length);

                if (type == DNS_TYPE_CNAME
                        && dnsClass == DNS_CLASS_IN) {

                    NameResult cname = readName(packet, position);

                    if (cname.nextPosition <= position + length
                            && !cname.name.isEmpty()) {
                        result.add(cname.name);
                    }
                }

                position += length;
            }

            return result;
        }

        List<String> mxAnswers() throws IOException {

            List<String> result = new ArrayList<>();
            int position = skipQuestions(packet, 12);

            for (int i = 0; i < answerCount; i++) {

                NameResult name = readName(packet, position);
                position = name.nextPosition;

                ensure(packet, position, 10);

                int type = readUnsignedShort(packet, position);
                int dnsClass = readUnsignedShort(packet, position + 2);
                int length = readUnsignedShort(packet, position + 8);

                position += 10;
                ensure(packet, position, length);

                if (type == DNS_TYPE_MX
                        && dnsClass == DNS_CLASS_IN
                        && length >= 3) {

                    NameResult mx = readName(packet, position + 2);

                    if (mx.nextPosition <= position + length
                            && !mx.name.isEmpty()
                            && !mx.name.equals(".")) {
                        result.add(mx.name);
                    }
                }

                position += length;
            }

            return result;
        }
    }

    /**
     * Consulta DNS por UDP.
     * Si la respuesta viene truncada, repite la consulta por TCP.
     */
    private static DnsResponse dnsQuery(
            String hostname,
            int type,
            InetAddress resolver,
            int timeoutMs
    ) throws IOException {

        String cleanName = hostname.toLowerCase(Locale.US);

        byte[] query = buildDnsQuery(cleanName, type);
        int queryId = readUnsignedShort(query, 0);

        byte[] received = null;

        DatagramSocket socket = new DatagramSocket();

        try {

            socket.connect(new InetSocketAddress(resolver, DNS_PORT));
            socket.setSoTimeout(timeoutMs);

            DatagramPacket request = new DatagramPacket(
                    query,
                    query.length
            );

            socket.send(request);

            byte[] buffer = new byte[MAX_DNS_PACKET];

            DatagramPacket response = new DatagramPacket(
                    buffer,
                    buffer.length
            );

            socket.receive(response);

            received = new byte[response.getLength()];

            System.arraycopy(
                    response.getData(),
                    response.getOffset(),
                    received,
                    0,
                    response.getLength()
            );

        } finally {
            socket.close();
        }

        if (received == null || received.length < 12) {
            throw new IOException("Respuesta DNS incompleta.");
        }

        int flags = readUnsignedShort(received, 2);

        if ((flags & 0x0200) != 0) {
            received = dnsQueryTcp(
                    query,
                    resolver,
                    timeoutMs
            );
        }

        return new DnsResponse(
                received,
                queryId,
                cleanName,
                type
        );
    }

    /**
     * Reintenta una consulta DNS mediante TCP.
     * DNS utiliza un prefijo de dos bytes para indicar la longitud.
     */
    private static byte[] dnsQueryTcp(
            byte[] query,
            InetAddress resolver,
            int timeoutMs
    ) throws IOException {

        Socket socket = new Socket();

        try {

            socket.connect(
                    new InetSocketAddress(resolver, DNS_PORT),
                    timeoutMs
            );

            socket.setSoTimeout(timeoutMs);

            DataOutputStream out = new DataOutputStream(
                    socket.getOutputStream()
            );

            out.writeShort(query.length);
            out.write(query);
            out.flush();

            DataInputStream in = new DataInputStream(
                    socket.getInputStream()
            );

            int length = in.readUnsignedShort();

            if (length < 12 || length > 65535) {
                throw new IOException("Longitud de respuesta DNS TCP no válida.");
            }

            byte[] response = new byte[length];
            in.readFully(response);

            return response;

        } finally {
            try {
                socket.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static byte[] buildDnsQuery(
            String hostname,
            int type
    ) throws IOException {

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);

        int id = IDS.incrementAndGet() & 0xFFFF;

        out.writeShort(id);
        out.writeShort(0x0100);
        out.writeShort(1);
        out.writeShort(0);
        out.writeShort(0);
        out.writeShort(0);

        String[] labels = hostname.split("\\.");

        for (String label : labels) {

            byte[] encoded = label.getBytes(StandardCharsets.US_ASCII);

            if (encoded.length == 0 || encoded.length > 63) {
                throw new IOException("Nombre DNS no válido.");
            }

            out.writeByte(encoded.length);
            out.write(encoded);
        }

        out.writeByte(0);
        out.writeShort(type);
        out.writeShort(DNS_CLASS_IN);

        return bytes.toByteArray();
    }

    private static int skipQuestions(
            byte[] packet,
            int position
    ) throws IOException {

        int questionCount = readUnsignedShort(packet, 4);

        for (int i = 0; i < questionCount; i++) {

            NameResult name = readName(packet, position);
            position = name.nextPosition;

            ensure(packet, position, 4);
            position += 4;
        }

        return position;
    }

    private static final class NameResult {

        final String name;
        final int nextPosition;

        NameResult(String name, int nextPosition) {
            this.name = name;
            this.nextPosition = nextPosition;
        }
    }

    private static NameResult readName(
            byte[] packet,
            int start
    ) throws IOException {

        StringBuilder name = new StringBuilder();

        int position = start;
        int nextPosition = -1;
        int jumps = 0;

        while (true) {

            ensure(packet, position, 1);

            int length = packet[position] & 0xFF;

            if (length == 0) {

                position++;

                if (nextPosition == -1) {
                    nextPosition = position;
                }

                break;
            }

            if ((length & 0xC0) == 0xC0) {

                ensure(packet, position, 2);

                int pointer = ((length & 0x3F) << 8)
                        | (packet[position + 1] & 0xFF);

                if (pointer >= packet.length) {
                    throw new IOException("Puntero DNS fuera de rango.");
                }

                if (nextPosition == -1) {
                    nextPosition = position + 2;
                }

                position = pointer;

                jumps++;

                if (jumps > 20) {
                    throw new IOException("Compresión DNS inválida.");
                }

                continue;
            }

            if ((length & 0xC0) != 0) {
                throw new IOException("Etiqueta DNS inválida.");
            }

            position++;

            ensure(packet, position, length);

            if (name.length() > 0) {
                name.append('.');
            }

            name.append(
                    new String(
                            packet,
                            position,
                            length,
                            StandardCharsets.US_ASCII
                    )
            );

            position += length;
        }

        return new NameResult(
                name.toString(),
                nextPosition
        );
    }

    private static int readUnsignedShort(
            byte[] data,
            int position
    ) throws IOException {

        ensure(data, position, 2);

        return ((data[position] & 0xFF) << 8)
                | (data[position + 1] & 0xFF);
    }

    private static void ensure(
            byte[] data,
            int position,
            int length
    ) throws IOException {

        if (position < 0
                || length < 0
                || position > data.length - length) {

            throw new IOException("Respuesta DNS truncada.");
        }
    }

    private static String normalizeTarget(String target) {

        String value = target.trim().toLowerCase(Locale.US);

        if (value.startsWith("http://")) {
            value = value.substring(7);
        } else if (value.startsWith("https://")) {
            value = value.substring(8);
        }

        int slash = value.indexOf('/');

        if (slash >= 0) {
            value = value.substring(0, slash);
        }

        int colon = value.lastIndexOf(':');

        if (colon > 0 && value.indexOf(':') == colon) {
            value = value.substring(0, colon);
        }

        if (value.endsWith(".")) {
            value = value.substring(0, value.length() - 1);
        }

        if (!isIPv4(value)) {
            try {
                value = IDN.toASCII(value);
            } catch (IllegalArgumentException e) {
                return "";
            }
        }

        return value.toLowerCase(Locale.US);
    }

    private static boolean isValidDomain(String value) {

        if (value == null || value.isEmpty() || value.length() > 253) {
            return false;
        }

        if (value.startsWith(".") || value.endsWith(".")) {
            return false;
        }

        String[] labels = value.split("\\.", -1);

        if (labels.length < 2) {
            return false;
        }

        for (String label : labels) {

            if (label.isEmpty() || label.length() > 63) {
                return false;
            }

            if (label.startsWith("-") || label.endsWith("-")) {
                return false;
            }

            for (int i = 0; i < label.length(); i++) {

                char c = label.charAt(i);

                if (!((c >= 'a' && c <= 'z')
                        || (c >= '0' && c <= '9')
                        || c == '-')) {
                    return false;
                }
            }
        }

        return true;
    }

    private static boolean isIPv4(String value) {

        if (value == null) {
            return false;
        }

        String[] parts = value.split("\\.", -1);

        if (parts.length != 4) {
            return false;
        }

        for (String part : parts) {

            if (part.isEmpty() || part.length() > 3) {
                return false;
            }

            for (int i = 0; i < part.length(); i++) {

                char c = part.charAt(i);

                if (c < '0' || c > '9') {
                    return false;
                }
            }

            try {
                int number = Integer.parseInt(part);

                if (number < 0 || number > 255) {
                    return false;
                }

            } catch (NumberFormatException e) {
                return false;
            }
        }

        return true;
    }

    private static String reverseIPv4(String ip) {

        String[] parts = ip.split("\\.");

        return parts[3] + "."
                + parts[2] + "."
                + parts[1] + "."
                + parts[0];
    }

    private static String join(List<String> values) {

        StringBuilder result = new StringBuilder();

        for (String value : values) {

            if (result.length() > 0) {
                result.append(", ");
            }

            result.append(value);
        }

        return result.toString();
    }

    private static String safeMessage(Exception e) {

        String message = e.getMessage();

        if (message == null || message.trim().isEmpty()) {
            return e.getClass().getSimpleName();
        }

        return message;
    }
}
