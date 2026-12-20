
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
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Medidor de velocidad de Internet:
 * latencia, descarga, subida y datos del enlace WiFi.
 */
public class SpeedTool extends NetTool {

    private static final String DOWN =
            "https://speed.cloudflare.com/__down?bytes=100000000";

    private static final String UP =
            "https://speed.cloudflare.com/__up";

    private static final int DOWNLOAD_WORKERS = 4;
    private static final int UPLOAD_WORKERS = 3;

    private static final int CONNECT_TIMEOUT = 5000;
    private static final int READ_TIMEOUT = 5000;

    @Override
    public String id() {
        return "speed";
    }

    @Override
    public String title() {
        return "Velocidad";
    }

    @Override
    public String shortDesc() {
        return "WiFi e Internet";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_speed;
    }

    @Override
    public String help() {
        return "Mide latencia, descarga y subida usando los servidores "
                + "de Cloudflare y muestra la velocidad de enlace WiFi. "
                + "Consume datos móviles; evite realizar pruebas con "
                + "planes de datos limitados.";
    }

    @Override
    public List<Field> fields() {
        List<Field> fields = new ArrayList<>();

        fields.add(Field.spinner(
                "mode",
                "Prueba",
                "Completa",
                "Solo descarga",
                "Solo subida",
                "Solo latencia"
        ));

        fields.add(Field.number(
                "dur",
                "Duración de cada prueba (segundos, 3-30)",
                "8"
        ));

        return fields;
    }

    private boolean cancelled(Output out) {
        return out.isCancelled()
                || Thread.currentThread().isInterrupted();
    }

    @SuppressWarnings("deprecation")
    @Override
    public void run(
            Context ctx,
            Map<String, String> in,
            Output out
    ) throws Exception {

        if (ctx == null || out == null) {
            throw new IllegalArgumentException(
                    "El contexto y la salida son obligatorios"
            );
        }

        Context appContext = ctx.getApplicationContext();

        if (appContext == null) {
            appContext = ctx;
        }

        String mode = get(in, "mode");

        if (mode == null || mode.trim().isEmpty()) {
            mode = "Completa";
        }

        int dur = getInt(in, "dur", 8, 3, 30);

        if (cancelled(out)) {
            return;
        }

        ConnectivityManager cm =
                (ConnectivityManager) appContext.getSystemService(
                        Context.CONNECTIVITY_SERVICE
                );

        if (cm == null) {
            out.println("No se pudo acceder al servicio de conectividad.");
            return;
        }

        Network network;
        NetworkCapabilities capabilities;

        try {
            network = cm.getActiveNetwork();

            capabilities = network == null
                    ? null
                    : cm.getNetworkCapabilities(network);

        } catch (SecurityException e) {
            out.println(
                    "No hay permiso para consultar el estado de la red."
            );
            return;
        }

        if (capabilities == null
                || !capabilities.hasCapability(
                        NetworkCapabilities.NET_CAPABILITY_INTERNET
                )) {

            out.println("Sin conexión a Internet.");
            return;
        }

        String type;

        if (capabilities.hasTransport(
                NetworkCapabilities.TRANSPORT_WIFI
        )) {
            type = "WiFi";

        } else if (capabilities.hasTransport(
                NetworkCapabilities.TRANSPORT_CELLULAR
        )) {
            type = "Datos móviles";

        } else if (capabilities.hasTransport(
                NetworkCapabilities.TRANSPORT_ETHERNET
        )) {
            type = "Ethernet";

        } else {
            type = "Otra";
        }

        out.println("Red activa: " + type);

        // Información adicional del enlace WiFi.

        if ("WiFi".equals(type)) {

            try {
                WifiManager wm = (WifiManager)
                        appContext.getSystemService(
                                Context.WIFI_SERVICE
                        );

                WifiInfo wi = wm == null
                        ? null
                        : wm.getConnectionInfo();

                if (wi != null) {
                    out.println(
                            "Enlace WiFi: " + wi.getLinkSpeed()
                                    + " Mbps (negociado con el router, "
                                    + "no es la velocidad de Internet) · señal "
                                    + wi.getRssi() + " dBm"
                    );
                }

            } catch (SecurityException e) {
                out.println(
                        "No se pudo consultar la información del enlace WiFi."
                );
            }
        }

        out.println("");

        if (cancelled(out)) {
            return;
        }

        boolean downloadOnly = "Solo descarga".equals(mode);
        boolean uploadOnly = "Solo subida".equals(mode);

        if (!downloadOnly && !uploadOnly) {
            latency(out);
        }

        if (cancelled(out)) {
            return;
        }

        if ("Completa".equals(mode) || downloadOnly) {
            download(out, dur);
        }

        if (cancelled(out)) {
            return;
        }

        if ("Completa".equals(mode) || uploadOnly) {
            upload(out, dur);
        }
    }

