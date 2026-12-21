
package com.certwatch.net.core;

import com.certwatch.net.data.ServiceEntry;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

/**
 * Comprobación de servicios TCP y UDP.
 *
 * TCP:
 * - UP si se establece la conexión.
 * - DOWN si la conexión falla.
 *
 * UDP:
 * - UP si se recibe una respuesta.
 * - INCONCLUSIVE si no se recibe respuesta o se produce un error.
 *
 * La ausencia de respuesta UDP nunca confirma que el servicio esté caído.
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
            long start) {

        try (Socket socket = new Socket()) {

            socket.connect(
                    new InetSocketAddress(
                            entry.host,
                            entry.port
                    ),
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

    /**
     * Comprueba un servicio UDP.
     *
     * Se envía un datagrama vacío como sondeo genérico.
     * Algunos servicios UDP requieren mensajes específicos,
     * por lo que la ausencia de respuesta es inconclusa.
     */
    private static Result checkUdp(
            ServiceEntry entry,
            int timeout,
            long start) {

        try (DatagramSocket socket = new DatagramSocket()) {

            socket.setSoTimeout(timeout);

            InetAddress address =
                    InetAddress.getByName(entry.host);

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

        } catch (UnknownHostException ex) {

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "No se pudo resolver el host: " + safeMessage(ex)
            );

        } catch (IOException ex) {

            return new Result(
                    ServiceEntry.INCONCLUSIVE,
                    elapsed(start),
                    "Error UDP: " + safeMessage(ex)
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
