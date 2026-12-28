
package com.certwatch.net.core;

import com.certwatch.net.data.ServiceEntry;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.URL;
import java.net.HttpURLConnection;
import java.util.Locale;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;

/**
 * Comprobación de servicios TCP, UDP, HTTP, HTTPS e ICMP.
 *
 * TCP:
 * - UP: conexión establecida.
 * - DOWN: conexión rechazada o tiempo agotado.
 * - INCONCLUSIVE: problemas de resolución o conectividad.
 *
 * UDP:
 * - DNS: consulta DNS real.
 * - NTP: solicitud NTP real.
 * - SNMP: requiere configuración de comunidad.
 * - Otros: sondeo genérico.
 *
 * ICMP:
 * - Comprueba si el host responde mediante InetAddress.isReachable.
 * - La ausencia de respuesta afecta únicamente al registro ICMP.
 *
 * HTTP / HTTPS:
 * - Realiza una petición web real.
 * - Registra el código HTTP.
 * - Mide el tiempo de respuesta.
 * - HTTPS conserva la validación TLS del sistema.
 *
 * La ausencia de respuesta UDP nunca confirma una caída.
 */
public final class ServiceProbe {

    private static final int DNS_PORT = 53;
    private static final int NTP_PORT = 123;
    private static final int SNMP_PORT = 161;

    private static final String USER_AGENT =
            "CertWatch-ServiceMonitor/1.0";

    private ServiceProbe() {
    }

    public static Result check(ServiceEntry entry, int timeoutMs) {

        long start = System.nanoTime();

        if (entry == null || !entry.isValid()) {
            return new Result(
                    ServiceEntry.UNKNOWN,
                    0,
                    "Configuración del servicio inválida"
            );
        }

        if (Thread.currentThread().isInterrupted()) {
            return cancelled(start);
        }

        int timeout = Math.max(
                1000,
                Math.min(30000, timeoutMs)
        );

        if (ServiceEntry.ICMP.equals(entry.protocol)) {
            return checkIcmp(entry, timeout, start);
        }

        if (ServiceEntry.TCP.equals(entry.protocol)) {
            return checkTcp(entry, timeout, start);
        }

        if (ServiceEntry.UDP.equals(entry.protocol)) {
            return checkUdp(entry, timeout, start);
        }

        if (ServiceEntry.HTTP.equals(entry.protocol)) {
            return checkHttp(entry, timeout, start, false);
        }

        if (ServiceEntry.HTTPS.equals(entry.protocol)) {
            return checkHttp(entry, timeout, start, true);
        }

        return new Result(
                ServiceEntry.UNKNOWN,
                elapsed(start),
                "Protocolo no admitido"
        );
    }

