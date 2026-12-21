package com.certwatch.net.core;

import com.certwatch.net.data.ServiceEntry;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;

/** Sondeo de puertos: TCP confirma conexión; UDP requiere respuesta y puede ser inconcluso. */
public final class ServiceProbe {
    private ServiceProbe() { }
    public static Result check(ServiceEntry entry, int timeoutMs) {
        long start = System.currentTimeMillis();
        if (ServiceEntry.TCP.equals(entry.protocol)) {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(entry.host, entry.port), timeoutMs);
                return new Result(ServiceEntry.UP, System.currentTimeMillis() - start, "Conexión TCP aceptada");
            } catch (Exception ex) {
                return new Result(ServiceEntry.DOWN, System.currentTimeMillis() - start, safeMessage(ex));
            }
        }
        // Un datagrama vacío no es una prueba universal de salud UDP. Solo una respuesta cuenta como UP.
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout(timeoutMs);
            byte[] payload = new byte[0];
            InetAddress address = InetAddress.getByName(entry.host);
            socket.send(new DatagramPacket(payload, payload.length, address, entry.port));
            byte[] buffer = new byte[512];
            DatagramPacket response = new DatagramPacket(buffer, buffer.length);
            socket.receive(response);
            return new Result(ServiceEntry.UP, System.currentTimeMillis() - start, "Respuesta UDP recibida");
        } catch (SocketTimeoutException ex) {
            return new Result(ServiceEntry.INCONCLUSIVE, System.currentTimeMillis() - start,
                    "UDP sin respuesta; no se puede confirmar caída");
        } catch (Exception ex) {
            return new Result(ServiceEntry.INCONCLUSIVE, System.currentTimeMillis() - start, safeMessage(ex));
        }
    }
    private static String safeMessage(Exception ex) {
        String m = ex.getMessage();
        return m == null || m.trim().isEmpty() ? ex.getClass().getSimpleName() : m;
    }
    public static final class Result {
        public final int status; public final long elapsed; public final String detail;
        Result(int status, long elapsed, String detail) { this.status = status; this.elapsed = elapsed; this.detail = detail; }
    }
}
