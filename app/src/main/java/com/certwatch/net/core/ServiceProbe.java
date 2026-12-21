
package com.certwatch.net.core;

import com.certwatch.net.data.ServiceEntry;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;

/**
 * Comprobación de servicios TCP y UDP.
 * UDP sin respuesta se considera inconcluso.
 */
public final class ServiceProbe {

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

        int timeout = Math.max(1000, Math.min(30000, timeoutMs));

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

    private static Result checkTcp(
            ServiceEntry entry,
            int timeout,
            long start) {

        try (Socket socket = new Socket()) {

            socket.connect(
                    new InetSocketAddress(entry.host, entry.port),
                    timeout
            );

            return new Result(
                    ServiceEntry.UP,
                    elapsed(start),
                    "Conexión TCP aceptada"
            );

        } catch (Exception ex) {

            return new Result(
                    ServiceEntry.DOWN,
                    elapsed(start),
                    safeMessage(ex)
            );
        }
    }

    private static Result checkUdp(
            ServiceEntry entry,
            int timeout,
            long start) {

        try (DatagramSocket socket = new DatagramSocket()) {

            socket.setSoTimeout(timeout);

            InetAddress address = InetAddress.getByName(entry.host);

            byte[] payload = new byte[0];

            DatagramPacket request = new DatagramPacket(
                    payload,
                    payload.length,
                    address,
                    entry.port
            );

            socket.send(request);

            byte[] buffer = new byte[512];

            DatagramPacket response = new DatagramPacket(
                    buffer,
                    buffer.length
            );

            socket.receive(response);

            return new Result(
                    ServiceEntry.UP,
                    elapsed(start),
                    "Respuesta UDP recibida"
            );

        } catch (SocketTimeoutException ex) {

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "UDP sin respuesta; no se puede confirmar caída"
            );

        } catch (Exception ex) {

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    safeMessage(ex)
            );
        }
    }

    private static long elapsed(long start) {
        return System.currentTimeMillis() - start;
    }

    private static String safeMessage(Exception ex) {

        String message = ex.getMessage();

        if (message == null || message.trim().isEmpty()) {
            return ex.getClass().getSimpleName();
        }

        return message;
    }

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
