
package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Ping ICMP usando el binario del sistema.
 *
 * Si ICMP no está disponible, utiliza una prueba TCP
 * contra los puertos 443 y 80.
 *
 * La prueba TCP es orientativa y no equivale a ICMP.
 */
public class PingTool extends NetTool {

    @Override
    public String id() {
        return "ping";
    }

    @Override
    public String title() {
        return "Ping";
    }

    @Override
    public String shortDesc() {
        return "ICMP / latencia";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_ping;
    }

    @Override
    public String help() {
        return "Envía paquetes ICMP al host y muestra el tiempo de respuesta "
                + "y la pérdida de paquetes. Si ICMP no está disponible, "
                + "se utiliza una prueba TCP a los puertos 443/80. "
                + "La prueba TCP no mide pérdida ICMP.";
    }

    @Override
    public List<Field> fields() {

        List<Field> fields = new ArrayList<>();

        fields.add(
                Field.text(
                        "host",
                        "Host o IP",
                        "8.8.8.8"
                )
        );

        fields.add(
                Field.number(
                        "count",
                        "Cantidad de paquetes (1-100)",
                        "4"
                )
        );

        fields.add(
                Field.number(
                        "size",
                        "Tamaño (bytes, 8-1400)",
                        "56"
                )
        );

        return fields;
    }

    @Override
    public void run(
            Context ctx,
            Map<String, String> in,
            Output out
    ) throws Exception {

        if (out == null) {
            throw new IllegalArgumentException(
                    "Canal de salida no disponible."
            );
        }

        if (isCancelled(out)) {
            return;
        }

        String host = NetUtil.hostOf(
                get(in, "host")
        );

        if (host == null || host.trim().isEmpty()) {

            throw new IllegalArgumentException(
                    "Ingrese un host o IP."
            );
        }

        int count = getInt(
                in,
                "count",
                4,
                1,
                100
        );

        int size = getInt(
                in,
                "size",
                56,
                8,
                1400
        );

        out.println(
                "Resolviendo host: " + host
        );

        InetAddress address;

        try {

            address = InetAddress.getByName(host);

        } catch (IOException e) {

            if (isCancelled(out)) {
                return;
            }

            out.println(
                    "No se pudo resolver el host: "
                            + e.getMessage()
            );

            return;
        }

        if (isCancelled(out)) {
            return;
        }

        String ip = address.getHostAddress();

        out.println(
                "PING " + host
                        + " (" + ip + ") "
                        + size + " bytes de datos"
        );

        boolean icmpAvailable = runIcmp(
                address,
                count,
                size,
                out
        );

        if (isCancelled(out)) {
            return;
        }

        if (!icmpAvailable) {

            out.println(
                    "\nICMP no disponible. "
                            + "Usando prueba de conectividad TCP..."
            );

            tcpPing(
                    address,
                    count,
                    out
            );
        }
    }

    /**
     * Comprueba si la operación fue cancelada.
     */
    private static boolean isCancelled(Output out) {

        return out == null
                || out.isCancelled()
                || Thread.currentThread().isInterrupted();
    }

