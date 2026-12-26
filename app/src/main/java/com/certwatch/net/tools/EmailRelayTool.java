
package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;
import com.certwatch.net.ProxySettings;
import com.certwatch.net.core.TlsSocket;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.net.ssl.SSLSocket;

/**
 * Diagnóstico de servidores SMTP y seguridad del correo.
 *
 * No envía mensajes.
 * La prueba de relay termina antes del comando DATA.
 */
public class EmailRelayTool extends NetTool {

    private static final int DEFAULT_TIMEOUT = 8000;
    private static final int MAX_RESPONSE_LINES = 40;

    @Override
    public String id() {
        return "emailrelay";
    }

    @Override
    public String title() {
        return "Correo / Relay";
    }

    @Override
    public String shortDesc() {
        return "Diagnóstico SMTP, TLS y DNS de correo";
    }

    @Override
    public String help() {
        return "Analiza servidores SMTP, puertos, banner, EHLO, "
                + "STARTTLS y TLS implícito. Comprueba registros MX, "
                + "SPF, DMARC, DKIM mediante selector, MTA-STS "
                + "y TLS-RPT. La prueba opcional de Open Relay "
                + "no envía mensajes ni ejecuta DATA. "
                + "Utiliza únicamente servidores autorizados.";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_email_relay;
    }

    @Override
    public List<Field> fields() {

        List<Field> fields = new ArrayList<>();

        fields.add(Field.text(
                "host", "Servidor SMTP", ""));

        fields.add(Field.spinner(
                "port", "Puerto SMTP",
                "587", "25", "465", "587", "2525"));

        fields.add(Field.text(
                "domain", "Dominio de correo", ""));

        fields.add(Field.text(
                "dns", "Servidor DNS", "8.8.8.8"));

        fields.add(Field.text(
                "selector", "Selector DKIM (opcional)", ""));

        fields.add(Field.text(
                "ehlo", "Identidad EHLO", "certwatch.local"));

        fields.add(Field.text(
                "sender", "Remitente de prueba (opcional)", ""));

        fields.add(Field.text(
                "recipient", "Destinatario externo (opcional)", ""));

        fields.add(Field.spinner(
                "relay", "Comprobar posible Open Relay",
                "No", "Sí", "No"));

        fields.add(Field.text(
                "timeout", "Tiempo de espera (ms)", "8000"));

        return fields;
    }

    @Override
    public void run(
            Context ctx,
            Map<String, String> in,
            Output out
    ) throws Exception {

        String host = get(in, "host");
        String domain = get(in, "domain");
        String dns = get(in, "dns");
        String selector = get(in, "selector");
        String ehlo = get(in, "ehlo");
        String sender = get(in, "sender");
        String recipient = get(in, "recipient");

        int port = parsePort(get(in, "port"));

        int timeout = getInt(
                in, "timeout", DEFAULT_TIMEOUT, 1000, 30000);

        boolean testRelay =
                "sí".equalsIgnoreCase(get(in, "relay"))
                        || "si".equalsIgnoreCase(get(in, "relay"));

        if (host.isEmpty()) {
            out.println("ERROR: indica el servidor SMTP.");
            return;
        }

        if (domain.isEmpty()) {
            out.println("ERROR: indica el dominio de correo.");
            return;
        }

        if (!validHost(host) || !validDomain(domain)) {
            out.println("ERROR: servidor o dominio no válido.");
            return;
        }

        if (dns.isEmpty()) {
            dns = "8.8.8.8";
        }

        if (ehlo.isEmpty() || !validHost(ehlo)) {
            ehlo = "certwatch.local";
        }

        out.println("================================");
        out.println("CERTWATCH - CORREO / RELAY");
        out.println("================================");
        out.println("Servidor SMTP: " + host + ":" + port);
        out.println("Dominio: " + domain);
        out.println("DNS: " + dns);
        out.println("");

        checkDns(domain, dns, selector, timeout, out);

        if (out.isCancelled()) {
            out.println("Diagnóstico cancelado.");
            return;
        }

        checkSmtp(
                ctx,
                host,
                port,
                ehlo,
                sender,
                recipient,
                testRelay,
                timeout,
                out
        );
    }

    // ==========================================
    // COMPROBACIONES DNS
    // ==========================================

