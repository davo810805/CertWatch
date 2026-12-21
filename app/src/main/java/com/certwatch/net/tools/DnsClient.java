
package com.certwatch.net.tools;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.IDN;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Cliente DNS propio.
 *
 * Características:
 * - Consultas DNS UDP.
 * - Reintento TCP cuando la respuesta está truncada.
 * - Validación del identificador y las banderas DNS.
 * - Validación de los paquetes y registros recibidos.
 * - Protección contra punteros DNS circulares.
 * - Soporte para registros A, AAAA, NS, CNAME, SOA,
 *   PTR, MX, TXT, SRV y CAA.
 */
final class DnsClient {

    private DnsClient() {}

    private static final int DNS_PORT = 53;
    private static final int DNS_HEADER_SIZE = 12;
    private static final int MAX_DNS_PACKET = 65535;
    private static final int MAX_UDP_PACKET = 4096;
    private static final int MAX_NAME_LENGTH = 255;
    private static final int MAX_LABEL_LENGTH = 63;

    private static final SecureRandom RANDOM = new SecureRandom();

    static class Rec {
        String name;
        int type;
        long ttl;
        String data;
    }

    static class Resp {
        int rcode;
        boolean aa;
        boolean tc;
        boolean ra;
        long ms;
        boolean viaTcp;

        final List<Rec> answers = new ArrayList<>();
        final List<Rec> authority = new ArrayList<>();
        final List<Rec> additional = new ArrayList<>();
    }

    // ---------------------------------------------------------
    // Tipos DNS
    // ---------------------------------------------------------

    static int typeCode(String name) {

        if (name == null) {
            throw new IllegalArgumentException(
                    "Tipo de registro DNS no especificado."
            );
        }

        switch (name.trim().toUpperCase(Locale.ROOT)) {

            case "A":
                return 1;

            case "NS":
                return 2;

            case "CNAME":
                return 5;

            case "SOA":
                return 6;

            case "PTR":
                return 12;

            case "MX":
                return 15;

            case "TXT":
                return 16;

            case "AAAA":
                return 28;

            case "SRV":
                return 33;

            case "CAA":
                return 257;

            default:
                throw new IllegalArgumentException(
                        "Tipo de registro no soportado: " + name
                );
        }
    }

    static String typeName(int type) {

        switch (type) {

            case 1:
                return "A";

            case 2:
                return "NS";

            case 5:
                return "CNAME";

            case 6:
                return "SOA";

            case 12:
                return "PTR";

            case 15:
                return "MX";

            case 16:
                return "TXT";

            case 28:
                return "AAAA";

            case 33:
                return "SRV";

            case 41:
                return "OPT";

            case 257:
                return "CAA";

            default:
                return "TYPE" + type;
        }
    }

    static String rcodeName(int code) {

        switch (code) {

            case 0:
                return "NOERROR";

            case 1:
                return "FORMERR (consulta mal formada)";

            case 2:
                return "SERVFAIL (fallo del servidor)";

            case 3:
                return "NXDOMAIN (el dominio no existe)";

            case 4:
                return "NOTIMP (no implementado)";

            case 5:
                return "REFUSED (consulta rechazada)";

            case 6:
                return "YXDOMAIN";

            case 7:
                return "YXRRSET";

            case 8:
                return "NXRRSET";

            case 9:
                return "NOTAUTH";

            case 10:
                return "NOTZONE";

            default:
                return "RCODE " + code;
        }
    }

    // ---------------------------------------------------------
    // Búsqueda inversa
    // ---------------------------------------------------------

    static String reverseName(String ip) throws IOException {

        if (ip == null || ip.trim().isEmpty()) {
            throw new IOException("Dirección IP vacía.");
        }

        String address = NetUtil.stripZone(ip.trim());

        if (NetUtil.isIpv4(address)) {

            String[] parts = address.split("\\.");

            if (parts.length != 4) {
                throw new IOException("Dirección IPv4 no válida.");
            }

            return parts[3] + "."
                    + parts[2] + "."
                    + parts[1] + "."
                    + parts[0]
                    + ".in-addr.arpa";
        }

        if (!NetUtil.isIpv6(address)) {
            throw new IOException("Dirección IP no válida.");
        }

        byte[] bytes;

        try {
            bytes = NetUtil.ipv6Bytes(address);
        } catch (Exception e) {
            throw new IOException("Dirección IPv6 no válida.", e);
        }

        if (bytes.length != 16) {
            throw new IOException("Longitud IPv6 no válida.");
        }

        StringBuilder result = new StringBuilder();

        for (int i = 15; i >= 0; i--) {

            result.append(
                    Integer.toHexString(bytes[i] & 0x0F)
            ).append('.');

            result.append(
                    Integer.toHexString((bytes[i] >> 4) & 0x0F)
            ).append('.');
        }

        result.append("ip6.arpa");

        return result.toString();
    }

