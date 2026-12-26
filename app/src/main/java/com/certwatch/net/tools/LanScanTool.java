
package com.certwatch.net.tools;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;

import com.certwatch.net.R;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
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

public class LanScanTool extends NetTool {

    private static final int MAX_THREADS = 48;

    private static final int[] COMMON_PORTS = {
            22, 53, 80, 139, 443, 445, 554, 8080, 9100
    };

    @Override
    public String id() {
        return "lanscan";
    }

    @Override
    public String title() {
        return "Escáner LAN";
    }

    @Override
    public String shortDesc() {
        return "Equipos de la red";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_lan;
    }

    @Override
    public String help() {
        return "Detecta los equipos activos de su red local. "
                + "Déjelo vacío para usar la red WiFi actual o indique un rango "
                + "(ej: 192.168.0.0/24). Máximo 1022 equipos. "
                + "En Android 10+ la dirección MAC puede no estar disponible.";
    }

    @Override
    public List<Field> fields() {

        List<Field> fields = new ArrayList<>();

        fields.add(
                Field.text(
                        "range",
                        "Rango CIDR (vacío = automático)",
                        ""
                )
        );

        fields.add(
                Field.number(
                        "timeout",
                        "Timeout de sondeo TCP (ms)",
                        "400"
                )
        );

        return fields;
    }

    /**
     * Obtiene el nombre de la interfaz de la red activa.
     */
    private static String activeInterface(Context context) {

        if (context == null) {
            return "";
        }

        try {

            ConnectivityManager cm =
                    (ConnectivityManager) context.getSystemService(
                            Context.CONNECTIVITY_SERVICE
                    );

            if (cm == null) {
                return "";
            }

            Network network = cm.getActiveNetwork();

            if (network == null) {
                return "";
            }

            LinkProperties properties =
                    cm.getLinkProperties(network);

            if (properties == null) {
                return "";
            }

            String name = properties.getInterfaceName();

            return name == null
                    ? ""
                    : name.toLowerCase(Locale.ROOT);

        } catch (RuntimeException e) {

            return "";
        }
    }

    /**
     * Detecta la interfaz IPv4 local más apropiada.
     *
     * Prioridad:
     * 1. Interfaz de la red activa.
     * 2. WiFi.
     * 3. Ethernet.
     * 4. Otras interfaces locales.
     */
    private static long[] detect(Context context) throws Exception {

        long bestIp = 0;
        int bestPrefix = 24;
        int bestScore = -1;

        String activeName = activeInterface(context);

        List<NetworkInterface> interfaces =
                Collections.list(
                        NetworkInterface.getNetworkInterfaces()
                );

        for (NetworkInterface networkInterface : interfaces) {

            if (!networkInterface.isUp()
                    || networkInterface.isLoopback()) {
                continue;
            }

            String name = networkInterface
                    .getName()
                    .toLowerCase(Locale.ROOT);

            if (name.startsWith("tun")
                    || name.startsWith("tap")
                    || name.startsWith("ppp")
                    || name.startsWith("dummy")
                    || name.startsWith("lo")) {
                continue;
            }

            int score;

            if (!activeName.isEmpty()
                    && name.equals(activeName)) {

                score = 10;

            } else if (name.startsWith("wlan")
                    || name.startsWith("wifi")) {

                score = 4;

            } else if (name.startsWith("eth")
                    || name.startsWith("en")) {

                score = 3;

            } else {

                score = 1;
            }

            for (InterfaceAddress interfaceAddress
                    : networkInterface.getInterfaceAddresses()) {

                InetAddress address = interfaceAddress.getAddress();

                if (!(address instanceof Inet4Address)
                        || !address.isSiteLocalAddress()) {
                    continue;
                }

                int prefix =
                        interfaceAddress.getNetworkPrefixLength();

                if (prefix < 0 || prefix > 32) {
                    continue;
                }

                if (score > bestScore) {

                    bestScore = score;

                    bestIp = NetUtil.ipv4ToLong(
                            address.getHostAddress()
                    );

                    bestPrefix = prefix;
                }
            }
        }

        if (bestScore < 0) {

            throw new IllegalStateException(
                    "No se encontró una interfaz IPv4 local. "
                            + "Conéctese a una red WiFi o Ethernet "
                            + "o indique un rango manualmente."
            );
        }

        return new long[]{
                bestIp,
                bestPrefix
        };
    }

