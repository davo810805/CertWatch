
package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Cliente WHOIS mediante TCP puerto 43.
 *
 * Localiza el servidor correspondiente mediante IANA
 * y permite seguir referencias al registrador.
 */
public class WhoisTool extends NetTool {

    private static final int WHOIS_PORT = 43;
    private static final int CONNECT_TIMEOUT = 8000;
    private static final int READ_TIMEOUT = 1000;
    private static final long MAX_QUERY_TIME = 30000L;
    private static final int MAX_RESPONSE_SIZE = 96 * 1024;

    @Override
    public String id() {
        return "whois";
    }

    @Override
    public String title() {
        return "Whois";
    }

    @Override
    public String shortDesc() {
        return "Dominios e IPs";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_info;
    }

    @Override
    public String help() {
        return "Consulta el propietario/registro de un dominio o de una IP. "
                + "Se detecta automáticamente el servidor WHOIS "
                + "(IANA → registro → registrador). "
                + "Puede indicar un servidor propio.";
    }

    @Override
    public List<Field> fields() {

        List<Field> f = new ArrayList<>();

        f.add(Field.text("query", "Dominio o IP", "example.com"));
        f.add(Field.text("server", "Servidor WHOIS (opcional)", ""));

        return f;
    }

    @Override
    public void run(Context ctx, Map<String, String> in, Output out)
            throws Exception {

        String q = NetUtil.hostOf(get(in, "query"));

        if (q.isEmpty()) {
            throw new IllegalArgumentException("Ingrese un dominio o IP");
        }

        if (out.isCancelled()) {
            return;
        }

        String server = cleanServer(NetUtil.hostOf(get(in, "server")));

        // Localizar automáticamente el servidor WHOIS.
        if (server.isEmpty()) {

            out.println("Consultando IANA para localizar el servidor WHOIS…");

            String response = query("whois.iana.org", q, out);

            if (out.isCancelled()) {
                out.println("Consulta cancelada.");
                return;
            }

            server = field(response, "whois");

            if (server.isEmpty()) {
                server = field(response, "refer");
            }

            server = cleanServer(server);

            if (server.isEmpty()) {

                out.println(
                        "IANA no indicó un servidor específico. "
                                + "Respuesta:\n\n" + response
                );

                return;
            }
        }

        if (out.isCancelled()) {
            return;
        }

        out.println("Servidor: " + server + "\n");

        String response = query(server, q, out);

        if (out.isCancelled()) {
            out.println("Consulta cancelada.");
            return;
        }

        out.println(response);

        // Buscar servidor WHOIS del registrador.
        String referral = field(response, "Registrar WHOIS Server");

        if (referral.isEmpty()) {
            referral = field(response, "ReferralServer");
        }

        if (referral.isEmpty()) {
            referral = field(response, "refer");
        }

        referral = cleanServer(referral);

        if (!referral.isEmpty()
                && !referral.equalsIgnoreCase(server)
                && !out.isCancelled()) {

            out.println(
                    "\n──────── Registrador: "
                            + referral
                            + " ────────\n"
            );

            try {

                String registrarResponse = query(referral, q, out);

                if (!out.isCancelled()) {
                    out.println(registrarResponse);
                }

            } catch (Exception e) {

                if (!out.isCancelled()) {
                    out.println(
                            "(No se pudo consultar el registrador: "
                                    + safeMessage(e) + ")"
                    );
                }
            }
        }
    }

    /**
     * Obtiene el valor de un campo WHOIS.
     */
    private static String field(String text, String name) {

        if (text == null || name == null) {
            return "";
        }

        for (String line : text.split("\\r?\\n")) {

            int i = line.indexOf(':');

            if (i > 0
                    && line.substring(0, i).trim()
                    .equalsIgnoreCase(name)) {

                String value = line.substring(i + 1).trim();

                if (!value.isEmpty()) {
                    return value;
                }
            }
        }

        return "";
    }

