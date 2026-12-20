package com.certwatch.net.tools;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;

/** Ejecución de procesos del sistema (ping) con tiempo máximo, sin requerir root. */
final class ProcUtil {
    private ProcUtil() {}

    /** Ejecuta un comando y devuelve su salida; el código de salida queda en exit[0] (-1 si se agotó el tiempo). */
    static String exec(String[] cmd, final int timeoutMs, int[] exit) throws IOException {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        final Process p = pb.start();
        final StringBuilder sb = new StringBuilder();
        Thread reader = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String l;
                while ((l = br.readLine()) != null) {
                    synchronized (sb) { if (sb.length() < 20000) sb.append(l).append('\n'); }
                }
            } catch (IOException ignored) {
            }
        });
        reader.start();
        long end = System.currentTimeMillis() + timeoutMs;
        int code = -1;
        boolean done = false;
        while (System.currentTimeMillis() < end) {
            try {
                code = p.exitValue();
                done = true;
                break;
            } catch (IllegalThreadStateException running) {
                try { Thread.sleep(25); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
            }
        }
        if (!done) p.destroy();
        try { reader.join(300); } catch (InterruptedException ignored) {}
        if (exit != null && exit.length > 0) exit[0] = done ? code : -1;
        synchronized (sb) { return sb.toString(); }
    }

    /** Un solo ping ICMP; true si el host respondió. */
    static boolean pingOnce(String ip, int waitSec) {
        try {
            int[] ex = new int[1];
            exec(new String[]{"ping", "-c", "1", "-W", String.valueOf(Math.max(1, waitSec)), ip}, (waitSec + 2) * 1000, ex);
            return ex[0] == 0;
        } catch (Exception e) {
            return false;
        }
    }
}