    @Override
    public void run(
            Context ctx,
            Map<String, String> in,
            Output out
    ) throws Exception {

        final int timeout = getInt(
                in,
                "timeout",
                400,
                100,
                3000
        );

        long ip;
        long own = -1;
        int prefix;

        String range = get(in, "range");

        if (range == null || range.trim().isEmpty()) {

            long[] detected = detect(ctx);

            ip = detected[0];
            own = detected[0];
            prefix = (int) detected[1];

        } else {

            String[] parts = range.trim().split("/", -1);

            if (parts.length > 2
                    || !NetUtil.isIpv4(parts[0].trim())) {

                throw new IllegalArgumentException(
                        "Rango no válido. Use CIDR IPv4, "
                                + "ejemplo: 192.168.1.0/24"
                );
            }

            ip = NetUtil.ipv4ToLong(
                    parts[0].trim()
            );

            try {

                prefix = parts.length > 1
                        ? Integer.parseInt(parts[1].trim())
                        : 24;

            } catch (NumberFormatException e) {

                throw new IllegalArgumentException(
                        "Prefijo CIDR no válido."
                );
            }

            if (prefix < 0 || prefix > 32) {

                throw new IllegalArgumentException(
                        "El prefijo debe estar entre 0 y 32."
                );
            }
        }

        if (out.isCancelled()) {
            return;
        }

        // Limitar redes grandes a un máximo de 1022 hosts.
        if (prefix < 22) {

            out.println(
                    "(Red /" + prefix
                            + " demasiado grande: se limita a /22 "
                            + "alrededor de la IP indicada)"
            );

            prefix = 22;
        }

        long mask = prefix == 0
                ? 0
                : (0xFFFFFFFFL << (32 - prefix)) & 0xFFFFFFFFL;

        long network = ip & mask;

        long broadcast = network | (~mask & 0xFFFFFFFFL);

        long first = prefix >= 31
                ? network
                : network + 1;

        long last = prefix >= 31
                ? broadcast
                : broadcast - 1;

        final int total = (int) (last - first + 1);

        if (total <= 0) {

            throw new IllegalArgumentException(
                    "El rango de direcciones no es válido."
            );
        }

        out.println(
                "Red: " + NetUtil.longToIpv4(network)
                        + "/" + prefix
                        + " (" + total + " direcciones)"
                        + (own >= 0
                        ? " · este dispositivo: "
                        + NetUtil.longToIpv4(own)
                        : "")
        );

        out.println("Escaneando…\n");

        final Map<String, String> hosts =
                new ConcurrentHashMap<>();

        final AtomicInteger done =
                new AtomicInteger(0);

        final AtomicInteger next =
                new AtomicInteger(0);

        final long startTime = System.nanoTime();

        final int workerCount = Math.min(
                MAX_THREADS,
                total
        );

        final ExecutorService pool =
                Executors.newFixedThreadPool(workerCount);

        try {

            for (int i = 0; i < workerCount; i++) {

                pool.execute(() -> {

                    while (!out.isCancelled()
                            && !Thread.currentThread().isInterrupted()) {

                        int index = next.getAndIncrement();

                        if (index >= total) {
                            break;
                        }

                        long current = first + index;

                        String address =
                                NetUtil.longToIpv4(current);

                        try {

                            if (out.isCancelled()
                                    || Thread.currentThread().isInterrupted()) {
                                break;
                            }

                            // Intentar detectar respuesta ICMP.
                            boolean pingResponded =
                                    ProcUtil.pingOnce(address, 1);

                            if (out.isCancelled()
                                    || Thread.currentThread().isInterrupted()) {
                                break;
                            }

                            InetAddress target =
                                    InetAddress.getByName(address);

                            List<Integer> openPorts =
                                    new ArrayList<>();

                            boolean tcpResponded = false;

                            // Comprobar todos los puertos comunes,
                            // aunque el ping no haya respondido.
                            for (int port : COMMON_PORTS) {

                                if (out.isCancelled()
                                        || Thread.currentThread().isInterrupted()) {
                                    break;
                                }

                                int result = Probe.tcp(
                                        target,
                                        port,
                                        Math.min(timeout, 300),
                                        null
                                );

                                if (result == Probe.OPEN) {

                                    openPorts.add(port);
                                    tcpResponded = true;

                                } else if (result == Probe.CLOSED) {

                                    // Un rechazo TCP también demuestra
                                    // que el equipo respondió.
                                    tcpResponded = true;
                                }
                            }

                            if (!out.isCancelled()
                                    && !Thread.currentThread().isInterrupted()
                                    && (pingResponded || tcpResponded)) {

                                hosts.put(
                                        address,
                                        "-|" + openPorts
                                );
                            }

                        } catch (Exception ignored) {

                            // Un equipo con errores no interrumpe
                            // el escaneo de los demás.

                        } finally {

                            done.incrementAndGet();
                        }
                    }
                });
            }

            pool.shutdown();

            int lastPercent = 0;

            while (!pool.awaitTermination(
                    400,
                    TimeUnit.MILLISECONDS
            )) {

                if (out.isCancelled()) {

                    pool.shutdownNow();
                    break;
                }

                int percent =
                        done.get() * 100 / Math.max(1, total);

                if (percent >= lastPercent + 25) {

                    lastPercent = (percent / 25) * 25;

                    out.println(
                            "  … " + percent + "%"
                    );
                }
            }

        } finally {

            if (!pool.isTerminated()) {

                pool.shutdownNow();

                try {

                    if (!pool.awaitTermination(
                            5,
                            TimeUnit.SECONDS
                    )) {

                        throw new IOException(
                                "No se pudieron detener todos los trabajadores del escaneo."
                        );
                    }

                } catch (InterruptedException e) {

                    pool.shutdownNow();

                    Thread.currentThread().interrupt();

                    throw e;
                }
            }
        }

        boolean cancelled = out.isCancelled();

        Map<String, String> arp = cancelled
                ? Collections.emptyMap()
                : readArp();

        List<String> ips = new ArrayList<>(
                hosts.keySet()
        );

        Collections.sort(
                ips,
                (x, y) -> Long.compare(
                        NetUtil.ipv4ToLong(x),
                        NetUtil.ipv4ToLong(y)
                )
        );

        out.println("");

        out.println(
                "═══ Equipos activos: " + ips.size() + " ═══"
        );

        for (String host : ips) {

            if (out.isCancelled()) {
                break;
            }

            String value = hosts.get(host);

            if (value == null) {
                continue;
            }

            String[] details = value.split("\\|", 2);

            String hostname = details.length > 0
                    ? details[0]
                    : "-";

            String ports = details.length > 1
                    ? details[1]
                    : "[]";

            String mac = arp.containsKey(host)
                    ? arp.get(host)
                    : "-";

            boolean me = own >= 0
                    && NetUtil.longToIpv4(own).equals(host);

            out.println(
                    String.format(
                            Locale.ROOT,
                            "%-15s %-17s %s%s",
                            host,
                            mac,
                            hostname,
                            me ? "  (este dispositivo)" : ""
                    )
            );

            if (!ports.equals("[]")) {

                StringBuilder result =
                        new StringBuilder("    puertos: ");

                String clean = ports
                        .replace("[", "")
                        .replace("]", "");

                for (String valuePort : clean.split(",\\s*")) {

                    if (valuePort.isEmpty()) {
                        continue;
                    }

                    try {

                        int port = Integer.parseInt(valuePort);

                        result.append(port)
                                .append('(')
                                .append(Services.name(port))
                                .append(") ");

                    } catch (NumberFormatException ignored) {
                        // Ignorar un puerto mal formado.
                    }
                }

                out.println(result.toString());
            }
        }

        if (ips.isEmpty()) {

            out.println(
                    "No se detectaron equipos. "
                            + "La red puede bloquear ping y los puertos comunes."
            );
        }

        if (arp.isEmpty() && !cancelled) {

            out.println(
                    "\nNota: no fue posible obtener las direcciones MAC "
                            + "de la tabla ARP. Esto puede depender de "
                            + "la versión de Android, el fabricante "
                            + "o los permisos disponibles."
            );
        }

        long elapsed = System.nanoTime() - startTime;

        out.println(
                "\nDirecciones procesadas: "
                        + done.get() + "/" + total
        );

        out.println(
                "Tiempo: "
                        + String.format(
                                Locale.ROOT,
                                "%.2f",
                                elapsed / 1_000_000_000.0
                        ) + " segundos"
        );

        if (out.isCancelled()) {

            out.println(
                    "Escaneo cancelado por el usuario."
            );

        } else if (done.get() < total) {

            out.println(
                    "Escaneo incompleto."
            );

        } else {

            out.println(
                    "Escaneo finalizado."
            );
        }
    }

    /**
     * Lee la tabla ARP del sistema cuando está disponible.
     */
    private static Map<String, String> readArp() {

        Map<String, String> result = new HashMap<>();

        try (BufferedReader reader =
                     new BufferedReader(
                             new FileReader("/proc/net/arp")
                     )) {

            reader.readLine();

            String line;

            while ((line = reader.readLine()) != null) {

                String[] parts = line.trim().split("\\s+");

                if (parts.length >= 4
                        && !parts[3].equals("00:00:00:00:00:00")) {

                    result.put(
                            parts[0],
                            parts[3]
                    );
                }
            }

        } catch (Exception ignored) {

            // Android puede restringir el acceso a la tabla ARP.
        }

        return result;
    }
}