    /**
     * Mide latencia TCP mediante conexiones al servidor de Cloudflare.
     */
    private void latency(Output out) throws Exception {

        out.println(
                "── Latencia (TCP a speed.cloudflare.com:443) ──"
        );

        if (cancelled(out)) {
            return;
        }

        InetAddress address;

        try {
            address = InetAddress.getByName(
                    "speed.cloudflare.com"
            );

        } catch (Exception e) {
            out.println("No se pudo resolver el servidor de latencia.");
            return;
        }

        List<Long> times = new ArrayList<>();

        for (int i = 0; i < 6 && !cancelled(out); i++) {

            long start = System.nanoTime();

            try (Socket socket = new Socket()) {

                socket.connect(
                        new InetSocketAddress(address, 443),
                        3000
                );

                long elapsed =
                        (System.nanoTime() - start) / 1_000_000L;

                times.add(elapsed);

                out.println(
                        "  #" + (i + 1) + ": " + elapsed + " ms"
                );

            } catch (Exception e) {

                if (cancelled(out)) {
                    return;
                }

                out.println(
                        "  #" + (i + 1) + ": sin respuesta"
                );
            }

            if (cancelled(out)) {
                return;
            }

            Thread.sleep(150);
        }

        if (times.isEmpty()) {
            out.println("No se pudo medir la latencia.");
            return;
        }

        long min = Long.MAX_VALUE;
        long max = 0;
        long sum = 0;

        for (long value : times) {
            min = Math.min(min, value);
            max = Math.max(max, value);
            sum += value;
        }

        out.println(
                String.format(
                        Locale.ROOT,
                        "Latencia: mín %d · prom %.1f · máx %d ms "
                                + "· jitter ≈ %d ms\n",
                        min,
                        sum / (double) times.size(),
                        max,
                        max - min
                )
        );
    }

    /**
     * Mide la descarga con cuatro conexiones simultáneas.
     */
    private void download(final Output out, int dur)
            throws Exception {

        out.println(
                "── Descarga (" + dur + " s, "
                        + DOWNLOAD_WORKERS + " conexiones) ──"
        );

        final AtomicLong bytes = new AtomicLong();

        final long start = System.nanoTime();

        final long end = start
                + TimeUnit.SECONDS.toNanos(dur);

        final Set<HttpURLConnection> active =
                Collections.newSetFromMap(
                        new ConcurrentHashMap<HttpURLConnection, Boolean>()
                );

        ExecutorService pool =
                Executors.newFixedThreadPool(DOWNLOAD_WORKERS);

        try {

            for (int i = 0; i < DOWNLOAD_WORKERS; i++) {

                pool.execute(() -> {

                    byte[] buffer = new byte[65536];

                    while (!cancelled(out)
                            && System.nanoTime() < end) {

                        HttpURLConnection connection = null;

                        try {
                            connection = (HttpURLConnection)
                                    new URL(DOWN).openConnection();

                            connection.setConnectTimeout(
                                    CONNECT_TIMEOUT
                            );

                            connection.setReadTimeout(
                                    READ_TIMEOUT
                            );

                            connection.setRequestProperty(
                                    "Accept-Encoding",
                                    "identity"
                            );

                            connection.setRequestProperty(
                                    "User-Agent",
                                    "CertWatch/1.0"
                            );

                            active.add(connection);

                            if (cancelled(out)
                                    || System.nanoTime() >= end) {
                                break;
                            }

                            int response = connection.getResponseCode();

                            if (response < 200 || response >= 300) {
                                break;
                            }

                            try (InputStream input =
                                         connection.getInputStream()) {

                                int count;

                                while (!cancelled(out)
                                        && System.nanoTime() < end
                                        && (count = input.read(buffer)) != -1) {

                                    if (count > 0) {
                                        bytes.addAndGet(count);
                                    }
                                }
                            }

                        } catch (Exception e) {
                            // El fallo de una conexión no detiene las demás.
                            break;

                        } finally {

                            if (connection != null) {
                                active.remove(connection);
                                connection.disconnect();
                            }
                        }
                    }
                });
            }

            pool.shutdown();

            report(out, bytes, start, end);

        } finally {

            // Desbloquea conexiones que sigan leyendo.
            disconnectAll(active);

            pool.shutdownNow();

            pool.awaitTermination(2, TimeUnit.SECONDS);
        }

        out.println("");
    }