    private void checkDns(
            String domain,
            String dns,
            String selector,
            int timeout,
            Output out
    ) {

        out.println("");
        out.println("--- REGISTROS DNS DE CORREO ---");

        queryDns(dns, domain, 15, "MX", timeout, out);

        if (out.isCancelled()) return;

        queryTxt(
                dns, domain,
                "SPF", "v=spf1",
                timeout, out
        );

        if (out.isCancelled()) return;

        queryTxt(
                dns, "_dmarc." + domain,
                "DMARC", "v=DMARC1",
                timeout, out
        );

        if (out.isCancelled()) return;

        if (!selector.isEmpty()) {

            if (validDnsLabel(selector)) {

                queryTxt(
                        dns,
                        selector + "._domainkey." + domain,
                        "DKIM",
                        "v=DKIM1",
                        timeout,
                        out
                );

            } else {
                out.println("DKIM: selector no válido.");
            }

        } else {
            out.println(
                    "DKIM: no consultado; falta el selector.");
        }

        if (out.isCancelled()) return;

        queryTxt(
                dns,
                "_mta-sts." + domain,
                "MTA-STS",
                "v=STSv1",
                timeout,
                out
        );

        if (out.isCancelled()) return;

        queryTxt(
                dns,
                "_smtp._tls." + domain,
                "TLS-RPT",
                "v=TLSRPTv1",
                timeout,
                out
        );

        out.println(
                "DNSSEC: no se valida en esta versión.");

        out.println("");
    }

    private void queryDns(
            String dns,
            String name,
            int type,
            String label,
            int timeout,
            Output out
    ) {

        try {

            DnsClient.Resp response =
                    DnsClient.query(dns, name, type, timeout);

            out.println(label + " (" + name + "):");

            if (response == null) {
                out.println("  Sin respuesta.");
                return;
            }

            if (response.rcode != 0) {
                out.println(
                        "  DNS: "
                                + DnsClient.rcodeName(response.rcode));
                return;
            }

            if (response.answers == null
                    || response.answers.isEmpty()) {

                out.println("  No se encontraron respuestas.");
                return;
            }

            for (DnsClient.Rec record : response.answers) {

                if (record != null) {
                    out.println(
                            "  " + record.data
                                    + " TTL=" + record.ttl);
                }
            }

            out.println(
                    "  Transporte: "
                            + (response.viaTcp ? "TCP" : "UDP")
                            + " | " + response.ms + " ms");

        } catch (Exception e) {

            out.println(
                    label + ": error DNS: " + safeMessage(e));
        }
    }

    private void queryTxt(
            String dns,
            String name,
            String label,
            String expected,
            int timeout,
            Output out
    ) {

        try {

            DnsClient.Resp response =
                    DnsClient.query(dns, name, 16, timeout);

            out.println(label + " (" + name + "):");

            if (response == null) {
                out.println("  Sin respuesta DNS.");
                return;
            }

            if (response.rcode != 0) {
                out.println(
                        "  DNS: "
                                + DnsClient.rcodeName(response.rcode));
                return;
            }

            if (response.answers == null
                    || response.answers.isEmpty()) {

                out.println("  No se encontró registro TXT.");
                return;
            }

            boolean matched = false;

            for (DnsClient.Rec record : response.answers) {

                if (record == null) continue;

                String value =
                        record.data == null ? "" : record.data;

                out.println(
                        "  " + value + " TTL=" + record.ttl);

                if (value.toLowerCase(Locale.ROOT)
                        .contains(expected.toLowerCase(Locale.ROOT))) {
                    matched = true;
                }
            }

            if (matched) {

                out.println(
                        "  Resultado: indicador esperado encontrado.");

            } else {

                out.println(
                        "  ADVERTENCIA: no se encontró "
                                + expected + ".");
            }

        } catch (Exception e) {

            out.println(
                    label + ": error DNS: " + safeMessage(e));
        }
    }

    // ==========================================
    // COMPROBACIONES SMTP
    // ==========================================

