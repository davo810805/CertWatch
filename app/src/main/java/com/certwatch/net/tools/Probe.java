package com.certwatch.net.tools;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;

/** Sondeos TCP elementales (conexión completa; no requiere privilegios). */
final class Probe {
    static final int OPEN = 1, CLOSED = 0, FILTERED = -1;

    private Probe() {}

    /** OPEN = conectó; CLOSED = el host respondió RST (puerto cerrado); FILTERED = sin respuesta. */
    static int tcp(InetAddress a, int port, int timeoutMs, long[] elapsedMs) {
        long t0 = System.nanoTime();
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(a, port), timeoutMs);
            if (elapsedMs != null) elapsedMs[0] = (System.nanoTime() - t0) / 1_000_000L;
            return OPEN;
        } catch (SocketTimeoutException e) {
            return FILTERED;
        } catch (ConnectException e) {
            String m = String.valueOf(e.getMessage()).toLowerCase();
            if (m.contains("refused") || m.contains("econnrefused")) {
                if (elapsedMs != null) elapsedMs[0] = (System.nanoTime() - t0) / 1_000_000L;
                return CLOSED;
            }
            return FILTERED;
        } catch (IOException e) {
            return FILTERED;
        }
    }

    /** Un host "vive" si responde ping o si algún puerto común abre o rechaza activamente. */
    static boolean alive(String ip, int timeoutMs) {
        if (ProcUtil.pingOnce(ip, 1)) return true;
        try {
            InetAddress a = InetAddress.getByName(ip);
            int t = Math.min(timeoutMs, 500);
            for (int p : new int[]{80, 443, 22, 445, 139, 53, 8080}) {
                int r = tcp(a, p, t, null);
                if (r == OPEN || r == CLOSED) return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }
}
