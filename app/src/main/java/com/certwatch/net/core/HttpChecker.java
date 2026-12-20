
package com.certwatch.net.core;

import com.certwatch.net.data.SiteEntry;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.util.Locale;

import javax.net.ssl.HttpsURLConnection;

/**
 * Comprueba disponibilidad TCP/HTTPS usando la validación TLS estándar del sistema.
 */
public final class HttpChecker {

    private HttpChecker() {}

    public static void check(SiteEntry s, int timeoutMs) {

        if (s == null || s.host == null || s.host.trim().isEmpty()) {
            return;
        }

        if (Thread.currentThread().isInterrupted()) {
            return;
        }

        if (s.port < 1 || s.port > 65535) {
            s.reach = "DOWN";
            s.httpCode = 0;
            s.httpMs = 0;
            return;
        }

        final int timeout = Math.max(1000, timeoutMs);
        final long t0 = System.nanoTime();

        s.lastReach = System.currentTimeMillis();

        // Primera comprobación: conectividad TCP.
        try (Socket socket = new Socket()) {

            socket.connect(
                    new InetSocketAddress(s.host, s.port),
                    timeout
            );

        } catch (IOException e) {

            if (Thread.currentThread().isInterrupted()) {
                return;
            }

            if (!isPermissionError(e)) {
                s.reach = "DOWN";
                s.httpCode = 0;
            }

            s.httpMs = elapsedMs(t0);
            return;

        } catch (SecurityException e) {

            s.httpMs = elapsedMs(t0);
            return;
        }

        if (Thread.currentThread().isInterrupted()) {
            return;
        }

        s.reach = "UP";
        s.httpCode = 0;

        HttpsURLConnection connection = null;

        try {

            String host = s.host.trim();

            // Añadir corchetes a direcciones IPv6.
            String hostPart = host.indexOf(':') >= 0
                    && !host.startsWith("[")
                    ? "[" + host + "]"
                    : host;

            URL url = new URL(
                    "https://" + hostPart + ":" + s.port + "/"
            );

            connection = openConnection(url, timeout);
            connection.setRequestMethod("HEAD");

            if (Thread.currentThread().isInterrupted()) {
                return;
            }

            int code = connection.getResponseCode();

            if (Thread.currentThread().isInterrupted()) {
                return;
            }

            // Algunos servidores no admiten HEAD.
            if (code == 405 || code == 501) {

                connection.disconnect();
                connection = null;

                if (Thread.currentThread().isInterrupted()) {
                    return;
                }

                connection = openConnection(url, timeout);
                connection.setRequestMethod("GET");

                code = connection.getResponseCode();

                if (Thread.currentThread().isInterrupted()) {
                    return;
                }

                closeResponseStream(connection);
            }

            s.httpCode = code;

        } catch (Exception e) {

            // TCP respondió, pero no se obtuvo una respuesta HTTP válida.
            // Se conserva reach = UP y httpCode = 0.
            if (Thread.currentThread().isInterrupted()) {
                return;
            }

        } finally {

            if (connection != null) {
                connection.disconnect();
            }

            if (!Thread.currentThread().isInterrupted()) {
                s.httpMs = elapsedMs(t0);
            }
        }
    }

    private static HttpsURLConnection openConnection(
            URL url,
            int timeoutMs
    ) throws IOException {

        HttpsURLConnection connection =
                (HttpsURLConnection) url.openConnection();

        connection.setConnectTimeout(timeoutMs);
        connection.setReadTimeout(timeoutMs);
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);

        connection.setRequestProperty(
                "User-Agent",
                "CertWatch/1.0"
        );

        return connection;
    }

    private static void closeResponseStream(
            HttpsURLConnection connection
    ) {

        InputStream stream = null;

        try {
            stream = connection.getInputStream();
        } catch (IOException ignored) {
            stream = connection.getErrorStream();
        }

        if (stream != null) {
            try {
                stream.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static boolean isPermissionError(Exception e) {

        String message = String.valueOf(e.getMessage())
                .toLowerCase(Locale.ROOT);

        return message.contains("eacces")
                || message.contains("permission denied")
                || message.contains("operation not permitted");
    }

    private static int elapsedMs(long startNanos) {

        long elapsed =
                (System.nanoTime() - startNanos) / 1_000_000L;

        return (int) Math.min(Integer.MAX_VALUE, elapsed);
    }
}
