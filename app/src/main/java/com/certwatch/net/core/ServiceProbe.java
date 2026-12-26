
package com.certwatch.net.core;

import com.certwatch.net.data.ServiceEntry;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.ConnectException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

/**
 * Comprobación de servicios TCP y UDP.
 *
 * TCP:
 * - UP: conexión establecida.
 * - DOWN: conexión rechazada o tiempo de espera agotado.
 * - INCONCLUSIVE: problemas de resolución o conectividad
 *   que impiden determinar el estado.
 *
 * UDP:
 * - DNS: consulta DNS real.
 * - NTP: solicitud NTP real.
 * - SNMP: requiere configuración de comunidad.
 * - Otros: sondeo genérico.
 *
 * La ausencia de respuesta UDP nunca confirma una caída.
 */
public final class ServiceProbe {

    private static final int DNS_PORT = 53;
    private static final int NTP_PORT = 123;
    private static final int SNMP_PORT = 161;

    private ServiceProbe() {
    }

    public static Result check(ServiceEntry entry, int timeoutMs) {

        long start = System.currentTimeMillis();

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

        if (ServiceEntry.TCP.equals(entry.protocol)) {
            return checkTcp(entry, timeout, start);
        }

        if (ServiceEntry.UDP.equals(entry.protocol)) {
            return checkUdp(entry, timeout, start);
        }

        return new Result(
                ServiceEntry.UNKNOWN,
                elapsed(start),
                "Protocolo no admitido"
        );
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
     *
     * Una respuesta DNS válida cuenta como servicio disponible,
     * incluso si el resultado DNS es NXDOMAIN.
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

        // Consulta estándar con recursión solicitada.
        output.write(0x01);
        output.write(0x00);

        // Una pregunta.
        output.write(0x00);
        output.write(0x01);

        // Sin respuestas, autoridad ni adicionales.
        output.write(0x00);
        output.write(0x00);
        output.write(0x00);
        output.write(0x00);
        output.write(0x00);
        output.write(0x00);

        // example.com.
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

        // Tipo A.
        output.write(0x00);
        output.write(0x01);

        // Clase IN.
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

        // Comprueba el identificador.
        if (response[0] != query[0]
                || response[1] != query[1]) {
            return false;
        }

        int flags = ((response[2] & 0xFF) << 8)
                | (response[3] & 0xFF);

        // Debe ser una respuesta DNS.
        if ((flags & 0x8000) == 0) {
            return false;
        }

        // Consulta estándar.
        if ((flags & 0x7800) != 0) {
            return false;
        }

        // Una pregunta.
        int questions = ((response[4] & 0xFF) << 8)
                | (response[5] & 0xFF);

        if (questions != 1) {
            return false;
        }

        // Comprueba la pregunta enviada.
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

            // Solicitud NTP de cliente, versión 4.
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

        // Modo servidor o difusión.
        if (mode != 4 && mode != 5) {
            return false;
        }

        // Versiones NTP 3 o 4.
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

    private static long elapsed(long start) {
        return Math.max(0L, System.currentTimeMillis() - start);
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
     */
    public static final class Result {

        public final int status;
        public final long elapsed;
        public final String detail;

        Result(int status, long elapsed, String detail) {
            this.status = status;
            this.elapsed = elapsed;
            this.detail = detail;
        }
    }
}
