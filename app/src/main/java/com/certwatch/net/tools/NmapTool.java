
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import javax.net.ssl.SSLSocket;

/**
 * Nmap-lite en Java puro.
 *
 * Descubrimiento de hosts, escaneo TCP connect
 * y detección básica de servicios y versiones.
 *
 * No utiliza el binario nmap ni requiere root.
 * Utilizar exclusivamente con autorización.
 */
public class NmapTool extends NetTool {

    private static final int MAX_THREADS = 64;
    private static final int MAX_CIDR_HOSTS = 256;

    @Override
    public String id() {
        return "nmap";
    }

    @Override
    public String title() {
        return "Nmap (lite)";
    }

    @Override
    public String shortDesc() {
        return "Puertos y servicios";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_radar;
    }

    @Override
    public String help() {
        return "Escaneo estilo nmap: objetivo (host, IP o CIDR IPv4 "
                + "de hasta 256 equipos), perfil de puertos y detección "
                + "de servicio/versión por banners. "
                + "Implementación propia mediante TCP connect, "
                + "no es el binario nmap. Úselo sólo con autorización.";
    }

    @Override
    public List<Field> fields() {

        List<Field> f = new ArrayList<>();

        f.add(Field.text(
                "target",
                "Objetivo (host, IP o CIDR)",
                ""
        ));

        f.add(Field.spinner(
                "profile",
                "Perfil de puertos",
                "Rápido (25 puertos)",
                "Común (100 puertos)",
                "Rango 1-1024",
                "Personalizado"
        ));

        f.add(Field.text(
                "ports",
                "Puertos personalizados (si elige Personalizado)",
                "22,80,443,8080"
        ));

        f.add(Field.spinner(
                "sv",
                "Detección de servicio/versión (-sV)",
                "Sí",
                "No"
        ));

        f.add(Field.spinner(
                "tls_mode",
                "Validación TLS",
                "Validación segura",
                "Diagnóstico sin validar certificado"
        ));

        f.add(Field.number(
                "timeout",
                "Timeout (ms)",
                "1000"
        ));

        return f;
    }

    @Override
    public void run(
            Context ctx,
            Map<String, String> in,
            Output out
    ) throws Exception {

        String target = get(in, "target");

        if (target == null || target.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Ingrese un objetivo."
            );
        }

        target = target.trim();

        String profile = get(in, "profile");

        if (profile == null) {
            profile = "";
        }

        int[] ports;

        if (profile.startsWith("Rápido")) {

            ports = Services.TOP25;

        } else if (profile.startsWith("Común")) {

            ports = Services.TOP100;

        } else if (profile.startsWith("Rango")) {

            ports = PortSpec.parse("1-1024");

        } else {

            String custom = get(in, "ports");

            if (custom == null || custom.trim().isEmpty()) {
                throw new IllegalArgumentException(
                        "Introduzca los puertos personalizados."
                );
            }

            ports = PortSpec.parse(custom);
        }

        ports = validatePorts(ports);

        if (ports.length == 0) {
            throw new IllegalArgumentException(
                    "No se encontraron puertos válidos."
            );
        }

        final boolean sv = get(in, "sv").startsWith("S");

        final boolean diagnosticTls =
                get(in, "tls_mode").startsWith("Diagnóstico");

        final int timeout = getInt(
                in,
                "timeout",
                1000,
                200,
                10000
        );

        if (diagnosticTls) {

            out.println(
                    "ADVERTENCIA: el modo TLS de diagnóstico "
                            + "no valida certificados ni identidad "
                            + "del servidor.\n"
            );
        }

        List<String> targets = parseTargets(target);

        out.println(
                "Starting Nmap-lite (Java) · "
                        + targets.size()
                        + " objetivo(s) · "
                        + PortSpec.describe(ports)
                        + "\n"
        );

        int up = 0;
        int processed = 0;

