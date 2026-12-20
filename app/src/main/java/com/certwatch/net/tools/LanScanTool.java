package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;

import java.io.BufferedReader;
import java.io.FileReader;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Escáner de red local: descubre equipos activos (ping + sondeo TCP), nombre y puertos comunes. */
public class LanScanTool extends NetTool {
    @Override public String id() { return "lanscan"; }
    @Override public String title() { return "Escáner LAN"; }
    @Override public String shortDesc() { return "Equipos de la red"; }
    @Override public int iconRes() { return R.drawable.ic_lan; }

    @Override public String help() {
        return "Detecta los equipos activos de su red local. Déjelo vacío para usar la red WiFi actual o indique un rango "
                + "(ej: 192.168.0.0/24). Máximo 1022 equipos. En Android 10+ la dirección MAC suele no estar disponible.";
    }

    @Override public List<Field> fields() {
        List<Field> f = new ArrayList<>();
        f.add(Field.text("range", "Rango CIDR (vacío = automático)", ""));
        f.add(Field.number("timeout", "Timeout de sondeo TCP (ms)", "400"));
        return f;
    }

    private static long[] detect() throws Exception {
        long bestIp = 0;
        int bestPrefix = 24, bestScore = -1;
        for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!ni.isUp() || ni.isLoopback()) continue;
            String n = ni.getName().toLowerCase(Locale.ROOT);
            for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                InetAddress a = ia.getAddress();
                if (!(a instanceof Inet4Address) || !a.isSiteLocalAddress()) continue;
                int score = n.startsWith("wlan") ? 3 : n.startsWith("eth") ? 2 : 1;
                if (score > bestScore) {
                    bestScore = score;
                    bestIp = NetUtil.ipv4ToLong(a.getHostAddress());
                    bestPrefix = ia.getNetworkPrefixLength();
                }
            }
        }
        if (bestScore < 0) throw new IllegalStateException("No se encontró una red local. Conéctese a una red WiFi o indique un rango.");
        return new long[]{bestIp, bestPrefix};
    }

    @Override
    public void run(Context ctx, Map<String, String> in, Output out) throws Exception {
        final int timeout = getInt(in, "timeout", 400, 100, 3000);
        long ip, own = -1;
        int prefix;
        String range = get(in, "range");
        if (range.isEmpty()) {
            long[] d = detect();
            ip = d[0];
            own = d[0];
            prefix = (int) d[1];
        } else {
            String[] p = range.split("/");
            if (!NetUtil.isIpv4(p[0])) throw new IllegalArgumentException("Rango no válido (use CIDR IPv4, ej: 192.168.1.0/24)");
            ip = NetUtil.ipv4ToLong(p[0]);
            prefix = p.length > 1 ? Integer.parseInt(p[1]) : 24;
            if (prefix < 0 || prefix > 32) throw new IllegalArgumentException("Prefijo no válido");
        }
        if (prefix < 22) {
            out.println("(Red /" + prefix + " demasiado grande: se limita a /22 alrededor de la IP indicada)");
            prefix = 22;
        }
        long mask = prefix == 0 ? 0 : (0xFFFFFFFFL << (32 - prefix)) & 0xFFFFFFFFL;
        long net = ip & mask;
        long bc = net | (~mask & 0xFFFFFFFFL);
        long first = prefix >= 31 ? net : net + 1;
        long last = prefix >= 31 ? bc : bc - 1;
        final int total = (int) (last - first + 1);
        out.println("Red: " + NetUtil.longToIpv4(net) + "/" + prefix + "  (" + total + " direcciones)"
                + (own >= 0 ? " · este dispositivo: " + NetUtil.longToIpv4(own) : ""));
        out.println("Escaneando…\n");

        final Map<String, String> hosts = new ConcurrentHashMap<>();
        final AtomicInteger done = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(48);
        for (long a = first; a <= last; a++) {
            final String addr = NetUtil.longToIpv4(a);
            pool.execute(() -> {
                try {
                    if (out.isCancelled()) return;
                    if (Probe.alive(addr, timeout)) {
                        String name = "-";
                        try {
                            String cn = InetAddress.getByName(addr).getCanonicalHostName();
                            if (cn != null && !cn.equals(addr)) name = cn;
                        } catch (Exception ignored) {}
                        List<Integer> open = new ArrayList<>();
                        try {
                            InetAddress ia = InetAddress.getByName(addr);
                            for (int p : new int[]{22, 53, 80, 139, 443, 445, 554, 8080, 9100}) {
                                if (Probe.tcp(ia, p, Math.min(timeout, 300), null) == Probe.OPEN) open.add(p);
                            }
                        } catch (Exception ignored) {}
                        hosts.put(addr, name + "|" + open);
                    }
                } finally {
                    done.incrementAndGet();
                }
            });
        }
        pool.shutdown();
        int lastPct = 0;
        while (!pool.awaitTermination(400, TimeUnit.MILLISECONDS)) {
            if (out.isCancelled()) { pool.shutdownNow(); break; }
            int pct = done.get() * 100 / Math.max(1, total);
            if (pct >= lastPct + 25) { lastPct = pct / 25 * 25; out.println("  … " + pct + "%"); }
        }

        Map<String, String> arp = readArp();
        List<String> ips = new ArrayList<>(hosts.keySet());
        Collections.sort(ips, (x, y) -> Long.compare(NetUtil.ipv4ToLong(x), NetUtil.ipv4ToLong(y)));
        out.println("");
        out.println("═══ Equipos activos: " + ips.size() + " ═══");
        for (String h : ips) {
            String[] v = hosts.get(h).split("\\|", 2);
            String mac = arp.containsKey(h) ? arp.get(h) : "-";
            boolean me = own >= 0 && NetUtil.longToIpv4(own).equals(h);
            out.println(String.format(Locale.ROOT, "%-15s %-17s %s%s", h, mac, v[0], me ? "  (este dispositivo)" : ""));
            if (!v[1].equals("[]")) {
                StringBuilder s = new StringBuilder("    puertos: ");
                for (String pp : v[1].replace("[", "").replace("]", "").split(",\\s*")) {
                    if (pp.isEmpty()) continue;
                    s.append(pp).append('(').append(Services.name(Integer.parseInt(pp))).append(") ");
                }
                out.println(s.toString());
            }
        }
        if (ips.isEmpty()) out.println("No se detectaron equipos (la red puede bloquear ping y los puertos comunes).");
        if (arp.isEmpty()) out.println("\nNota: Android no permite leer la tabla ARP en esta versión, por eso no se muestran MAC.");
    }

    private static Map<String, String> readArp() {
        Map<String, String> m = new HashMap<>();
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/net/arp"))) {
            br.readLine();
            String l;
            while ((l = br.readLine()) != null) {
                String[] p = l.trim().split("\\s+");
                if (p.length >= 4 && !p[3].equals("00:00:00:00:00:00")) m.put(p[0], p[3]);
            }
        } catch (Exception ignored) {
        }
        return m;
    }
}
