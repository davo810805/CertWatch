
package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Traceroute sin root mediante ping con TTL creciente.
 *
 * Compatible con IPv4 e IPv6.
 * Intenta ping -6 y utiliza ping6 como alternativa.
 * Detecta routers intermedios, destino alcanzado y rutas
 * que no pueden continuar.
 */
public class TracerouteTool extends NetTool {

    private static final int PING_TIMEOUT_MS = 5000;
    private static final int DNS_TIMEOUT_MS = 1200;
    private static final int DESTINATION_TIMEOUT_MS = 8000;

    private static final Pattern FROM_PATTERN =
            Pattern.compile(
                    "(?im)^\\s*From\\s+([0-9a-fA-F:.%]+)"
            );

    private static final Pattern TIME_PATTERN =
            Pattern.compile(
                    "time[=<]([0-9]+(?:\\.[0-9]+)?)\\s*ms",
                    Pattern.CASE_INSENSITIVE
            );

    private static final Pattern ECHO_PATTERN =
            Pattern.compile(
                    "(?im)^\\s*\\d+\\s+bytes\\s+(?:from|desde)\\s+"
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
                + "Utiliza ping con TTL creciente, sin root. "
                + "Los saltos que no responden aparecen como * * *. "
                + "Admite IPv4 e IPv6 cuando Android permite ejecutar ping.";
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

        host = host.trim();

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

        InetAddress destination;

        try {

            destination = resolveDestination(host);

        } catch (Exception e) {

            if (isCancelled(out)) {
                return;
            }

            throw new IllegalArgumentException(
                    "No se pudo resolver el destino: "
                            + usefulMessage(e)
            );
        }

        if (isCancelled(out)) {
            return;
        }

        String ip = destination.getHostAddress();

        boolean ipv6 = destination instanceof Inet6Address;

        out.println(
                "Traceroute a " + host
                        + " (" + ip + ")"
                        + ", máximo " + max + " saltos\n"
        );

        out.println(
                ipv6
                        ? "Familia: IPv6"
                        : "Familia: IPv4"
        );

        out.println(
                "Método: ICMP mediante ping con TTL/Hop Limit creciente."
        );

        out.println(
                "Nota: ICMP no utiliza el proxy configurado."
        );

        out.println("");

        if (ipv6) {

            out.println(
                    "IPv6: se probará ping -6 y, si no está disponible, ping6."
            );
        }

        /*
         * Se conserva el comando que funcione.
         * Así no se prueba la disponibilidad en cada salto.
         */
        String[] selectedCommand = new String[1];

        boolean reached = false;
        boolean unreachable = false;

        for (int ttl = 1; ttl <= max; ttl++) {

            if (isCancelled(out)) {

                out.println(
                        "\nTraceroute cancelado."
                );

                return;
            }

            long start = System.nanoTime();

            HopResult execution;

            try {

                execution = executeHop(
                        ip,
                        ttl,
                        ipv6,
                        selectedCommand
                );

            } catch (Exception e) {

                if (isCancelled(out)) {
                    return;
                }

                out.println(
                        "\nNo se pudo ejecutar ping: "
                                + usefulMessage(e)
                );

                out.println(
                        "El sistema Android puede restringir "
                                + "la ejecución de esta herramienta."
                );

                return;
            }

            if (isCancelled(out)) {
                return;
            }

            long elapsed =
                    (System.nanoTime() - start) / 1_000_000L;

            String result = execution.output == null
                    ? ""
                    : execution.output.trim();

            String lower = result.toLowerCase(Locale.ROOT);

            /*
             * Comprobar si el sistema impide el uso de ICMP.
             */
            if (isPermissionError(lower)) {

                out.println(
                        String.format(
                                Locale.ROOT,
                                "%2d  ICMP no permitido por Android",
                                ttl
                        )
                );

                out.println(
                        "No es posible continuar con este método "
                                + "en las condiciones actuales."
                );

                return;
            }

            /*
             * Detectar respuestas del destino.
             */
            boolean echoReply =
                    ECHO_PATTERN.matcher(result).find();

            /*
             * Detectar la dirección del router que responde
             * con un mensaje ICMP intermedio.
             */
            Matcher fromMatcher =
                    FROM_PATTERN.matcher(result);

            String hop = null;

            if (fromMatcher.find()) {
                hop = fromMatcher.group(1);
            }

            if (echoReply) {
                hop = ip;
            }

            /*
             * Detectar errores de ruta o destino inalcanzable.
             */
            boolean destinationUnreachable =
                    isDestinationUnreachable(lower);

            if (hop == null) {

                if (destinationUnreachable) {

                    out.println(
                            String.format(
                                    Locale.ROOT,
                                    "%2d  ! Destino inalcanzable",
                                    ttl
                            )
                    );

                    unreachable = true;

                    break;
                }

                out.println(
                        String.format(
                                Locale.ROOT,
                                "%2d  * * *",
                                ttl
                        )
                );

                continue;
            }

            /*
             * Obtener el tiempo informado por ping.
             * No se presenta el tiempo total del comando
             * como si fuera la latencia del router.
             */
            Matcher timeMatcher =
                    TIME_PATTERN.matcher(result);

            String timeText;

            if (timeMatcher.find()) {

                timeText = timeMatcher.group(1) + " ms";

            } else {

                timeText = "tiempo no informado";
            }

            /*
             * Resolver el nombre inverso solo si se solicitó.
             */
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

            String status = destinationUnreachable
                    ? "  ! Inalcanzable"
                    : "";

            out.println(
                    String.format(
                            Locale.ROOT,
                            "%2d  %s%s  %s%s",
                            ttl,
                            hop,
                            name,
                            timeText,
                            status
                    )
            );

            if (echoReply) {

                reached = true;

                out.println(
                        "\nDestino alcanzado en "
                                + ttl + " saltos."
                );

                break;
            }

            if (destinationUnreachable) {

                unreachable = true;

                out.println(
                        "\nEl router informó que el destino "
                                + "o la ruta no son alcanzables."
                );

                break;
            }
        }

        if (isCancelled(out)) {
            out.println("\nTraceroute cancelado.");
            return;
        }

        if (reached) {

            out.println(
                    "\nRecorrido finalizado correctamente."
            );

        } else if (unreachable) {

            out.println(
                    "\nRecorrido detenido por una respuesta "
                            + "de destino inalcanzable."
            );

        } else {

            out.println(
                    "\nNo se alcanzó el destino dentro de "
                            + max + " saltos."
            );
        }

        out.println(
                "\nLos saltos marcados con * no respondieron "
                        + "al mensaje ICMP. Esto no significa "
                        + "necesariamente que el router esté caído."
        );
    }

