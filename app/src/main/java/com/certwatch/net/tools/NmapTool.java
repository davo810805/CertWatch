package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;
import com.certwatch.net.core.SslChecker;
import com.certwatch.net.core.TlsSocket;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import javax.net.ssl.SSLSocket;

/**
 * "Nmap-lite" en Java puro: descubrimiento de hosts, escaneo TCP connect y detección de servicio/versión
 * por banner. No es el programa nmap real (que exige binario nativo y root para muchas funciones).
 */
public class NmapTool extends NetTool {
    @Override public String id() { return "nmap"; }
    @Override public String title() { return "Nmap (lite)"; }
    @Override public String shortDesc() { return "Puertos y servicios"; }
    @Override public int iconRes() { return R.drawable.ic_radar; }

    @Override public String help() {
        return "Escaneo estilo nmap: objetivo (host, IP o CIDR IPv4 de hasta 256 equipos), perfil de puertos y detección "
                + "de servicio/versión leyendo banners (SSH, FTP, SMTP, HTTP Server, certificado TLS). "
                + "Es una implementación propia (TCP connect), no el binario nmap. Úselo sólo con autorización.";
    }

    @Override public List<Field> fields() {
        List<Field> f = new ArrayList<>();
        f.add(Field.text("target", "Objetivo (host, IP o CIDR)", ""));
        f.add(Field.spinner("profile", "Perfil de puertos", "Rápido (25 puertos)", "Común (100 puertos)",
                "Rango 1-1024", "Personalizado"));
        f.add(Field.text("ports", "Puertos personalizados (si elige Personalizado)", "22,80,443,8080"));
        f.add(Field.spinner("sv", "Detección de servicio/versión (-sV)", "Sí", "No"));
        f.add(Field.spinner("tls_mode", "Validación TLS", "Validación segura", "Diagnóstico sin validar certificado"));
        f.add(Field.number("timeout", "Timeout (ms)", "1000"));
        return f;
    }

    @Override
    public void run(Context ctx, Map<String, String> in, Output out) throws Exception {
        String target = get(in, "target");
        if (target.isEmpty()) throw new IllegalArgumentException("Ingrese un objetivo");
        String profile = get(in, "profile");
        int[] ports;
        if (profile.startsWith("Rápido")) ports = Services.TOP25;
        else if (profile.startsWith("Común")) ports = Services.TOP100;
        else if (profile.startsWith("Rango")) ports = PortSpec.parse("1-1024");
        else ports = PortSpec.parse(get(in, "ports"));
        final boolean sv = get(in, "sv").startsWith("S");
        final boolean diagnosticTls = get(in, "tls_mode").startsWith("Diagnóstico");
        if (diagnosticTls) out.println("ADVERTENCIA: el modo TLS de diagnóstico no valida certificados ni identidad del servidor.\n");
        final int timeout = getInt(in, "timeout", 1000, 200, 10000);

        List<String> targets = new ArrayList<>();
        String t = NetUtil.hostOf(target);
        if (target.contains("/") && NetUtil.isIpv4(target.split("/")[0])) {
            String[] p = target.split("/");
            int prefix = Integer.parseInt(p[1].trim());
            if (prefix < 24 || prefix > 32) throw new IllegalArgumentException("Use un prefijo entre /24 y /32 (máx. 256 equipos)");
            long mask = prefix == 0 ? 0 : (0xFFFFFFFFL << (32 - prefix)) & 0xFFFFFFFFL;
            long net = NetUtil.ipv4ToLong(p[0]) & mask;
            long bc = net | (~mask & 0xFFFFFFFFL);
            for (long a = (prefix >= 31 ? net : net + 1); a <= (prefix >= 31 ? bc : bc - 1); a++) targets.add(NetUtil.longToIpv4(a));
        } else {
            targets.add(t);
        }
        out.println("Starting Nmap-lite (Java) · " + targets.size() + " objetivo(s) · " + PortSpec.describe(ports) + "\n");

        int up = 0;
        for (String tg : targets) {
            if (out.isCancelled()) break;
            InetAddress addr;
            try {
                addr = InetAddress.getByName(tg);
            } catch (Exception e) {
                out.println("No se pudo resolver " + tg + "\n");
                continue;
            }
            if (targets.size() > 1 && !Probe.alive(addr.getHostAddress(), timeout)) continue;
            if (scanHost(tg, addr, ports, sv, timeout, diagnosticTls, out)) up++;
        }
        out.println("Nmap-lite terminado: " + targets.size() + " dirección(es) IP, " + up + " host(s) activo(s)");
    }

