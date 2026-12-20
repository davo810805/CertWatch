
package com.certwatch.net.tools;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.concurrent.TimeUnit;

/**
 * Ejecución de procesos del sistema (ping) con tiempo máximo,
 * control de interrupciones y liberación de recursos.
 *
 * No requiere acceso root.
 */
final class ProcUtil {

    private static final int MAX_OUTPUT = 20000;
    private static final int READER_JOIN_MS = 300;
    private static final int PROCESS_STOP_MS = 250;

    private ProcUtil() {}

    /**
     * Ejecuta un comando y devuelve su salida.
     *
     * El código de salida queda en exit[0].
     * Si se agota el tiempo o se interrumpe la tarea, devuelve -1.
     */
    static String exec(
            String[] cmd,
            final int timeoutMs,
            int[] exit
    ) throws IOException {

        if (exit != null && exit.length > 0) {
            exit[0] = -1;
        }

        if (cmd == null || cmd.length == 0 ||
                cmd[0] == null || cmd[0].trim().isEmpty()) {
            throw new IOException("Comando no válido");
        }

        if (timeoutMs <= 0) {
            throw new IOException("Tiempo máximo no válido");
        }

        if (Thread.currentThread().isInterrupted()) {
            return "";
        }

        ProcessBuilder builder = new ProcessBuilder(cmd);
        builder.redirectErrorStream(true);

        final Process process = builder.start();
        final StringBuilder output = new StringBuilder();

        Thread reader = new Thread(() -> {

            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(process.getInputStream()))) {

                String line;

                while ((line = br.readLine()) != null) {

                    synchronized (output) {

                        if (output.length() < MAX_OUTPUT) {
                            output.append(line).append('\n');
                        }
                    }
                }

            } catch (IOException ignored) {
                // El proceso puede cerrarse durante la lectura.
            }

        }, "CertWatch-ProcessReader");

        reader.setDaemon(true);
        reader.start();

        long start = System.nanoTime();
        long timeoutNanos = TimeUnit.MILLISECONDS.toNanos(timeoutMs);

        int code = -1;
        boolean finished = false;
        boolean interrupted = false;

        try {

            while (System.nanoTime() - start < timeoutNanos) {

                try {
                    code = process.exitValue();
                    finished = true;
                    break;

                } catch (IllegalThreadStateException running) {
                    // El proceso todavía está ejecutándose.
                }

                try {
                    Thread.sleep(25);

                } catch (InterruptedException e) {
                    interrupted = true;
                    break;
                }
            }

            if (!finished && !interrupted) {

                try {
                    code = process.exitValue();
                    finished = true;

                } catch (IllegalThreadStateException running) {
                    // Se agotó el tiempo.
                }
            }

        } finally {

            if (!finished) {

                process.destroy();

                long stopStart = System.nanoTime();

                while (System.nanoTime() - stopStart <
                        TimeUnit.MILLISECONDS.toNanos(PROCESS_STOP_MS)) {

                    try {
                        process.exitValue();
                        break;

                    } catch (IllegalThreadStateException running) {

                        try {
                            Thread.sleep(20);

                        } catch (InterruptedException e) {
                            interrupted = true;
                            break;
                        }
                    }
                }

                // Cierra el flujo para liberar el hilo lector.
                try {
                    process.getInputStream().close();
                } catch (IOException ignored) {
                }

                try {
                    process.getOutputStream().close();
                } catch (IOException ignored) {
                }
            }

            try {
                reader.join(READER_JOIN_MS);

            } catch (InterruptedException e) {
                interrupted = true;
            }

            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }

        if (finished && !interrupted &&
                exit != null && exit.length > 0) {
            exit[0] = code;
        }

        synchronized (output) {
            return output.toString();
        }
    }

    /**
     * Ejecuta un único ping ICMP.
     *
     * Devuelve true si el host responde.
     */
    static boolean pingOnce(String ip, int waitSec) {

        if (ip == null || ip.trim().isEmpty()) {
            return false;
        }

        String host = ip.trim();

        // Evita que el destino sea interpretado como una opción.
        if (host.startsWith("-") ||
                host.contains(" ") ||
                host.contains("\n") ||
                host.contains("\r")) {
            return false;
        }

        if (Thread.currentThread().isInterrupted()) {
            return false;
        }

        int wait = Math.max(1, Math.min(waitSec, 30));

        try {

            int[] exitCode = new int[1];

            exec(
                    new String[]{
                            "ping",
                            "-c", "1",
                            "-W", String.valueOf(wait),
                            host
                    },
                    (wait + 2) * 1000,
                    exitCode
            );

            return exitCode[0] == 0;

        } catch (IOException | SecurityException e) {
            return false;
        }
    }
}
