
package com.certwatch.net.tools;

import android.content.Context;
import android.content.SharedPreferences;

import com.certwatch.net.R;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class NetworkDiagnosticsTool extends NetTool {

    private static final String PREFS = "certwatch_network_diagnostics";
    private static final String KEY_HISTORY = "history";

    private static final int MAX_HISTORY = 30;
    private static final int MAX_PORTS = 32;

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
                + "Incluye una evaluación orientativa de 0 a 100 y un semáforo "
                + "según las pruebas realizadas.\n\n"
                + "Los resultados se guardan localmente en el teléfono. "
                + "Se conservan los últimos 30 diagnósticos.\n\n"
                + "Las pruebas DNS utilizan un tiempo máximo por servidor. "
                + "Las pruebas TCP se realizan directamente, sin proxy.";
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
    public void run(
            Context ctx,
            Map<String, String> in,
            Output out
    ) throws Exception {

        String mode = get(in, "mode");
        String host = get(in, "host").trim();
        String connection = get(in, "connection").trim();
        String dnsChoice = get(in, "dns");
        String customDns = get(in, "custom_dns").trim();
        String portsText = get(in, "ports");

        int timeout = getInt(
                in,
                "timeout",
                DEFAULT_TIMEOUT,
                500,
                10000
        );

        if (host.isEmpty()) {
            out.println(
                    "ERROR: debes indicar un dominio o una dirección IP."
            );
            return;
        }

        if (connection.isEmpty()) {
            connection = "Conexión sin nombre";
        }

        if (mode.isEmpty()) {
            mode = MODE_FULL;
        }

        checkCancelled(out);

        StringBuilder report = new StringBuilder();
        JSONObject metrics = new JSONObject();

        metrics.put("connectivityScore", -1);
        metrics.put("dnsScore", -1);

        line(out, report, "========================================");
        line(out, report, "       DIAGNÓSTICO AVANZADO DE RED");
        line(out, report, "========================================");
        line(out, report, "Fecha: " + now());
        line(out, report, "Conexión: " + connection);
        line(out, report, "Destino: " + host);
        line(out, report, "Modo: " + mode);
        line(out, report, "Tiempo máximo: " + timeout + " ms por prueba");
        line(out, report, "");

        boolean compareMode = MODE_COMPARE.equals(mode);

        boolean fullMode =
                MODE_FULL.equals(mode) || compareMode;

        if (fullMode || MODE_CONNECTIVITY.equals(mode)) {

            runConnectivity(
                    host,
                    timeout,
                    out,
                    report,
                    metrics
            );
        }

        if (fullMode || MODE_DNS.equals(mode)) {

            runDnsComparison(
                    host,
                    dnsChoice,
                    customDns,
                    timeout,
                    out,
                    report,
                    metrics
            );
        }

        if (fullMode || MODE_PORTS.equals(mode)) {

            runPorts(
                    host,
                    portsText,
                    timeout,
                    out,
                    report,
                    metrics
            );
        }

        checkCancelled(out);

        addEvaluation(metrics, out, report);

        String currentSummary = report.toString();

        if (compareMode) {

            comparePrevious(
                    ctx,
                    connection,
                    host,
                    currentSummary,
                    metrics,
                    out,
                    report
            );
        }

        saveHistory(
                ctx,
                connection,
                host,
                mode,
                currentSummary,
                metrics
        );

        line(out, report, "");
        line(out, report, "========================================");
        line(out, report, "DIAGNÓSTICO FINALIZADO");
        line(out, report, "Historial local actualizado.");
        line(out, report, "========================================");
    }

    // =========================================================
    // CONECTIVIDAD
    // =========================================================

    private void runConnectivity(
            String host,
            int timeout,
            Output out,
            StringBuilder report,
            JSONObject metrics
    ) throws Exception {

        line(out, report, "--- CONECTIVIDAD ---");

        JSONObject connectivity = new JSONObject();
        JSONObject tcpResults = new JSONObject();

        metrics.put("connectivity", connectivity);

        InetAddress[] addresses;

        try {

            long start = System.nanoTime();

            addresses = InetAddress.getAllByName(host);

            long resolveTime =
                    (System.nanoTime() - start) / 1_000_000L;

            connectivity.put("resolved", true);
            connectivity.put("resolveMs", resolveTime);

            line(out, report, "Resolución DNS: correcta");
            line(
                    out,
                    report,
                    "Tiempo de resolución: " + resolveTime + " ms"
            );

        } catch (Exception e) {

            checkCancelled(out);

            connectivity.put("resolved", false);
            connectivity.put("resolveMs", -1);
            connectivity.put("tcp", tcpResults);

            metrics.put("connectivityScore", -1);

            line(out, report, "Resolución DNS: ERROR");
            line(out, report, "Detalle: " + safeMessage(e));
            line(out, report, "");

            return;
        }

        if (addresses == null || addresses.length == 0) {

            connectivity.put("resolved", false);
            connectivity.put("tcp", tcpResults);

            metrics.put("connectivityScore", -1);

            line(out, report, "No se encontraron direcciones IP.");

            return;
        }

        InetAddress address = addresses[0];

        String ip = address.getHostAddress();

        connectivity.put("ip", ip);
        connectivity.put("tcp", tcpResults);

        line(out, report, "Dirección seleccionada: " + ip);
        line(
                out,
                report,
                "Direcciones encontradas: " + addresses.length
        );

        checkCancelled(out);

        int pingSeconds = Math.max(1, (timeout + 999) / 1000);

        try {

            boolean ping = ProcUtil.pingOnce(ip, pingSeconds);

            connectivity.put(
                    "ping",
                    ping ? "RESPONDE" : "SIN RESPUESTA"
            );

            line(
                    out,
                    report,
                    "Respuesta ICMP: "
                            + (ping ? "RESPONDE" : "SIN RESPUESTA")
            );

        } catch (Exception e) {

            checkCancelled(out);

            connectivity.put("ping", "NO DISPONIBLE");

            line(out, report, "Respuesta ICMP: no disponible");
            line(out, report, "Detalle: " + safeMessage(e));
        }

        checkCancelled(out);

        testTcp(
                address,
                443,
                timeout,
                out,
                report,
                tcpResults
        );

        testTcp(
                address,
                80,
                timeout,
                out,
                report,
                tcpResults
        );

        int score = calculateConnectivityScore(tcpResults);

        metrics.put("connectivityScore", score);

        line(out, report, "");
    }

    private void testTcp(
            InetAddress address,
            int port,
            int timeout,
            Output out,
            StringBuilder report,
            JSONObject tcpResults
    ) throws Exception {

        checkCancelled(out);

        long[] elapsed = new long[1];

        int result;

        // CORRECCIÓN: un error TCP individual no debe detener
        // todo el diagnóstico.
        try {

            result = Probe.tcp(
                    address,
                    port,
                    timeout,
                    elapsed
            );

        } catch (Exception e) {

            if (e instanceof InterruptedException) {
                throw e;
            }

            checkCancelled(out);

            JSONObject item = new JSONObject();

            item.put("status", "ERROR");
            item.put("ms", -1);
            item.put("error", safeMessage(e));

            tcpResults.put(String.valueOf(port), item);

            line(
                    out,
                    report,
                    "TCP " + port + ": ERROR | " + safeMessage(e)
            );

            return;
        }

        String status;

        if (result == Probe.OPEN) {
            status = "ABIERTO";
        } else if (result == Probe.CLOSED) {
            status = "CERRADO";
        } else if (result == Probe.FILTERED) {
            status = "FILTRADO";
        } else {
            status = "ERROR";
        }

        JSONObject item = new JSONObject();

        item.put("status", status);
        item.put("ms", elapsed[0]);

        tcpResults.put(String.valueOf(port), item);

        String displayStatus;

        if (result == Probe.CLOSED) {
            displayStatus = "CERRADO (el equipo responde)";
        } else if (result == Probe.FILTERED) {
            displayStatus = "FILTRADO / SIN RESPUESTA";
        } else {
            displayStatus = status;
        }

        line(
                out,
                report,
                "TCP " + port + ": " + displayStatus
                        + " | " + elapsed[0] + " ms"
        );
    }

    private int calculateConnectivityScore(
            JSONObject tcpResults
    ) {

        int total = 0;
        int tested = 0;

        int[] ports = {443, 80};

        for (int port : ports) {

            JSONObject item = tcpResults.optJSONObject(
                    String.valueOf(port)
            );

            if (item == null) {
                continue;
            }

            String status = item.optString("status", "");

            if ("ABIERTO".equals(status)) {

                total += 100;
                tested++;

            } else if ("CERRADO".equals(status)) {

                total += 80;
                tested++;

            } else if ("FILTRADO".equals(status)) {

                total += 30;
                tested++;
            }
        }

        if (tested == 0) {
            return -1;
        }

        return Math.round((float) total / tested);
    }

    // =========================================================
    // COMPARACIÓN DNS
    // =========================================================

    private void runDnsComparison(
            String host,
            String dnsChoice,
            String customDns,
            int timeout,
            Output out,
            StringBuilder report,
            JSONObject metrics
    ) throws Exception {

        line(out, report, "--- COMPARACIÓN DNS ---");

        List<String[]> servers = new ArrayList<>();

        if ("Todos".equals(dnsChoice)
                || "Google".equals(dnsChoice)) {

            servers.add(new String[]{"Google", "8.8.8.8"});
            servers.add(new String[]{"Google secundario", "8.8.4.4"});
        }

        if ("Todos".equals(dnsChoice)
                || "Cloudflare".equals(dnsChoice)) {

            servers.add(new String[]{"Cloudflare", "1.1.1.1"});
            servers.add(new String[]{"Cloudflare secundario", "1.0.0.1"});
        }

        if ("Todos".equals(dnsChoice)
                || "Quad9".equals(dnsChoice)) {

            servers.add(new String[]{"Quad9", "9.9.9.9"});
        }

        if (!customDns.isEmpty()) {

            servers.add(new String[]{"Personalizado", customDns});
        }

        JSONArray dnsResults = new JSONArray();

        metrics.put("dns", dnsResults);

        if (servers.isEmpty()) {

            line(out, report, "No hay servidores DNS seleccionados.");

            return;
        }

        line(out, report, "Dominio consultado: " + host);
        line(out, report, "Tipo de consulta: A (IPv4)");
        line(out, report, "");

        int totalScore = 0;
        int scoredServers = 0;

        for (String[] server : servers) {

            checkCancelled(out);

            String name = server[0];
            String ip = server[1];

            JSONObject item = new JSONObject();

            item.put("name", name);
            item.put("ip", ip);

            dnsResults.put(item);

            if (!NetUtil.isIp(ip)) {

                item.put("status", "INVALID");
                item.put("ms", -1);

                line(
                        out,
                        report,
                        name + ": dirección DNS no válida (" + ip + ")"
                );

                continue;
            }

            long start = System.nanoTime();

            try {

                DnsClient.Resp response = DnsClient.query(
                        ip,
                        host,
                        1,
                        timeout
                );

                checkCancelled(out);

                long elapsed =
                        (System.nanoTime() - start) / 1_000_000L;

                if (response == null) {

                    item.put("status", "TIMEOUT");
                    item.put("ms", -1);

                    line(
                            out,
                            report,
                            name + " (" + ip + "): sin respuesta"
                    );

                } else {

                    item.put("ms", response.ms);
                    item.put("rcode", response.rcode);
                    item.put("viaTcp", response.viaTcp);

                    String result;
                    int serverScore;

                    if (response.rcode == 0) {

                        result = "RESPUESTA CORRECTA";

                        item.put("status", "OK");

                        serverScore = dnsLatencyScore(response.ms);

                    } else {

                        result = "RESPUESTA DNS RCODE "
                                + response.rcode;

                        item.put("status", "RCODE");

                        serverScore = 40;
                    }

                    totalScore += serverScore;
                    scoredServers++;

                    line(
                            out,
                            report,
                            name + " (" + ip + "): "
                                    + result
                                    + " | Tiempo DNS: " + response.ms + " ms"
                                    + " | Tiempo total: " + elapsed + " ms"
                                    + (response.viaTcp ? " | TCP" : " | UDP")
                    );
                }

            } catch (Exception e) {

                checkCancelled(out);

                long elapsed =
                        (System.nanoTime() - start) / 1_000_000L;

                boolean timeoutError =
                        e instanceof SocketTimeoutException
                                || (e.getMessage() != null
                                && e.getMessage().toLowerCase(Locale.ROOT)
                                .contains("timed out"));

                item.put(
                        "status",
                        timeoutError ? "TIMEOUT" : "ERROR"
                );

                item.put("ms", -1);
                item.put("error", safeMessage(e));

                line(
                        out,
                        report,
                        name + " (" + ip + "): "
                                + (timeoutError ? "TIEMPO AGOTADO" : "ERROR")
                                + " | " + elapsed + " ms | "
                                + safeMessage(e)
                );
            }
        }

        if (scoredServers > 0) {

            metrics.put(
                    "dnsScore",
                    Math.round((float) totalScore / scoredServers)
            );

        } else {

            metrics.put("dnsScore", -1);
        }

        line(out, report, "");

        line(
                out,
                report,
                "Nota: los tiempos pueden variar según la conexión, "
                        + "la ruta y la respuesta del servidor DNS."
        );

        line(
                out,
                report,
                "Los errores, tiempos agotados y servidores no válidos "
                        + "no se utilizan para calcular la puntuación DNS."
        );

        line(out, report, "");
    }

    private int dnsLatencyScore(long ms) {

        if (ms <= 100) {
            return 100;
        } else if (ms <= 250) {
            return 85;
        } else if (ms <= 500) {
            return 65;
        } else if (ms <= 1000) {
            return 40;
        }

        return 20;
    }

    // =========================================================
    // PUERTOS Y SERVICIOS
    // =========================================================

    private void runPorts(
            String host,
            String portsText,
            int timeout,
            Output out,
            StringBuilder report,
            JSONObject metrics
    ) throws Exception {

        line(out, report, "--- PUERTOS Y SERVICIOS ---");

        JSONArray portResults = new JSONArray();

        metrics.put("ports", portResults);

        InetAddress address;

        try {

            address = InetAddress.getByName(host);

        } catch (Exception e) {

            checkCancelled(out);

            line(
                    out,
                    report,
                    "No se pudo resolver el destino: " + safeMessage(e)
            );

            return;
        }

        line(out, report, "Destino: " + address.getHostAddress());

        Set<Integer> ports = new LinkedHashSet<>();

        int invalid = 0;
        int duplicates = 0;
        int totalValid = 0;

        String[] values = portsText.split(",");

        for (String value : values) {

            String text = value.trim();

            if (text.isEmpty()) {
                continue;
            }

            int port;

            try {

                port = Integer.parseInt(text);

            } catch (NumberFormatException e) {

                invalid++;
                continue;
            }

            if (port < 1 || port > 65535) {

                invalid++;
                continue;
            }

            totalValid++;

            if (!ports.add(port)) {
                duplicates++;
            }
        }

        if (ports.isEmpty()) {

            line(
                    out,
                    report,
                    "No se encontraron puertos válidos para examinar."
            );

            line(out, report, "Valores incorrectos: " + invalid);

            return;
        }

        if (ports.size() > MAX_PORTS) {

            line(
                    out,
                    report,
                    "AVISO: se limitará la prueba a "
                            + MAX_PORTS + " puertos."
            );
        }

        int tested = 0;
        int open = 0;
        int closed = 0;
        int filtered = 0;
        int errors = 0;

        for (int port : ports) {

            checkCancelled(out);

            if (tested >= MAX_PORTS) {
                break;
            }

            long[] elapsed = new long[1];

            int result;

            // CORRECCIÓN PRINCIPAL:
            // si Probe.tcp falla en un puerto, se registra el error
            // y se continúa con el siguiente puerto.
            try {

                result = Probe.tcp(
                        address,
                        port,
                        timeout,
                        elapsed
                );

            } catch (Exception e) {

                if (e instanceof InterruptedException) {
                    throw e;
                }

                checkCancelled(out);

                tested++;
                errors++;

                JSONObject item = new JSONObject();

                item.put("port", port);
                item.put("status", "ERROR");
                item.put("ms", -1);
                item.put("service", Services.name(port));
                item.put("error", safeMessage(e));

                portResults.put(item);

                line(
                        out,
                        report,
                        "Puerto " + port
                                + " (" + Services.name(port) + "): "
                                + "ERROR | " + safeMessage(e)
                );

                continue;
            }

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
                status = "FILTRADO";

            } else {

                errors++;
                status = "ERROR";
            }

            JSONObject item = new JSONObject();

            item.put("port", port);
            item.put("status", status);
            item.put("ms", elapsed[0]);
            item.put("service", Services.name(port));

            portResults.put(item);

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

        line(out, report, "Valores incorrectos: " + invalid);
        line(out, report, "Puertos repetidos: " + duplicates);

        if (totalValid > MAX_PORTS) {

            line(
                    out,
                    report,
                    "Puertos omitidos por límite: "
                            + (totalValid - tested - duplicates)
            );
        }

        line(
                out,
                report,
                "Nota: un puerto abierto no garantiza que el servicio "
                        + "esté funcionando correctamente."
        );

        line(out, report, "");
    }

    // =========================================================
    // EVALUACIÓN GENERAL
    // =========================================================

    private void addEvaluation(
            JSONObject metrics,
            Output out,
            StringBuilder report
    ) throws Exception {

        line(out, report, "--- EVALUACIÓN GENERAL ---");

        int connectivityScore =
                metrics.optInt("connectivityScore", -1);

        int dnsScore =
                metrics.optInt("dnsScore", -1);

        int total = 0;
        int categories = 0;

        if (connectivityScore >= 0) {

            total += connectivityScore;
            categories++;
        }

        if (dnsScore >= 0) {

            total += dnsScore;
            categories++;
        }

        if (categories == 0) {

            metrics.put("score", -1);
            metrics.put("trafficLight", "NO EVALUADO");

            line(
                    out,
                    report,
                    "Puntuación: no disponible para este tipo de prueba."
            );

            line(
                    out,
                    report,
                    "No existen suficientes resultados válidos para "
                            + "calcular una evaluación general."
            );

            line(
                    out,
                    report,
                    "Los puertos se muestran como información, "
                            + "pero no determinan por sí solos la calidad "
                            + "de la conexión."
            );

            line(out, report, "");

            return;
        }

        int score = Math.round((float) total / categories);

        String light;

        if (score >= 80) {

            light = "VERDE";

        } else if (score >= 50) {

            light = "AMARILLO";

        } else {

            light = "ROJO";
        }

        metrics.put("score", score);
        metrics.put("trafficLight", light);

        line(out, report, "Semáforo: " + light);

        line(
                out,
                report,
                "Puntuación general: " + score + " / 100"
        );

        if (connectivityScore >= 0) {

            line(
                    out,
                    report,
                    "Evaluación de conectividad: "
                            + connectivityScore + " / 100"
            );
        }

        if (dnsScore >= 0) {

            line(
                    out,
                    report,
                    "Evaluación DNS: " + dnsScore + " / 100"
            );
        }

        line(
                out,
                report,
                "La puntuación es orientativa y depende de las pruebas realizadas."
        );

        line(
                out,
                report,
                "ICMP y los puertos cerrados no se consideran por sí solos "
                        + "una prueba de falta de Internet."
        );

        line(out, report, "");
    }

    // =========================================================
    // COMPARACIÓN CON EL HISTORIAL
    // =========================================================

    private void comparePrevious(
            Context ctx,
            String connection,
            String host,
            String current,
            JSONObject currentMetrics,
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
                    "Este resultado servirá como referencia para "
                            + "la próxima comparación."
            );

            return;
        }

        JSONObject previous = findPrevious(
                history,
                connection,
                host
        );

        if (previous == null) {

            line(
                    out,
                    report,
                    "No existe un diagnóstico anterior del mismo destino."
            );

            line(
                    out,
                    report,
                    "Este resultado servirá como referencia "
                            + "para futuras comparaciones."
            );

            return;
        }

        String previousConnection =
                previous.optString("connection", "Sin nombre");

        boolean differentConnection =
                !previousConnection.equalsIgnoreCase(connection);

        line(out, report, "DIAGNÓSTICO ANTERIOR");

        line(
                out,
                report,
                "Conexión: " + previousConnection
        );

        line(
                out,
                report,
                "Destino: " + previous.optString("host", "Desconocido")
        );

        line(
                out,
                report,
                "Fecha: " + previous.optString("date", "Desconocida")
        );

        line(out, report, "");

        line(out, report, "DIAGNÓSTICO ACTUAL");

        line(out, report, "Conexión: " + connection);
        line(out, report, "Destino: " + host);
        line(out, report, "Fecha: " + now());

        line(out, report, "");

        if (differentConnection) {

            line(
                    out,
                    report,
                    "Comparación entre conexiones diferentes."
            );

        } else {

            line(
                    out,
                    report,
                    "Comparación con la última prueba disponible "
                            + "de esta misma conexión."
            );
        }

        JSONObject previousMetrics =
                previous.optJSONObject("metrics");

        line(out, report, "");
        line(out, report, "--- CAMBIOS DETECTADOS ---");

        if (previousMetrics == null) {

            line(
                    out,
                    report,
                    "El diagnóstico anterior no contiene métricas estructuradas."
            );

            line(
                    out,
                    report,
                    "Se muestran los informes completos para "
                            + "su comparación manual."
            );

        } else {

            compareScores(
                    previousMetrics,
                    currentMetrics,
                    out,
                    report
            );

            compareConnectivity(
                    previousMetrics,
                    currentMetrics,
                    out,
                    report
            );

            compareDns(
                    previousMetrics,
                    currentMetrics,
                    out,
                    report
            );

            comparePorts(
                    previousMetrics,
                    currentMetrics,
                    out,
                    report
            );
        }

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
                "Los resultados dependen de las condiciones "
                        + "de cada conexión."
        );
    }

    private JSONObject findPrevious(
            JSONArray history,
            String connection,
            String host
    ) {

        JSONObject sameConnection = null;
        JSONObject differentConnection = null;

        String normalizedHost = normalizeHost(host);

        for (int i = history.length() - 1; i >= 0; i--) {

            JSONObject item = history.optJSONObject(i);

            if (item == null) {
                continue;
            }

            // Solo comparar el mismo destino.
            String oldHost = item.optString("host", "");

            if (!normalizeHost(oldHost).equals(normalizedHost)) {
                continue;
            }

            // Comparar únicamente diagnósticos completos. Los modos
            // individuales (DNS, puertos o conectividad) no contienen
            // necesariamente las mismas métricas.
            String oldMode = item.optString("mode", "");

            boolean comparableMode =
                    MODE_FULL.equals(oldMode)
                    || MODE_COMPARE.equals(oldMode);

            if (!comparableMode) {
                continue;
            }

            String oldConnection =
                    item.optString("connection", "");

            if (oldConnection.equalsIgnoreCase(connection)) {

                if (sameConnection == null) {
                    sameConnection = item;
                }

            } else if (differentConnection == null) {

                differentConnection = item;
            }
        }

        // Preferir la última prueba de una conexión distinta.
        // Si no existe, utilizar la última prueba completa de la actual.
        return differentConnection != null
                ? differentConnection
                : sameConnection;
    }

    private String normalizeHost(String host) {

        if (host == null) {
            return "";
        }

        String value = host.trim().toLowerCase(Locale.ROOT);

        while (value.endsWith(".") && value.length() > 1) {
            value = value.substring(0, value.length() - 1);
        }

        return value;
    }

    private void compareScores(
            JSONObject previous,
            JSONObject current,
            Output out,
            StringBuilder report
    ) {

        int oldScore = previous.optInt("score", -1);
        int newScore = current.optInt("score", -1);

        if (oldScore < 0 || newScore < 0) {

            line(
                    out,
                    report,
                    "Puntuación: no hay dos evaluaciones comparables."
            );

            return;
        }

        int difference = newScore - oldScore;

        line(
                out,
                report,
                "Puntuación: " + oldScore + " → " + newScore
                        + " (" + signed(difference) + " puntos)"
        );

        if (difference > 0) {

            line(out, report, "Resultado: MEJORÓ la puntuación general.");

        } else if (difference < 0) {

            line(out, report, "Resultado: EMPEORÓ la puntuación general.");

        } else {

            line(out, report, "Resultado: la puntuación se mantiene igual.");
        }
    }

    private void compareConnectivity(
            JSONObject previous,
            JSONObject current,
            Output out,
            StringBuilder report
    ) throws Exception {

        JSONObject oldConn =
                previous.optJSONObject("connectivity");

        JSONObject newConn =
                current.optJSONObject("connectivity");

        if (oldConn == null || newConn == null) {

            line(
                    out,
                    report,
                    "Conectividad: no hay dos pruebas comparables."
            );

            return;
        }

        line(out, report, "Conectividad:");

        boolean oldResolved =
                oldConn.optBoolean("resolved", false);

        boolean newResolved =
                newConn.optBoolean("resolved", false);

        if (oldResolved != newResolved) {

            line(
                    out,
                    report,
                    "Resolución: "
                            + (oldResolved ? "correcta" : "fallida")
                            + " → "
                            + (newResolved ? "correcta" : "fallida")
            );

        } else {

            line(
                    out,
                    report,
                    "Resolución: sin cambios ("
                            + (newResolved ? "correcta" : "fallida")
                            + ")."
            );
        }

        long oldResolve =
                oldConn.optLong("resolveMs", -1);

        long newResolve =
                newConn.optLong("resolveMs", -1);

        compareTime(
                "Tiempo de resolución",
                oldResolve,
                newResolve,
                out,
                report
        );

        JSONObject oldTcp = oldConn.optJSONObject("tcp");
        JSONObject newTcp = newConn.optJSONObject("tcp");

        if (oldTcp == null || newTcp == null) {
            return;
        }

        compareTcpPort(443, oldTcp, newTcp, out, report);
        compareTcpPort(80, oldTcp, newTcp, out, report);
    }

    private void compareTcpPort(
            int port,
            JSONObject oldTcp,
            JSONObject newTcp,
            Output out,
            StringBuilder report
    ) {

        JSONObject oldItem =
                oldTcp.optJSONObject(String.valueOf(port));

        JSONObject newItem =
                newTcp.optJSONObject(String.valueOf(port));

        if (oldItem == null || newItem == null) {
            return;
        }

        String oldStatus =
                oldItem.optString("status", "DESCONOCIDO");

        String newStatus =
                newItem.optString("status", "DESCONOCIDO");

        if (!oldStatus.equals(newStatus)) {

            line(
                    out,
                    report,
                    "TCP " + port + ": " + oldStatus + " → " + newStatus
            );

        } else {

            line(
                    out,
                    report,
                    "TCP " + port + ": sin cambios (" + newStatus + ")."
            );
        }

        compareTime(
                "Tiempo TCP " + port,
                oldItem.optLong("ms", -1),
                newItem.optLong("ms", -1),
                out,
                report
        );
    }

    private void compareDns(
            JSONObject previous,
            JSONObject current,
            Output out,
            StringBuilder report
    ) {

        JSONArray oldDns = previous.optJSONArray("dns");
        JSONArray newDns = current.optJSONArray("dns");

        if (oldDns == null || newDns == null) {

            line(
                    out,
                    report,
                    "DNS: no hay dos pruebas comparables."
            );

            return;
        }

        line(out, report, "Servidores DNS:");

        Map<String, JSONObject> oldByIp = new HashMap<>();

        for (int i = 0; i < oldDns.length(); i++) {

            JSONObject item = oldDns.optJSONObject(i);

            if (item != null) {

                String ip = item.optString("ip", "");

                if (!ip.isEmpty()) {
                    oldByIp.put(ip, item);
                }
            }
        }

        int compared = 0;

        for (int i = 0; i < newDns.length(); i++) {

            JSONObject newItem = newDns.optJSONObject(i);

            if (newItem == null) {
                continue;
            }

            String ip = newItem.optString("ip", "");

            JSONObject oldItem = oldByIp.get(ip);

            if (oldItem == null) {
                continue;
            }

            compared++;

            String name = newItem.optString("name", ip);

            String oldStatus =
                    oldItem.optString("status", "DESCONOCIDO");

            String newStatus =
                    newItem.optString("status", "DESCONOCIDO");

            if (!oldStatus.equals(newStatus)) {

                line(
                        out,
                        report,
                        name + ": " + oldStatus + " → " + newStatus
                );

            } else {

                line(
                        out,
                        report,
                        name + ": estado sin cambios (" + newStatus + ")."
                );
            }

            compareTime(
                    name + " (" + ip + ")",
                    oldItem.optLong("ms", -1),
                    newItem.optLong("ms", -1),
                    out,
                    report
            );
        }

        if (compared == 0) {

            line(
                    out,
                    report,
                    "No hay servidores DNS coincidentes "
                            + "entre ambos diagnósticos."
            );
        }
    }

    private void comparePorts(
            JSONObject previous,
            JSONObject current,
            Output out,
            StringBuilder report
    ) {

        JSONArray oldPorts = previous.optJSONArray("ports");
        JSONArray newPorts = current.optJSONArray("ports");

        if (oldPorts == null || newPorts == null) {

            line(
                    out,
                    report,
                    "Puertos: no hay dos pruebas comparables."
            );

            return;
        }

        line(out, report, "Puertos TCP:");

        Map<Integer, JSONObject> oldByPort = new HashMap<>();

        for (int i = 0; i < oldPorts.length(); i++) {

            JSONObject item = oldPorts.optJSONObject(i);

            if (item != null) {

                oldByPort.put(
                        item.optInt("port", -1),
                        item
                );
            }
        }

        int compared = 0;

        for (int i = 0; i < newPorts.length(); i++) {

            JSONObject newItem = newPorts.optJSONObject(i);

            if (newItem == null) {
                continue;
            }

            int port = newItem.optInt("port", -1);

            JSONObject oldItem = oldByPort.get(port);

            if (oldItem == null) {
                continue;
            }

            compared++;

            String oldStatus =
                    oldItem.optString("status", "DESCONOCIDO");

            String newStatus =
                    newItem.optString("status", "DESCONOCIDO");

            if (!oldStatus.equals(newStatus)) {

                line(
                        out,
                        report,
                        "Puerto " + port + ": "
                                + oldStatus + " → " + newStatus
                );

            } else {

                line(
                        out,
                        report,
                        "Puerto " + port + ": sin cambios ("
                                + newStatus + ")."
                );
            }

            compareTime(
                    "Tiempo puerto " + port,
                    oldItem.optLong("ms", -1),
                    newItem.optLong("ms", -1),
                    out,
                    report
            );
        }

        if (compared == 0) {

            line(
                    out,
                    report,
                    "No hay puertos coincidentes entre ambos diagnósticos."
            );
        }
    }

    private void compareTime(
            String label,
            long oldMs,
            long newMs,
            Output out,
            StringBuilder report
    ) {

        if (oldMs < 0 || newMs < 0) {
            return;
        }

        long difference = newMs - oldMs;

        String result;

        if (difference < 0) {

            result = "mejoró";

        } else if (difference > 0) {

            result = "aumentó";

        } else {

            result = "sin cambios";
        }

        line(
                out,
                report,
                label + ": " + oldMs + " ms → " + newMs
                        + " ms (" + result + ", "
                        + signed(difference) + " ms)."
        );
    }

    private String signed(long value) {

        return value > 0
                ? "+" + value
                : String.valueOf(value);
    }

    // =========================================================
    // HISTORIAL
    // =========================================================

    private void saveHistory(
            Context ctx,
            String connection,
            String host,
            String mode,
            String summary,
            JSONObject metrics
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
            entry.put("metrics", metrics);

            newHistory.put(entry);

            SharedPreferences prefs = ctx.getSharedPreferences(
                    PREFS,
                    Context.MODE_PRIVATE
            );

            prefs.edit()
                    .putString(KEY_HISTORY, newHistory.toString())
                    .apply();

        } catch (Exception ignored) {

            // Un error de almacenamiento no debe interrumpir
            // el diagnóstico.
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

    // =========================================================
    // UTILIDADES
    // =========================================================

    private void checkCancelled(Output out)
            throws InterruptedException {

        if (out.isCancelled()
                || Thread.currentThread().isInterrupted()) {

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
