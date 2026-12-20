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

/** Analizador WiFi: conexión actual, redes cercanas, canales y recomendación de canal. */
public class WifiTool extends NetTool {
    @Override public String id() { return "wifi"; }
    @Override public String title() { return "Analizador WiFi"; }
    @Override public String shortDesc() { return "Redes, señal y canales"; }
    @Override public int iconRes() { return R.drawable.ic_wifi; }

    @Override public String help() {
        return "Muestra la conexión actual y escanea las redes cercanas (señal, canal, banda, seguridad). "
                + "Android exige el permiso de ubicación y tener la ubicación activada para ver los nombres de red. "
                + "Android limita los escaneos a unos 4 cada 2 minutos.";
    }

    @Override public List<Field> fields() { return new ArrayList<>(); }

    @Override public String[] permissions() {
        if (Build.VERSION.SDK_INT >= 33) {
            return new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.NEARBY_WIFI_DEVICES};
        }
        return new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
    }

    static int channelOf(int f) {
        if (f == 2484) return 14;
        if (f >= 2412 && f <= 2472) return (f - 2407) / 5;
        if (f >= 5000 && f < 5950) return (f - 5000) / 5;
        if (f >= 5955 && f <= 7115) return (f - 5950) / 5;
        return -1;
    }

    static String band(int f) {
        if (f < 3000) return "2.4 GHz";
        if (f < 5900) return "5 GHz";
        return "6 GHz";
    }

    static String security(String cap) {
        if (cap == null) return "?";
        String c = cap.toUpperCase(Locale.ROOT);
        if (c.contains("SAE")) return c.contains("PSK") ? "WPA2/WPA3" : "WPA3";
        if (c.contains("OWE")) return "OWE (cifrada abierta)";
        if (c.contains("WPA2") || c.contains("RSN")) return c.contains("WPA-") ? "WPA/WPA2" : "WPA2";
        if (c.contains("WPA")) return "WPA";
        if (c.contains("WEP")) return "WEP (insegura)";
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
        int pct = Math.max(0, Math.min(100, 2 * (dbm + 100)));
        int n = pct / 10;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 10; i++) sb.append(i < n ? '█' : '░');
        return sb + " " + pct + "%";
    }

    static String ip(int v) {
        return (v & 255) + "." + ((v >> 8) & 255) + "." + ((v >> 16) & 255) + "." + ((v >> 24) & 255);
    }

    @SuppressWarnings("deprecation")
    @Override
    public void run(Context ctx, Map<String, String> in, Output out) throws Exception {
        final WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm == null) throw new IllegalStateException("Este dispositivo no tiene WiFi");
        if (!wm.isWifiEnabled()) {
            out.println("El WiFi está desactivado. Actívelo para analizar las redes.");
            return;
        }

        WifiInfo wi = wm.getConnectionInfo();
        out.println("═══ Conexión actual ═══");
        if (wi != null && wi.getNetworkId() != -1) {
            String ssid = String.valueOf(wi.getSSID()).replace("\"", "");
            if (ssid.contains("unknown ssid")) ssid = "(oculto: active la ubicación y conceda el permiso)";
            out.println("SSID:        " + ssid);
            out.println("BSSID:       " + wi.getBSSID());
            out.println("Señal:       " + wi.getRssi() + " dBm  " + bar(wi.getRssi()) + "  (" + quality(wi.getRssi()) + ")");
            out.println("Velocidad:   enlace " + wi.getLinkSpeed() + " Mbps");
            int f = wi.getFrequency();
            if (f > 0) out.println("Frecuencia:  " + f + " MHz · " + band(f) + " · canal " + channelOf(f));
            DhcpInfo d = wm.getDhcpInfo();
            if (d != null) {
                out.println("IP:          " + ip(d.ipAddress));
                out.println("Máscara:     " + ip(d.netmask));
                out.println("Puerta enl.: " + ip(d.gateway));
                out.println("DNS:         " + ip(d.dns1) + (d.dns2 != 0 ? ", " + ip(d.dns2) : ""));
                out.println("DHCP:        " + ip(d.serverAddress));
            }
        } else {
            out.println("No está conectado a ninguna red WiFi.");
        }

        out.println("");
        out.println("Escaneando redes cercanas…");
        final CountDownLatch latch = new CountDownLatch(1);
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { latch.countDown(); }
        };
        ContextCompat.registerReceiver(ctx.getApplicationContext(), r,
                new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION), ContextCompat.RECEIVER_EXPORTED);
        boolean started;
        try {
            started = wm.startScan();
            if (started) latch.await(7, TimeUnit.SECONDS);
        } finally {
            try { ctx.getApplicationContext().unregisterReceiver(r); } catch (Exception ignored) {}
        }
        if (!started) out.println("(Android limitó el escaneo; se muestran los últimos resultados disponibles)");

        List<ScanResult> list;
        try {
            list = new ArrayList<>(wm.getScanResults());
        } catch (SecurityException e) {
            out.println("Falta el permiso de ubicación para leer las redes.");
            return;
        }
        if (list.isEmpty()) {
            out.println("No se encontraron redes. Verifique que la ubicación del teléfono esté activada.");
            return;
        }
        Collections.sort(list, new Comparator<ScanResult>() {
            @Override public int compare(ScanResult a, ScanResult b) { return Integer.compare(b.level, a.level); }
        });

        out.println("");
        out.println("═══ Redes encontradas: " + list.size() + " ═══");
        int[] c24 = new int[15];
        for (ScanResult s : list) {
            int ch = channelOf(s.frequency);
            String name = (s.SSID == null || s.SSID.isEmpty()) ? "(red oculta)" : s.SSID;
            String width = "";
            if (Build.VERSION.SDK_INT >= 23) {
                switch (s.channelWidth) {
                    case ScanResult.CHANNEL_WIDTH_20MHZ: width = "20"; break;
                    case ScanResult.CHANNEL_WIDTH_40MHZ: width = "40"; break;
                    case ScanResult.CHANNEL_WIDTH_80MHZ: width = "80"; break;
                    case ScanResult.CHANNEL_WIDTH_160MHZ: width = "160"; break;
                    case ScanResult.CHANNEL_WIDTH_80MHZ_PLUS_MHZ: width = "80+80"; break;
                    default: break;
                }
            }
            out.println(name);
            out.println("  " + s.BSSID + " · " + s.level + " dBm " + bar(s.level));
            out.println("  " + band(s.frequency) + " · canal " + ch + " (" + s.frequency + " MHz"
                    + (width.isEmpty() ? "" : ", ancho " + width + " MHz") + ") · " + security(s.capabilities));
            if (s.frequency < 3000 && ch >= 1 && ch <= 14) c24[ch]++;
        }

        out.println("");
        out.println("═══ Ocupación de canales 2.4 GHz ═══");
        for (int ch = 1; ch <= 13; ch++) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < c24[ch]; i++) sb.append('█');
            out.println(String.format(Locale.ROOT, "Canal %2d: %-12s %d", ch, sb, c24[ch]));
        }
        int best = 1, bestScore = Integer.MAX_VALUE;
        for (int ch : new int[]{1, 6, 11}) {
            int score = 0;
            for (int o = 1; o <= 13; o++) if (Math.abs(o - ch) <= 4) score += c24[o];
            if (score < bestScore) { bestScore = score; best = ch; }
        }
        out.println("Canal recomendado (2.4 GHz): " + best + "  (interferencia estimada: " + bestScore + " redes)");
        out.println("Consejo: use 5 GHz si su router y dispositivos lo permiten; tiene más canales y menos congestión.");
    }
}
