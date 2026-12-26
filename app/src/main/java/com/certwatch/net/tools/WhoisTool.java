
package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;
import com.certwatch.net.ProxySettings;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Cliente WHOIS mediante TCP.
 *
 * Localiza servidores mediante IANA y permite seguir
 * referencias al registro y al registrador.
 *
 * Soporta WHOIS (puerto 43) y RWHOIS (puerto 4321).
 * Compatible con conexiones directas y proxy SOCKS.
 */
public class WhoisTool extends NetTool {

    private static final int DEFAULT_WHOIS_PORT = 43;
    private static final int DEFAULT_RWHOIS_PORT = 4321;

    private static final int CONNECT_TIMEOUT = 8000;
    private static final int READ_TIMEOUT = 1000;

    private static final long MAX_QUERY_TIME = 30000L;
    private static final int MAX_RESPONSE_SIZE = 96 * 1024;

    private static final class ServerAddress {

        final String host;
        final int port;

        ServerAddress(String host, int port) {
            this.host = host;
            this.port = port;
        }

        String display() {

            if (host.indexOf(':') >= 0) {
                return "[" + host + "]:" + port;
            }

            return host + ":" + port;
        }
    }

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

        return "Consulta el propietario o registro de un dominio o IP. "
                + "Localiza automáticamente el servidor WHOIS "
                + "(IANA → registro → registrador). "
                + "También permite indicar un servidor y puerto propios.";
    }

    @Override
    public List<Field> fields() {

        List<Field> fields = new ArrayList<>();

        fields.add(
                Field.text(
                        "query",
                        "Dominio o IP",
                        "example.com"
                )
        );

        fields.add(
                Field.text(
                        "server",
                        "Servidor WHOIS (opcional)",
                        ""
                )
        );

        return fields;
    }

    @Override
    public void run(
            Context ctx,
            Map<String, String> in,
            Output out
    ) throws Exception {

        if (out == null) {

            throw new IllegalArgumentException(
                    "Canal de salida no disponible."
            );
        }

        if (ctx == null) {

            throw new IllegalArgumentException(
                    "Contexto de la aplicación no disponible."
            );
        }

        String query = NetUtil.hostOf(
                get(in, "query")
        );

        query = validateQuery(query);

        if (isCancelled(out)) {
            return;
        }

        // No utilizar NetUtil.hostOf aquí: podría eliminar
        // el puerto personalizado del servidor WHOIS.
        String customServer = get(in, "server");

        ServerAddress server = null;

        if (customServer != null
                && !customServer.trim().isEmpty()) {

            server = parseServer(customServer);
        }

        /*
         * Localización automática mediante IANA.
         */
        if (server == null) {

            out.println(
                    "Consultando IANA para localizar "
                            + "el servidor WHOIS…"
            );

            String response = query(
                    ctx,
                    new ServerAddress(
                            "whois.iana.org",
                            DEFAULT_WHOIS_PORT
                    ),
                    query,
                    out
            );

            if (isCancelled(out)) {

                out.println("Consulta cancelada.");

                return;
            }

            String referral = field(
                    response,
                    "whois"
            );

            if (referral.isEmpty()) {

                referral = field(
                        response,
                        "refer"
                );
            }

            if (referral.isEmpty()) {

                out.println(
                        "IANA no indicó un servidor específico.\n\n"
                                + response
                );

                return;
            }

            server = parseServer(referral);
        }

        if (isCancelled(out)) {
            return;
        }

        out.println(
                "Servidor: "
                        + server.display()
                        + "\n"
        );

        String response = query(
                ctx,
                server,
                query,
                out
        );

        if (isCancelled(out)) {

            out.println("Consulta cancelada.");

            return;
        }

        out.println(response);

        /*
         * Buscar servidor WHOIS del registrador.
         */
        String referral = field(
                response,
                "Registrar WHOIS Server"
        );

        if (referral.isEmpty()) {

            referral = field(
                    response,
                    "ReferralServer"
            );
        }

        if (referral.isEmpty()) {

            referral = field(
                    response,
                    "refer"
            );
        }

        if (referral.isEmpty() || isCancelled(out)) {
            return;
        }

        ServerAddress registrar;

        try {

            registrar = parseServer(referral);

        } catch (Exception e) {

            out.println(
                    "\nReferencia WHOIS no válida: "
                            + safeMessage(e)
            );

            return;
        }

        if (registrar.host.equalsIgnoreCase(server.host)
                && registrar.port == server.port) {

            return;
        }

        if (isCancelled(out)) {
            return;
        }

        out.println(
                "\n──────── Registrador: "
                        + registrar.display()
                        + " ────────\n"
        );

        try {

            String registrarResponse = query(
                    ctx,
                    registrar,
                    query,
                    out
            );

            if (!isCancelled(out)) {

                out.println(registrarResponse);
            }

        } catch (Exception e) {

            if (!isCancelled(out)) {

                out.println(
                        "(No se pudo consultar el registrador: "
                                + safeMessage(e)
                                + ")"
                );
            }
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

    /**
     * Valida la consulta y evita inyección de líneas WHOIS.
     */
    private static String validateQuery(String query)
            throws IOException {

        if (query == null) {

            throw new IOException(
                    "Ingrese un dominio o una IP."
            );
        }

        String value = query.trim();

        if (value.isEmpty()) {

            throw new IOException(
                    "Ingrese un dominio o una IP."
            );
        }

        if (value.length() > 253) {

            throw new IOException(
                    "La consulta es demasiado larga."
            );
        }

        for (int i = 0; i < value.length(); i++) {

            char c = value.charAt(i);

            if (Character.isISOControl(c)
                    || Character.isWhitespace(c)) {

                throw new IOException(
                        "La consulta contiene caracteres no permitidos."
                );
            }
        }

        return value;
    }

    /**
     * Extrae un campo de una respuesta WHOIS.
     */
    private static String field(
            String text,
            String name
    ) {

        if (text == null || name == null) {
            return "";
        }

        for (String line : text.split("\\r?\\n")) {

            int separator = line.indexOf(':');

            if (separator <= 0) {
                continue;
            }

            String key = line.substring(
                    0,
                    separator
            ).trim();

            if (key.equalsIgnoreCase(name)) {

                String value = line.substring(
                        separator + 1
                ).trim();

                if (!value.isEmpty()) {
                    return value;
                }
            }
        }

        return "";
    }

    /**
     * Interpreta servidores WHOIS y RWHOIS.
     *
     * Ejemplos:
     * whois.example.com
     * whois.example.com:43
     * whois://whois.example.com
     * rwhois://rwhois.example.com
     * [2001:db8::1]:43
     */
    private static ServerAddress parseServer(
            String value
    ) throws IOException {

        if (value == null) {

            throw new IOException(
                    "Servidor WHOIS vacío."
            );
        }

        String server = value.trim();

        if (server.isEmpty()) {

            throw new IOException(
                    "Servidor WHOIS vacío."
            );
        }

        int defaultPort = DEFAULT_WHOIS_PORT;

        String lower = server.toLowerCase(Locale.ROOT);

        if (lower.startsWith("whois://")) {

            server = server.substring(8);

        } else if (lower.startsWith("rwhois://")) {

            server = server.substring(9);

            defaultPort = DEFAULT_RWHOIS_PORT;

        } else if (server.contains("://")) {

            throw new IOException(
                    "Protocolo de servidor no compatible."
            );
        }

        // No se admiten rutas, credenciales ni parámetros.
        if (server.contains("/")
                || server.contains("?")
                || server.contains("#")
                || server.contains("@")) {

            throw new IOException(
                    "Dirección de servidor no válida."
            );
        }

        for (int i = 0; i < server.length(); i++) {

            if (Character.isWhitespace(server.charAt(i))
                    || Character.isISOControl(server.charAt(i))) {

                throw new IOException(
                        "El servidor contiene caracteres no válidos."
                );
            }
        }

        String host;
        int port = defaultPort;

        if (server.startsWith("[")) {

            int end = server.indexOf(']');

            if (end <= 1) {

                throw new IOException(
                        "Dirección IPv6 no válida."
                );
            }

            host = server.substring(
                    1,
                    end
            );

            String remaining = server.substring(
                    end + 1
            );

            if (!remaining.isEmpty()) {

                if (!remaining.startsWith(":")) {

                    throw new IOException(
                            "Puerto de servidor no válido."
                    );
                }

                port = parsePort(
                        remaining.substring(1)
                );
            }

        } else {

            int firstColon = server.indexOf(':');
            int lastColon = server.lastIndexOf(':');

            if (firstColon >= 0
                    && firstColon == lastColon) {

                host = server.substring(
                        0,
                        firstColon
                );

                port = parsePort(
                        server.substring(firstColon + 1)
                );

            } else {

                // Una dirección IPv6 sin corchetes se interpreta
                // completa como host, sin puerto personalizado.
                host = server;
            }
        }

        host = host.trim();

        if (host.isEmpty()) {

            throw new IOException(
                    "Nombre de servidor vacío."
            );
        }

        return new ServerAddress(
                host,
                port
        );
    }

    /**
     * Valida el puerto del servidor.
     */
    private static int parsePort(
            String value
    ) throws IOException {

        if (value == null || value.trim().isEmpty()) {

            throw new IOException(
                    "Puerto WHOIS vacío."
            );
        }

        try {

            int port = Integer.parseInt(
                    value.trim()
            );

            if (port < 1 || port > 65535) {

                throw new IOException(
                        "Puerto fuera de rango."
                );
            }

            return port;

        } catch (NumberFormatException e) {

            throw new IOException(
                    "Puerto WHOIS no válido."
            );
        }
    }

    /**
     * Ejecuta una consulta WHOIS con límites de tiempo,
     * tamaño de respuesta y comprobaciones de cancelación.
     */
    private static String query(
            Context context,
            ServerAddress server,
            String query,
            Output out
    ) throws Exception {

        if (server == null
                || server.host.trim().isEmpty()) {

            throw new IOException(
                    "Servidor WHOIS no válido."
            );
        }

        if (query == null || query.trim().isEmpty()) {

            throw new IOException(
                    "Consulta WHOIS vacía."
            );
        }

        if (isCancelled(out)) {
            return "(consulta cancelada)";
        }

        String line = query;

        String normalizedServer =
                server.host.toLowerCase(Locale.ROOT);

        if (normalizedServer.equals("whois.arin.net")
                && NetUtil.isIp(query)) {

            line = "n + " + query;

        } else if (
                normalizedServer.equals("whois.verisign-grs.com")
        ) {

            line = "domain " + query;
        }

        long start = System.nanoTime();

        Proxy configuredProxy = ProxySettings.getProxy(
                context,
                ProxySettings.PROFILE_NETWORK,
                "tcp",
                server.host
        );

        /*
         * WHOIS utiliza TCP sin HTTP.
         * SOCKS puede transportar esta conexión.
         * Un proxy HTTP convencional no puede hacerlo
         * sin implementar CONNECT.
         */
        if (configuredProxy != null
                && configuredProxy.type() == Proxy.Type.HTTP) {

            throw new IOException(
                    "WHOIS utiliza TCP (puerto "
                            + server.port
                            + "). El proxy HTTP no admite esta consulta. "
                            + "Seleccione SOCKS o desactive el proxy para WHOIS."
            );
        }

        boolean usingSocks = configuredProxy != null
                && configuredProxy.type() == Proxy.Type.SOCKS;

        Socket created = usingSocks
                ? new Socket(configuredProxy)
                : new Socket();

        try (Socket socket = created) {

            /*
             * Con SOCKS se envía el nombre sin resolver
             * para permitir que el proxy gestione el DNS.
             */
            InetSocketAddress destination = usingSocks
                    ? InetSocketAddress.createUnresolved(
                            server.host,
                            server.port
                    )
                    : new InetSocketAddress(
                            server.host,
                            server.port
                    );

            socket.connect(
                    destination,
                    CONNECT_TIMEOUT
            );

            socket.setSoTimeout(READ_TIMEOUT);

            if (isCancelled(out)) {
                return "(consulta cancelada)";
            }

            byte[] request = (
                    line + "\r\n"
            ).getBytes(StandardCharsets.UTF_8);

            socket.getOutputStream().write(request);

            socket.getOutputStream().flush();

            ByteArrayOutputStream buffer =
                    new ByteArrayOutputStream();

            byte[] data = new byte[4096];

            try (InputStream input = socket.getInputStream()) {

                while (buffer.size() < MAX_RESPONSE_SIZE) {

                    if (isCancelled(out)) {
                        return "(consulta cancelada)";
                    }

                    long elapsed =
                            System.nanoTime() - start;

                    if (elapsed >= MAX_QUERY_TIME * 1_000_000L) {

                        throw new SocketTimeoutException(
                                "Tiempo máximo de consulta WHOIS agotado."
                        );
                    }

                    int remaining =
                            MAX_RESPONSE_SIZE - buffer.size();

                    try {

                        int count = input.read(
                                data,
                                0,
                                Math.min(
                                        data.length,
                                        remaining
                                )
                        );

                        if (count == -1) {
                            break;
                        }

                        if (count > 0) {
                            buffer.write(
                                    data,
                                    0,
                                    count
                            );
                        }

                    } catch (SocketTimeoutException e) {

                        // Permite comprobar periódicamente
                        // la cancelación y el tiempo máximo.
                        if (isCancelled(out)) {
                            return "(consulta cancelada)";
                        }
                    }
                }
            }

            if (isCancelled(out)) {
                return "(consulta cancelada)";
            }

            String response = new String(
                    buffer.toByteArray(),
                    StandardCharsets.UTF_8
            );

            if (buffer.size() >= MAX_RESPONSE_SIZE) {

                response +=
                        "\n\n(Respuesta limitada a 96 KB)";
            }

            return response.isEmpty()
                    ? "(respuesta vacía)"
                    : response;

        } catch (IOException e) {

            if (isCancelled(out)) {
                return "(consulta cancelada)";
            }

            throw e;
        }
    }

    /**
     * Obtiene un mensaje de error legible.
     */
    private static String safeMessage(Exception e) {

        String message = e.getMessage();

        if (message == null || message.trim().isEmpty()) {

            return e.getClass().getSimpleName();
        }

        return message;
    }
}
