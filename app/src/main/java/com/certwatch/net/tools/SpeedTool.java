
package com.certwatch.net.tools;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;

import com.certwatch.net.ProxySettings;
import com.certwatch.net.R;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.TimeUnit;

/**
 * Medidor de velocidad de Internet.
 *
 * - Latencia TCP.
 * - Velocidad de descarga.
 * - Velocidad de subida.
 * - Información del enlace WiFi.
 *
 * Las transferencias HTTP respetan el proxy configurado en Redes.
 * La latencia TCP se mide directamente.
 */
public class SpeedTool extends NetTool {

    private static final String DOWN =
            "https://speed.cloudflare.com/__down?bytes=";

    private static final String UP =
            "https://speed.cloudflare.com/__up?bytes=";

    private static final int CONNECT_TIMEOUT_MS = 5000;
    private static final int READ_TIMEOUT_MS = 5000;

    private static final int DOWNLOAD_REQUEST_BYTES =
            8 * 1024 * 1024;

    private static final long MAX_DOWNLOAD_BYTES =
            32L * 1024L * 1024L;

    private static final long MAX_UPLOAD_BYTES =
            8L * 1024L * 1024L;

    private static final int BUFFER_SIZE = 64 * 1024;

    private static final int UPLOAD_BUFFER_SIZE = 16 * 1024;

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
        return "Mide latencia TCP, descarga y subida usando los "
                + "servidores de Cloudflare y muestra la velocidad "
                + "de enlace WiFi. "
                + "Límites por ejecución: 32 MB de descarga y "
                + "8 MB de subida. "
                + "Las transferencias HTTP respetan el proxy de Redes. "
                + "La latencia TCP se mide directamente, sin proxy. "
                + "El consumo puede afectar a los datos móviles.";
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

    /**
     * Devuelve el tiempo restante de la prueba en milisegundos.
     */
    private int remainingTimeout(long deadline) {

        long remaining = deadline - System.nanoTime();

        if (remaining <= 0) {
            return 1;
        }

        long millis = TimeUnit.NANOSECONDS.toMillis(remaining);

        if (millis < 1) {
            millis = 1;
        }

        return (int) Math.min(
                READ_TIMEOUT_MS,
                millis
        );
    }

    /**
     * Comprueba si todavía queda tiempo para ejecutar la prueba.
     */
    private boolean beforeDeadline(long deadline) {

        return System.nanoTime() < deadline;
    }

    /**
     * Obtiene el proxy configurado para la URL.
     */
    private Proxy getConnectionProxy(
            Context context,
            URL url
    ) {

        Proxy proxy = ProxySettings.getProxy(
                context,
                ProxySettings.PROFILE_NETWORK,
                url.getProtocol(),
                url.getHost()
        );

        return proxy == null
                ? Proxy.NO_PROXY
                : proxy;
    }

    /**
     * Describe el proxy utilizado.
     */
    private String describeProxy(Proxy proxy) {

        if (proxy == null
                || proxy.type() == Proxy.Type.DIRECT) {

            return "Conexión directa (sin proxy)";
        }

        String type;

        if (proxy.type() == Proxy.Type.HTTP) {
            type = "HTTP";

        } else if (proxy.type() == Proxy.Type.SOCKS) {
            type = "SOCKS";

        } else {
            return "Conexión directa (sin proxy)";
        }

        String address = proxy.address() == null
                ? ""
                : proxy.address().toString();

        return "Proxy utilizado: " + type
                + (address.isEmpty() ? "" : " · " + address);
    }

