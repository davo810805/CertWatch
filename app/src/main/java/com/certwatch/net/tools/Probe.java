
package com.certwatch.net.tools;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.Locale;

/**
 * Sondeos TCP elementales.
 *
 * No requiere privilegios especiales ni acceso root.
 * Las conexiones se realizan directamente, sin proxy.
 */
final class Probe {

    static final int OPEN = 1;
    static final int CLOSED = 0;
    static final int FILTERED = -1;
    static final int ERROR = -2;

    private Probe() {
    }

    /**
     * Comprueba un puerto mediante conexión TCP.
     *
     * OPEN:
     * La conexión se estableció correctamente.
     *
     * CLOSED:
     * El destino rechazó activamente la conexión.
     *
     * FILTERED:
     * Tiempo agotado, ruta no disponible u otro
     * error de comunicación.
     *
     * ERROR:
     * Parámetros incorrectos o permisos insuficientes.
     */
    static int tcp(
            InetAddress address,
            int port,
            int timeoutMs,
            long[] elapsedMs
    ) {

        long start = System.nanoTime();

        try {

            if (Thread.currentThread().isInterrupted()) {
                return ERROR;
            }

            if (address == null
                    || port < 1
                    || port > 65535
                    || timeoutMs <= 0) {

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

            String message = normalize(e.getMessage());

            if (isConnectionRefused(message)) {
                return CLOSED;
            }

            if (isPermissionError(message)) {
                return ERROR;
            }

            return FILTERED;

        } catch (NoRouteToHostException e) {

            return FILTERED;

        } catch (SecurityException e) {

            return ERROR;

        } catch (SocketException e) {

            String message = normalize(e.getMessage());

            if (isPermissionError(message)) {
                return ERROR;
            }

            if (isConnectionRefused(message)) {
                return CLOSED;
            }

            return FILTERED;

        } catch (IOException e) {

            String message = normalize(e.getMessage());

            if (isPermissionError(message)) {
                return ERROR;
            }

            if (isConnectionRefused(message)) {
                return CLOSED;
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
     * Normaliza mensajes de error.
     */
    private static String normalize(String message) {

        return message == null
                ? ""
                : message.toLowerCase(Locale.ROOT);
    }

    /**
     * Detecta conexiones rechazadas.
     */
    private static boolean isConnectionRefused(String message) {

        return message.contains("refused")
                || message.contains("econnrefused")
                || message.contains("connection reset by peer");
    }

    /**
     * Detecta errores relacionados con permisos de red.
     */
    private static boolean isPermissionError(String message) {

        return message.contains("eacces")
                || message.contains("eperm")
                || message.contains("permission denied")
                || message.contains("operation not permitted")
                || message.contains("access denied");
    }

    /**
     * Comprueba si un host está activo.
     *
     * Primero intenta ping.
     * Si no responde, realiza conexiones TCP a puertos habituales.
     *
     * Un puerto abierto o una conexión rechazada demuestran
     * que existe respuesta del equipo.
     */
    static boolean alive(String ip, int timeoutMs) {

        if (ip == null
                || ip.trim().isEmpty()
                || timeoutMs <= 0) {

            return false;
        }

        if (Thread.currentThread().isInterrupted()) {
            return false;
        }

        String target = ip.trim();

        try {

            // Primera comprobación: ICMP.
            if (ProcUtil.pingOnce(target, 1)) {
                return true;
            }

            if (Thread.currentThread().isInterrupted()) {
                return false;
            }

            // Resolver el destino una sola vez.
            InetAddress address = InetAddress.getByName(target);

            if (Thread.currentThread().isInterrupted()) {
                return false;
            }

            // Limitar el tiempo de cada sondeo TCP.
            int timeout = Math.min(timeoutMs, 500);

            // Puertos habituales de equipos y servicios de red.
            int[] ports = {
                    80,
                    443,
                    22,
                    445,
                    139,
                    53,
                    8080,
                    554,
                    9100
            };

            for (int port : ports) {

                if (Thread.currentThread().isInterrupted()) {
                    return false;
                }

                int result = tcp(
                        address,
                        port,
                        timeout,
                        null
                );

                if (result == OPEN || result == CLOSED) {
                    return true;
                }
            }

        } catch (SecurityException e) {

            return false;

        } catch (IOException e) {

            return false;
        }

        return false;
    }
}