    private void checkSmtp(
            Context ctx,
            String host,
            int port,
            String ehlo,
            String sender,
            String recipient,
            boolean testRelay,
            int timeout,
            Output out
    ) {

        Socket raw = null;
        Socket active = null;

        BufferedReader reader = null;
        BufferedWriter writer = null;

        boolean tlsEstablished = false;
        boolean ehloAccepted = false;

        out.println("--- DIAGNÓSTICO SMTP ---");

        try {

            // Obtener la configuración general de proxy de Redes.
            Proxy proxy = ProxySettings.getProxy(
                    ctx,
                    ProxySettings.PROFILE_NETWORK,
                    "tcp",
                    host
            );

            if (proxy == null) {
                proxy = Proxy.NO_PROXY;
            }

            // No se permite ignorar silenciosamente un proxy HTTP.
            if (proxy.type() == Proxy.Type.HTTP) {
                throw new IOException(
                        "El proxy HTTP no admite SMTP TCP directo. "
                                + "Selecciona SOCKS o Sin proxy."
                );
            }

            // Conexión mediante SOCKS.
            if (proxy.type() == Proxy.Type.SOCKS) {

                raw = new Socket(proxy);

                out.println(
                        "Conexión SMTP: mediante proxy SOCKS.");

                raw.connect(
                        InetSocketAddress.createUnresolved(host, port),
                        timeout
                );

            } else {

                // Conexión directa.
                raw = new Socket();

                out.println(
                        "Conexión SMTP: directa, sin proxy.");

                raw.connect(
                        new InetSocketAddress(host, port),
                        timeout
                );
            }

            raw.setSoTimeout(timeout);

            // Puerto 465: TLS implícito.
            if (port == 465) {

                SSLSocket tls = TlsSocket.create(
                        raw, host, port, false);

                tls.setSoTimeout(timeout);
                tls.startHandshake();

                active = tls;
                tlsEstablished = true;

                printTlsInfo(tls, out);

            } else {

                active = raw;
            }

            reader = new BufferedReader(
                    new InputStreamReader(
                            active.getInputStream(),
                            StandardCharsets.US_ASCII
                    )
            );

            writer = new BufferedWriter(
                    new OutputStreamWriter(
                            active.getOutputStream(),
                            StandardCharsets.US_ASCII
                    )
            );

            // Banner SMTP.
            SmtpReply banner = readReply(reader);

            printReply(out, "Banner SMTP", banner);

            if (banner.code != 220) {
                out.println(
                        "El servidor no presentó un banner SMTP 220.");
                return;
            }

            if (out.isCancelled()) return;

            // EHLO.
            sendCommand(writer, "EHLO " + ehlo);

            SmtpReply ehloReply = readReply(reader);

            printReply(out, "EHLO", ehloReply);

            ehloAccepted = ehloReply.code == 250;

            if (!ehloAccepted) {

                sendCommand(writer, "HELO " + ehlo);

                SmtpReply heloReply = readReply(reader);

                printReply(out, "HELO", heloReply);

                out.println(
                        "EHLO no aceptado: no se utilizarán "
                                + "capacidades extendidas.");
            }

            boolean startTlsAdvertised =
                    ehloAccepted
                            && containsCapability(ehloReply, "STARTTLS");

            boolean authAdvertised =
                    ehloAccepted
                            && containsCapability(ehloReply, "AUTH");

            // STARTTLS para puertos sin TLS implícito.
            if (port != 465 && ehloAccepted) {

                if (startTlsAdvertised) {

                    sendCommand(writer, "STARTTLS");

                    SmtpReply startTlsReply = readReply(reader);

                    printReply(out, "STARTTLS", startTlsReply);

                    if (startTlsReply.code == 220) {

                        SSLSocket tls = TlsSocket.create(
                                active,
                                host,
                                port,
                                false
                        );

                        tls.setSoTimeout(timeout);
                        tls.startHandshake();

                        active = tls;
                        tlsEstablished = true;

                        // Nuevos lectores sobre el canal TLS.
                        reader = new BufferedReader(
                                new InputStreamReader(
                                        active.getInputStream(),
                                        StandardCharsets.US_ASCII
                                )
                        );

                        writer = new BufferedWriter(
                                new OutputStreamWriter(
                                        active.getOutputStream(),
                                        StandardCharsets.US_ASCII
                                )
                        );

                        out.println(
                                "STARTTLS: negociación completada.");

                        printTlsInfo(tls, out);

                        // EHLO debe repetirse después de STARTTLS.
                        sendCommand(writer, "EHLO " + ehlo);

                        ehloReply = readReply(reader);

                        printReply(
                                out,
                                "EHLO posterior a TLS",
                                ehloReply
                        );

                        ehloAccepted = ehloReply.code == 250;

                        authAdvertised =
                                ehloAccepted
                                        && containsCapability(
                                                ehloReply, "AUTH");

                    } else {

                        out.println(
                                "ADVERTENCIA: STARTTLS anunciado "
                                        + "pero no aceptado.");
                    }

                } else {

                    out.println(
                            "ADVERTENCIA: STARTTLS no anunciado.");
                }
            }

            out.println(
                    "TLS establecido: "
                            + (tlsEstablished ? "sí" : "no"));

            out.println(
                    "AUTH anunciado: "
                            + (authAdvertised ? "sí" : "no"));

            out.println("No se envían credenciales.");

            if (out.isCancelled()) return;

            // Prueba opcional de relay.
            if (testRelay) {

                if (!tlsEstablished) {

                    out.println(
                            "Open Relay: omitido. "
                                    + "Se exige TLS para proteger "
                                    + "las direcciones de prueba.");

                } else if (!ehloAccepted) {

                    out.println(
                            "Open Relay: omitido. "
                                    + "EHLO no fue aceptado.");

                } else if (sender.isEmpty()
                        || recipient.isEmpty()
                        || !validEmail(sender)
                        || !validEmail(recipient)) {

                    out.println(
                            "Open Relay: omitido. "
                                    + "Indica remitente y destinatario válidos.");

                } else {

                    checkRelay(
                            writer,
                            reader,
                            sender,
                            recipient,
                            out
                    );
                }
            }

            if (out.isCancelled()) return;

            // Cierre SMTP.
            try {

                sendCommand(writer, "QUIT");

                SmtpReply quit = readReply(reader);

                printReply(out, "QUIT", quit);

            } catch (Exception ignored) {
                // El servidor puede cerrar sin responder.
            }

        } catch (Exception e) {

            out.println(
                    "ERROR SMTP/TLS: " + safeMessage(e));

            out.println(
                    "Comprueba host, puerto, conectividad "
                            + "y certificado.");

        } finally {

            if (active != null) {
                try {
                    active.close();
                } catch (IOException ignored) {
                }
            }

            if (raw != null && raw != active) {
                try {
                    raw.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private void printTlsInfo(
            SSLSocket tls,
            Output out
    ) {

        out.println(
                "Protocolo TLS: "
                        + tls.getSession().getProtocol());

        out.println(
                "Cifrado: "
                        + tls.getSession().getCipherSuite());
    }

    // ==========================================
    // PRUEBA CONTROLADA DE RELAY
    // ==========================================

    private void checkRelay(
            BufferedWriter writer,
            BufferedReader reader,
            String sender,
            String recipient,
            Output out
    ) {

        out.println("");
        out.println("--- PRUEBA CONTROLADA OPEN RELAY ---");

        out.println(
                "No se enviarán mensajes ni se ejecutará DATA.");

        boolean mailAccepted = false;

        try {

            sendCommand(
                    writer,
                    "MAIL FROM:<" + sender + ">"
            );

            SmtpReply mail = readReply(reader);

            printReply(out, "MAIL FROM", mail);

            if (mail.code < 200 || mail.code >= 300) {

                out.println(
                        "El servidor rechazó MAIL FROM. "
                                + "Se cancela la prueba.");

                return;
            }

            mailAccepted = true;

            if (out.isCancelled()) return;

            sendCommand(
                    writer,
                    "RCPT TO:<" + recipient + ">"
            );

            SmtpReply rcpt = readReply(reader);

            printReply(out, "RCPT TO", rcpt);

            if (rcpt.code >= 200 && rcpt.code < 300) {

                out.println(
                        "ADVERTENCIA: el servidor aceptó RCPT TO "
                                + "sin autenticación.");

                out.println(
                        "Esto puede indicar relay abierto, "
                                + "pero no lo confirma por sí solo.");

            } else {

                out.println(
                        "El servidor rechazó el destinatario. "
                                + "No se observó aceptación de relay.");
            }

        } catch (Exception e) {

            out.println(
                    "Prueba de relay incompleta: "
                            + safeMessage(e));

        } finally {

            if (mailAccepted) {

                try {

                    sendCommand(writer, "RSET");

                    SmtpReply reset = readReply(reader);

                    printReply(out, "RSET", reset);

                } catch (Exception e) {

                    out.println(
                            "No se pudo completar RSET: "
                                    + safeMessage(e));
                }
            }
        }
    }

    // ==========================================
    // PROTOCOLO SMTP
    // ==========================================

    private static SmtpReply readReply(
            BufferedReader reader
    ) throws IOException {

        String first = reader.readLine();

        if (first == null) {
            throw new IOException(
                    "El servidor cerró la conexión.");
        }

        List<String> lines = new ArrayList<>();

        lines.add(first);

        int code = parseReplyCode(first);

        if (code < 0) {
            throw new IOException(
                    "Respuesta SMTP no válida: " + first);
        }

        boolean more =
                first.length() >= 4
                        && first.charAt(3) == '-';

        int count = 1;

        while (more && count < MAX_RESPONSE_LINES) {

            String line = reader.readLine();

            if (line == null) {
                throw new IOException(
                        "Respuesta SMTP incompleta.");
            }

            lines.add(line);
            count++;

            more = !(
                    line.length() >= 4
                            && line.startsWith(String.valueOf(code))
                            && line.charAt(3) == ' '
            );
        }

        if (more) {
            throw new IOException(
                    "Respuesta SMTP demasiado larga.");
        }

        return new SmtpReply(code, lines);
    }

    private static int parseReplyCode(String line) {

        if (line == null || line.length() < 3) {
            return -1;
        }

        try {

            int code = Integer.parseInt(
                    line.substring(0, 3));

            if (code < 100 || code > 599) {
                return -1;
            }

            if (line.length() >= 4
                    && line.charAt(3) != '-'
                    && line.charAt(3) != ' ') {
                return -1;
            }

            return code;

        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static void sendCommand(
            BufferedWriter writer,
            String command
    ) throws IOException {

        if (command == null
                || command.indexOf('\r') >= 0
                || command.indexOf('\n') >= 0) {

            throw new IOException(
                    "Comando SMTP no válido.");
        }

        writer.write(command);
        writer.write("\r\n");
        writer.flush();
    }

    private static void printReply(
            Output out,
            String label,
            SmtpReply reply
    ) {

        out.println(
                label + " [" + reply.code + "]:");

        for (String line : reply.lines) {
            out.println("  " + line);
        }
    }

    /**
     * Comprueba capacidades SMTP como tokens completos.
     * Evita falsos positivos como XSTARTTLS.
     */
    private static boolean containsCapability(
            SmtpReply reply,
            String capability
    ) {

        if (reply == null || reply.lines == null) {
            return false;
        }

        String target =
                capability.toUpperCase(Locale.ROOT);

        for (String line : reply.lines) {

            if (line.length() < 4) continue;

            String content = line.substring(4).trim();

            if (content.isEmpty()) continue;

            String[] tokens = content.split("\\s+");

            for (String token : tokens) {

                String normalized =
                        token.toUpperCase(Locale.ROOT);

                if (normalized.equals(target)
                        || normalized.startsWith(target + "=")) {
                    return true;
                }
            }
        }

        return false;
    }

    // ==========================================
    // VALIDACIONES
    // ==========================================

    private static int parsePort(String value) {

        try {

            int port = Integer.parseInt(value.trim());

            return port >= 1 && port <= 65535
                    ? port : 587;

        } catch (Exception e) {
            return 587;
        }
    }

    private static boolean validHost(String value) {

        if (value == null || value.trim().isEmpty()) {
            return false;
        }

        String s = value.trim();

        if (s.length() > 253
                || s.contains("/")
                || s.contains("\\")
                || s.contains("@")
                || s.contains(" ")) {
            return false;
        }

        for (int i = 0; i < s.length(); i++) {

            char c = s.charAt(i);

            if (Character.isISOControl(c)) {
                return false;
            }
        }

        return true;
    }

    private static boolean validDomain(String value) {

        if (value == null || value.isEmpty()
                || value.length() > 253) {
            return false;
        }

        String[] labels = value.split("\\.", -1);

        for (String label : labels) {

            if (label.isEmpty() || label.length() > 63) {
                return false;
            }

            if (!label.matches(
                    "(?i)[a-z0-9](?:[a-z0-9-]*[a-z0-9])?")) {
                return false;
            }
        }

        return true;
    }

    private static boolean validDnsLabel(String value) {

        return value != null
                && value.length() <= 63
                && value.matches(
                "(?i)[a-z0-9](?:[a-z0-9-]*[a-z0-9])?");
    }

    private static boolean validEmail(String value) {

        if (value == null || value.length() > 254) {
            return false;
        }

        int at = value.indexOf('@');

        if (at <= 0
                || at != value.lastIndexOf('@')
                || at == value.length() - 1
                || at > 64) {
            return false;
        }

        String local = value.substring(0, at);
        String domain = value.substring(at + 1);

        if (local.startsWith(".")
                || local.endsWith(".")
                || local.contains("..")) {
            return false;
        }

        for (int i = 0; i < value.length(); i++) {

            char c = value.charAt(i);

            if (Character.isWhitespace(c)
                    || Character.isISOControl(c)
                    || c == '<'
                    || c == '>') {
                return false;
            }
        }

        return validDomain(domain);
    }

    private static String safeMessage(Exception e) {

        String message = e.getMessage();

        if (message == null || message.trim().isEmpty()) {
            return e.getClass().getSimpleName();
        }

        return message.replace('\n', ' ')
                .replace('\r', ' ');
    }

    // ==========================================
    // RESPUESTA SMTP
    // ==========================================

    private static final class SmtpReply {

        final int code;
        final List<String> lines;

        SmtpReply(
                int code,
                List<String> lines
        ) {

            this.code = code;
            this.lines = lines;
        }
    }
}