    // ---------------------------------------------------------
    // Consulta DNS principal
    // ---------------------------------------------------------

    static Resp query(
            String server,
            String name,
            int type,
            int timeoutMs
    ) throws IOException {

        if (timeoutMs < 1 || timeoutMs > 30000) {

            throw new IllegalArgumentException(
                    "Tiempo de espera DNS no válido."
            );
        }

        if (type < 1 || type > 65535) {

            throw new IllegalArgumentException(
                    "Tipo DNS no válido."
            );
        }

        String asciiName = normalizeName(name);

        InetAddress dnsServer = resolveNumericServer(server);

        int id = RANDOM.nextInt(65536);

        byte[] request = build(id, asciiName, type);

        long start = System.nanoTime();

        byte[] response;

        boolean tcp = false;

        // -----------------------------------------------------
        // Primera consulta mediante UDP.
        // -----------------------------------------------------

        try (DatagramSocket socket = new DatagramSocket()) {

            socket.setSoTimeout(timeoutMs);

            // Conectar el socket filtra datagramas de otros
            // servidores y puertos.
            socket.connect(
                    new InetSocketAddress(dnsServer, DNS_PORT)
            );

            DatagramPacket outgoing =
                    new DatagramPacket(
                            request,
                            request.length
                    );

            socket.send(outgoing);

            byte[] buffer = new byte[MAX_UDP_PACKET];

            DatagramPacket incoming =
                    new DatagramPacket(
                            buffer,
                            buffer.length
                    );

            while (true) {

                socket.receive(incoming);

                if (incoming.getLength() < DNS_HEADER_SIZE) {
                    continue;
                }

                byte[] candidate =
                        new byte[incoming.getLength()];

                System.arraycopy(
                        incoming.getData(),
                        incoming.getOffset(),
                        candidate,
                        0,
                        incoming.getLength()
                );

                // Ignorar paquetes que no sean respuestas
                // correspondientes a nuestra consulta.
                if (!matchesResponseId(candidate, id)) {
                    continue;
                }

                validateResponseHeader(candidate, id);

                response = candidate;

                break;
            }
        }

        // -----------------------------------------------------
        // Si UDP devuelve una respuesta truncada,
        // repetir la consulta utilizando TCP.
        // -----------------------------------------------------

        if ((u16(response, 2) & 0x0200) != 0) {

            tcp = true;

            response = queryTcp(
                    dnsServer,
                    request,
                    id,
                    timeoutMs
            );
        }

        // -----------------------------------------------------
        // Analizar y validar la respuesta.
        // -----------------------------------------------------

        Resp result = parse(
                response,
                id,
                asciiName,
                type
        );

        result.ms =
                (System.nanoTime() - start) / 1_000_000L;

        result.viaTcp = tcp;

        return result;
    }

    /**
     * Valida el servidor DNS sin recurrir a una resolución
     * DNS adicional.
     */
    private static InetAddress resolveNumericServer(
            String server
    ) throws IOException {

        if (server == null || server.trim().isEmpty()) {

            throw new IOException(
                    "Servidor DNS no especificado."
            );
        }

        String address = NetUtil.stripZone(server.trim());

        if (!NetUtil.isIp(address)) {

            throw new IOException(
                    "El servidor DNS debe ser una dirección IP válida."
            );
        }

        try {
            return InetAddress.getByName(address);
        } catch (Exception e) {
            throw new IOException(
                    "No se pudo utilizar el servidor DNS.",
                    e
            );
        }
    }

    private static boolean matchesResponseId(
            byte[] message,
            int expectedId
    ) {

        return message != null
                && message.length >= 2
                && u16(message, 0) == expectedId;
    }

