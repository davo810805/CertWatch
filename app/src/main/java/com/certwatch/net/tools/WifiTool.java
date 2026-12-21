
package com.certwatch.net.tools;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.DhcpInfo;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;

import androidx.core.content.ContextCompat;

import com.certwatch.net.R;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Analizador WiFi:
 * conexión actual, redes cercanas, canales y recomendación de canal.
 */
public class WifiTool extends NetTool {

    @Override
    public String id() {
        return "wifi";
    }

    @Override
    public String title() {
        return "Analizador WiFi";
    }

    @Override
    public String shortDesc() {
        return "Redes, señal y canales";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_wifi;
    }

    @Override
    public String help() {
        return "Muestra la conexión actual y escanea las redes cercanas "
                + "(señal, canal, banda y seguridad). "
                + "Android exige permisos de ubicación para consultar "
                + "los resultados del escaneo y puede requerir que la "
                + "ubicación del teléfono esté activada. "
                + "Android limita los escaneos aproximadamente a "
                + "4 cada 2 minutos.";
    }

    @Override
    public List<Field> fields() {
        return new ArrayList<>();
    }

    @Override
    public String[] permissions() {
        if (Build.VERSION.SDK_INT >= 33) {
            return new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.NEARBY_WIFI_DEVICES
            };
        }