    /**
     * Ejecuta ping con un TTL determinado.
     *
     * IPv4:
     * ping -n -c 1 -W 2 -t TTL IP
     *
     * IPv6:
     * ping -6 -n -c 1 -W 2 -t TTL IP
     *
     * Alternativa IPv6:
     * ping6 -n -c 1 -W 2 -t TTL IP
     */
    private static HopResult executeHop(
            String ip,
            int ttl,
            boolean ipv6,
            String[] selectedCommand
    ) throws Exception {

        if (selectedCommand[0] != null) {

            return executeSelected(
                    selectedCommand[0],
                    ip,
                    ttl
            );
        }

        String[][] candidates;

        if (ipv6) {

            candidates = new String[][]{
                    {"ping", "-6"},
                    {"ping6"}
            };

        } else {

            candidates = new String[][]{
                    {"ping"}
            };
        }

        Exception lastException = null;

        String lastOutput = "";

        for (String[] candidate : candidates) {

            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException(
                        "Operación interrumpida."
                );
            }

            String executable = candidate[0];

            try {

                HopResult result = executeCommand(
                        candidate,
                        ip,
                        ttl
                );

                if (isCommandUnavailable(
                        result.output,
                        result.exitCode
                )) {

                    lastOutput = result.output;

                    continue;
                }

                selectedCommand[0] =
                        candidate.length > 1
                                ? candidate[0] + " -6"
                                : candidate[0];

                return result;

            } catch (Exception e) {

                lastException = e;
            }
        }

        if (lastException != null) {

            throw lastException;
        }

