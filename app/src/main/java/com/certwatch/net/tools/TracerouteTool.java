
package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Traceroute sin root mediante ping con TTL creciente.
 *
 * Ejecuta una prueba por salto y muestra los routers
 * que responden a los mensajes ICMP.
 */
public class TracerouteTool extends NetTool {

    private static final int PING_TIMEOUT_MS = 5000;

    private static final int MAX_SILENT_HOPS = 8;

    private static final int DNS_TIMEOUT_MS = 1200;

    private static final Pattern FROM_PATTERN =
            Pattern.compile(
                    "(?im)^\\s*From\\s+([0-9a-fA-F:.%]+)"
            );

    private static final Pattern TIME_PATTERN =
            Pattern.compile(
                    "time[=<]([0-9.]+)\\s*ms",
                    Pattern.CASE_INSENSITIVE
            );

    @Override
    public String id() {
        return "traceroute";
    }

    @Override
    public String title() {
        return "Traceroute";
    }

    @Override
    public String shortDesc() {
        return "Ruta salto a salto";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_route;
    }

    @Override
    public String help() {
        return "Muestra los routers por los que pasa el tráfico hasta el destino. "
                + "Utiliza ping con TTL creciente. Los tiempos aproximados se "
                + "marcan con ~. Algunos routers pueden no responder (* * *).";
    }

    @Override
    public List<Field> fields() {

        List<Field> fields = new ArrayList<>();

        fields.add(
                Field.text(
                        "host",
                        "Host o IP",
                        "google.com"
                )
        );

        fields.add(
                Field.number(
                        "hops",
                        "Saltos máximos (1-40)",
                        "30"
                )
        );

        fields.add(
                Field.spinner(
                        "resolve",
                        "Resolver nombres de los saltos",
                        "No",
                        "Sí"
                )
        );

        return fields;
    }