    /**
     * Comprueba la respuesta ICMP (ping) del equipo.
     * El resultado solo afecta al registro ICMP, nunca a los servicios
     * TCP, UDP, HTTP o HTTPS configurados para el mismo host.
     */
    private static Result checkIcmp(
            ServiceEntry entry,
            int timeout,
            long start
    ) {
        try {
            if (Thread.currentThread().isInterrupted()) {
                return cancelled(start);
            }

            InetAddress address = InetAddress.getByName(entry.host);
            boolean reachable = address.isReachable(timeout);

            if (Thread.currentThread().isInterrupted()) {
                return cancelled(start);
            }

            if (reachable) {
                return new Result(
                        ServiceEntry.UP,
                        elapsed(start),
                        "ICMP respondió (ping)"
                );
            }

            return new Result(
                    ServiceEntry.DOWN,
                    elapsed(start),
                    "Sin respuesta ICMP; el equipo puede bloquear ping"
            );

        } catch (UnknownHostException ex) {
            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "No se pudo resolver el host: " + safeMessage(ex)
            );
        } catch (SecurityException ex) {
            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "ICMP no permitido por el sistema: " + safeMessage(ex)
            );
        } catch (IOException ex) {
            if (Thread.currentThread().isInterrupted()) {
                return cancelled(start);
            }
            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "No se pudo completar ping: " + safeMessage(ex)
            );
        }
    }

    /**
     * Comprueba una conexión TCP.
     */
    private static Result checkTcp(
            ServiceEntry entry,
            int timeout,
            long start
    ) {

        if (Thread.currentThread().isInterrupted()) {
            return cancelled(start);
        }

        try (Socket socket = new Socket()) {

            socket.connect(
                    new InetSocketAddress(
                            entry.host,
                            entry.port
                    ),
                    timeout
            );

            if (Thread.currentThread().isInterrupted()) {
                return cancelled(start);
            }

            return new Result(
                    ServiceEntry.UP,
                    elapsed(start),
                    "Conexión TCP aceptada"
            );

        } catch (SocketTimeoutException ex) {

            if (Thread.currentThread().isInterrupted()) {
                return cancelled(start);
            }

            return new Result(
                    ServiceEntry.DOWN,
                    elapsed(start),
                    "Tiempo de espera agotado al conectar por TCP"
            );

        } catch (ConnectException ex) {

            if (Thread.currentThread().isInterrupted()) {
                return cancelled(start);
            }

            return new Result(
                    ServiceEntry.DOWN,
                    elapsed(start),
                    "Conexión TCP rechazada: " + safeMessage(ex)
            );

        } catch (UnknownHostException ex) {

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "No se pudo resolver el host: " + safeMessage(ex)
            );

        } catch (NoRouteToHostException ex) {

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "No existe una ruta de red disponible: "
                            + safeMessage(ex)
            );

        } catch (SecurityException ex) {

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "Permiso o restricción de seguridad: "
                            + safeMessage(ex)
            );

        } catch (IOException ex) {

            if (Thread.currentThread().isInterrupted()) {
                return cancelled(start);
            }

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "Error de conectividad TCP: " + safeMessage(ex)
            );
        }
    }

    /**
     * Comprueba un servicio HTTP o HTTPS mediante una petición real.
     *
     * HTTPS utiliza la validación TLS normal de Android.
     * No se aceptan certificados inválidos de forma automática.
     */
    private static Result checkHttp(
            ServiceEntry entry,
            int timeout,
            long start,
            boolean secure
    ) {

        HttpURLConnection connection = null;

        try {

            if (Thread.currentThread().isInterrupted()) {
                return cancelled(start);
            }

            String host = entry.host;

            // IPv6 necesita corchetes dentro de una URL.
            if (host.indexOf(':') >= 0
                    && !host.startsWith("[")) {
                host = "[" + host + "]";
            }

            String scheme = secure ? "https" : "http";

            String address = scheme + "://"
                    + host + ":" + entry.port + "/";

            URL url = new URL(address);

            connection = (HttpURLConnection) url.openConnection();

            connection.setConnectTimeout(timeout);
            connection.setReadTimeout(timeout);

            connection.setRequestMethod("HEAD");
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setDefaultUseCaches(false);

            connection.setRequestProperty(
                    "User-Agent",
                    USER_AGENT
            );

            connection.setRequestProperty(
                    "Accept",
                    "*/*"
            );

            connection.setRequestProperty(
                    "Connection",
                    "close"
            );

            connection.setRequestProperty(
                    "Cache-Control",
                    "no-cache"
            );

            int code = connection.getResponseCode();

            if (Thread.currentThread().isInterrupted()) {
                return cancelled(start);
            }

            /*
             * Algunos servidores no admiten HEAD.
             * En ese caso se realiza una petición GET.
             */
            if (code == HttpURLConnection.HTTP_BAD_METHOD
                    || code == HttpURLConnection.HTTP_NOT_IMPLEMENTED) {

                connection.disconnect();
                connection = null;

                if (Thread.currentThread().isInterrupted()) {
                    return cancelled(start);
                }

                connection = (HttpURLConnection) url.openConnection();

                connection.setConnectTimeout(timeout);
                connection.setReadTimeout(timeout);

                connection.setRequestMethod("GET");
                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);
                connection.setDefaultUseCaches(false);

                connection.setRequestProperty(
                        "User-Agent",
                        USER_AGENT
                );

                connection.setRequestProperty(
                        "Accept",
                        "*/*"
                );

                connection.setRequestProperty(
                        "Connection",
                        "close"
                );

                connection.setRequestProperty(
                        "Cache-Control",
                        "no-cache"
                );

                code = connection.getResponseCode();
            }

            if (Thread.currentThread().isInterrupted()) {
                return cancelled(start);
            }

            String message = connection.getResponseMessage();

            if (message == null) {
                message = "";
            }

            String detail = (secure ? "HTTPS" : "HTTP")
                    + " respondió: "
                    + code
                    + (message.isEmpty() ? "" : " " + message);

            if (code >= 500) {

                return new Result(
                        ServiceEntry.DOWN,
                        elapsed(start),
                        detail + " · Error del servidor",
                        code
                );
            }

            /*
             * 2xx: respuesta satisfactoria.
             * 3xx: redirección.
             * 4xx: el servidor responde, aunque rechace la petición.
             */
            return new Result(
                    ServiceEntry.UP,
                    elapsed(start),
                    detail,
                    code
            );

        } catch (SocketTimeoutException ex) {

            if (Thread.currentThread().isInterrupted()) {
                return cancelled(start);
            }

            return new Result(
                    ServiceEntry.DOWN,
                    elapsed(start),
                    (secure ? "HTTPS" : "HTTP")
                            + " agotó el tiempo de espera"
            );

        } catch (UnknownHostException ex) {

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "No se pudo resolver el host: " + safeMessage(ex)
            );

        } catch (NoRouteToHostException ex) {

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "No existe una ruta de red disponible: "
                            + safeMessage(ex)
            );

        } catch (SSLHandshakeException ex) {

            if (Thread.currentThread().isInterrupted()) {
                return cancelled(start);
            }

            return new Result(
                    ServiceEntry.DOWN,
                    elapsed(start),
                    "Error de negociación TLS o certificado HTTPS: "
                            + safeMessage(ex)
            );

        } catch (SSLException ex) {

            if (Thread.currentThread().isInterrupted()) {
                return cancelled(start);
            }

            return new Result(
                    ServiceEntry.DOWN,
                    elapsed(start),
                    "Error de seguridad SSL/TLS: " + safeMessage(ex)
            );

        } catch (ConnectException ex) {

            if (Thread.currentThread().isInterrupted()) {
                return cancelled(start);
            }

            return new Result(
                    ServiceEntry.DOWN,
                    elapsed(start),
                    "Conexión web rechazada: " + safeMessage(ex)
            );

        } catch (SecurityException ex) {

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "Restricción de seguridad: " + safeMessage(ex)
            );

        } catch (IOException ex) {

            if (Thread.currentThread().isInterrupted()) {
                return cancelled(start);
            }

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "Error en la comprobación web: " + safeMessage(ex)
            );

        } catch (Exception ex) {

            if (Thread.currentThread().isInterrupted()) {
                return cancelled(start);
            }

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "Error HTTP/HTTPS: " + safeMessage(ex)
            );

        } finally {

            if (connection != null) {

                try {
                    InputStream stream = connection.getErrorStream();

                    if (stream != null) {
                        stream.close();
                    }
                } catch (Exception ignored) {
                }

                connection.disconnect();
            }
        }
    }

    /**
     * Selecciona la comprobación UDP según el puerto.
     */
    private static Result checkUdp(
            ServiceEntry entry,
            int timeout,
            long start
    ) {

        if (Thread.currentThread().isInterrupted()) {
            return cancelled(start);
        }

        if (entry.port == DNS_PORT) {
            return checkDns(entry, timeout, start);
        }

        if (entry.port == NTP_PORT) {
            return checkNtp(entry, timeout, start);
        }

        if (entry.port == SNMP_PORT) {
            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "SNMP requiere una comunidad y configuración específicas"
            );
        }

        return checkGenericUdp(entry, timeout, start);
    }

    /**
     * Comprueba DNS mediante una consulta A válida.
     */
    private static Result checkDns(
            ServiceEntry entry,
            int timeout,
            long start
    ) {

        try {

            InetAddress address = InetAddress.getByName(entry.host);

            if (Thread.currentThread().isInterrupted()) {
                return cancelled(start);
            }

            byte[] query = buildDnsQuery();

            try (DatagramSocket socket = new DatagramSocket()) {

                socket.setSoTimeout(timeout);
                socket.connect(address, entry.port);

                DatagramPacket request = new DatagramPacket(
                        query,
                        query.length
                );

                socket.send(request);

                byte[] buffer = new byte[1500];

                DatagramPacket response = new DatagramPacket(
                        buffer,
                        buffer.length
                );

                socket.receive(response);

                if (Thread.currentThread().isInterrupted()) {
                    return cancelled(start);
                }

                if (!validDnsResponse(
                        response.getData(),
                        response.getLength(),
                        query
                )) {

                    return new Result(
                            ServiceEntry.INCONCLUSIVE,
                            elapsed(start),
                            "Respuesta DNS no válida"
                    );
                }

                return new Result(
                        ServiceEntry.UP,
                        elapsed(start),
                        "Servidor DNS respondió correctamente"
                );
            }

        } catch (SocketTimeoutException ex) {

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "DNS sin respuesta dentro del tiempo establecido"
            );

        } catch (UnknownHostException ex) {

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "No se pudo resolver el host DNS: " + safeMessage(ex)
            );

        } catch (IOException ex) {

            if (Thread.currentThread().isInterrupted()) {
                return cancelled(start);
            }

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "Error en la consulta DNS: " + safeMessage(ex)
            );

        } catch (SecurityException ex) {

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "Restricción de seguridad DNS: " + safeMessage(ex)
            );
        }
    }

    /**
     * Construye una consulta DNS A para example.com.
     */
    private static byte[] buildDnsQuery() throws IOException {

        int id = (int) System.nanoTime();

        ByteArrayOutputStream output = new ByteArrayOutputStream();

        output.write((id >>> 8) & 0xFF);
        output.write(id & 0xFF);

        output.write(0x01);
        output.write(0x00);

        output.write(0x00);
        output.write(0x01);

        output.write(0x00);
        output.write(0x00);
        output.write(0x00);
        output.write(0x00);
        output.write(0x00);
        output.write(0x00);

        output.write(7);
        output.write('e');
        output.write('x');
        output.write('a');
        output.write('m');
        output.write('p');
        output.write('l');
        output.write('e');

        output.write(3);
        output.write('c');
        output.write('o');
        output.write('m');

        output.write(0);

        output.write(0x00);
        output.write(0x01);

        output.write(0x00);
        output.write(0x01);

        return output.toByteArray();
    }

    /**
     * Valida identificador, tipo de mensaje y pregunta DNS.
     */
    private static boolean validDnsResponse(
            byte[] response,
            int length,
            byte[] query
    ) {

        if (response == null || length < 12 || query == null) {
            return false;
        }

        if (length < query.length) {
            return false;
        }

        if (response[0] != query[0]
                || response[1] != query[1]) {
            return false;
        }

        int flags = ((response[2] & 0xFF) << 8)
                | (response[3] & 0xFF);

        if ((flags & 0x8000) == 0) {
            return false;
        }

        if ((flags & 0x7800) != 0) {
            return false;
        }

        int questions = ((response[4] & 0xFF) << 8)
                | (response[5] & 0xFF);

        if (questions != 1) {
            return false;
        }

        for (int i = 12; i < query.length; i++) {
            if (response[i] != query[i]) {
                return false;
            }
        }

        return true;
    }

    /**
     * Comprueba NTP mediante una solicitud de cliente.
     */
    private static Result checkNtp(
            ServiceEntry entry,
            int timeout,
            long start
    ) {

        try {

            InetAddress address = InetAddress.getByName(entry.host);

            if (Thread.currentThread().isInterrupted()) {
                return cancelled(start);
            }

            byte[] requestData = new byte[48];

            requestData[0] = 0x23;

            try (DatagramSocket socket = new DatagramSocket()) {

                socket.setSoTimeout(timeout);
                socket.connect(address, entry.port);

                DatagramPacket request = new DatagramPacket(
                        requestData,
                        requestData.length
                );

                socket.send(request);

                byte[] buffer = new byte[512];

                DatagramPacket response = new DatagramPacket(
                        buffer,
                        buffer.length
                );

                socket.receive(response);

                if (Thread.currentThread().isInterrupted()) {
                    return cancelled(start);
                }

                if (!validNtpResponse(
                        response.getData(),
                        response.getLength()
                )) {

                    return new Result(
                            ServiceEntry.INCONCLUSIVE,
                            elapsed(start),
                            "Respuesta NTP no válida"
                    );
                }

                int stratum = response.getData()[1] & 0xFF;

                if (stratum == 0) {

                    return new Result(
                            ServiceEntry.UP,
                            elapsed(start),
                            "Servidor NTP respondió con código de control"
                    );
                }

                if (stratum == 16) {

                    return new Result(
                            ServiceEntry.INCONCLUSIVE,
                            elapsed(start),
                            "Servidor NTP responde, pero no está sincronizado"
                    );
                }

                return new Result(
                        ServiceEntry.UP,
                        elapsed(start),
                        "Servidor NTP respondió correctamente · estrato "
                                + stratum
                );
            }

        } catch (SocketTimeoutException ex) {

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "NTP sin respuesta dentro del tiempo establecido"
            );

        } catch (UnknownHostException ex) {

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "No se pudo resolver el host NTP: " + safeMessage(ex)
            );

        } catch (IOException ex) {

            if (Thread.currentThread().isInterrupted()) {
                return cancelled(start);
            }

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "Error en la consulta NTP: " + safeMessage(ex)
            );

        } catch (SecurityException ex) {

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "Restricción de seguridad NTP: " + safeMessage(ex)
            );
        }
    }

    /**
     * Comprueba los campos básicos de una respuesta NTP.
     */
    private static boolean validNtpResponse(
            byte[] response,
            int length
    ) {

        if (response == null || length < 48) {
            return false;
        }

        int firstByte = response[0] & 0xFF;

        int version = (firstByte >> 3) & 0x07;
        int mode = firstByte & 0x07;

        if (mode != 4 && mode != 5) {
            return false;
        }

        if (version != 3 && version != 4) {
            return false;
        }

        int stratum = response[1] & 0xFF;

        return stratum <= 16;
    }

    /**
     * Sondeo UDP genérico.
     *
     * Una respuesta demuestra comunicación UDP.
     * La ausencia de respuesta es inconclusa.
     */
    private static Result checkGenericUdp(
            ServiceEntry entry,
            int timeout,
            long start
    ) {

        try {

            InetAddress address = InetAddress.getByName(entry.host);

            if (Thread.currentThread().isInterrupted()) {
                return cancelled(start);
            }

            try (DatagramSocket socket = new DatagramSocket()) {

                socket.setSoTimeout(timeout);
                socket.connect(address, entry.port);

                byte[] payload = new byte[0];

                DatagramPacket request = new DatagramPacket(
                        payload,
                        payload.length
                );

                socket.send(request);

                byte[] buffer = new byte[512];

                DatagramPacket response = new DatagramPacket(
                        buffer,
                        buffer.length
                );

                socket.receive(response);

                if (Thread.currentThread().isInterrupted()) {
                    return cancelled(start);
                }

                return new Result(
                        ServiceEntry.UP,
                        elapsed(start),
                        "Respuesta UDP recibida"
                );
            }

        } catch (SocketTimeoutException ex) {

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "UDP sin respuesta; no se puede confirmar caída"
            );

        } catch (UnknownHostException ex) {

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "No se pudo resolver el host: " + safeMessage(ex)
            );

        } catch (IOException ex) {

            if (Thread.currentThread().isInterrupted()) {
                return cancelled(start);
            }

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "Error UDP: " + safeMessage(ex)
            );

        } catch (SecurityException ex) {

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "Restricción de seguridad UDP: " + safeMessage(ex)
            );
        }
    }

    private static Result cancelled(long start) {

        return new Result(
                ServiceEntry.UNKNOWN,
                elapsed(start),
                "Comprobación cancelada"
        );
    }

    /**
     * Calcula duración con reloj monotónico.
     */
    private static long elapsed(long start) {

        long duration = System.nanoTime() - start;

        if (duration <= 0L) {
            return 0L;
        }

        return duration / 1_000_000L;
    }

    private static String safeMessage(Exception ex) {

        String message = ex.getMessage();

        if (message == null || message.trim().isEmpty()) {
            return ex.getClass().getSimpleName();
        }

        return message;
    }

    /**
     * Resultado de una comprobación.
     *
     * httpCode:
     * - 0: no se recibió código HTTP.
     * - Otro valor: código devuelto por el servidor.
     */
    public static final class Result {

        public final int status;
        public final long elapsed;
        public final String detail;
        public final int httpCode;

        Result(int status, long elapsed, String detail) {
            this(status, elapsed, detail, 0);
        }

        Result(
                int status,
                long elapsed,
                String detail,
                int httpCode
        ) {
            this.status = status;
            this.elapsed = elapsed;
            this.detail = detail;
            this.httpCode = httpCode;
        }
    }
}