    private boolean scanHost(final String name, final InetAddress addr, int[] ports, final boolean sv,
                             final int timeout, final boolean diagnosticTls, final Output out) throws Exception {
        final String ip = addr.getHostAddress();
        out.println("Nmap scan report for " + (name.equals(ip) ? ip : name + " (" + ip + ")"));
        final Map<Integer, String> open = new ConcurrentHashMap<>();
        final AtomicInteger closed = new AtomicInteger(), filtered = new AtomicInteger();
        final AtomicLong minMs = new AtomicLong(Long.MAX_VALUE);
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(128, Math.max(1, ports.length)));
        for (final int p : ports) {
            pool.execute(() -> {
                if (out.isCancelled()) return;
                long[] ms = new long[1];
                int r = Probe.tcp(addr, p, timeout, ms);
                if (r == Probe.OPEN) {
                    minMs.accumulateAndGet(ms[0], Math::min);
                    String info = "";
                    if (sv) {
                        try { info = grab(name, ip, p, timeout, diagnosticTls); } catch (Exception ignored) {}
                    }
                    open.put(p, info);
                } else if (r == Probe.CLOSED) {
                    minMs.accumulateAndGet(ms[0], Math::min);
                    closed.incrementAndGet();
                } else filtered.incrementAndGet();
            });
        }
        pool.shutdown();
        while (!pool.awaitTermination(300, TimeUnit.MILLISECONDS)) {
            if (out.isCancelled()) { pool.shutdownNow(); break; }
        }
        boolean up = !open.isEmpty() || closed.get() > 0;
        if (up) {
            long ms = minMs.get() == Long.MAX_VALUE ? 0 : minMs.get();
            out.println(String.format(Locale.ROOT, "Host is up (%.4fs latency).", ms / 1000.0));
        } else {
            out.println("Host parece caído o filtrando todo el tráfico (sin respuestas).\n");
            return false;
        }
        int hidden = closed.get() + filtered.get();
        if (hidden > 0) out.println("Not shown: " + closed.get() + " closed, " + filtered.get() + " filtered/no response");
        if (open.isEmpty()) { out.println("Sin puertos abiertos.\n"); return true; }
        out.println(String.format(Locale.ROOT, "%-10s %-6s %-22s %s", "PORT", "STATE", "SERVICE", sv ? "VERSION" : ""));
        List<Integer> sorted = new ArrayList<>(open.keySet());
        Collections.sort(sorted);
        for (int p : sorted) {
            out.println(String.format(Locale.ROOT, "%-10s %-6s %-22s %s", p + "/tcp", "open", Services.name(p), open.get(p)));
        }
        out.println("");
        return true;
    }

    private static boolean isTls(int p) {
        return p == 443 || p == 8443 || p == 4443 || p == 993 || p == 995 || p == 465 || p == 636 || p == 2083;
    }

    private static boolean isHttp(int p) {
        return p == 80 || p == 8000 || p == 8008 || p == 8080 || p == 8081 || p == 8888 || p == 3000 || p == 5000
                || p == 9000 || p == 9090 || p == 2082 || p == 10000;
    }

    private static String clean(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) sb.append(c >= 32 && c < 127 ? c : ' ');
        String r = sb.toString().trim();
        return r.length() > 70 ? r.substring(0, 70) + "…" : r;
    }

    /** Lee banner/servidor del puerto abierto. */
    private String grab(String host, String ip, int port, int timeout, boolean diagnosticTls) throws Exception {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(ip, port), timeout);
            s.setSoTimeout(Math.min(timeout, 1500));
            String prefix = "";
            Socket use = s;
            if (isTls(port)) {
                SSLSocket ss = TlsSocket.create(s, host, port, diagnosticTls);
                ss.startHandshake();
                String cn = "";
                try {
                    X509Certificate c = (X509Certificate) ss.getSession().getPeerCertificates()[0];
                    cn = " cert=" + SslChecker.shortName(c.getSubjectX500Principal(), false);
                } catch (Exception ignored) {}
                prefix = ss.getSession().getProtocol() + cn + (diagnosticTls ? " [TLS SIN VALIDAR]" : "");
                use = ss;
                if (port != 443 && port != 8443 && port != 4443) return clean(prefix);
            }
            if (isTls(port) || isHttp(port)) {
                use.getOutputStream().write(("HEAD / HTTP/1.0\r\nHost: " + host + "\r\nUser-Agent: CertWatch\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                use.getOutputStream().flush();
                BufferedReader br = new BufferedReader(new InputStreamReader(use.getInputStream(), StandardCharsets.ISO_8859_1));
                String status = br.readLine();
                String server = null, l;
                int n = 0;
                while ((l = br.readLine()) != null && !l.isEmpty() && n++ < 40) {
                    if (l.toLowerCase(Locale.ROOT).startsWith("server:")) server = l.substring(7).trim();
                }
                String r = (status == null ? "" : status) + (server != null ? " · Server: " + server : "");
                return clean((prefix.isEmpty() ? "" : prefix + " · ") + r);
            }
            InputStream is = use.getInputStream();
            byte[] b = new byte[256];
            int n = is.read(b);
            if (n > 0) return clean(new String(b, 0, n, StandardCharsets.ISO_8859_1));
            return "";
        } catch (java.net.SocketTimeoutException e) {
            return "";
        } finally {
            try { s.close(); } catch (Exception ignored) {}
        }
    }
}
