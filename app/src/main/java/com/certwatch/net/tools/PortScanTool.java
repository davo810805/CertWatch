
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
 *
 * Utiliza un número limitado de trabajadores para evitar
 * acumular miles de tareas en memoria.
 *
 * Escanear únicamente equipos propios o con autorización.
 */
public class PortScanTool extends NetTool {

    private static final int MAX_THREADS = 64;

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

        List<Field> fields = new ArrayList<>();

        fields.add(Field.text("host", "Host o IP", ""));
        fields.add(Field.text("ports", "Puertos", "1-1024"));
        fields.add(Field.number("timeout", "Timeout por puerto (ms)", "800"));
        fields.add(Field.number("threads", "Hilos paralelos (1-64)", "32"));

        return fields;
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
                    "Ingrese un host o IP."
            );
        }

        final int[] ports = PortSpec.parse(
                get(in, "ports")
        );

        if (ports == null || ports.length == 0) {
            throw new IllegalArgumentException(
                    "No hay puertos válidos para escanear."
            );
        }

        final int timeout = getInt(
                in,
                "timeout",
                800,
                100,
                10000
        );

        final int requestedThreads = getInt(
                in,
                "threads",
                32,
                1,
                300
        );

        final int threads = Math.min(
                requestedThreads,
                MAX_THREADS
        );

        if (out.isCancelled()) {
            return;
        }

        final InetAddress address =
                InetAddress.getByName(host);

        if (out.isCancelled()) {
            return;
        }

        out.println(
                "Objetivo: " + host
                        + " (" + address.getHostAddress() + ")"
        );

        out.println(
                "Puertos: " + PortSpec.describe(ports)
                        + " · timeout " + timeout + " ms"
                        + " · " + threads + " hilos\n"
        );

        if (requestedThreads > MAX_THREADS) {
            out.println(
                    "Se limitaron los hilos a " + MAX_THREADS
                            + " para proteger los recursos del dispositivo."
            );
        }

        final ConcurrentLinkedQueue<Integer> open =
                new ConcurrentLinkedQueue<>();

        final AtomicInteger nextIndex =
                new AtomicInteger(0);

        final AtomicInteger done =
                new AtomicInteger(0);

        final AtomicInteger closed =
                new AtomicInteger(0);

        final AtomicInteger filtered =
                new AtomicInteger(0);

        final AtomicInteger errors =
                new AtomicInteger(0);

        final Object outputLock = new Object();

        final long startTime = System.nanoTime();

        ExecutorService pool =
                Executors.newFixedThreadPool(threads);

        try {

            for (int i = 0; i < threads; i++) {

                pool.execute(() -> {

                    while (!Thread.currentThread().isInterrupted()
                            && !out.isCancelled()) {

                        int index = nextIndex.getAndIncrement();

                        if (index >= ports.length) {
                            break;
                        }

                        int port = ports[index];

                        try {

                            if (out.isCancelled()
                                    || Thread.currentThread().isInterrupted()) {
                                break;
                            }

                            int result = Probe.tcp(
                                    address,
                                    port,
                                    timeout,
                                    null
                            );

                            if (result == Probe.OPEN) {

                                open.add(port);

                                synchronized (outputLock) {
                                    out.println(
                                            "  ✔ " + port
                                                    + "/tcp abierto   "
                                                    + Services.name(port)
                                    );
                                }

                            } else if (result == Probe.CLOSED) {

                                closed.incrementAndGet();

                            } else {

                                filtered.incrementAndGet();
                            }

                        } catch (RuntimeException e) {

                            errors.incrementAndGet();

                        } finally {

                            done.incrementAndGet();
                        }
                    }
                });
            }

            pool.shutdown();

            long lastReport = System.nanoTime();

            while (!pool.awaitTermination(
                    300,
                    TimeUnit.MILLISECONDS
            )) {

                if (out.isCancelled()) {

                    pool.shutdownNow();
                    break;
                }

                long now = System.nanoTime();

                if (ports.length > 500
                        && now - lastReport
                        >= TimeUnit.SECONDS.toNanos(3)) {

                    synchronized (outputLock) {

                        out.println(
                                "  … " + done.get()
                                        + "/" + ports.length
                                        + " puertos procesados"
                        );
                    }

                    lastReport = now;
                }
            }

        } finally {

            if (!pool.isTerminated()) {
                pool.shutdownNow();
            }

            try {

                if (!pool.awaitTermination(
                        2,
                        TimeUnit.SECONDS
                )) {

                    out.println(
                            "Aviso: algunos trabajos todavía están finalizando."
                    );
                }

            } catch (InterruptedException e) {

                pool.shutdownNow();

                Thread.currentThread().interrupt();

                throw e;
            }
        }

        List<Integer> sorted = new ArrayList<>(open);

        Collections.sort(sorted);

        long elapsed = System.nanoTime() - startTime;

        double seconds =
                elapsed / 1_000_000_000.0;

        out.println("");
        out.println("═══ Resumen ═══");

        out.println(
                "Procesados: " + done.get()
                        + " · abiertos: " + sorted.size()
                        + " · cerrados: " + closed.get()
                        + " · filtrados/sin respuesta: " + filtered.get()
                        + " · errores: " + errors.get()
                        + " · " + String.format(
                                Locale.ROOT,
                                "%.2f",
                                seconds
                        ) + " s"
        );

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
            out.println(
                    "No se encontraron puertos abiertos."
            );
        }

        if (out.isCancelled()) {

            out.println(
                    "Escaneo cancelado por el usuario."
            );

        } else if (done.get() < ports.length) {

            out.println(
                    "Escaneo incompleto: algunos puertos no llegaron a probarse."
            );

        } else {

            out.println(
                    "Escaneo finalizado."
            );
        }
    }
}
