
package com.certwatch.net.tools;

import android.content.Context;
import android.content.SharedPreferences;

import com.certwatch.net.R;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.InetAddress;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class NetworkDiagnosticsTool extends NetTool {

    private static final String PREFS = "certwatch_network_diagnostics";
    private static final String KEY_HISTORY = "history";
    private static final int MAX_HISTORY = 30;

    private static final String MODE_FULL = "Diagnóstico completo";
    private static final String MODE_CONNECTIVITY = "Solo conectividad";
    private static final String MODE_DNS = "Comparar DNS";
    private static final String MODE_PORTS = "Puertos y servicios";
    private static final String MODE_COMPARE = "Comparar conexión";

    private static final int DEFAULT_TIMEOUT = 3000;

    @Override
    public String id() {
        return "networkdiagnostics";
    }

    @Override
    public String title() {
        return "Diagnóstico de red";
    }

    @Override
    public String shortDesc() {
        return "Conectividad, DNS, puertos y comparación de conexiones";
    }

    @Override
    public String help() {
        return "Herramienta de diagnóstico avanzado de red.\n\n"
                + "Permite comprobar conectividad, comparar tiempos de respuesta "
                + "de servidores DNS, revisar puertos TCP y comparar resultados "
                + "con diagnósticos anteriores.\n\n"
                + "Los resultados se guardan localmente en el teléfono. "
                + "Se conservan los últimos 30 diagnósticos.\n\n"
                + "Las pruebas se realizan directamente, sin utilizar el proxy "
                + "configurado para las pruebas WebView.";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_network_diagnostics;
    }

    @Override
    public List<Field> fields() {
        List<Field> fields = new ArrayList<>();

        fields.add(Field.spinner(
                "mode",
                "Tipo de diagnóstico",
                MODE_FULL,
                MODE_CONNECTIVITY,
                MODE_DNS,
                MODE_PORTS,
                MODE_COMPARE
        ));

        fields.add(Field.text(
                "host",
                "Dominio o IP de destino",
                "www.google.com"
        ));

        fields.add(Field.text(
                "connection",
                "Nombre de la conexión",
                "Conexión actual"
        ));

        fields.add(Field.spinner(
                "dns",
                "Servidores DNS",
                "Todos",
                "Google",
                "Cloudflare",
                "Quad9"
        ));

        fields.add(Field.text(
                "custom_dns",
                "DNS personalizado (opcional)",
                ""
        ));

        fields.add(Field.text(
                "ports",
                "Puertos TCP (separados por coma)",
                "53,80,443,8080"
        ));

        fields.add(Field.number(
                "timeout",
                "Tiempo máximo por prueba (ms)",
                String.valueOf(DEFAULT_TIMEOUT)
        ));

        return fields;
    }

    @Override
    public void run(Context ctx, Map<String, String> in, Output out)
            throws Exception {

        String mode = get(in, "mode");
        String host = get(in, "host");
        String connection = get(in, "connection");
        String dnsChoice = get(in, "dns");
        String customDns = get(in, "custom_dns");
        String portsText = get(in, "ports");

        int timeout = getInt(
                in,
                "timeout",
                DEFAULT_TIMEOUT,
                500,
                10000
        );

        if (host.isEmpty()) {
            out.println("ERROR: debes indicar un dominio o una dirección IP.");
            return;
        }

        if (connection.isEmpty()) {
            connection = "Conexión sin nombre";
        }

        checkCancelled(out);

        StringBuilder report = new StringBuilder();

        line(out, report, "========================================");
        line(out, report, "       DIAGNÓSTICO AVANZADO DE RED");
        line(out, report, "========================================");
        line(out, report, "Fecha: " + now());
        line(out, report, "Conexión: " + connection);
        line(out, report, "Destino: " + host);
        line(out, report, "Modo: " + mode);
        line(out, report, "Tiempo máximo: " + timeout + " ms");
        line(out, report, "");

        /*
         * Comparar conexión ejecuta las tres pruebas.
         * Después compara el informe obtenido con el anterior.
         */
        boolean compareMode = MODE_COMPARE.equals(mode);
        boolean fullMode = MODE_FULL.equals(mode) || compareMode;

        if (fullMode || MODE_CONNECTIVITY.equals(mode)) {
            runConnectivity(host, timeout, out, report);
        }

        if (fullMode || MODE_DNS.equals(mode)) {
            runDnsComparison(
                    host,
                    dnsChoice,
                    customDns,
                    timeout,
                    out,
                    report
            );
        }

        if (fullMode || MODE_PORTS.equals(mode)) {
            runPorts(host, portsText, timeout, out, report);
        }

        checkCancelled(out);

        // Guardamos el informe de las pruebas actuales antes de añadir
        // el apartado comparativo.
        String currentSummary = report.toString();

        if (compareMode) {
            comparePrevious(
                    ctx,
                    connection,
                    host,
                    currentSummary,
                    out,
                    report
            );
        }

        saveHistory(
                ctx,
                connection,
                host,
                mode,
                currentSummary
        );

        line(out, report, "");
        line(out, report, "========================================");
        line(out, report, "DIAGNÓSTICO FINALIZADO");
        line(out, report, "Historial local actualizado.");
        line(out, report, "========================================");
    }

    private void runConnectivity(
            String host,
            int timeout,
            Output out,
            StringBuilder report
    ) throws Exception {

        line(out, report, "--- CONECTIVIDAD ---");

        InetAddress[] addresses;

        try {
            long start = System.currentTimeMillis();
            addresses = InetAddress.getAllByName(host);
            long dnsTime = System.currentTimeMillis() - start;

            line(out, report, "Resolución DNS: correcta");
            line(out, report, "Tiempo de resolución: " + dnsTime + " ms");

        } catch (Exception e) {
            line(out, report, "Resolución DNS: ERROR");
            line(out, report, "Detalle: " + safeMessage(e));
            line(out, report, "");
            return;
        }

        if (addresses.length == 0) {
            line(out, report, "No se encontraron direcciones IP.");
            return;
        }

        InetAddress address = addresses[0];
        String ip = address.getHostAddress();

        line(out, report, "Dirección seleccionada: " + ip);
        line(out, report, "Direcciones encontradas: " + addresses.length);

        checkCancelled(out);

        int pingSeconds = Math.max(1, (timeout + 999) / 1000);

        try {
            boolean ping = ProcUtil.pingOnce(ip, pingSeconds);

            line(
                    out,
                    report,
                    "Respuesta ICMP: "
                            + (ping ? "RESPONDE" : "SIN RESPUESTA")
            );

        } catch (Exception e) {
            line(out, report, "Respuesta ICMP: no disponible");
            line(out, report, "Detalle: " + safeMessage(e));
        }

        checkCancelled(out);

        testTcp(address, 443, timeout, out, report);
        testTcp(address, 80, timeout, out, report);

        line(out, report, "");
    }

    private void testTcp(
            InetAddress address,
            int port,
            int timeout,
            Output out,
            StringBuilder report
    ) throws Exception {

        checkCancelled(out);

        long[] elapsed = new long[1];

        int result = Probe.tcp(
                address,
                port,
                timeout,
                elapsed
        );

        String status;

        if (result == Probe.OPEN) {
            status = "ABIERTO";
        } else if (result == Probe.CLOSED) {
            status = "CERRADO (el equipo responde)";
        } else if (result == Probe.FILTERED) {
            status = "FILTRADO / SIN RESPUESTA";
        } else {
            status = "ERROR";
        }

        line(
                out,
                report,
                "TCP " + port + ": " + status
                        + " | " + elapsed[0] + " ms"
        );
    }

    private void runDnsComparison(
            String host,
            String dnsChoice,
            String customDns,
            int timeout,
            Output out,
            StringBuilder report
    ) throws Exception {

        line(out, report, "--- COMPARACIÓN DNS ---");

        List<String[]> servers = new ArrayList<>();

        if ("Todos".equals(dnsChoice) || "Google".equals(dnsChoice)) {
            servers.add(new String[]{"Google", "8.8.8.8"});
            servers.add(new String[]{"Google secundario", "8.8.4.4"});
        }

        if ("Todos".equals(dnsChoice) || "Cloudflare".equals(dnsChoice)) {
            servers.add(new String[]{"Cloudflare", "1.1.1.1"});
            servers.add(new String[]{"Cloudflare secundario", "1.0.0.1"});
        }

        if ("Todos".equals(dnsChoice) || "Quad9".equals(dnsChoice)) {
            servers.add(new String[]{"Quad9", "9.9.9.9"});
        }

        if (!customDns.isEmpty()) {
            servers.add(new String[]{"Personalizado", customDns});
        }

        if (servers.isEmpty()) {
            line(out, report, "No hay servidores DNS seleccionados.");
            return;
        }

        line(out, report, "Dominio consultado: " + host);
        line(out, report, "Tipo de consulta: A (IPv4)");
        line(out, report, "");

        for (String[] server : servers) {
            checkCancelled(out);

            String name = server[0];
            String ip = server[1];

            if (!NetUtil.isIp(ip)) {
                line(
                        out,
                        report,
                        name + ": dirección DNS no válida (" + ip + ")"
                );
                continue;
            }

            long start = System.currentTimeMillis();

            try {
                DnsClient.Resp response = DnsClient.query(
                        ip,
                        host,
                        1,
                        timeout
                );

                long elapsed = System.currentTimeMillis() - start;

                if (response == null) {
                    line(
                            out,
                            report,
                            name + " (" + ip + "): sin respuesta"
                    );
                } else {
                    String result;

                    if (response.rcode == 0) {
                        result = "RESPUESTA CORRECTA";
                    } else {
                        result = "RESPUESTA DNS RCODE "
                                + response.rcode;
                    }

                    line(
                            out,
                            report,
                            name + " (" + ip + "): "
                                    + result
                                    + " | Tiempo DNS: " + response.ms + " ms"
                                    + " | Tiempo total: " + elapsed + " ms"
                    );
                }

            } catch (Exception e) {
                long elapsed = System.currentTimeMillis() - start;

                line(
                        out,
                        report,
                        name + " (" + ip + "): ERROR | "
                                + elapsed + " ms | " + safeMessage(e)
                );
            }
        }

        line(out, report, "");
        line(
                out,
                report,
                "Nota: los tiempos pueden variar según la conexión, "
                        + "la ruta y la respuesta del servidor DNS."
        );
        line(out, report, "");
    }

    private void runPorts(
            String host,
            String portsText,
            int timeout,
            Output out,
            StringBuilder report
    ) throws Exception {

        line(out, report, "--- PUERTOS Y SERVICIOS ---");

        InetAddress address;

        try {
            address = InetAddress.getByName(host);
        } catch (Exception e) {
            line(
                    out,
                    report,
                    "No se pudo resolver el destino: " + safeMessage(e)
            );
            return;
        }

        line(out, report, "Destino: " + address.getHostAddress());

        String[] values = portsText.split(",");
        int tested = 0;
        int open = 0;
        int closed = 0;
        int filtered = 0;
        int errors = 0;

        for (String value : values) {
            checkCancelled(out);

            int port;

            try {
                port = Integer.parseInt(value.trim());
            } catch (NumberFormatException e) {
                continue;
            }

            if (port < 1 || port > 65535) {
                continue;
            }

            long[] elapsed = new long[1];

            int result = Probe.tcp(
                    address,
                    port,
                    timeout,
                    elapsed
            );

            tested++;

            String status;

            if (result == Probe.OPEN) {
                open++;
                status = "ABIERTO";
            } else if (result == Probe.CLOSED) {
                closed++;
                status = "CERRADO";
            } else if (result == Probe.FILTERED) {
                filtered++;
                status = "FILTRADO / TIMEOUT";
            } else {
                errors++;
                status = "ERROR";
            }

            line(
                    out,
                    report,
                    "Puerto " + port
                            + " (" + Services.name(port) + "): "
                            + status + " | " + elapsed[0] + " ms"
            );
        }

        line(out, report, "");
        line(out, report, "Puertos examinados: " + tested);
        line(out, report, "Abiertos: " + open);
        line(out, report, "Cerrados: " + closed);
        line(out, report, "Filtrados: " + filtered);
        line(out, report, "Errores: " + errors);
        line(
                out,
                report,
                "Nota: un puerto abierto no garantiza que el servicio "
                        + "esté funcionando correctamente."
        );
        line(out, report, "");
    }

    private void comparePrevious(
            Context ctx,
            String connection,
            String host,
            String current,
            Output out,
            StringBuilder report
    ) throws Exception {

        line(out, report, "--- COMPARACIÓN CON EL HISTORIAL ---");

        JSONArray history = readHistory(ctx);

        if (history.length() == 0) {
            line(
                    out,
                    report,
                    "Todavía no existen diagnósticos anteriores."
            );
            line(
                    out,
                    report,
                    "Este resultado servirá como referencia para la próxima comparación."
            );
            return;
        }

        JSONObject previous = history.optJSONObject(history.length() - 1);

        if (previous == null) {
            line(
                    out,
                    report,
                    "No se encontró un diagnóstico anterior válido."
            );
            return;
        }

        line(out, report, "DIAGNÓSTICO ANTERIOR");
        line(
                out,
                report,
                "Conexión: " + previous.optString(
                        "connection",
                        "Sin nombre"
                )
        );
        line(
                out,
                report,
                "Destino: " + previous.optString(
                        "host",
                        "Desconocido"
                )
        );
        line(
                out,
                report,
                "Fecha: " + previous.optString(
                        "date",
                        "Desconocida"
                )
        );

        line(out, report, "");
        line(out, report, "DIAGNÓSTICO ACTUAL");
        line(out, report, "Conexión: " + connection);
        line(out, report, "Destino: " + host);
        line(out, report, "Fecha: " + now());

        line(out, report, "");
        line(out, report, "INFORME ANTERIOR");
        line(
                out,
                report,
                previous.optString("summary", "Sin resultados guardados")
        );

        line(out, report, "");
        line(out, report, "INFORME ACTUAL");
        line(out, report, current);

        line(
                out,
                report,
                "La comparación presenta ambos informes para revisar "
                        + "cambios en conectividad, tiempos DNS y puertos."
        );
        line(
                out,
                report,
                "Los resultados dependen de las condiciones de cada conexión."
        );
    }

    private void saveHistory(
            Context ctx,
            String connection,
            String host,
            String mode,
            String summary
    ) {

        try {
            JSONArray oldHistory = readHistory(ctx);
            JSONArray newHistory = new JSONArray();

            int start = Math.max(
                    0,
                    oldHistory.length() - MAX_HISTORY + 1
            );

            for (int i = start; i < oldHistory.length(); i++) {
                JSONObject item = oldHistory.optJSONObject(i);

                if (item != null) {
                    newHistory.put(item);
                }
            }

            JSONObject entry = new JSONObject();
            entry.put("connection", connection);
            entry.put("host", host);
            entry.put("mode", mode);
            entry.put("date", now());
            entry.put("timestamp", System.currentTimeMillis());
            entry.put("summary", summary);

            newHistory.put(entry);

            SharedPreferences prefs = ctx.getSharedPreferences(
                    PREFS,
                    Context.MODE_PRIVATE
            );

            prefs.edit()
                    .putString(KEY_HISTORY, newHistory.toString())
                    .apply();

        } catch (Exception ignored) {
            // Un error de almacenamiento no debe interrumpir el diagnóstico.
        }
    }

    private JSONArray readHistory(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences(
                PREFS,
                Context.MODE_PRIVATE
        );

        String raw = prefs.getString(KEY_HISTORY, "[]");

        try {
            return new JSONArray(raw);
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private void checkCancelled(Output out)
            throws InterruptedException {

        if (out.isCancelled() || Thread.currentThread().isInterrupted()) {
            throw new InterruptedException(
                    "Diagnóstico cancelado por el usuario."
            );
        }
    }

    private void line(
            Output out,
            StringBuilder report,
            String text
    ) {
        out.println(text);
        report.append(text).append('\n');
    }

    private String now() {
        return new SimpleDateFormat(
                "yyyy-MM-dd HH:mm:ss",
                Locale.getDefault()
        ).format(new Date());
    }

    private String safeMessage(Exception e) {
        String message = e.getMessage();

        if (message == null || message.trim().isEmpty()) {
            return e.getClass().getSimpleName();
        }

        return message;
    }
}