    /**
     * Comprueba las banderas básicas de una respuesta DNS.
     */
    private static void validateResponseHeader(
            byte[] message,
            int expectedId
    ) throws IOException {

        if (message == null
                || message.length < DNS_HEADER_SIZE) {

            throw new IOException(
                    "Respuesta DNS demasiado corta."
            );
        }

        if (u16(message, 0) != expectedId) {

            throw new IOException(
                    "Identificador DNS incorrecto."
            );
        }

        int flags = u16(message, 2);

        // QR debe indicar que es una respuesta.
        if ((flags & 0x8000) == 0) {

            throw new IOException(
                    "El paquete recibido no es una respuesta DNS."
            );
        }

        // Solo aceptamos el opcode QUERY.
        if ((flags & 0x7800) != 0) {

            throw new IOException(
                    "Opcode DNS no soportado."
            );
        }

        // La consulta original no solicitó respuestas autenticadas.
        if ((flags & 0x0040) != 0) {

            throw new IOException(
                    "Respuesta DNS con bandera Z reservada."
            );
        }
    }

    // ---------------------------------------------------------
    // Consulta TCP
    // ---------------------------------------------------------

    private static byte[] queryTcp(
            InetAddress server,
            byte[] request,
            int expectedId,
            int timeoutMs
    ) throws IOException {

        try (Socket socket = new Socket()) {

            socket.connect(
                    new InetSocketAddress(server, DNS_PORT),
                    timeoutMs
            );

            socket.setSoTimeout(timeoutMs);

            DataOutputStream output =
                    new DataOutputStream(
                            socket.getOutputStream()
                    );

            output.writeShort(request.length);
            output.write(request);
            output.flush();

            DataInputStream input =
                    new DataInputStream(
                            socket.getInputStream()
                    );

            int length;

            try {
                length = input.readUnsignedShort();
            } catch (EOFException e) {

                throw new IOException(
                        "El servidor cerró la conexión DNS TCP.",
                        e
                );
            }

            if (length < DNS_HEADER_SIZE
                    || length > MAX_DNS_PACKET) {

                throw new IOException(
                        "Longitud de respuesta DNS TCP no válida."
                );
            }

            byte[] response = new byte[length];

            input.readFully(response);

            validateResponseHeader(
                    response,
                    expectedId
            );

            return response;
        }
    }

    // ---------------------------------------------------------
    // Construcción de la consulta
    // ---------------------------------------------------------

    private static String normalizeName(
            String name
    ) throws IOException {

        if (name == null || name.trim().isEmpty()) {

            throw new IOException(
                    "Nombre DNS vacío."
            );
        }

        String input = name.trim();

        String ascii;

        try {

            ascii = IDN.toASCII(
                    input,
                    IDN.USE_STD3_ASCII_RULES
            );

        } catch (Exception e) {

            throw new IOException(
                    "Nombre de dominio no válido.",
                    e
            );
        }

        if (ascii.endsWith(".")) {
            ascii = ascii.substring(0, ascii.length() - 1);
        }

        if (ascii.isEmpty()
                || ascii.length() > MAX_NAME_LENGTH - 1) {

            throw new IOException(
                    "Longitud del dominio no válida."
            );
        }

        String[] labels = ascii.split("\\.", -1);

        for (String label : labels) {

            if (label.isEmpty()
                    || label.length() > MAX_LABEL_LENGTH) {

                throw new IOException(
                        "Etiqueta DNS no válida: " + label
                );
            }
        }

        return ascii;
    }

    private static byte[] build(
            int id,
            String name,
            int type
    ) throws IOException {

        ByteArrayOutputStream output =
                new ByteArrayOutputStream();

        // Identificador.
        output.write((id >> 8) & 255);
        output.write(id & 255);

        // Flags: consulta estándar con RD.
        output.write(0x01);
        output.write(0x00);

        // QDCOUNT = 1.
        output.write(0);
        output.write(1);

        // ANCOUNT, NSCOUNT y ARCOUNT = 0.
        output.write(0);
        output.write(0);

        output.write(0);
        output.write(0);

        output.write(0);
        output.write(0);

        if (!name.isEmpty()) {

            for (String label : name.split("\\.")) {

                byte[] bytes =
                        label.getBytes(StandardCharsets.US_ASCII);

                if (bytes.length == 0
                        || bytes.length > MAX_LABEL_LENGTH) {

                    throw new IOException(
                            "Etiqueta DNS no válida."
                    );
                }

                output.write(bytes.length);
                output.write(bytes);
            }
        }

        // Terminador del nombre.
        output.write(0);

        // QTYPE.
        output.write((type >> 8) & 255);
        output.write(type & 255);

        // QCLASS = IN.
        output.write(0);
        output.write(1);

        return output.toByteArray();
    }

    // ---------------------------------------------------------
    // Lectura de enteros
    // ---------------------------------------------------------