    /**
     * Lee el tiempo de procesamiento del servidor Cloudflare
     * desde la cabecera Server-Timing.
     *
     * Devuelve nanosegundos o cero si no está disponible.
     */
    private long getServerTimingNanos(
            HttpURLConnection connection
    ) {

        if (connection == null) {
            return 0;
        }

        String header = connection.getHeaderField(
                "Server-Timing"
        );

        if (header == null || header.trim().isEmpty()) {
            return 0;
        }

        String[] entries = header.split(",");

        for (String entry : entries) {

            String value = entry.trim();

            if (!value.toLowerCase(Locale.ROOT)
                    .startsWith("cfreqdur")) {
                continue;
            }

            try {

                String number = null;

                int equals = value.indexOf('=');

                if (equals >= 0) {

                    number = value.substring(
                            equals + 1
                    ).trim();

                } else {

                    int duration = value.indexOf(
                            "dur=",
                            0
                    );

                    if (duration >= 0) {

                        number = value.substring(
                                duration + 4
                        ).trim();
                    }
                }

                if (number == null || number.isEmpty()) {
                    continue;
                }

                int separator = number.indexOf(';');

                if (separator >= 0) {
                    number = number.substring(0, separator);
                }

                double milliseconds = Double.parseDouble(
                        number
                );

                if (milliseconds <= 0
                        || Double.isNaN(milliseconds)
                        || Double.isInfinite(milliseconds)) {
                    return 0;
                }

                return (long) (
                        milliseconds * 1_000_000.0
                );

            } catch (Exception ignored) {

                return 0;
            }
        }

        return 0;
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
                    "El contexto y la salida son obligatorios."
            );
        }

        Context appContext = ctx.getApplicationContext();

        if (appContext == null) {
            appContext = ctx;
        }

        if (cancelled(out)) {
            return;
        }

        String mode = get(in, "mode");

        if (!"Solo descarga".equals(mode)
                && !"Solo subida".equals(mode)
                && !"Solo latencia".equals(mode)) {

            mode = "Completa";
        }

        int durationSeconds = getInt(
                in,
                "dur",
                8,
                3,
                30
        );

        ConnectivityManager cm =
                (ConnectivityManager)
                        appContext.getSystemService(
                                Context.CONNECTIVITY_SERVICE
                        );

        if (cm == null) {
            out.println(
                    "No se pudo acceder al servicio de conectividad."
            );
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

        if (!capabilities.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_VALIDATED
        )) {

            out.println(
                    "Aviso: Android no ha confirmado todavía "
                            + "el acceso efectivo a Internet."
            );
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

        if ("WiFi".equals(type)) {

            try {

                WifiManager wm = (WifiManager)
                        appContext.getSystemService(
                                Context.WIFI_SERVICE
                        );

                WifiInfo info = wm == null
                        ? null
                        : wm.getConnectionInfo();

                if (info != null) {

                    out.println(
                            "Enlace WiFi: "
                                    + info.getLinkSpeed()
                                    + " Mbps (velocidad negociada "
                                    + "con el router) · señal "
                                    + info.getRssi()
                                    + " dBm"
                    );
                }

            } catch (SecurityException e) {

                out.println(
                        "No se pudo consultar la información "
                                + "del enlace WiFi."
                );
            }
        }

        out.println("");

        out.println(
                "Transferencias HTTP: utilizan el proxy "
                        + "de Redes si corresponde."
        );

        out.println(
                "Latencia TCP: conexión directa, sin proxy."
        );

        out.println("");

        if (cancelled(out)) {
            return;
        }

        boolean downloadOnly =
                "Solo descarga".equals(mode);

        boolean uploadOnly =
                "Solo subida".equals(mode);

        boolean latencyOnly =
                "Solo latencia".equals(mode);

        if (!downloadOnly && !uploadOnly || latencyOnly) {

            latency(out);
        }

        if (cancelled(out) || latencyOnly) {
            return;
        }

        if ("Completa".equals(mode) || downloadOnly) {

            download(
                    appContext,
                    out,
                    durationSeconds
            );
        }

        if (cancelled(out)) {
            return;
        }

        if ("Completa".equals(mode) || uploadOnly) {

            upload(
                    appContext,
                    out,
                    durationSeconds
            );
        }
    }

    /**
     * Mide el establecimiento de conexión TCP.
     */
    private void latency(Output out) throws Exception {

        out.println(
                "── Latencia TCP directa "
                        + "(speed.cloudflare.com:443) ──"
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

            if (cancelled(out)) {
                return;
            }

            out.println(
                    "No se pudo resolver el servidor de latencia."
            );

            return;
        }

        List<Long> times = new ArrayList<>();

        for (int i = 0; i < 6 && !cancelled(out); i++) {

            long start = System.nanoTime();

            try (Socket socket = new Socket()) {

                socket.connect(
                        new InetSocketAddress(address, 443),
                        2000
                );

                long elapsed =
                        TimeUnit.NANOSECONDS.toMillis(
                                System.nanoTime() - start
                        );

                times.add(elapsed);

                out.println(
                        "  #" + (i + 1)
                                + ": " + elapsed + " ms"
                );

            } catch (SocketTimeoutException e) {

                if (cancelled(out)) {
                    return;
                }

                out.println(
                        "  #" + (i + 1) + ": tiempo agotado"
                );

            } catch (Exception e) {

                if (cancelled(out)) {
                    return;
                }

                out.println(
                        "  #" + (i + 1) + ": sin respuesta"
                );
            }

            if (!cancelled(out)) {
                Thread.sleep(150);
            }
        }

        if (times.isEmpty()) {

            out.println(
                    "No se pudo medir la latencia TCP."
            );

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
                        "TCP: mín %d · promedio %.1f · "
                                + "máx %d ms · variación %d ms",
                        min,
                        sum / (double) times.size(),
                        max,
                        max - min
                )
        );

        out.println("");
    }

    /**
     * Descarga con límite máximo de 32 MB.
     */
    private void download(
            Context context,
            Output out,
            int durationSeconds
    ) throws Exception {

        out.println(
                "── Descarga (" + durationSeconds
                        + " s; máximo 32 MB) ──"
        );

        final long start = System.nanoTime();

        final long deadline = start
                + TimeUnit.SECONDS.toNanos(durationSeconds);

        byte[] buffer = new byte[BUFFER_SIZE];

        long totalBytes = 0;
        long effectiveNanos = 0;
        long endToEndNanos = 0;

        long lastReportTime = start;
        long lastReportBytes = 0;

        boolean failed = false;
        boolean usedServerTiming = false;

        while (!cancelled(out)
                && beforeDeadline(deadline)
                && totalBytes < MAX_DOWNLOAD_BYTES) {

            long remainingTotal =
                    MAX_DOWNLOAD_BYTES - totalBytes;

            int requestBytes = (int) Math.min(
                    DOWNLOAD_REQUEST_BYTES,
                    remainingTotal
            );

            HttpURLConnection connection = null;

            long requestStart = System.nanoTime();
            long requestBytesRead = 0;
            long serverNanos = 0;

            boolean responseReceived = false;

            try {

                URL url = new URL(DOWN + requestBytes);

                Proxy proxy = getConnectionProxy(
                        context,
                        url
                );

                out.println(
                        "Conexión de descarga: "
                                + describeProxy(proxy)
                );

                connection = (HttpURLConnection)
                        url.openConnection(proxy);

                connection.setConnectTimeout(
                        remainingTimeout(deadline)
                );

                connection.setReadTimeout(
                        remainingTimeout(deadline)
                );

                connection.setRequestMethod("GET");

                connection.setUseCaches(false);

                connection.setInstanceFollowRedirects(true);

                connection.setRequestProperty(
                        "Accept-Encoding",
                        "identity"
                );

                connection.setRequestProperty(
                        "User-Agent",
                        "CertWatch/2.0"
                );

                if (cancelled(out) || !beforeDeadline(deadline)) {
                    break;
                }

                connection.setConnectTimeout(
                        remainingTimeout(deadline)
                );

                connection.setReadTimeout(
                        remainingTimeout(deadline)
                );

                int response = connection.getResponseCode();

                if (response < 200 || response >= 300) {

                    throw new Exception(
                            "El servidor de descarga respondió HTTP "
                                    + response + "."
                    );
                }

                responseReceived = true;

                serverNanos = getServerTimingNanos(
                        connection
                );

                try (InputStream input =
                             connection.getInputStream()) {

                    int count;

                    while (!cancelled(out)
                            && beforeDeadline(deadline)
                            && totalBytes < MAX_DOWNLOAD_BYTES) {

                        connection.setReadTimeout(
                                remainingTimeout(deadline)
                        );

                        int allowed = (int) Math.min(
                                buffer.length,
                                MAX_DOWNLOAD_BYTES - totalBytes
                        );

                        count = input.read(
                                buffer,
                                0,
                                allowed
                        );

                        if (count == -1) {
                            break;
                        }

                        if (count > 0) {

                            totalBytes += count;
                            requestBytesRead += count;

                            long now = System.nanoTime();

                            if (now - lastReportTime
                                    >= TimeUnit.SECONDS.toNanos(1)) {

                                printIntervalSpeed(
                                        out,
                                        totalBytes - lastReportBytes,
                                        now - lastReportTime
                                );

                                lastReportBytes = totalBytes;
                                lastReportTime = now;
                            }
                        }
                    }
                }

            } catch (SocketTimeoutException e) {

                if (!cancelled(out)
                        && beforeDeadline(deadline)) {

                    failed = true;

                    out.println(
                            "Tiempo de espera agotado durante "
                                    + "la descarga."
                    );
                }

                break;

            } catch (Exception e) {

                if (cancelled(out)) {
                    break;
                }

                if (!beforeDeadline(deadline)) {
                    break;
                }

                failed = true;

                out.println(
                        "La conexión de descarga se interrumpió: "
                                + cleanMessage(e.getMessage())
                );

                break;

            } finally {

                long requestElapsed =
                        System.nanoTime() - requestStart;

                if (responseReceived && requestBytesRead > 0) {

                    endToEndNanos += requestElapsed;

                    if (serverNanos > 0
                            && requestElapsed > serverNanos) {

                        effectiveNanos +=
                                requestElapsed - serverNanos;

                        usedServerTiming = true;

                    } else {

                        effectiveNanos += requestElapsed;
                    }
                }

                if (connection != null) {
                    connection.disconnect();
                }
            }
        }

        long finish = System.nanoTime();

        printFinalSpeed(
                out,
                totalBytes,
                effectiveNanos,
                "Descarga",
                usedServerTiming
                        ? "tiempo de transferencia ajustado "
                        + "con Server-Timing"
                        : "tiempo total de las solicitudes"
        );

        if (cancelled(out)) {

            out.println("Descarga cancelada.");

        } else if (totalBytes >= MAX_DOWNLOAD_BYTES) {

            out.println(
                    "Se alcanzó el límite de descarga de 32 MB."
            );

        } else if (failed && totalBytes == 0) {

            out.println(
                    "No se pudieron descargar datos."
            );

        } else if (!beforeDeadline(deadline)) {

            out.println(
                    "Finalizó el tiempo de descarga configurado."
            );
        }

        if (totalBytes > 0 && finish > start) {

            out.println(
                    "Tiempo total transcurrido: "
                            + String.format(
                                    Locale.ROOT,
                                    "%.2f s",
                                    (finish - start) / 1_000_000_000.0
                            )
            );
        }

        out.println("");
    }

    /**
     * Subida con límite máximo de 8 MB.
     */
    private void upload(
            Context context,
            Output out,
            int durationSeconds
    ) throws Exception {

        out.println(
                "── Subida (" + durationSeconds
                        + " s; máximo 8 MB) ──"
        );

        final long start = System.nanoTime();

        final long deadline = start
                + TimeUnit.SECONDS.toNanos(durationSeconds);

        HttpURLConnection connection = null;

        long totalBytes = 0;
        long localWriteNanos = 0;
        long serverNanos = 0;

        boolean failed = false;
        boolean serverConfirmed = false;

        byte[] chunk = new byte[UPLOAD_BUFFER_SIZE];

        new Random().nextBytes(chunk);

        try {

            if (cancelled(out) || !beforeDeadline(deadline)) {
                return;
            }

            URL url = new URL(
                    UP + MAX_UPLOAD_BYTES
            );

            Proxy proxy = getConnectionProxy(
                    context,
                    url
            );

            out.println(
                    "Conexión de subida: "
                            + describeProxy(proxy)
            );

            connection = (HttpURLConnection)
                    url.openConnection(proxy);

            connection.setConnectTimeout(
                    remainingTimeout(deadline)
            );

            connection.setReadTimeout(
                    remainingTimeout(deadline)
            );

            connection.setDoOutput(true);

            connection.setRequestMethod("POST");

            connection.setUseCaches(false);

            connection.setInstanceFollowRedirects(false);

            connection.setChunkedStreamingMode(
                    UPLOAD_BUFFER_SIZE
            );

            connection.setRequestProperty(
                    "User-Agent",
                    "CertWatch/2.0"
            );

            connection.setRequestProperty(
                    "Content-Type",
                    "application/octet-stream"
            );

            long lastReportTime = System.nanoTime();
            long lastReportBytes = 0;

            try (OutputStream output =
                         connection.getOutputStream()) {

                while (!cancelled(out)
                        && beforeDeadline(deadline)
                        && totalBytes < MAX_UPLOAD_BYTES) {

                    int count = (int) Math.min(
                            chunk.length,
                            MAX_UPLOAD_BYTES - totalBytes
                    );

                    long writeStart = System.nanoTime();

                    output.write(
                            chunk,
                            0,
                            count
                    );

                    localWriteNanos +=
                            System.nanoTime() - writeStart;

                    totalBytes += count;

                    long now = System.nanoTime();

                    if (now - lastReportTime
                            >= TimeUnit.SECONDS.toNanos(1)) {

                        printIntervalSpeed(
                                out,
                                totalBytes - lastReportBytes,
                                now - lastReportTime
                        );

                        lastReportBytes = totalBytes;
                        lastReportTime = now;
                    }
                }

                if (!cancelled(out)) {
                    output.flush();
                }
            }

            if (!cancelled(out)) {

                connection.setReadTimeout(
                        READ_TIMEOUT_MS
                );

                int response = connection.getResponseCode();

                serverNanos = getServerTimingNanos(
                        connection
                );

                if (response >= 200 && response < 300) {

                    serverConfirmed = true;

                    out.println(
                            "Servidor confirmó la recepción "
                                    + "de la solicitud: HTTP "
                                    + response + "."
                    );

                } else {

                    failed = true;

                    out.println(
                            "El servidor respondió HTTP "
                                    + response
                                    + " al finalizar la subida."
                    );
                }
            }

        } catch (SocketTimeoutException e) {

            if (!cancelled(out)) {

                failed = true;

                out.println(
                        "Tiempo de espera agotado durante "
                                + "la subida."
                );
            }

        } catch (Exception e) {

            if (!cancelled(out)) {

                failed = true;

                out.println(
                        "La conexión de subida se interrumpió: "
                                + cleanMessage(e.getMessage())
                );
            }

        } finally {

            if (connection != null) {
                connection.disconnect();
            }
        }

        long finish = System.nanoTime();

        long measurementNanos;

        String measurementBasis;

        if (serverConfirmed && serverNanos > 0) {

            measurementNanos = serverNanos;

            measurementBasis =
                    "tiempo de recepción informado por Cloudflare";

        } else {

            measurementNanos = localWriteNanos;

            measurementBasis =
                    "tiempo de escritura local; estimación";
        }

        printFinalSpeed(
                out,
                totalBytes,
                measurementNanos,
                "Subida",
                measurementBasis
        );

        if (cancelled(out)) {

            out.println("Subida cancelada.");

        } else if (totalBytes >= MAX_UPLOAD_BYTES) {

            out.println(
                    "Se alcanzó el límite de subida de 8 MB."
            );

        } else if (failed && totalBytes == 0) {

            out.println(
                    "No se pudieron enviar datos."
            );

        } else if (!beforeDeadline(deadline)) {

            out.println(
                    "Finalizó el tiempo de subida configurado."
            );
        }

        if (totalBytes > 0) {

            out.println(
                    serverConfirmed
                            ? "Recepción HTTP confirmada por el servidor."
                            : "No se obtuvo confirmación HTTP del servidor."
            );
        }

        if (finish > start && totalBytes > 0) {

            out.println(
                    "Tiempo total transcurrido: "
                            + String.format(
                                    Locale.ROOT,
                                    "%.2f s",
                                    (finish - start) / 1_000_000_000.0
                            )
            );
        }

        out.println(
                "(Los bytes escritos localmente no equivalen por sí "
                        + "solos a una confirmación de recepción remota.)"
        );

        out.println("");
    }

    /**
     * Calcula la velocidad de un intervalo.
     */
    private void printIntervalSpeed(
            Output out,
            long bytes,
            long nanos
    ) {

        if (nanos <= 0 || bytes < 0) {
            return;
        }

        double mbps = bytes * 8.0
                / (nanos / 1_000_000_000.0)
                / 1_000_000.0;

        out.println(
                String.format(
                        Locale.ROOT,
                        "  %.1f Mbps",
                        mbps
                )
        );
    }

    /**
     * Calcula la velocidad promedio final.
     */
    private void printFinalSpeed(
            Output out,
            long bytes,
            long nanos,
            String label,
            String basis
    ) {

        if (bytes <= 0) {

            out.println(
                    label + ": no hay datos suficientes "
                            + "para calcular la velocidad."
            );

            return;
        }

        if (nanos <= 0) {

            out.println(
                    label + ": no se pudo calcular "
                            + "el tiempo efectivo."
            );

            return;
        }

        double seconds = nanos / 1_000_000_000.0;

        double average = bytes * 8.0
                / seconds
                / 1_000_000.0;

        out.println(
                String.format(
                        Locale.ROOT,
                        "%s promedio: %.2f Mbps "
                                + "(%.2f MB transferidos)",
                        label,
                        average,
                        bytes / 1048576.0
                )
        );

        out.println(
                "Cálculo: " + basis + "."
        );
    }

    /**
     * Limpia los mensajes de error.
     */
    private String cleanMessage(String message) {

        if (message == null
                || message.trim().isEmpty()) {

            return "error de conexión desconocido";
        }

        return message.trim();
    }
}
