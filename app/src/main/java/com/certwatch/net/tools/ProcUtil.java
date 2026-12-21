
package com.certwatch.net.tools;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Ejecución de procesos del sistema con tiempo máximo,
 * control de interrupciones y liberación de recursos.
 *
 * Compatible con Android API 24 en adelante.
 * No requiere acceso root.
 */
final class ProcUtil {

    private static final int MAX_OUTPUT = 20000;
    private static final int READER_JOIN_MS = 300;
    private static final int PROCESS_STOP_MS = 500;
    private static final int POLL_INTERVAL_MS = 25;

    private ProcUtil() {
    }

    /**
     * Ejecuta un comando y devuelve su salida.
     *
     * El código de salida queda en exit[0].
     * Si se agota el tiempo o se interrumpe la tarea,
     * el código de salida permanece en -1.
     */
    static String exec(
            String[] cmd,
            int timeoutMs,
            int[] exit
    ) throws IOException {

        if (exit != null && exit.length > 0) {
            exit[0] = -1;
        }

        if (cmd == null || cmd.length == 0
                || cmd[0] == null || cmd[0].trim().isEmpty()) {
            throw new IOException("Comando no válido.");
        }

        if (timeoutMs <= 0) {
            throw new IOException("Tiempo máximo no válido.");
        }

        for (String argument : cmd) {
            if (argument == null) {
                throw new IOException("Argumento de comando no válido.");
            }

            if (argument.indexOf('\u0000') >= 0) {
                throw new IOException("Argumento de comando no válido.");
            }
        }

        if (Thread.currentThread().isInterrupted()) {
            return "";
        }

        final StringBuilder output = new StringBuilder();
        final Object outputLock = new Object();
        final boolean[] truncated = new boolean[1];

        Process process = null;
        Thread reader = null;

        boolean finished = false;
        boolean interrupted = false;
        int code = -1;

        try {
            process = new ProcessBuilder(cmd)
                    .redirectErrorStream(true)
                    .start();

            final Process activeProcess = process;

            reader = new Thread(() -> {
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(
                                activeProcess.getInputStream(),
                                StandardCharsets.UTF_8))) {

                    char[] buffer = new char[1024];
                    int count;

                    while ((count = br.read(buffer)) != -1) {

                        synchronized (outputLock) {

                            int remaining = MAX_OUTPUT - output.length();

                            if (remaining > 0) {
                                int toAppend = Math.min(count, remaining);

                                output.append(
                                        buffer,
                                        0,
                                        toAppend
                                );
                            }

                            if (count > remaining) {
                                truncated[0] = true;
                            }
                        }
                    }

                } catch (IOException ignored) {
                    // El flujo puede cerrarse al terminar el proceso.
                }
            }, "CertWatch-ProcessReader");

            reader.setDaemon(true);
            reader.start();

            closeQuietly(process.getOutputStream());

            finished = waitForExit(process, timeoutMs);

            if (finished) {
                code = process.exitValue();
            }

        } catch (InterruptedException e) {
            interrupted = true;

        } finally {

            if (process != null && !finished) {

                process.destroy();

                boolean stopped = false;

                try {
                    stopped = waitForStop(
                            process,
                            PROCESS_STOP_MS
                    );
                } catch (InterruptedException e) {
                    interrupted = true;
                }

                if (!stopped) {

                    /*
                     * Android API 24 dispone de destroyForcibly().
                     * Se utiliza como último recurso.
                     */
                    try {
                        process.destroyForcibly();
                    } catch (Exception ignored) {
                        process.destroy();
                    }

                    try {
                        waitForStop(
                                process,
                                PROCESS_STOP_MS
                        );
                    } catch (InterruptedException e) {
                        interrupted = true;
                    }
                }
            }

            if (reader != null) {

                try {
                    reader.join(READER_JOIN_MS);

                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }

            if (process != null) {

                closeQuietly(process.getInputStream());
                closeQuietly(process.getErrorStream());
                closeQuietly(process.getOutputStream());
            }

            if (reader != null && reader.isAlive()) {
                reader.interrupt();
            }

            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }

        if (finished && !interrupted
                && exit != null && exit.length > 0) {

            exit[0] = code;
        }

        synchronized (outputLock) {

            String result = output.toString();

            if (truncated[0]) {
                result += "\n...[salida truncada: límite de "
                        + MAX_OUTPUT + " caracteres]";
            }

            return result;
        }
    }

    /**
     * Espera la finalización del proceso mediante sondeo.
     * Compatible con Android API 24.
     */
    private static boolean waitForExit(
            Process process,
            int timeoutMs
    ) throws InterruptedException {

        long timeoutNanos = TimeUnitHelper.millisToNanos(timeoutMs);
        long start = System.nanoTime();

        while (true) {

            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException();
            }

            try {
                process.exitValue();
                return true;

            } catch (IllegalThreadStateException ignored) {
                // El proceso continúa ejecutándose.
            }

            if (System.nanoTime() - start >= timeoutNanos) {
                return false;
            }

            Thread.sleep(POLL_INTERVAL_MS);
        }
    }

    /**
     * Espera un tiempo limitado para comprobar si el proceso terminó.
     */
    private static boolean waitForStop(
            Process process,
            int timeoutMs
    ) throws InterruptedException {

        long timeoutNanos = TimeUnitHelper.millisToNanos(timeoutMs);
        long start = System.nanoTime();

        while (true) {

            try {
                process.exitValue();
                return true;

            } catch (IllegalThreadStateException ignored) {
                // Todavía está ejecutándose.
            }

            if (System.nanoTime() - start >= timeoutNanos) {
                return false;
            }

            Thread.sleep(POLL_INTERVAL_MS);
        }
    }

    /**
     * Convierte milisegundos a nanosegundos.
     */
    private static final class TimeUnitHelper {

        private TimeUnitHelper() {
        }

        static long millisToNanos(long millis) {
            return millis * 1000000L;
        }
    }

    /**
     * Cierra un flujo sin propagar excepciones.
     */
    private static void closeQuietly(Closeable stream) {

        if (stream == null) {
            return;
        }

        try {
            stream.close();

        } catch (IOException ignored) {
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

        // Evita argumentos inesperados.
        if (host.startsWith("-")
                || host.matches(".*\\s+.*")
                || host.indexOf('\u0000') >= 0) {

            return false;
        }

        if (Thread.currentThread().isInterrupted()) {
            return false;
        }

        int wait = Math.max(
                1,
                Math.min(waitSec, 30)
        );

        int timeoutMs = (wait + 2) * 1000;

        int[] exitCode = new int[1];

        try {

            exec(
                    new String[]{
                            "ping",
                            "-c", "1",
                            "-W", String.valueOf(wait),
                            host
                    },
                    timeoutMs,
                    exitCode
            );

            return !Thread.currentThread().isInterrupted()
                    && exitCode[0] == 0;

        } catch (IOException | SecurityException e) {
            return false;
        }
    }
}