    private static int u16(
            byte[] message,
            int position
    ) throws IOException {

        if (position < 0
                || position + 2 > message.length) {

            throw new IOException(
                    "Campo DNS de 16 bits fuera de rango."
            );
        }

        return ((message[position] & 255) << 8)
                | (message[position + 1] & 255);
    }

    private static long u32(
            byte[] message,
            int position
    ) throws IOException {

        if (position < 0
                || position + 4 > message.length) {

            throw new IOException(
                    "Campo DNS de 32 bits fuera de rango."
            );
        }

        return ((long) (message[position] & 255) << 24)
                | ((long) (message[position + 1] & 255) << 16)
                | ((long) (message[position + 2] & 255) << 8)
                | (long) (message[position + 3] & 255);
    }

    // ---------------------------------------------------------
    // Análisis de la respuesta DNS
    // ---------------------------------------------------------

    private static Resp parse(
            byte[] message,
            int expectedId,
            String expectedName,
            int expectedType
    ) throws IOException {

        validateResponseHeader(
                message,
                expectedId
        );

        Resp result = new Resp();

        int flags = u16(message, 2);

        result.rcode = flags & 0x000F;
        result.aa = (flags & 0x0400) != 0;
        result.tc = (flags & 0x0200) != 0;
        result.ra = (flags & 0x0080) != 0;

        int questionCount = u16(message, 4);
        int answerCount = u16(message, 6);
        int authorityCount = u16(message, 8);
        int additionalCount = u16(message, 10);

        // Nuestra consulta contiene exactamente una pregunta.
        if (questionCount != 1) {

            throw new IOException(
                    "Número de preguntas DNS inesperado."
            );
        }

        int[] position = {DNS_HEADER_SIZE};

        // Verificar la pregunta devuelta por el servidor.
        String returnedName =
                readName(message, position, message.length);

        int returnedType = u16(message, position[0]);
        position[0] += 2;

        int returnedClass = u16(message, position[0]);
        position[0] += 2;

        if (!returnedName.equalsIgnoreCase(expectedName + ".")) {

            throw new IOException(
                    "El servidor respondió a otro nombre DNS."
            );
        }

        if (returnedType != expectedType
                || returnedClass != 1) {

            throw new IOException(
                    "La pregunta DNS devuelta no coincide."
            );
        }

        // Respuestas.
        for (int i = 0; i < answerCount; i++) {

            result.answers.add(
                    readRec(message, position)
            );
        }

        // Autoridad.
        for (int i = 0; i < authorityCount; i++) {

            result.authority.add(
                    readRec(message, position)
            );
        }

        // Registros adicionales.
        for (int i = 0; i < additionalCount; i++) {

            Rec record = readRec(message, position);

            // OPT se utiliza para extensiones EDNS.
            // No se muestra como registro convencional.
            if (record.type != 41) {

                result.additional.add(record);
            }
        }

        return result;
    }

    // ---------------------------------------------------------
    // Lectura de nombres DNS y compresión
    // ---------------------------------------------------------

    private static String readName(
            byte[] message,
            int[] reference
    ) throws IOException {

        return readName(
                message,
                reference,
                message.length
        );
    }