        throw new IllegalStateException(
                "No se encontró un comando ping compatible. "
                        + lastOutput
        );
    }

    /**
     * Ejecuta el comando seleccionado.
     */
    private static HopResult executeSelected(
            String selected,
            String ip,
            int ttl
    ) throws Exception {

        String[] prefix;

        if ("ping -6".equals(selected)) {

            prefix = new String[]{
                    "ping",
                    "-6"
            };

        } else {

            prefix = new String[]{
                    selected
            };
        }

        return executeCommand(
                prefix,
                ip,
                ttl
        );
    }

    /**
     * Construye y ejecuta el comando sin utilizar shell.
     */
    private static HopResult executeCommand(
            String[] prefix,
            String ip,
            int ttl
    ) throws Exception {

        String[] command = new String[
                prefix.length + 7
        ];

        System.arraycopy(
                prefix,
                0,
                command,
                0,
                prefix.length
        );

        int index = prefix.length;

        command[index++] = "-n";
        command[index++] = "-c";
        command[index++] = "1";
        command[index++] = "-W";
        command[index++] = "2";
        command[index++] = "-t";
        command[index++] = String.valueOf(ttl);

        /*
         * Se añade la IP como último argumento.
         */
        String[] finalCommand = new String[
                command.length + 1
        ];

        System.arraycopy(
                command,
                0,
                finalCommand,
                0,
                command.length
        );

        finalCommand[finalCommand.length - 1] = ip;

        int[] exitCode = new int[]{-1};

        String output = ProcUtil.exec(
                finalCommand,
                PING_TIMEOUT_MS,
                exitCode
        );

        return new HopResult(
                output,
                exitCode[0]
        );
    }

    /**
     * Detecta comandos inexistentes o parámetros no admitidos.
     */
    private static boolean isCommandUnavailable(
            String output,
            int exitCode
    ) {

        if (exitCode == 127) {
            return true;
        }

        String lower = output == null
                ? ""
                : output.toLowerCase(Locale.ROOT);

        return lower.contains("unknown option")
                || lower.contains("invalid option")
                || lower.contains("unrecognized option")
                || lower.contains("not found")
                || lower.contains("no such file")
                || lower.contains("usage: ping")
                || lower.contains("usage: ping6")
                || lower.contains("inaccessible or not found")
                || lower.contains("cannot execute");
    }

    /**
     * Detecta restricciones de permisos del sistema.
     */
    private static boolean isPermissionError(String output) {

        return output.contains("operation not permitted")
                || output.contains("permission denied")
                || output.contains("raw socket")
                || output.contains("not permitted");
    }

    /**
     * Detecta respuestas ICMP de destino inalcanzable.
     */
    private static boolean isDestinationUnreachable(
            String output
    ) {

        return output.contains("destination net unreachable")
                || output.contains("destination host unreachable")
                || output.contains("destination port unreachable")
                || output.contains("destination unreachable")
                || output.contains("network is unreachable")
                || output.contains("no route to host")
                || output.contains("administratively prohibited")
                || output.contains("red de destino inaccesible")
                || output.contains("host de destino inaccesible")
                || output.contains("destino inaccesible");
    }

    /**
     * Resuelve el destino con tiempo máximo de espera.
     */
    private static InetAddress resolveDestination(
            String host
    ) throws Exception {

        FutureTask<InetAddress> task =
                new FutureTask<>(
                        () -> InetAddress.getByName(host)
                );

        Thread thread = new Thread(
                task,
                "Traceroute-Destination-DNS"
        );

        thread.setDaemon(true);
        thread.start();

        try {

            return task.get(
                    DESTINATION_TIMEOUT_MS,
                    TimeUnit.MILLISECONDS
            );

        } catch (Exception e) {

            task.cancel(true);

            throw e;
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
     * con tiempo máximo de espera.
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

    /**
     * Obtiene un mensaje de error legible.
     */
    private static String usefulMessage(Throwable error) {

        Throwable current = error;

        while (current instanceof ExecutionException
                && current.getCause() != null) {

            current = current.getCause();
        }

        String message = current.getMessage();

        if (message == null || message.trim().isEmpty()) {
            return current.getClass().getSimpleName();
        }

        return message;
    }

    /**
     * Resultado de la ejecución de un salto.
     */
    private static class HopResult {

        final String output;
        final int exitCode;

        HopResult(
                String output,
                int exitCode
        ) {
            this.output = output;
            this.exitCode = exitCode;
        }
    }
}