        for (String tg : targets) {

            if (out.isCancelled()) {
                break;
            }

            InetAddress addr;

            try {

                addr = InetAddress.getByName(tg);

            } catch (Exception e) {

                out.println(
                        "No se pudo resolver " + tg + "\n"
                );

                processed++;
                continue;
            }

            if (out.isCancelled()) {
                break;
            }

            if (targets.size() > 1
                    && !Probe.alive(addr.getHostAddress(), timeout)) {

                processed++;
                continue;
            }

            if (out.isCancelled()) {
                break;
            }

            if (scanHost(
                    tg,
                    addr,
                    ports,
                    sv,
                    timeout,
                    diagnosticTls,
                    out
            )) {
                up++;
            }

            processed++;
        }

        out.println("");

        if (out.isCancelled()) {

            out.println(
                    "Escaneo cancelado por el usuario."
            );

        } else {

            out.println(
                    "Nmap-lite terminado: "
                            + processed
                            + "/"
                            + targets.size()
                            + " dirección(es) procesadas, "
                            + up
                            + " host(s) activo(s)."
            );
        }
    }

    /**
     * Valida y elimina puertos repetidos.
     */
    private static int[] validatePorts(int[] ports) {

        if (ports == null || ports.length == 0) {
            throw new IllegalArgumentException(
                    "La lista de puertos está vacía."
            );
        }

        Set<Integer> unique = new LinkedHashSet<>();

        for (int port : ports) {

            if (port < 1 || port > 65535) {

                throw new IllegalArgumentException(
                        "Puerto fuera de rango: " + port
                );
            }

            unique.add(port);
        }

        int[] result = new int[unique.size()];

        int index = 0;

        for (Integer port : unique) {
            result[index++] = port;
        }

        return result;
    }

    /**
     * Convierte un host, IP o CIDR IPv4 en una lista de objetivos.
     */
    private static List<String> parseTargets(String target) {

        List<String> targets = new ArrayList<>();

        if (target.contains("/")) {

            String[] parts = target.split("/", -1);

            if (parts.length != 2
                    || !NetUtil.isIpv4(parts[0].trim())) {

                throw new IllegalArgumentException(
                        "CIDR no válido. Ejemplo: 192.168.1.0/24"
                );
            }

            final int prefix;

            try {

                prefix = Integer.parseInt(parts[1].trim());

            } catch (NumberFormatException e) {

                throw new IllegalArgumentException(
                        "Prefijo CIDR no válido."
                );
            }

            if (prefix < 24 || prefix > 32) {

                throw new IllegalArgumentException(
                        "Use un prefijo entre /24 y /32 "
                                + "(máximo 256 direcciones)."
                );
            }

            long ip = NetUtil.ipv4ToLong(parts[0].trim());

            long mask = (0xFFFFFFFFL << (32 - prefix))
                    & 0xFFFFFFFFL;

            long network = ip & mask;

            long broadcast = network | (~mask & 0xFFFFFFFFL);

            long first = prefix >= 31
                    ? network
                    : network + 1;

            long last = prefix >= 31
                    ? broadcast
                    : broadcast - 1;

            long total = last - first + 1;

            if (total <= 0 || total > MAX_CIDR_HOSTS) {

                throw new IllegalArgumentException(
                        "El rango CIDR supera el límite permitido."
                );
            }

            for (long address = first;
                 address <= last;
                 address++) {

                targets.add(
                        NetUtil.longToIpv4(address)
                );
            }

        } else {

            String host = NetUtil.hostOf(target);

            if (host == null || host.trim().isEmpty()) {

                throw new IllegalArgumentException(
                        "El host indicado no es válido."
                );
            }

            targets.add(host.trim());
        }

        if (targets.isEmpty()) {

            throw new IllegalArgumentException(
                    "No hay direcciones para escanear."
            );
        }

        return targets;
    }

    /**
     * Escanea los puertos TCP de un host.
     */
    private boolean scanHost(
            final String name,
            final InetAddress addr,
            int[] ports,
            final boolean sv,
            final int timeout,
            final boolean diagnosticTls,
            final Output out
    ) throws Exception {

        if (out.isCancelled()) {
            return false;
        }

        final String ip = addr.getHostAddress();

        out.println(
                "Nmap scan report for "
                        + (name.equals(ip)
                        ? ip
                        : name + " (" + ip + ")")
        );

        final Map<Integer, String> open =
                new ConcurrentHashMap<>();

        final AtomicInteger closed = new AtomicInteger(0);

        final AtomicInteger filtered = new AtomicInteger(0);

        final AtomicInteger completed = new AtomicInteger(0);

        final AtomicLong minMs =
                new AtomicLong(Long.MAX_VALUE);

        final AtomicInteger next =
                new AtomicInteger(0);

        final int workers = Math.min(
                MAX_THREADS,
                ports.length
        );

        final ExecutorService pool =
                Executors.newFixedThreadPool(workers);

        try {

            /*
             * Crear sólo los trabajadores necesarios.
             * Cada trabajador toma el siguiente puerto disponible.
             */
            for (int i = 0; i < workers; i++) {

                pool.execute(() -> {

                    while (!out.isCancelled()
                            && !Thread.currentThread().isInterrupted()) {

                        int index = next.getAndIncrement();

                        if (index >= ports.length) {
                            break;
                        }

                        int port = ports[index];

                        try {

                            if (out.isCancelled()) {
                                break;
                            }

                            long[] ms = new long[1];

                            int result = Probe.tcp(
                                    addr,
                                    port,
                                    timeout,
                                    ms
                            );

                            if (result == Probe.OPEN) {

                                minMs.accumulateAndGet(
                                        ms[0],
                                        Math::min
                                );

                                String info = "";

                                if (sv && !out.isCancelled()) {

                                    try {

                                        info = grab(
                                                name,
                                                ip,
                                                port,
                                                timeout,
                                                diagnosticTls
                                        );

                                    } catch (Exception ignored) {
                                        info = "";
                                    }
                                }

                                if (!out.isCancelled()) {

                                    open.put(port, info);
                                }

                            } else if (result == Probe.CLOSED) {

                                minMs.accumulateAndGet(
                                        ms[0],
                                        Math::min
                                );

                                closed.incrementAndGet();

                            } else {

                                filtered.incrementAndGet();
                            }

                        } catch (Exception ignored) {

                            filtered.incrementAndGet();

                        } finally {

                            completed.incrementAndGet();
                        }
                    }
                });
            }

            pool.shutdown();

            while (!pool.awaitTermination(
                    300,
                    TimeUnit.MILLISECONDS
            )) {

                if (out.isCancelled()) {

                    pool.shutdownNow();
                    break;
                }
            }

        } catch (InterruptedException e) {

            pool.shutdownNow();

            Thread.currentThread().interrupt();

            throw e;

        } finally {

            if (!pool.isTerminated()) {

                pool.shutdownNow();

                try {

                    pool.awaitTermination(
                            2,
                            TimeUnit.SECONDS
                    );

                } catch (InterruptedException e) {

                    pool.shutdownNow();

                    Thread.currentThread().interrupt();
                }
            }
        }

        if (out.isCancelled()) {
            return false;
        }

        boolean up = !open.isEmpty()
                || closed.get() > 0;

        if (up) {

            long ms = minMs.get() == Long.MAX_VALUE
                    ? 0
                    : minMs.get();

            out.println(
                    String.format(
                            Locale.ROOT,
                            "Host is up (%.4fs latency).",
                            ms / 1000.0
                    )
            );

        } else {

            out.println(
                    "Host parece caído o filtrando todo "
                            + "el tráfico (sin respuestas).\n"
            );

            return false;
        }

        int hidden = closed.get() + filtered.get();

        if (hidden > 0) {

            out.println(
                    "Not shown: "
                            + closed.get()
                            + " closed, "
                            + filtered.get()
                            + " filtered/no response"
            );
        }

        if (open.isEmpty()) {

            out.println("Sin puertos abiertos.\n");

            return true;
        }

        out.println(
                String.format(
                        Locale.ROOT,
                        "%-10s %-6s %-22s %s",
                        "PORT",
                        "STATE",
                        "SERVICE",
                        sv ? "VERSION" : ""
                )
        );

        List<Integer> sorted =
                new ArrayList<>(open.keySet());

        Collections.sort(sorted);

        for (int port : sorted) {

            if (out.isCancelled()) {
                break;
            }

            out.println(
                    String.format(
                            Locale.ROOT,
                            "%-10s %-6s %-22s %s",
                            port + "/tcp",
                            "open",
                            Services.name(port),
                            open.get(port)
                    )
            );
        }

        if (completed.get() < ports.length) {

            out.println(
                    "Aviso: escaneo de puertos incompleto."
            );
        }

        out.println("");

        return true;
    }

    private static boolean isTls(int port) {

        return port == 443
                || port == 8443
                || port == 4443
                || port == 993
                || port == 995
                || port == 465
                || port == 636
                || port == 2083;
    }

    private static boolean isHttp(int port) {

        return port == 80
                || port == 8000
                || port == 8008
                || port == 8080
                || port == 8081
                || port == 8888
                || port == 3000
                || port == 5000
                || port == 9000
                || port == 9090
                || port == 2082
                || port == 10000;
    }

    /**
     * Limpia banners y limita su longitud.
     */
    private static String clean(String value) {

        if (value == null || value.isEmpty()) {
            return "";
        }

        StringBuilder sb = new StringBuilder();

        for (char c : value.toCharArray()) {

            sb.append(
                    c >= 32 && c < 127
                            ? c
                            : ' '
            );
        }

        String result = sb.toString().trim();

        return result.length() > 70
                ? result.substring(0, 70) + "…"
                : result;
    }

    /**
     * Lee banner, servidor HTTP o información TLS.
     */
    private String grab(
            String host,
            String ip,
            int port,
            int timeout,
            boolean diagnosticTls
    ) throws Exception {

        Socket socket = new Socket();

        try {

            socket.connect(
                    new InetSocketAddress(ip, port),
                    timeout
            );

            socket.setSoTimeout(
                    Math.min(timeout, 1500)
            );

            String prefix = "";

            Socket use = socket;

            if (isTls(port)) {

                SSLSocket ssl = TlsSocket.create(
                        socket,
                        host,
                        port,
                        diagnosticTls
                );

                ssl.setSoTimeout(
                        Math.min(timeout, 1500)
                );

                ssl.startHandshake();

                String certificateInfo = "";

                try {

                    X509Certificate certificate =
                            (X509Certificate) ssl
                                    .getSession()
                                    .getPeerCertificates()[0];

                    certificateInfo =
                            " cert="
                                    + SslChecker.shortName(
                                    certificate.getSubjectX500Principal(),
                                    false
                            );

                } catch (Exception ignored) {
                    certificateInfo = "";
                }

                prefix =
                        ssl.getSession().getProtocol()
                                + certificateInfo
                                + (diagnosticTls
                                ? " [TLS SIN VALIDAR]"
                                : "");

                use = ssl;

                if (port != 443
                        && port != 8443
                        && port != 4443) {

                    return clean(prefix);
                }
            }

            if (isTls(port) || isHttp(port)) {

                String request =
                        "HEAD / HTTP/1.0\r\n"
                                + "Host: " + host + "\r\n"
                                + "User-Agent: CertWatch\r\n"
                                + "Connection: close\r\n"
                                + "\r\n";

                use.getOutputStream().write(
                        request.getBytes(StandardCharsets.US_ASCII)
                );

                use.getOutputStream().flush();

                BufferedReader reader =
                        new BufferedReader(
                                new InputStreamReader(
                                        use.getInputStream(),
                                        StandardCharsets.ISO_8859_1
                                )
                        );

                String status = reader.readLine();

                String server = null;

                String line;

                int count = 0;

                while ((line = reader.readLine()) != null
                        && !line.isEmpty()
                        && count++ < 40) {

                    if (line.toLowerCase(Locale.ROOT)
                            .startsWith("server:")) {

                        server = line.substring(7).trim();
                    }
                }

                String result =
                        status == null ? "" : status;

                if (server != null && !server.isEmpty()) {

                    result += " · Server: " + server;
                }

                return clean(
                        (prefix.isEmpty()
                                ? ""
                                : prefix + " · ")
                                + result
                );
            }

            InputStream input = use.getInputStream();

            byte[] buffer = new byte[256];

            int count = input.read(buffer);

            if (count > 0) {

                return clean(
                        new String(
                                buffer,
                                0,
                                count,
                                StandardCharsets.ISO_8859_1
                        )
                );
            }

            return "";

        } catch (java.net.SocketTimeoutException e) {

            return "";

        } finally {

            try {
                socket.close();
            } catch (Exception ignored) {
                // No interrumpir el resultado por error de cierre.
            }
        }
    }
}