        return new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION
        };
    }

    static int channelOf(int frequency) {

        if (frequency == 2484) {
            return 14;
        }

        if (frequency >= 2412 && frequency <= 2472) {
            return (frequency - 2407) / 5;
        }

        if (frequency >= 5000 && frequency < 5950) {
            return (frequency - 5000) / 5;
        }

        if (frequency >= 5955 && frequency <= 7115) {
            return (frequency - 5950) / 5;
        }

        return -1;
    }

    static String band(int frequency) {

        if (frequency >= 2400 && frequency < 2500) {
            return "2.4 GHz";
        }

        if (frequency >= 5000 && frequency < 5950) {
            return "5 GHz";
        }

        if (frequency >= 5955 && frequency <= 7115) {
            return "6 GHz";
        }

        return "Desconocida";
    }

    static String security(String capabilities) {

        if (capabilities == null) {
            return "?";
        }

        String c = capabilities.toUpperCase(Locale.ROOT);

        if (c.contains("SAE")) {
            return c.contains("PSK") ? "WPA2/WPA3" : "WPA3";
        }

        if (c.contains("OWE")) {
            return "OWE (cifrada abierta)";
        }

        if (c.contains("WPA2") || c.contains("RSN")) {
            return c.contains("WPA-") ? "WPA/WPA2" : "WPA2";
        }

        if (c.contains("WPA")) {
            return "WPA";
        }

        if (c.contains("WEP")) {
            return "WEP (insegura)";
        }

        return "Abierta";
    }

    static String quality(int dbm) {

        if (dbm >= -50) return "Excelente";
        if (dbm >= -60) return "Muy buena";
        if (dbm >= -70) return "Buena";
        if (dbm >= -80) return "Regular";

        return "Débil";
    }

    static String bar(int dbm) {

        int percentage = Math.max(
                0,
                Math.min(100, 2 * (dbm + 100))
        );

        int filled = percentage / 10;

        StringBuilder sb = new StringBuilder();

        for (int i = 0; i < 10; i++) {
            sb.append(i < filled ? '█' : '░');
        }

        return sb + " " + percentage + "%";
    }

    static String ip(int value) {

        return (value & 255)
                + "." + ((value >> 8) & 255)
                + "." + ((value >> 16) & 255)
                + "." + ((value >> 24) & 255);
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

        if (cancelled(out)) {
            return;
        }

        final WifiManager wm = (WifiManager)
                appContext.getSystemService(Context.WIFI_SERVICE);

        if (wm == null) {
            throw new IllegalStateException(
                    "Este dispositivo no tiene servicio WiFi"
            );
        }

        try {
            if (!wm.isWifiEnabled()) {
                out.println(
                        "El WiFi está desactivado. Actívelo para analizar las redes."
                );
                return;
            }
        } catch (SecurityException e) {
            out.println(
                    "No hay permisos suficientes para consultar el estado WiFi."
            );
            return;
        }

        if (cancelled(out)) {
            return;
        }

        // Información de la conexión actual.

        out.println("═══ Conexión actual ═══");

        WifiInfo wifiInfo;

        try {
            wifiInfo = wm.getConnectionInfo();
        } catch (SecurityException e) {
            out.println(
                    "No se pudo consultar la conexión actual por falta de permisos."
            );
            wifiInfo = null;
        }

        if (wifiInfo != null && wifiInfo.getNetworkId() != -1) {

            try {
                String ssid = wifiInfo.getSSID();

                if (ssid == null || ssid.contains("unknown ssid")) {
                    ssid = "(oculto: compruebe los permisos y la ubicación)";
                } else {
                    ssid = ssid.replace("\"", "");
                }

                out.println("SSID:        " + ssid);
                out.println("BSSID:       " + wifiInfo.getBSSID());

                int rssi = wifiInfo.getRssi();

                if (rssi <= -100 || rssi > 0) {
                    out.println("Señal:       No disponible");
                } else {
                    out.println(
                            "Señal:       " + rssi + " dBm  "
                                    + bar(rssi) + "  (" + quality(rssi) + ")"
                    );
                }

                out.println(
                        "Velocidad:   enlace "
                                + wifiInfo.getLinkSpeed() + " Mbps"
                );

                int frequency = wifiInfo.getFrequency();

                if (frequency > 0) {
                    out.println(
                            "Frecuencia:  " + frequency + " MHz · "
                                    + band(frequency) + " · canal "
                                    + channelOf(frequency)
                    );
                }

            } catch (SecurityException e) {
                out.println(
                        "Parte de la información de conexión está protegida por Android."
                );
            }

            try {
                DhcpInfo dhcp = wm.getDhcpInfo();

                if (dhcp != null) {
                    out.println("IP:          " + ip(dhcp.ipAddress));
                    out.println("Máscara:     " + ip(dhcp.netmask));
                    out.println("Puerta enl.: " + ip(dhcp.gateway));

                    out.println(
                            "DNS:         " + ip(dhcp.dns1)
                                    + (dhcp.dns2 != 0
                                    ? ", " + ip(dhcp.dns2)
                                    : "")
                    );

                    out.println("DHCP:        " + ip(dhcp.serverAddress));
                }

            } catch (SecurityException e) {
                out.println(
                        "No se pudo consultar la información DHCP."
                );
            }

        } else {
            out.println("No está conectado a ninguna red WiFi.");
        }

        if (cancelled(out)) {
            return;
        }

        // Escaneo de redes cercanas.

        out.println("");
        out.println("Escaneando redes cercanas…");

        final CountDownLatch latch = new CountDownLatch(1);
        final boolean[] resultsUpdated = {false};

        final BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent != null
                        && WifiManager.SCAN_RESULTS_AVAILABLE_ACTION
                        .equals(intent.getAction())) {

                    resultsUpdated[0] = intent.getBooleanExtra(
                            WifiManager.EXTRA_RESULTS_UPDATED,
                            false
                    );

                    latch.countDown();
                }
            }
        };

        boolean registered = false;
        boolean started = false;
        boolean scanNotificationReceived = false;

        try {
            IntentFilter filter = new IntentFilter(
                    WifiManager.SCAN_RESULTS_AVAILABLE_ACTION
            );

            ContextCompat.registerReceiver(
                    appContext,
                    receiver,
                    filter,
                    ContextCompat.RECEIVER_EXPORTED
            );

            registered = true;

            if (cancelled(out)) {
                return;
            }

            started = wm.startScan();

            if (started) {
                long deadline = System.nanoTime()
                        + TimeUnit.SECONDS.toNanos(7);

                while (!cancelled(out)) {

                    long remaining = deadline - System.nanoTime();

                    if (remaining <= 0) {
                        break;
                    }

                    if (latch.await(
                            Math.min(
                                    remaining,
                                    TimeUnit.MILLISECONDS.toNanos(250)
                            ),
                            TimeUnit.NANOSECONDS
                    )) {
                        scanNotificationReceived = true;
                        break;
                    }
                }
            }

        } catch (SecurityException e) {
            out.println(
                    "No hay permisos suficientes para iniciar el escaneo WiFi."
            );
            return;

        } finally {
            if (registered) {
                try {
                    appContext.unregisterReceiver(receiver);
                } catch (IllegalArgumentException ignored) {
                    // El receptor ya fue desregistrado.
                }
            }
        }

        if (cancelled(out)) {
            out.println("Escaneo cancelado.");
            return;
        }

        boolean freshResults = started
                && scanNotificationReceived
                && resultsUpdated[0];

        if (!freshResults) {
            if (!started) {
                out.println(
                        "(Android limitó el escaneo. Se consultarán los últimos resultados almacenados.)"
                );
            } else if (!scanNotificationReceived) {
                out.println(
                        "(No llegó la confirmación del escaneo en 7 segundos. "
                                + "Los resultados podrían ser anteriores.)"
                );
            } else {
                out.println(
                        "(Android no actualizó los resultados. "
                                + "Se mostrarán los últimos datos almacenados.)"
                );
            }
        } else {
            out.println("(Resultados actualizados por el último escaneo.)");
        }

        // Recuperación de resultados.

        List<ScanResult> networks;

        try {
            networks = new ArrayList<>(wm.getScanResults());

        } catch (SecurityException e) {
            out.println(
                    "Falta el permiso de ubicación para leer las redes WiFi."
            );
            return;
        }

        if (cancelled(out)) {
            return;
        }

        if (networks.isEmpty()) {
            out.println(
                    "No se encontraron redes. Compruebe que la ubicación "
                            + "del teléfono esté activada y que tenga permisos."
            );
            return;
        }

        // Ordenar por intensidad de señal.

        Collections.sort(
                networks,
                new Comparator<ScanResult>() {
                    @Override
                    public int compare(ScanResult a, ScanResult b) {
                        return Integer.compare(b.level, a.level);
                    }
                }
        );

        out.println("");
        out.println("═══ Redes encontradas: " + networks.size() + " ═══");

        int[] channels24 = new int[15];

        for (ScanResult scan : networks) {

            if (cancelled(out)) {
                out.println("Escaneo cancelado.");
                return;
            }

            int channel = channelOf(scan.frequency);

            String name = (scan.SSID == null || scan.SSID.isEmpty())
                    ? "(red oculta)"
                    : scan.SSID;

            String width = "";

            if (Build.VERSION.SDK_INT >= 23) {
                switch (scan.channelWidth) {

                    case ScanResult.CHANNEL_WIDTH_20MHZ:
                        width = "20";
                        break;

                    case ScanResult.CHANNEL_WIDTH_40MHZ:
                        width = "40";
                        break;

                    case ScanResult.CHANNEL_WIDTH_80MHZ:
                        width = "80";
                        break;

                    case ScanResult.CHANNEL_WIDTH_160MHZ:
                        width = "160";
                        break;

                    case ScanResult.CHANNEL_WIDTH_80MHZ_PLUS_MHZ:
                        width = "80+80";
                        break;

                    default:
                        break;
                }
            }

            out.println(name);

            out.println(
                    "  " + scan.BSSID + " · "
                            + scan.level + " dBm "
                            + bar(scan.level)
            );

            out.println(
                    "  " + band(scan.frequency)
                            + " · canal " + channel
                            + " (" + scan.frequency + " MHz"
                            + (width.isEmpty()
                            ? ""
                            : ", ancho " + width + " MHz")
                            + ") · " + security(scan.capabilities)
            );

            if (scan.frequency >= 2400
                    && scan.frequency < 2500
                    && channel >= 1
                    && channel <= 14) {

                channels24[channel]++;
            }
        }

        if (cancelled(out)) {
            return;
        }

        // Ocupación de canales de 2.4 GHz.

        out.println("");
        out.println("═══ Ocupación de canales 2.4 GHz ═══");

        for (int channel = 1; channel <= 13; channel++) {

            StringBuilder sb = new StringBuilder();

            for (int i = 0; i < channels24[channel]; i++) {
                sb.append('█');
            }

            out.println(
                    String.format(
                            Locale.ROOT,
                            "Canal %2d: %-12s %d",
                            channel,
                            sb,
                            channels24[channel]
                    )
            );
        }

        // Recomendación aproximada de canal.

        int best = 1;
        int bestScore = Integer.MAX_VALUE;

        for (int channel : new int[]{1, 6, 11}) {

            int score = 0;

            for (int other = 1; other <= 13; other++) {
                if (Math.abs(other - channel) <= 4) {
                    score += channels24[other];
                }
            }

            if (score < bestScore) {
                bestScore = score;
                best = channel;
            }
        }

        out.println(
                "Canal recomendado (2.4 GHz): "
                        + best
                        + " (interferencia estimada: "
                        + bestScore + " redes)"
        );

        out.println(
                "Consejo: use 5 GHz si su router y dispositivos lo permiten; "
                        + "puede ofrecer más canales y menor congestión."
        );

        out.println(
                "Nota: la recomendación cuenta redes detectadas; "
                        + "no mide directamente la interferencia ni el tráfico."
        );
    }
}