    /**
     * Ejecuta ping ICMP mediante el comando del sistema.
     *
     * Devuelve false cuando el comando no está disponible
     * o el sistema no permite ejecutarlo.
     *
     * Devuelve true cuando se ejecutó una prueba ICMP,
     * incluso si no hubo respuestas o se agotó el tiempo.
     */
    private boolean runIcmp(
            InetAddress address,
            int count,
            int size,
            Output out
    ) throws InterruptedException {

        boolean ipv6 = address instanceof Inet6Address;

        String executable = ipv6
                ? "ping6"
                : "ping";

        String[] command = {
                executable,
                "-n",
                "-c", String.valueOf(count),
                "-W", "3",
                "-s", String.valueOf(size),
                address.getHostAddress()
        };

        Process process = null;

        List<String> lines =
                Collections.synchronizedList(
                        new ArrayList<>()
                );

        AtomicReference<IOException> readError =
                new AtomicReference<>();

        Thread reader = null;

        try {

            process = new ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .start();

            final Process runningProcess = process;

            reader = new Thread(() -> {

                try (
                        BufferedReader br =
                                new BufferedReader(
                                        new InputStreamReader(
                                                runningProcess.getInputStream()
                                        )
                                )
                ) {

                    String line;

                    while ((line = br.readLine()) != null) {
                        lines.add(line);
                    }

                } catch (IOException e) {

                    readError.set(e);
                }

            }, "PingTool-Reader");

            reader.setDaemon(true);
            reader.start();

            long timeoutMs = Math.min(
                    305000L,
                    count * 4000L + 5000L
            );

            long start = System.nanoTime();

            int displayed = 0;

            while (true) {

                if (isCancelled(out)) {
                    return true;
                }

                while (displayed < lines.size()) {

                    String line = lines.get(displayed++);

                    if (line == null
                            || line.trim().isEmpty()
                            || line.startsWith("PING ")) {
                        continue;
                    }

                    out.println(line);
                }

                try {

                    process.exitValue();

                    break;

                } catch (IllegalThreadStateException running) {

                    // El proceso todavía está ejecutándose.
                }

                long elapsedMs =
                        (System.nanoTime() - start) / 1_000_000L;

                if (elapsedMs >= timeoutMs) {

                    out.println(
                            "Tiempo máximo de ejecución ICMP alcanzado. "
                                    + "No se iniciará la prueba TCP porque "
                                    + "el comando ICMP sí llegó a ejecutarse."
                    );

                    return true;
                }

                Thread.sleep(100);
            }

            // Esperar a que el lector termine de recoger la salida.
            if (reader.isAlive()) {
                reader.join(1000);
            }

            while (displayed < lines.size()) {

                String line = lines.get(displayed++);

                if (line != null
                        && !line.trim().isEmpty()
                        && !line.startsWith("PING ")) {

                    out.println(line);
                }
            }

            if (isCancelled(out)) {
                return true;
            }

            StringBuilder completeOutput =
                    new StringBuilder();

            synchronized (lines) {

                for (String line : lines) {

                    completeOutput
                            .append(line)
                            .append('\n');
                }
            }

            String output = completeOutput
                    .toString()
                    .toLowerCase(Locale.ROOT);

            if (output.contains("permission denied")
                    || output.contains("operation not permitted")
                    || output.contains("not found")
                    || output.contains("unknown option")
                    || output.contains("no such file")
                    || output.contains("can't create raw socket")) {

                return false;
            }

            if (readError.get() != null && lines.isEmpty()) {
                return false;
            }

            int exitCode = process.exitValue();

            if (exitCode == 0 || exitCode == 1) {
                return true;
            }

            if (lines.isEmpty()) {
                return false;
            }

            out.println(
                    "El comando ICMP terminó con código "
                            + exitCode
            );

            return true;

        } catch (IOException e) {

            return false;

        } finally {

            if (process != null) {

                process.destroy();

                try {
                    process.getOutputStream().close();
                } catch (IOException ignored) {
                }

                try {
                    process.getInputStream().close();
                } catch (IOException ignored) {
                }

                try {
                    process.getErrorStream().close();
                } catch (IOException ignored) {
                }

                try {
                    process.exitValue();

                } catch (IllegalThreadStateException running) {

                    process.destroy();
                }
            }

            if (reader != null && reader.isAlive()) {

                reader.interrupt();

                try {
                    reader.join(500);
                } catch (InterruptedException e) {

                    Thread.currentThread().interrupt();

                    throw e;
                }
            }
        }
    }

    /**
     * Alternativa TCP cuando ICMP no está disponible.
     *
     * Una conexión abierta o rechazada demuestra que hubo
     * respuesta TCP, pero no representa una respuesta ICMP.
     */
    private void tcpPing(
            InetAddress address,
            int count,
            Output out
    ) throws Exception {

        int sent = 0;
        int received = 0;

        long totalMs = 0;
        long minMs = Long.MAX_VALUE;
        long maxMs = 0;

        for (int i = 1; i <= count; i++) {

            if (isCancelled(out)) {
                break;
            }

            sent++;

            long[] elapsed = new long[1];

            int port = 443;

            int result = Probe.tcp(
                    address,
                    port,
                    2000,
                    elapsed
            );

            // Si el puerto está filtrado, intentar HTTP.
            if (result == Probe.FILTERED
                    && !isCancelled(out)) {

                port = 80;

                result = Probe.tcp(
                        address,
                        port,
                        2000,
                        elapsed
                );
            }

            if (result == Probe.OPEN
                    || result == Probe.CLOSED) {

                received++;

                totalMs += elapsed[0];

                minMs = Math.min(
                        minMs,
                        elapsed[0]
                );

                maxMs = Math.max(
                        maxMs,
                        elapsed[0]
                );

                out.println(
                        "Respuesta TCP de "
                                + address.getHostAddress()
                                + ":" + port
                                + " seq=" + i
                                + " tiempo=" + elapsed[0] + " ms ("
                                + (result == Probe.OPEN
                                ? "puerto abierto"
                                : "conexión rechazada")
                                + ")"
                );

            } else {

                out.println(
                        "seq=" + i
                                + " sin respuesta TCP"
                );
            }

            if (i < count && !isCancelled(out)) {
                Thread.sleep(700);
            }
        }

        if (sent == 0) {

            out.println(
                    "Prueba cancelada."
            );

            return;
        }

        int lost = sent - received;

        int lossPercent = lost * 100 / sent;

        String statistics = "";

        if (received > 0) {

            statistics =
                    ", promedio " + (totalMs / received) + " ms"
                            + ", mínimo " + minMs + " ms"
                            + ", máximo " + maxMs + " ms";
        }

        out.println(
                String.format(
                        Locale.ROOT,
                        "\n%d intentos, %d respuestas TCP, %d%% sin respuesta%s",
                        sent,
                        received,
                        lossPercent,
                        statistics
                )
        );

        out.println(
                "Nota: estos resultados corresponden a TCP, "
                        + "no a pérdida de paquetes ICMP."
        );

        if (isCancelled(out)) {

            out.println(
                    "Prueba TCP cancelada por el usuario."
            );
        }
    }
}
