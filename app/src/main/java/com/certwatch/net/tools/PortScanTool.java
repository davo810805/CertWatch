
package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Escáner de puertos TCP mediante conexiones completas.
 * Utiliza un grupo limitado de trabajadores paralelos.
 */
public class PortScanTool extends NetTool {

    private static final int MAX_THREADS = 100;
    private static final int REPORT_INTERVAL_MS = 3000;

    @Override
    public String id() {
        return "portscan";
    }

    @Override
    public String title() {
        return "Escáner de puertos";
    }

    @Override
    public String shortDesc() {
        return "TCP connect";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_ports;
    }

    @Override
    public String help() {
        return "Prueba qué puertos TCP están abiertos. "
                + "Puertos: lista (22,80,443), rango (1-1024) "
                + "o atajos top25, top100, all. "
                + "Escanee únicamente equipos propios o con autorización.";
    }

    @Override
    public List<Field> fields() {

        List<Field> f = new ArrayList<>();

        f.add(Field.text("host", "Host o IP", ""));
        f.add(Field.text("ports", "Puertos", "1-1024"));
        f.add(Field.number("timeout", "Timeout por puerto (ms)", "800"));
        f.add(Field.number("threads", "Hilos paralelos (1-100)", "50"));

        return f;
    }

    @Override
    public void run(
            Context ctx,
            Map<String, String> in,
            Output out
    ) throws Exception {

        String host = NetUtil.hostOf(get(in, "host"));

        if (host.isEmpty()) {
            throw new IllegalArgumentException(
                    "Ingrese un host o IP"
            );
        }

        final int[] ports = PortSpec.parse(get(in, "ports"));

        if (ports == null || ports.length == 0) {
            throw new IllegalArgumentException(
                    "No hay puertos válidos para escanear."
            );
        }

        final int timeout =
                getInt(in, "timeout", 800, 100, 10000);

        int threads =
                getInt(in, "threads", 50, 1, MAX_THREADS);

        if (out.isCancelled()
                || Thread.currentThread().isInterrupted()) {
            return;
        }

        final InetAddress addr =
                InetAddress.getByName(host);

        if (out.isCancelled()
                || Thread.currentThread().isInterrupted()) {
            return;
        }

        out.println(
                "Objetivo: " + host
                        + " (" + addr.getHostAddress() + ")"
        );

        out.println(
                "Puertos: " + PortSpec.describe(ports)
                        + " · timeout " + timeout
                        + " ms · " + threads + " hilos\n"
        );

        final ConcurrentLinkedQueue<Integer> open =
                new ConcurrentLinkedQueue<>();

        final AtomicInteger done = new AtomicInteger();
        final AtomicInteger closed = new AtomicInteger();
        final AtomicInteger filtered = new AtomicInteger();
        final AtomicInteger errors = new AtomicInteger();

        long startTime = System.currentTimeMillis();

        ExecutorService pool =
                Executors.newFixedThreadPool(threads);

        boolean cancelled = false;

        try {

            for (final int port : ports) {

                if (out.isCancelled()
                        || Thread.currentThread().isInterrupted()) {
                    cancelled = true;
                    break;
                }

                pool.execute(() -> {

                    if (out.isCancelled()
                            || Thread.currentThread().isInterrupted()) {
                        return;
                    }

                    try {

                        int result = Probe.tcp(
                                addr,
                                port,
                                timeout,
                                null
                        );

                        if (out.isCancelled()
                                || Thread.currentThread().isInterrupted()) {
                            return;
                        }

                        if (result == Probe.OPEN) {

                            open.add(port);

                            out.println(
                                    "  ✔ " + port
                                            + "/tcp abierto   "
                                            + Services.name(port)
                            );

                        } else if (result == Probe.CLOSED) {

                            closed.incrementAndGet();

                        } else {

                            filtered.incrementAndGet();
                        }

                    } catch (Exception e) {

                        errors.incrementAndGet();

                    } finally {

                        done.incrementAndGet();
                    }
                });
            }

            pool.shutdown();

            long lastReport = System.currentTimeMillis();

            while (!pool.awaitTermination(
                    REPORT_INTERVAL_MS / 10,
                    TimeUnit.MILLISECONDS
            )) {

                if (out.isCancelled()
                        || Thread.currentThread().isInterrupted()) {

                    cancelled = true;
                    pool.shutdownNow();
                    break;
                }

                if (ports.length > 500
                        && System.currentTimeMillis() - lastReport
                        >= REPORT_INTERVAL_MS) {

                    out.println(
                            "  … " + done.get()
                                    + "/" + ports.length
                                    + " tareas finalizadas"
                    );

                    lastReport = System.currentTimeMillis();
                }
            }

        } finally {

            if (!pool.isTerminated()) {
                pool.shutdownNow();

                try {
                    pool.awaitTermination(2, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        if (out.isCancelled()
                || Thread.currentThread().isInterrupted()) {
            cancelled = true;
        }

        if (cancelled) {
            out.println("\nEscaneo cancelado.");
        }

        List<Integer> sorted =
                new ArrayList<>(open);

        Collections.sort(sorted);

        long elapsed =
                System.currentTimeMillis() - startTime;

        out.println("");
        out.println("═══ Resumen ═══");

        out.println(
                "Tareas finalizadas: " + done.get()
                        + " · abiertos: " + sorted.size()
                        + " · cerrados: " + closed.get()
                        + " · filtrados/sin respuesta: " + filtered.get()
                        + " · errores: " + errors.get()
                        + " · " + elapsed / 1000.0 + " s"
        );

        if (cancelled) {
            out.println(
                    "El resumen corresponde únicamente "
                            + "a las tareas que finalizaron."
            );
        }

        for (int port : sorted) {

            out.println(
                    String.format(
                            Locale.ROOT,
                            "%5d/tcp  abierto  %s",
                            port,
                            Services.name(port)
                    )
            );
        }

        if (sorted.isEmpty()) {
            out.println("No se encontraron puertos abiertos.");
        }
    }
}