    @Override
    public void run(
            Context ctx,
            Map<String, String> in,
            Output out
    ) throws Exception {

        if (out == null) {
            throw new IllegalArgumentException(
                    "Canal de salida no disponible."
            );
        }

        if (isCancelled(out)) {
            return;
        }

        String host = NetUtil.hostOf(
                get(in, "host")
        );

        if (host == null || host.trim().isEmpty()) {

            throw new IllegalArgumentException(
                    "Ingrese un host o IP."
            );
        }

        int max = getInt(
                in,
                "hops",
                30,
                1,
                40
        );

        String resolveOption = get(in, "resolve");

        boolean resolve = resolveOption != null
                && resolveOption.trim().equalsIgnoreCase("Sí");

        out.println(
                "Resolviendo destino: " + host
        );

        if (isCancelled(out)) {
            return;
        }

        InetAddress dest;

        try {

            dest = InetAddress.getByName(host);

        } catch (Exception e) {

            if (isCancelled(out)) {
                return;
            }

            out.println(
                    "No se pudo resolver el destino: "
                            + e.getMessage()
            );

            return;
        }

        if (isCancelled(out)) {
            return;
        }

        String ip = dest.getHostAddress();

        boolean ipv6 = dest instanceof Inet6Address;

        String executable = ipv6
                ? "ping6"
                : "ping";

        out.println(
                "Traceroute a " + host
                        + " (" + ip + "), máximo "
                        + max + " saltos\n"
        );

        if (ipv6) {

            out.println(
                    "Destino IPv6: se utilizará ping6 con "
                            + "límite de saltos creciente."
            );
        }

        int silent = 0;

        for (int ttl = 1; ttl <= max; ttl++) {

            if (isCancelled(out)) {

                out.println(
                        "\nTraceroute cancelado."
                );

                return;
            }

            String[] command = {
                    executable,
                    "-n",
                    "-c", "1",
                    "-W", "2",
                    "-t", String.valueOf(ttl),
                    ip
            };

            long start = System.nanoTime();

            int[] exitCode = new int[]{-1};

            String result;

            try {

                result = ProcUtil.exec(
                        command,
                        PING_TIMEOUT_MS,
                        exitCode
                );

            } catch (Exception e) {

                if (isCancelled(out)) {
                    return;
                }

                out.println(
                        "No se pudo ejecutar "
                                + executable + ": "
                                + e.getMessage()
                );

                return;
            }

            if (isCancelled(out)) {
                return;
            }

            long elapsed =
                    (System.nanoTime() - start) / 1_000_000L;

            if (result == null) {
                result = "";
            }

            String lower = result.toLowerCase(Locale.ROOT);

            // Detectar errores de ejecución del comando.
            if (exitCode[0] == 127
                    || lower.contains("unknown option")
                    || lower.contains("invalid option")
                    || lower.contains("not found")
                    || lower.contains("permission denied")
                    || lower.contains("operation not permitted")
                    || lower.contains("no such file")
                    || lower.contains("usage: ping")) {

                out.println(
                        "El sistema no permite ejecutar "
                                + executable
                                + " con los parámetros necesarios."
                );

                if (!result.trim().isEmpty()) {
                    out.println(result.trim());
                }

                return;
            }

            // Un timeout del comando no equivale a error de instalación.
            if (exitCode[0] == -1
                    && result.trim().isEmpty()) {

                silent++;

                out.println(
                        String.format(
                                Locale.ROOT,
                                "%2d  * * *",
                                ttl
                        )
                );

                if (silent >= MAX_SILENT_HOPS) {

                    out.println(
                            "\n" + MAX_SILENT_HOPS
                                    + " saltos consecutivos sin respuesta. "
                                    + "Se detiene el recorrido."
                    );

                    return;
                }

                continue;
            }

            Matcher fromMatcher =
                    FROM_PATTERN.matcher(result);

            Matcher timeMatcher =
                    TIME_PATTERN.matcher(result);

            String hop = null;

            if (fromMatcher.find()) {
                hop = fromMatcher.group(1);
            }

            /*
             * Si ping recibe respuesta del destino,
             * utilizamos directamente su dirección.
             */
            boolean reached =
                    lower.contains("bytes from")
                            || lower.contains("bytes desde");

            if (reached) {
                hop = ip;
            }

            if (hop == null) {

                silent++;

                out.println(
                        String.format(
                                Locale.ROOT,
                                "%2d  * * *",
                                ttl
                        )
                );

                if (silent >= MAX_SILENT_HOPS) {

                    out.println(
                            "\n" + MAX_SILENT_HOPS
                                    + " saltos consecutivos sin respuesta. "
                                    + "Se detiene el recorrido."
                    );

                    return;
                }

                continue;
            }

            silent = 0;

            String timeText;

            if (timeMatcher.find()) {

                timeText = timeMatcher.group(1) + " ms";

            } else {

                timeText = "~" + elapsed + " ms";
            }

            String name = "";

            if (resolve && !isCancelled(out)) {

                String canonical = resolveName(hop);

                if (canonical != null
                        && !canonical.isEmpty()
                        && !canonical.equalsIgnoreCase(hop)) {

                    name = " (" + canonical + ")";
                }
            }

            if (isCancelled(out)) {
                return;
            }

            out.println(
                    String.format(
                            Locale.ROOT,
                            "%2d  %s%s  %s",
                            ttl,
                            hop,
                            name,
                            timeText
                    )
            );

            if (reached) {

                out.println(
                        "\nDestino alcanzado en "
                                + ttl + " saltos."
                );

                return;
            }
        }

        if (!isCancelled(out)) {

            out.println(
                    "\nNo se alcanzó el destino en "
                            + max + " saltos."
            );
        }
    }

    /**
     * Comprueba cancelación e interrupción.
     */
    private static boolean isCancelled(Output out) {

        return out == null
                || out.isCancelled()
                || Thread.currentThread().isInterrupted();
    }

    /**
     * Resuelve el nombre inverso de un salto.
     *
     * La consulta se ejecuta en un hilo daemon independiente
     * y tiene un tiempo máximo de espera para no bloquear
     * todo el recorrido.
     */
    private static String resolveName(String address) {

        if (address == null || address.trim().isEmpty()) {
            return null;
        }

        FutureTask<String> task = new FutureTask<>(() -> {

            InetAddress inetAddress =
                    InetAddress.getByName(address);

            return inetAddress.getCanonicalHostName();
        });

        Thread thread = new Thread(
                task,
                "Traceroute-DNS"
        );

        thread.setDaemon(true);
        thread.start();

        try {

            return task.get(
                    DNS_TIMEOUT_MS,
                    TimeUnit.MILLISECONDS
            );

        } catch (Exception e) {

            task.cancel(true);

            return null;
        }
    }
}
