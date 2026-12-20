package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Traceroute sin root: envía pings con TTL creciente y lee el router que responde "TTL exceeded". */
public class TracerouteTool extends NetTool {
    @Override public String id() { return "traceroute"; }
    @Override public String title() { return "Traceroute"; }
    @Override public String shortDesc() { return "Ruta salto a salto"; }
    @Override public int iconRes() { return R.drawable.ic_route; }

    @Override public String help() {
        return "Muestra los routers por los que pasa el tráfico hasta el destino. Usa ping con TTL creciente; "
                + "los tiempos incluyen un pequeño retraso del sistema (marcados con ~). Algunos routers no responden (* * *).";
    }

    @Override public List<Field> fields() {
        List<Field> f = new ArrayList<>();
        f.add(Field.text("host", "Host o IP", "google.com"));
        f.add(Field.number("hops", "Saltos máximos (1-40)", "30"));
        f.add(Field.spinner("resolve", "Resolver nombres de los saltos", "No", "Sí"));
        return f;
    }

    @Override
    public void run(Context ctx, Map<String, String> in, Output out) throws Exception {
        String host = NetUtil.hostOf(get(in, "host"));
        if (host.isEmpty()) throw new IllegalArgumentException("Ingrese un host o IP");
        int max = getInt(in, "hops", 30, 1, 40);
        boolean resolve = get(in, "resolve").startsWith("S");
        InetAddress dest = InetAddress.getByName(host);
        String ip = dest.getHostAddress();
        boolean v6 = dest instanceof Inet6Address;
        Pattern from = Pattern.compile("[Ff]rom\\s+(" + (v6 ? "[0-9a-fA-F:]+" : "[0-9.]+") + ")");
        Pattern time = Pattern.compile("time[=<]([0-9.]+)\\s*ms");
        out.println("Traceroute a " + host + " (" + ip + "), máx. " + max + " saltos\n");

        int silent = 0;
        for (int ttl = 1; ttl <= max && !out.isCancelled(); ttl++) {
            String[] cmd = {v6 ? "ping6" : "ping", "-c", "1", "-W", "2", "-t", String.valueOf(ttl), ip};
            long t0 = System.nanoTime();
            String o;
            try {
                o = ProcUtil.exec(cmd, 5000, new int[1]);
            } catch (Exception e) {
                out.println("No se pudo ejecutar «ping» en este dispositivo: " + e.getMessage());
                return;
            }
            long wall = (System.nanoTime() - t0) / 1_000_000L;
            boolean reached = o.toLowerCase(Locale.ROOT).contains("bytes from");
            Matcher mf = from.matcher(o);
            Matcher mt = time.matcher(o);
            String hop = null;
            if (mf.find()) hop = mf.group(1);
            String t = mt.find() ? mt.group(1) + " ms" : "~" + wall + " ms";
            if (reached && hop == null) hop = ip;
            if (hop == null) {
                silent++;
                out.println(String.format(Locale.ROOT, "%2d  * * *", ttl));
                if (silent >= 8) { out.println("\n8 saltos seguidos sin respuesta: se detiene la búsqueda."); return; }
                continue;
            }
            silent = 0;
            String name = "";
            if (resolve) {
                try {
                    String cn = InetAddress.getByName(hop).getCanonicalHostName();
                    if (cn != null && !cn.equals(hop)) name = " (" + cn + ")";
                } catch (Exception ignored) {}
            }
            out.println(String.format(Locale.ROOT, "%2d  %s%s  %s", ttl, hop, name, t));
            if (reached) { out.println("\nDestino alcanzado en " + ttl + " saltos."); return; }
        }
        if (!out.isCancelled()) out.println("\nNo se alcanzó el destino en " + max + " saltos.");
    }
}