    /**
     * Lee nombres DNS permitiendo punteros de compresión.
     *
     * encodedLimit limita los bytes originales del nombre.
     * El destino de un puntero puede encontrarse en otra
     * parte del mensaje DNS.
     */
    private static String readName(
            byte[] message,
            int[] reference,
            int encodedLimit
    ) throws IOException {

        if (reference == null
                || reference.length == 0) {

            throw new IOException(
                    "Referencia de nombre DNS no válida."
            );
        }

        int position = reference[0];

        if (position < 0
                || position >= message.length
                || encodedLimit > message.length
                || encodedLimit < position) {

            throw new IOException(
                    "Posición de nombre DNS no válida."
            );
        }

        StringBuilder result = new StringBuilder();

        Set<Integer> visited = new HashSet<>();

        boolean jumped = false;

        int consumedPosition = position;

        int steps = 0;

        int wireLength = 1;

        while (true) {

            if (++steps > 128) {

                throw new IOException(
                        "Demasiados saltos en nombre DNS."
                );
            }

            if (position < 0
                    || position >= message.length) {

                throw new IOException(
                        "Nombre DNS fuera de rango."
                );
            }

            if (!visited.add(position)) {

                throw new IOException(
                        "Puntero DNS circular detectado."
                );
            }

            int length = message[position] & 255;

            // Terminador.
            if (length == 0) {

                position++;

                if (!jumped) {
                    consumedPosition = position;
                }

                break;
            }

            // Puntero de compresión.
            if ((length & 0xC0) == 0xC0) {

                if (position + 1 >= message.length) {

                    throw new IOException(
                            "Puntero DNS incompleto."
                    );
                }

                if (!jumped
                        && position + 2 > encodedLimit) {

                    throw new IOException(
                            "Puntero DNS fuera de los datos del registro."
                    );
                }

                int pointer =
                        ((length & 0x3F) << 8)
                                | (message[position + 1] & 255);

                // Los punteros de compresión DNS deben apuntar
                // a una posición anterior del mensaje.
                if (pointer >= position) {

                    throw new IOException(
                            "Puntero DNS inválido."
                    );
                }

                if (!jumped) {

                    consumedPosition = position + 2;

                    jumped = true;
                }

                position = pointer;

                continue;
            }

            // Los dos bits superiores deben ser cero
            // cuando se trata de una etiqueta normal.
            if ((length & 0xC0) != 0) {

                throw new IOException(
                        "Tipo de etiqueta DNS no soportado."
                );
            }

            if (length > MAX_LABEL_LENGTH) {

                throw new IOException(
                        "Etiqueta DNS demasiado larga."
                );
            }

            int dataPosition = position + 1;

            int end = dataPosition + length;

            if (end > message.length) {

                throw new IOException(
                        "Etiqueta DNS truncada."
                );
            }

            if (!jumped && end > encodedLimit) {

                throw new IOException(
                        "Etiqueta fuera de los datos del registro."
                );
            }

            wireLength += length + 1;

            if (wireLength > MAX_NAME_LENGTH) {

                throw new IOException(
                        "Nombre DNS demasiado largo."
                );
            }

            if (result.length() > 0) {
                result.append('.');
            }

            result.append(
                    new String(
                            message,
                            dataPosition,
                            length,
                            StandardCharsets.ISO_8859_1
                    )
            );

            position = end;

            if (!jumped) {
                consumedPosition = position;
            }
        }

        reference[0] = consumedPosition;

        return result.length() == 0
                ? "."
                : result.append('.').toString();
    }

    // ---------------------------------------------------------
    // Lectura de registros DNS
    // ---------------------------------------------------------

