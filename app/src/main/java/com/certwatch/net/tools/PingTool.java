package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Ping ICMP usando el binario del sistema; si no está disponible, usa ping TCP. */
public class PingTool extends NetTool {
    @Override public String id() { return "ping"; }
    @Override public String title() { return "Ping"; }
    @Override public String shortDesc() { return "ICMP / latencia"; }
    @Override public int iconRes() { return R.drawable.ic_ping; }

    @Override public String help() {
        return "Envía paquetes ICMP al host y muestra el tiempo de respuesta y la pérdida de paquetes. "
                + "Si el sistema no permite ICMP, se usa un ping TCP a los puertos 443/80.";
    }

    @Override public List<Field> fields() {
        List<Field> f = new ArrayList<>();
        f.add(Field.text("host", "Host o IP", "8.8.8.8"));
        f.add(Field.number("count", "Cantidad de paquetes (1-100)", "4"));
        f.add(Field.number("size", "Tamaño (bytes, 8-1400)", "56"));
        return f;
    }

    @Override
    public void run(Context ctx, Map<String, String> in, Output out) throws Exception {
        String host = NetUtil.hostOf(get(in, "host"));
        if (host.isEmpty()) throw new IllegalArgumentException("Ingrese un host o IP");
        int count = getInt(in, "count", 4, 1, 100);
        int size = getInt(in, "size", 56, 8, 1400);
        InetAddress a = InetAddress.getByName(host);
        String ip = a.getHostAddress();
        boolean v6 = a instanceof Inet6Address;
        out.println("PING " + host + " (" + ip + ") " + size + " bytes de datos");

        String[] cmd = {v6 ? "ping6" : "ping", "-c", String.valueOf(count), "-W", "3", "-s", String.valueOf(size), ip};
        Process p = null;
        int lines = 0;
        try {
            p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String l;
            while ((l = br.readLine()) != null) {
                if (out.isCancelled()) { p.destroy(); return; }
                if (l.trim().isEmpty() || l.startsWith("PING ")) continue;
                lines++;
                out.println(l);
            }
            int code = p.waitFor();
            if (lines > 0 && (code == 0 || code == 1)) return;
            if (lines > 0) {
                out.println("(ping terminó con código " + code + ")");
                return;
            }
        } catch (IOException e) {
            // el binario no existe o no se puede ejecutar → ping TCP
        } finally {
            if (p != null) p.destroy();
        }
        out.println("ICMP no disponible en este dispositivo. Usando ping TCP…");
        tcpPing(a, count, out);
    }

    private void tcpPing(InetAddress a, int count, Output out) throws Exception {
        int ok = 0;
        long sum = 0;
        for (int i = 1; i <= count && !out.isCancelled(); i++) {
            long[] ms = new long[1];
            int port = 443;
            int r = Probe.tcp(a, port, 2000, ms);
            if (r == Probe.FILTERED) { port = 80; r = Probe.tcp(a, port, 2000, ms); }
            if (r == Probe.OPEN || r == Probe.CLOSED) {
                ok++;
                sum += ms[0];
                out.println("Respuesta de " + a.getHostAddress() + ":" + port + " seq=" + i + " tiempo=" + ms[0] + " ms ("
                        + (r == Probe.OPEN ? "abierto" : "rechazado") + ")");
            } else {
                out.println("seq=" + i + " sin respuesta");
            }
            Thread.sleep(700);
        }
        out.println(String.format(Locale.ROOT, "\n%d enviados, %d recibidos, %d%% pérdida%s", count, ok,
                (count - ok) * 100 / count, ok > 0 ? ", promedio " + sum / ok + " ms" : ""));
    }
}
