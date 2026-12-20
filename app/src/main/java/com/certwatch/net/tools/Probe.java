
package com.certwatch.net.tools;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.Locale;

/**
 * Sondeos TCP elementales.
 *
 * No requiere privilegios especiales ni acceso root.
 */
final class Probe {

    static final int OPEN = 1;
    static final int CLOSED = 0;
    static final int FILTERED = -1;
    static final int ERROR = -2;

    private Probe() {}

    /**
     * OPEN: conexión establecida.
     * CLOSED: el destino rechazó activamente la conexión.
     * FILTERED: tiempo agotado u otro error de comunicación.
     * ERROR: problema de permisos o seguridad del sistema.
     */
    static int tcp(
            InetAddress address,
            int port,
            int timeoutMs,
            long[] elapsedMs
    ) {

        long start = System.nanoTime();

        try {

            if (address == null ||
                    port < 1 ||
                    port > 65535 ||
                    timeoutMs <= 0) {
                return ERROR;
            }

            try (Socket socket = new Socket()) {

                socket.connect(
                        new InetSocketAddress(address, port),
                        timeoutMs
                );

                return OPEN;
            }

        } catch (SocketTimeoutException e) {

            return FILTERED;

        } catch (ConnectException e) {

            String message = String.valueOf(e.getMessage())
                    .toLowerCase(Locale.ROOT);

            if (message.contains("refused") ||
                    message.contains("econnrefused")) {
                return CLOSED;
            }

            if (isPermissionError(message)) {
                return ERROR;
            }

            return FILTERED;

        } catch (SecurityException e) {

            return ERROR;

        } catch (IOException e) {

            String message = String.valueOf(e.getMessage())
                    .toLowerCase(Locale.ROOT);

            if (isPermissionError(message)) {
                return ERROR;
            }

            return FILTERED;

        } finally {

            if (elapsedMs != null && elapsedMs.length > 0) {
                elapsedMs[0] =
                        (System.nanoTime() - start) / 1_000_000L;
            }
        }
    }

    /**
     * Detecta errores relacionados con permisos de red.
     */
    private static boolean isPermissionError(String message) {

        return message.contains("eacces")
                || message.contains("permission denied")
                || message.contains("operation not permitted")
                || message.contains("access denied");
    }

    /**
     * Un host está activo si responde al ping o si acepta
     * o rechaza activamente alguna conexión TCP habitual.
     */
    static boolean alive(String ip, int timeoutMs) {

        if (ip == null || ip.trim().isEmpty() || timeoutMs <= 0) {
            return false;
        }

        if (Thread.currentThread().isInterrupted()) {
            return false;
        }

        if (ProcUtil.pingOnce(ip, 1)) {
            return true;
        }

        try {

            InetAddress address = InetAddress.getByName(ip);

            int timeout = Math.min(timeoutMs, 500);

            int[] ports = {
                    80, 443, 22, 445, 139, 53, 8080
            };

            for (int port : ports) {

                if (Thread.currentThread().isInterrupted()) {
                    return false;
                }

                int result = tcp(address, port, timeout, null);

                if (result == OPEN || result == CLOSED) {
                    return true;
                }
            }

        } catch (Exception ignored) {
            return false;
        }

        return false;
    }
}
