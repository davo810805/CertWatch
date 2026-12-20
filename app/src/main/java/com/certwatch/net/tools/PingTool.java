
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

/** Ping ICMP usando el binario del sistema; si no está disponible, usa ping TCP. */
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
        return "Envía paquetes ICMP al host y muestra el tiempo de respuesta y "
                + "la pérdida de paquetes. Si ICMP no está disponible, "
                + "se utiliza una prueba TCP a los puertos 443/80.";
    }

    @Override
    public List<Field> fields() {
        List<Field> f = new ArrayList<>();
        f.add(Field.text("host", "Host o IP", "8.8.8.8"));
        f.add(Field.number("count", "Cantidad de paquetes (1-100)", "4"));
        f.add(Field.number("size", "Tamaño (bytes, 8-1400)", "56"));
        return f;
    }

    @Override
    public void run(Context ctx, Map<String, String> in, Output out) throws Exception {

        if (out == null) {
            throw new IllegalArgumentException("Canal de salida no disponible");
        }

        if (out.isCancelled() || Thread.currentThread().isInterrupted()) {
            return;
        }

        String host = NetUtil.hostOf(get(in, "host"));

        if (host == null || host.trim().isEmpty()) {
            throw new IllegalArgumentException("Ingrese un host o IP");
        }

        int count = getInt(in, "count", 4, 1, 100);
        int size = getInt(in, "size", 56, 8, 1400);

        out.println("Resolviendo host: " + host);

        InetAddress address;

        try {
            address = InetAddress.getByName(host);
        } catch (IOException e) {
            out.println("No se pudo resolver el host: " + e.getMessage());
            return;
        }

        if (out.isCancelled() || Thread.currentThread().isInterrupted()) {
            return;
        }

        String ip = address.getHostAddress();
        boolean ipv6 = address instanceof Inet6Address;

        out.println("PING " + host + " (" + ip + ") " + size + " bytes de datos");

        boolean icmpAvailable = runIcmp(address, count, size, out);

        if (out.isCancelled() || Thread.currentThread().isInterrupted()) {
            return;
        }

        if (!icmpAvailable) {
            out.println("ICMP no disponible. Usando ping TCP...");
            tcpPing(address, count, out);
        }
    }

    /**
     * Ejecuta ping ICMP.
     *
     * Devuelve false cuando no se puede utilizar el comando
     * y debe intentarse la alternativa TCP.
     */
    private boolean runIcmp(
            InetAddress address,
            int count,
            int size,
            Output out
    ) throws InterruptedException {

        boolean ipv6 = address instanceof Inet6Address;

        String[] command = {
                ipv6 ? "ping6" : "ping",
                "-c", String.valueOf(count),
                "-W", "3",
                "-s", String.valueOf(size),
                address.getHostAddress()
        };

        Process process = null;

        List<String> lines = Collections.synchronizedList(new ArrayList<>());
        AtomicReference<IOException> readError = new AtomicReference<>();

        Thread reader = null;

        try {
            process = new ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .start();

            final Process runningProcess = process;

            reader = new Thread(() -> {
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(runningProcess.getInputStream()))) {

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

            long timeoutMs = Math.min(305000L, count * 4000L + 5000L);
            long start = System.nanoTime();

            int displayed = 0;

            while (true) {

                if (out.isCancelled() || Thread.currentThread().isInterrupted()) {
                    return true;
                }

                while (displayed < lines.size()) {
                    String line = lines.get(displayed++);

                    if (line == null || line.trim().isEmpty()
                            || line.startsWith("PING ")) {
                        continue;
                    }

                    out.println(line);
                }

                try {
                    process.exitValue();
                    break;
                } catch (IllegalThreadStateException running) {
                    // El proceso continúa ejecutándose.
                }

                long elapsedMs = (System.nanoTime() - start) / 1_000_000L;

                if (elapsedMs >= timeoutMs) {
                    out.println("Tiempo máximo de ejecución ICMP alcanzado.");
                    return false;
                }

                Thread.sleep(100);
            }

            while (displayed < lines.size()) {
                String line = lines.get(displayed++);

                if (line != null && !line.trim().isEmpty()
                        && !line.startsWith("PING ")) {
                    out.println(line);
                }
            }

            String output = lines.toString().toLowerCase(Locale.ROOT);

            if (output.contains("permission denied")
                    || output.contains("operation not permitted")
                    || output.contains("not found")
                    || output.contains("unknown option")) {
                return false;
            }

            int exitCode = process.exitValue();

            if (exitCode == 0 || exitCode == 1) {
                return true;
            }

            if (lines.isEmpty() || readError.get() != null) {
                return false;
            }

            out.println("El comando ICMP terminó con código " + exitCode);
            return true;

        } catch (IOException e) {
            return false;

        } finally {

            if (process != null) {
                process.destroy();

                try {
                    process.getInputStream().close();
                } catch (IOException ignored) {
                }

                try {
                    process.getErrorStream().close();
                } catch (IOException ignored) {
                }

                try {
                    process.getOutputStream().close();
                } catch (IOException ignored) {
                }
            }

            if (reader != null && reader.isAlive()) {
                reader.interrupt();
            }
        }
    }

    /**
     * Alternativa TCP cuando ICMP no está disponible.
     */
    private void tcpPing(
            InetAddress address,
            int count,
            Output out
    ) throws Exception {

        int sent = 0;
        int received = 0;
        long totalMs = 0;

        for (int i = 1; i <= count; i++) {

            if (out.isCancelled() || Thread.currentThread().isInterrupted()) {
                break;
            }

            sent++;

            long[] elapsed = new long[1];

            int port = 443;
            int result = Probe.tcp(address, port, 2000, elapsed);

            if (result == Probe.FILTERED) {
                port = 80;
                result = Probe.tcp(address, port, 2000, elapsed);
            }

            if (result == Probe.OPEN || result == Probe.CLOSED) {

                received++;
                totalMs += elapsed[0];

                out.println(
                        "Respuesta de " + address.getHostAddress()
                                + ":" + port
                                + " seq=" + i
                                + " tiempo=" + elapsed[0] + " ms ("
                                + (result == Probe.OPEN
                                ? "abierto" : "rechazado") + ")"
                );

            } else {
                out.println("seq=" + i + " sin respuesta");
            }

            if (i < count && !out.isCancelled()) {
                Thread.sleep(700);
            }
        }

        if (sent == 0) {
            out.println("Prueba cancelada.");
            return;
        }

        int lost = sent - received;
        int lossPercent = lost * 100 / sent;

        String average = received > 0
                ? ", promedio " + (totalMs / received) + " ms"
                : "";

        out.println(String.format(
                Locale.ROOT,
                "\n%d enviados, %d recibidos, %d%% pérdida%s",
                sent,
                received,
                lossPercent,
                average
        ));
    }
}