    /**
     * Mide la subida con tres conexiones simultáneas.
     */
    private void upload(final Output out, int dur)
            throws Exception {

        out.println(
                "── Subida (" + dur + " s, "
                        + UPLOAD_WORKERS + " conexiones) ──"
        );

        final AtomicLong bytes = new AtomicLong();

        final long start = System.nanoTime();

        final long end = start
                + TimeUnit.SECONDS.toNanos(dur);

        final Set<HttpURLConnection> active =
                Collections.newSetFromMap(
                        new ConcurrentHashMap<HttpURLConnection, Boolean>()
                );

        ExecutorService pool =
                Executors.newFixedThreadPool(UPLOAD_WORKERS);

        try {

            for (int i = 0; i < UPLOAD_WORKERS; i++) {

                pool.execute(() -> {

                    byte[] chunk = new byte[65536];

                    new Random().nextBytes(chunk);

                    HttpURLConnection connection = null;

                    try {
                        if (cancelled(out)
                                || System.nanoTime() >= end) {
                            return;
                        }

                        connection = (HttpURLConnection)
                                new URL(UP).openConnection();

                        connection.setConnectTimeout(
                                CONNECT_TIMEOUT
                        );

                        connection.setReadTimeout(8000);

                        connection.setDoOutput(true);

                        connection.setRequestMethod("POST");

                        connection.setChunkedStreamingMode(
                                chunk.length
                        );

                        connection.setRequestProperty(
                                "User-Agent",
                                "CertWatch/1.0"
                        );

                        active.add(connection);

                        if (cancelled(out)
                                || System.nanoTime() >= end) {
                            return;
                        }

                        try (OutputStream output =
                                     connection.getOutputStream()) {

                            while (!cancelled(out)
                                    && System.nanoTime() < end) {

                                output.write(chunk);

                                bytes.addAndGet(chunk.length);
                            }
                        }

                        if (!cancelled(out)) {
                            try {
                                connection.getResponseCode();
                            } catch (Exception ignored) {
                                // La medición ya se realizó.
                            }
                        }

                    } catch (Exception ignored) {
                        // No se interrumpe la medición de otros trabajadores.

                    } finally {

                        if (connection != null) {
                            active.remove(connection);
                            connection.disconnect();
                        }
                    }
                });
            }

            pool.shutdown();

            report(out, bytes, start, end);

        } finally {

            disconnectAll(active);

            pool.shutdownNow();

            pool.awaitTermination(2, TimeUnit.SECONDS);
        }

        out.println(
                "(La subida se mide al escribir en el socket; "
                        + "puede sobrestimar ligeramente.)"
        );
    }

    /**
     * Desconecta todas las conexiones HTTP que continúen activas.
     */
    private void disconnectAll(Set<HttpURLConnection> connections) {

        for (HttpURLConnection connection : connections) {
            try {
                connection.disconnect();
            } catch (Exception ignored) {
            }
        }

        connections.clear();
    }

    /**
     * Presenta la velocidad durante la prueba y calcula el promedio.
     */
    private void report(
            Output out,
            AtomicLong bytes,
            long start,
            long end
    ) throws Exception {

        long lastBytes = 0;
        long lastTime = System.nanoTime();

        while (System.nanoTime() < end && !cancelled(out)) {

            Thread.sleep(1000);

            if (cancelled(out)) {
                break;
            }

            long now = System.nanoTime();

            long currentBytes = bytes.get();

            double elapsedSeconds =
                    (now - lastTime) / 1_000_000_000.0;

            if (elapsedSeconds > 0) {

                double mbps =
                        (currentBytes - lastBytes)
                                * 8.0 / elapsedSeconds / 1_000_000.0;

                out.println(
                        String.format(
                                Locale.ROOT,
                                "  %.1f Mbps",
                                mbps
                        )
                );
            }

            lastBytes = currentBytes;
            lastTime = now;
        }

        long finish = Math.min(
                System.nanoTime(),
                end
        );

        double seconds = Math.max(
                0.001,
                (finish - start) / 1_000_000_000.0
        );

        double average =
                bytes.get() * 8.0 / seconds / 1_000_000.0;

        out.println(
                String.format(
                        Locale.ROOT,
                        "Promedio: %.2f Mbps  (%.1f MB transferidos)",
                        average,
                        bytes.get() / 1048576.0
                )
        );

        if (cancelled(out)) {
            out.println("Prueba cancelada.");
        }
    }
}
