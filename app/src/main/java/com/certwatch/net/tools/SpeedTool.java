package com.certwatch.net.tools;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;

import com.certwatch.net.R;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/** Medidor de velocidad de Internet (latencia, descarga, subida) y datos del enlace WiFi. */
public class SpeedTool extends NetTool {
    private static final String DOWN = "https://speed.cloudflare.com/__down?bytes=100000000";
    private static final String UP = "https://speed.cloudflare.com/__up";

    @Override public String id() { return "speed"; }
    @Override public String title() { return "Velocidad"; }
    @Override public String shortDesc() { return "WiFi e Internet"; }
    @Override public int iconRes() { return R.drawable.ic_speed; }

    @Override public String help() {
        return "Mide latencia, descarga y subida usando los servidores de Cloudflare y muestra la velocidad de enlace WiFi. "
                + "Consume datos (decenas de MB): evite hacerlo con datos móviles limitados.";
    }

    @Override public List<Field> fields() {
        List<Field> f = new ArrayList<>();
        f.add(Field.spinner("mode", "Prueba", "Completa", "Solo descarga", "Solo subida", "Solo latencia"));
        f.add(Field.number("dur", "Duración de cada prueba (segundos, 3-30)", "8"));
        return f;
    }

    @SuppressWarnings("deprecation")
    @Override
    public void run(Context ctx, Map<String, String> in, Output out) throws Exception {
        String mode = get(in, "mode");
        int dur = getInt(in, "dur", 8, 3, 30);

        ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
        Network net = cm.getActiveNetwork();
        NetworkCapabilities nc = net == null ? null : cm.getNetworkCapabilities(net);
        if (nc == null || !nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            out.println("Sin conexión a Internet.");
            return;
        }
        String type = nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "WiFi"
                : nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ? "Datos móviles"
                : nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ? "Ethernet" : "Otra";
        out.println("Red activa: " + type);
        if (type.equals("WiFi")) {
            WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiInfo wi = wm == null ? null : wm.getConnectionInfo();
            if (wi != null) {
                out.println("Enlace WiFi: " + wi.getLinkSpeed() + " Mbps (negociado con el router, no es la velocidad de Internet) · señal "
                        + wi.getRssi() + " dBm");
            }
        }
        out.println("");

        if (!mode.equals("Solo descarga") && !mode.equals("Solo subida")) latency(out);
        if (out.isCancelled()) return;
        if (mode.equals("Completa") || mode.equals("Solo descarga")) download(out, dur);
        if (out.isCancelled()) return;
        if (mode.equals("Completa") || mode.equals("Solo subida")) upload(out, dur);
    }

    private void latency(Output out) throws Exception {
        out.println("── Latencia (TCP a speed.cloudflare.com:443) ──");
        InetAddress a = InetAddress.getByName("speed.cloudflare.com");
        List<Long> t = new ArrayList<>();
        for (int i = 0; i < 6 && !out.isCancelled(); i++) {
            long t0 = System.nanoTime();
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(a, 443), 3000);
                long ms = (System.nanoTime() - t0) / 1_000_000L;
                t.add(ms);
                out.println("  #" + (i + 1) + ": " + ms + " ms");
            } catch (Exception e) {
                out.println("  #" + (i + 1) + ": sin respuesta");
            }
            Thread.sleep(150);
        }
        if (t.isEmpty()) { out.println("No se pudo medir la latencia."); return; }
        long min = Long.MAX_VALUE, max = 0, sum = 0;
        for (long v : t) { min = Math.min(min, v); max = Math.max(max, v); sum += v; }
        out.println(String.format(Locale.ROOT, "Latencia: mín %d · prom %.1f · máx %d ms · jitter ≈ %d ms\n", min, sum / (double) t.size(), max, max - min));
    }

    private void download(final Output out, int dur) throws Exception {
        out.println("── Descarga (" + dur + " s, 4 conexiones) ──");
        final AtomicLong bytes = new AtomicLong();
        final long end = System.nanoTime() + dur * 1_000_000_000L;
        ExecutorService pool = Executors.newFixedThreadPool(4);
        for (int i = 0; i < 4; i++) {
            pool.execute(() -> {
                byte[] buf = new byte[65536];
                while (System.nanoTime() < end && !out.isCancelled()) {
                    HttpURLConnection c = null;
                    try {
                        c = (HttpURLConnection) new URL(DOWN).openConnection();
                        c.setConnectTimeout(5000);
                        c.setReadTimeout(5000);
                        c.setRequestProperty("Accept-Encoding", "identity");
                        c.setRequestProperty("User-Agent", "CertWatch/1.0");
                        InputStream is = c.getInputStream();
                        int n;
                        while (System.nanoTime() < end && !out.isCancelled() && (n = is.read(buf)) > 0) bytes.addAndGet(n);
                        is.close();
                    } catch (Exception e) {
                        return;
                    } finally {
                        if (c != null) c.disconnect();
                    }
                }
            });
        }
        pool.shutdown();
        report(out, bytes, end, dur, pool);
        out.println("");
    }

    private void upload(final Output out, int dur) throws Exception {
        out.println("── Subida (" + dur + " s, 3 conexiones) ──");
        final AtomicLong bytes = new AtomicLong();
        final long end = System.nanoTime() + dur * 1_000_000_000L;
        ExecutorService pool = Executors.newFixedThreadPool(3);
        for (int i = 0; i < 3; i++) {
            pool.execute(() -> {
                byte[] chunk = new byte[65536];
                new Random().nextBytes(chunk);
                HttpURLConnection c = null;
                try {
                    c = (HttpURLConnection) new URL(UP).openConnection();
                    c.setConnectTimeout(5000);
                    c.setReadTimeout(8000);
                    c.setDoOutput(true);
                    c.setRequestMethod("POST");
                    c.setChunkedStreamingMode(65536);
                    c.setRequestProperty("User-Agent", "CertWatch/1.0");
                    OutputStream os = c.getOutputStream();
                    while (System.nanoTime() < end && !out.isCancelled()) {
                        os.write(chunk);
                        bytes.addAndGet(chunk.length);
                    }
                    os.close();
                    try { c.getResponseCode(); } catch (Exception ignored) {}
                } catch (Exception ignored) {
                } finally {
                    if (c != null) c.disconnect();
                }
            });
        }
        pool.shutdown();
        report(out, bytes, end, dur, pool);
        out.println("(La subida se mide al escribir en el socket; puede sobrestimar ligeramente.)");
    }

    private void report(Output out, AtomicLong bytes, long end, int dur, ExecutorService pool) throws Exception {
        long start = System.nanoTime();
        long lastB = 0, lastT = start;
        while (System.nanoTime() < end && !out.isCancelled()) {
            Thread.sleep(1000);
            long now = System.nanoTime();
            long b = bytes.get();
            double mbps = (b - lastB) * 8.0 / ((now - lastT) / 1e9) / 1e6;
            out.println(String.format(Locale.ROOT, "  %.1f Mbps", mbps));
            lastB = b;
            lastT = now;
        }
        pool.awaitTermination(3, TimeUnit.SECONDS);
        double secs = Math.max(0.5, (Math.min(System.nanoTime(), end) - start) / 1e9);
        double avg = bytes.get() * 8.0 / secs / 1e6;
        out.println(String.format(Locale.ROOT, "Promedio: %.2f Mbps  (%.1f MB transferidos)", avg, bytes.get() / 1048576.0));
    }
}
