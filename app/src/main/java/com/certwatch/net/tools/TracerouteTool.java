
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

/**
 * Traceroute sin root mediante ping con TTL creciente.
 */
public class TracerouteTool extends NetTool {

    private static final int PING_TIMEOUT_MS = 5000;
    private static final int MAX_SILENT_HOPS = 8;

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
        List<Field> f = new ArrayList<>();

        f.add(Field.text("host", "Host o IP", "google.com"));
        f.add(Field.number("hops", "Saltos máximos (1-40)", "30"));
        f.add(Field.spinner(
                "resolve",
                "Resolver nombres de los saltos",
                "No",
                "Sí"
        ));

        return f;
    }

    @Override
    public void run(
            Context ctx,
            Map<String, String> in,
            Output out
    ) throws Exception {

        String host = NetUtil.hostOf(get(in, "host"));

        if (host.isEmpty()) {
            throw new IllegalArgumentException("Ingrese un host o IP");
        }

        int max = getInt(in, "hops", 30, 1, 40);

        boolean resolve = get(in, "resolve").startsWith("S");

        if (out.isCancelled() || Thread.currentThread().isInterrupted()) {
            return;
        }

        out.println("Resolviendo destino: " + host);

        InetAddress dest = InetAddress.getByName(host);

        String ip = dest.getHostAddress();
        boolean ipv6 = dest instanceof Inet6Address;

        Pattern from = Pattern.compile(
                "(?im)^\\s*From\\s+"
                        + "([0-9a-fA-F:.%]+)"
        );

        Pattern time = Pattern.compile(
                "time[=<]([0-9.]+)\\s*ms",
                Pattern.CASE_INSENSITIVE
        );

        out.println(
                "Traceroute a " + host + " (" + ip + "), "
                        + "máximo " + max + " saltos\n"
        );

        if (ipv6) {
            out.println(
                    "Aviso: la compatibilidad con TTL/hop-limit "
                            + "depende de la versión de ping del dispositivo."
            );
        }

        int silent = 0;

        for (int ttl = 1; ttl <= max; ttl++) {

            if (out.isCancelled()
                    || Thread.currentThread().isInterrupted()) {
                out.println("\nTraceroute cancelado.");
                return;
            }

            String[] cmd = {
                    "ping",
                    "-c", "1",
                    "-W", "2",
                    "-t", String.valueOf(ttl),
                    ip
            };

            long start = System.nanoTime();

            int[] exitCode = new int[1];
            String result;

            try {
                result = ProcUtil.exec(
                        cmd,
                        PING_TIMEOUT_MS,
                        exitCode
                );
            } catch (Exception e) {

                if (out.isCancelled()
                        || Thread.currentThread().isInterrupted()) {
                    return;
                }

                out.println(
                        "No se pudo ejecutar ping: "
                                + e.getMessage()
                );
                return;
            }

            if (out.isCancelled()
                    || Thread.currentThread().isInterrupted()) {
                return;
            }

            long elapsed =
                    (System.nanoTime() - start) / 1_000_000L;

            if (result == null) {
                result = "";
            }

            String lower = result.toLowerCase(Locale.ROOT);

            boolean reached =
                    lower.contains("bytes from")
                            || lower.contains("bytes desde");

            Matcher fromMatcher = from.matcher(result);
            Matcher timeMatcher = time.matcher(result);

            String hop = null;

            if (fromMatcher.find()) {
                hop = fromMatcher.group(1);
            }

            /*
             * Si ping responde desde el destino,
             * utilizamos directamente su dirección.
             */
            if (reached) {
                hop = ip;
            }

            /*
             * Detectar errores de ejecución del comando.
             */
            if (exitCode[0] == 127
                    || lower.contains("unknown option")
                    || lower.contains("invalid option")
                    || lower.contains("not found")
                    || lower.contains("permission denied")
                    || lower.contains("operation not permitted")) {

                out.println(
                        "El sistema no permite ejecutar ping "
                                + "con los parámetros necesarios."
                );

                if (!result.trim().isEmpty()) {
                    out.println(result.trim());
                }

                return;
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
                            "\n"
                                    + MAX_SILENT_HOPS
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

            if (resolve && !out.isCancelled()) {
                try {
                    InetAddress hopAddress =
                            InetAddress.getByName(hop);

                    String canonical =
                            hopAddress.getCanonicalHostName();

                    if (canonical != null
                            && !canonical.isEmpty()
                            && !canonical.equals(hop)) {

                        name = " (" + canonical + ")";
                    }

                } catch (Exception ignored) {
                    // La resolución inversa es opcional.
                }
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

        if (!out.isCancelled()) {
            out.println(
                    "\nNo se alcanzó el destino en "
                            + max + " saltos."
            );
        }
    }
}
