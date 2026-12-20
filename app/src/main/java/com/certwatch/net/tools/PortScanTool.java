package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Escáner de puertos TCP (conexión completa) con hilos paralelos. */
public class PortScanTool extends NetTool {
    @Override public String id() { return "portscan"; }
    @Override public String title() { return "Escáner de puertos"; }
    @Override public String shortDesc() { return "TCP connect"; }
    @Override public int iconRes() { return R.drawable.ic_ports; }

    @Override public String help() {
        return "Prueba qué puertos TCP están abiertos. Puertos: lista (22,80,443), rango (1-1024) o atajos top25, top100, all. "
                + "Escanee únicamente equipos propios o con autorización.";
    }

    @Override public List<Field> fields() {
        List<Field> f = new ArrayList<>();
        f.add(Field.text("host", "Host o IP", ""));
        f.add(Field.text("ports", "Puertos", "1-1024"));
        f.add(Field.number("timeout", "Timeout por puerto (ms)", "800"));
        f.add(Field.number("threads", "Hilos paralelos (1-300)", "100"));
        return f;
    }

    @Override
    public void run(Context ctx, Map<String, String> in, Output out) throws Exception {
        String host = NetUtil.hostOf(get(in, "host"));
        if (host.isEmpty()) throw new IllegalArgumentException("Ingrese un host o IP");
        final int[] ports = PortSpec.parse(get(in, "ports"));
        final int timeout = getInt(in, "timeout", 800, 100, 10000);
        int threads = getInt(in, "threads", 100, 1, 300);
        final InetAddress addr = InetAddress.getByName(host);
        out.println("Objetivo: " + host + " (" + addr.getHostAddress() + ")");
        out.println("Puertos: " + PortSpec.describe(ports) + " · timeout " + timeout + " ms · " + threads + " hilos\n");

        final ConcurrentLinkedQueue<Integer> open = new ConcurrentLinkedQueue<>();
        final AtomicInteger done = new AtomicInteger(), closed = new AtomicInteger(), filtered = new AtomicInteger();
        long t0 = System.currentTimeMillis();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        for (final int p : ports) {
            pool.execute(() -> {
                if (out.isCancelled()) return;
                int r = Probe.tcp(addr, p, timeout, null);
                if (r == Probe.OPEN) {
                    open.add(p);
                    out.println("  ✔ " + p + "/tcp abierto   " + Services.name(p));
                } else if (r == Probe.CLOSED) closed.incrementAndGet();
                else filtered.incrementAndGet();
                done.incrementAndGet();
            });
        }
        pool.shutdown();
        long lastReport = System.currentTimeMillis();
        while (!pool.awaitTermination(300, TimeUnit.MILLISECONDS)) {
            if (out.isCancelled()) { pool.shutdownNow(); break; }
            if (ports.length > 500 && System.currentTimeMillis() - lastReport > 3000) {
                out.println("  … " + done.get() + "/" + ports.length + " puertos probados");
                lastReport = System.currentTimeMillis();
            }
        }
        List<Integer> sorted = new ArrayList<>(open);
        Collections.sort(sorted);
        out.println("");
        out.println("═══ Resumen ═══");
        out.println("Probados: " + done.get() + " · abiertos: " + sorted.size() + " · cerrados: " + closed.get()
                + " · filtrados/sin respuesta: " + filtered.get() + " · " + (System.currentTimeMillis() - t0) / 1000.0 + " s");
        for (int p : sorted) out.println(String.format(java.util.Locale.ROOT, "%5d/tcp  abierto  %s", p, Services.name(p)));
        if (sorted.isEmpty()) out.println("No se encontraron puertos abiertos.");
    }
}