    /**
     * Limpia referencias WHOIS y extrae el nombre del servidor.
     */
    private static String cleanServer(String server) {

        if (server == null) {
            return "";
        }

        String value = server.trim();

        if (value.isEmpty()) {
            return "";
        }

        String lower = value.toLowerCase(Locale.ROOT);

        if (lower.startsWith("whois://")) {
            value = value.substring(8);
        } else if (lower.startsWith("rwhois://")) {
            value = value.substring(9);
        }

        // Eliminar rutas y parámetros.
        int slash = value.indexOf('/');

        if (slash >= 0) {
            value = value.substring(0, slash);
        }

        // Eliminar puerto opcional para utilizar el puerto WHOIS estándar.
        if (value.startsWith("[")) {

            int end = value.indexOf(']');

            if (end > 0) {
                value = value.substring(1, end);
            }

        } else {

            int colon = value.lastIndexOf(':');

            if (colon > 0 && value.indexOf(':') == colon) {
                value = value.substring(0, colon);
            }
        }

        return value.trim();
    }

    /**
     * Realiza una consulta WHOIS con control de cancelación.
     */
    private static String query(
            String server,
            String query,
            Output out
    ) throws Exception {

        if (server == null || server.trim().isEmpty()) {
            throw new IOException("Servidor WHOIS no válido");
        }

        if (query == null || query.trim().isEmpty()) {
            throw new IOException("Consulta WHOIS vacía");
        }

        if (out.isCancelled()) {
            return "(consulta cancelada)";
        }

        String line = query;

        String normalizedServer = server.toLowerCase(Locale.ROOT);

        if (normalizedServer.equals("whois.arin.net")
                && NetUtil.isIp(query)) {

            line = "n + " + query;

        } else if (normalizedServer.equals("whois.verisign-grs.com")) {

            line = "domain " + query;
        }

        try (Socket socket = new Socket()) {

            socket.connect(
                    new InetSocketAddress(server, WHOIS_PORT),
                    CONNECT_TIMEOUT
            );

            socket.setSoTimeout(READ_TIMEOUT);

            if (out.isCancelled()) {
                return "(consulta cancelada)";
            }

            socket.getOutputStream().write(
                    (line + "\r\n").getBytes(StandardCharsets.UTF_8)
            );

            socket.getOutputStream().flush();

            ByteArrayOutputStream buffer = new ByteArrayOutputStream();

            byte[] data = new byte[4096];

            long start = System.nanoTime();

            try (InputStream input = socket.getInputStream()) {

                while (buffer.size() < MAX_RESPONSE_SIZE) {

                    if (out.isCancelled()) {
                        return "(consulta cancelada)";
                    }

                    long elapsed = System.nanoTime() - start;

                    if (elapsed >= MAX_QUERY_TIME * 1_000_000L) {
                        throw new SocketTimeoutException(
                                "Tiempo máximo de consulta WHOIS agotado"
                        );
                    }

                    try {

                        int remaining = MAX_RESPONSE_SIZE - buffer.size();

                        int n = input.read(
                                data,
                                0,
                                Math.min(data.length, remaining)
                        );

                        if (n == -1) {
                            break;
                        }

                        if (n > 0) {
                            buffer.write(data, 0, n);
                        }

                    } catch (SocketTimeoutException e) {

                        // El timeout permite comprobar periódicamente
                        // si el usuario ha solicitado cancelar.
                        if (out.isCancelled()) {
                            return "(consulta cancelada)";
                        }
                    }
                }
            }

            if (out.isCancelled()) {
                return "(consulta cancelada)";
            }

            String response = new String(
                    buffer.toByteArray(),
                    StandardCharsets.UTF_8
            );

            if (buffer.size() >= MAX_RESPONSE_SIZE) {
                response += "\n\n(Respuesta limitada a 96 KB)";
            }

            return response.isEmpty()
                    ? "(respuesta vacía)"
                    : response;

        } catch (IOException e) {

            if (out.isCancelled()) {
                return "(consulta cancelada)";
            }

            throw e;
        }
    }

    private static String safeMessage(Exception e) {

        String message = e.getMessage();

        if (message == null || message.trim().isEmpty()) {
            return e.getClass().getSimpleName();
        }

        return message;
    }
}