    private static Rec readRec(
            byte[] message,
            int[] position
    ) throws IOException {

        Rec record = new Rec();

        record.name = readName(
                message,
                position,
                message.length
        );

        int header = position[0];

        if (header < 0
                || header + 10 > message.length) {

            throw new IOException(
                    "Cabecera de registro DNS truncada."
            );
        }

        record.type = u16(message, header);

        record.ttl = u32(message, header + 4);

        int dataLength = u16(message, header + 8);

        int dataStart = header + 10;

        int dataEnd = dataStart + dataLength;

        if (dataEnd < dataStart
                || dataEnd > message.length) {

            throw new IOException(
                    "Datos de registro DNS truncados."
            );
        }

        position[0] = dataEnd;

        int[] reference = {dataStart};

        switch (record.type) {

            // -------------------------------------------------
            // A
            // -------------------------------------------------

            case 1:

                requireLength(dataLength, 4, "A");

                record.data =
                        (message[dataStart] & 255) + "."
                                + (message[dataStart + 1] & 255) + "."
                                + (message[dataStart + 2] & 255) + "."
                                + (message[dataStart + 3] & 255);

                break;

            // -------------------------------------------------
            // AAAA
            // -------------------------------------------------

            case 28: {

                requireLength(dataLength, 16, "AAAA");

                byte[] address = new byte[16];

                System.arraycopy(
                        message,
                        dataStart,
                        address,
                        0,
                        16
                );

                record.data =
                        NetUtil.ipv6Compressed(address);

                break;
            }

            // -------------------------------------------------
            // NS, CNAME y PTR
            // -------------------------------------------------

            case 2:
            case 5:
            case 12:

                record.data = readName(
                        message,
                        reference,
                        dataEnd
                );

                requireFullyConsumed(
                        reference[0],
                        dataEnd,
                        "Nombre DNS"
                );

                break;

            // -------------------------------------------------
            // MX
            // -------------------------------------------------

            case 15: {

                requireMinimumLength(
                        dataLength,
                        3,
                        "MX"
                );

                int preference =
                        u16(message, dataStart);

                reference[0] = dataStart + 2;

                String exchange = readName(
                        message,
                        reference,
                        dataEnd
                );

                requireFullyConsumed(
                        reference[0],
                        dataEnd,
                        "MX"
                );

                record.data =
                        preference + " " + exchange;

                break;
            }

            // -------------------------------------------------
            // TXT
            // -------------------------------------------------

            case 16: {

                StringBuilder text = new StringBuilder();

                int current = dataStart;

                while (current < dataEnd) {

                    int length =
                            message[current] & 255;

                    current++;

                    if (current + length > dataEnd) {

                        throw new IOException(
                                "Cadena TXT truncada."
                        );
                    }

                    if (text.length() > 0) {
                        text.append(' ');
                    }

                    text.append('"');

                    text.append(
                            new String(
                                    message,
                                    current,
                                    length,
                                    StandardCharsets.UTF_8
                            )
                    );

                    text.append('"');

                    current += length;
                }

                record.data = text.toString();

                break;
            }

            // -------------------------------------------------
            // SOA
            // -------------------------------------------------

            case 6: {

                String primary = readName(
                        message,
                        reference,
                        dataEnd
                );

                String responsible = readName(
                        message,
                        reference,
                        dataEnd
                );

                if (reference[0] + 20 != dataEnd) {

                    throw new IOException(
                            "Registro SOA con longitud incorrecta."
                    );
                }

                int current = reference[0];

                long serial = u32(message, current);

                long refresh = u32(message, current + 4);

                long retry = u32(message, current + 8);

                long expire = u32(message, current + 12);

                long minimum = u32(message, current + 16);

                record.data =
                        primary + " "
                                + responsible
                                + " (serie " + serial
                                + ", refresco " + refresh
                                + ", reintento " + retry
                                + ", expira " + expire
                                + ", mínimo " + minimum
                                + ")";

                break;
            }

            // -------------------------------------------------
            // SRV
            // -------------------------------------------------

            case 33: {

                requireMinimumLength(
                        dataLength,
                        7,
                        "SRV"
                );

                int priority =
                        u16(message, dataStart);

                int weight =
                        u16(message, dataStart + 2);

                int port =
                        u16(message, dataStart + 4);

                reference[0] = dataStart + 6;

                String target = readName(
                        message,
                        reference,
                        dataEnd
                );

                requireFullyConsumed(
                        reference[0],
                        dataEnd,
                        "SRV"
                );

                record.data =
                        priority + " "
                                + weight + " "
                                + port + " "
                                + target;

                break;
            }

            // -------------------------------------------------
            // CAA
            // -------------------------------------------------

            case 257: {

                requireMinimumLength(
                        dataLength,
                        2,
                        "CAA"
                );

                int flags =
                        message[dataStart] & 255;

                int tagLength =
                        message[dataStart + 1] & 255;

                if (tagLength > dataLength - 2) {

                    throw new IOException(
                            "Etiqueta CAA truncada."
                    );
                }

                String tag =
                        new String(
                                message,
                                dataStart + 2,
                                tagLength,
                                StandardCharsets.US_ASCII
                        );

                String value =
                        new String(
                                message,
                                dataStart + 2 + tagLength,
                                dataLength - 2 - tagLength,
                                StandardCharsets.UTF_8
                        );

                record.data =
                        flags + " "
                                + tag
                                + " \""
                                + value
                                + "\"";

                break;
            }

            // -------------------------------------------------
            // Otros registros: mostrar datos hexadecimales.
            // -------------------------------------------------

            default: {

                StringBuilder hex = new StringBuilder();

                int count = Math.min(dataLength, 48);

                for (int i = 0; i < count; i++) {

                    int value =
                            message[dataStart + i] & 255;

                    hex.append(
                            String.format(
                                    Locale.ROOT,
                                    "%02x",
                                    value
                            )
                    );
                }

                record.data =
                        "\\# " + dataLength + " " + hex;

                break;
            }
        }

        return record;
    }

    // ---------------------------------------------------------
    // Validaciones de registros
    // ---------------------------------------------------------

    private static void requireLength(
            int actual,
            int expected,
            String type
    ) throws IOException {

        if (actual != expected) {

            throw new IOException(
                    "Longitud incorrecta para registro "
                            + type + "."
            );
        }
    }

    private static void requireMinimumLength(
            int actual,
            int minimum,
            String type
    ) throws IOException {

        if (actual < minimum) {

            throw new IOException(
                    "Registro " + type + " incompleto."
            );
        }
    }

    private static void requireFullyConsumed(
            int position,
            int expectedEnd,
            String type
    ) throws IOException {

        if (position != expectedEnd) {

            throw new IOException(
                    "Longitud incorrecta en registro "
                            + type + "."
            );
        }
    }
}
