
package com.certwatch.net.tools;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;

import com.certwatch.net.R;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Consulta registros DNS utilizando el servidor seleccionado.
 *
 * Permite:
 * - Seleccionar un servidor DNS conocido.
 * - Utilizar los DNS de la red activa.
 * - Introducir un servidor DNS personalizado.
 * - Consultar registros A, AAAA, MX, NS, TXT,
 *   CNAME, SOA y PTR.
 * - Realizar búsquedas inversas cuando se introduce una IP.
 */
public class DnsTool extends NetTool {

    private static final int DNS_TIMEOUT_MS = 4000;

    private static final String DEFAULT_DNS = "8.8.8.8";

    private static final Pattern SERVER_PATTERN =
            Pattern.compile("\\(([^)]+)\\)");

    private static final String[] ALL_TYPES = {
            "A", "AAAA", "MX", "NS", "TXT"
    };

    @Override
    public String id() {
        return "dns";
    }

    @Override
    public String title() {
        return "DNS / nslookup";
    }

    @Override
    public String shortDesc() {
        return "Elija el servidor DNS";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_dns;
    }

    @Override
    public String help() {
        return "Consulta registros A, AAAA, MX, NS, TXT, CNAME, SOA "
                + "y PTR. Si escribe una IP se realiza una búsqueda inversa. "
                + "Puede elegir un servidor DNS o introducir uno personalizado.";
    }

    @Override
    public List<Field> fields() {

        List<Field> fields = new ArrayList<>();

        fields.add(Field.text(
                "name",
                "Dominio o IP",
                "example.com"
        ));

        fields.add(Field.spinner(
                "type",
                "Tipo de registro",
                "A",
                "AAAA",
                "MX",
                "NS",
                "TXT",
                "CNAME",
                "SOA",
                "PTR",
                "TODOS (A, AAAA, MX, NS, TXT)"
        ));

        fields.add(Field.spinner(
                "server",
                "Servidor DNS",
                "Sistema (red actual)",
                "Google (8.8.8.8)",
                "Google (8.8.4.4)",
                "Cloudflare (1.1.1.1)",
                "Cloudflare (1.0.0.1)",
                "Quad9 (9.9.9.9)",
                "OpenDNS (208.67.222.222)",
                "AdGuard (94.140.14.14)"
        ));

        fields.add(Field.text(
                "custom",
                "Servidor personalizado (opcional, tiene prioridad)",
                ""
        ));

        return fields;
    }

    /**
     * Comprueba si la ejecución ha sido cancelada.
     */
    private static boolean cancelled(Output out) {

        return out.isCancelled()
                || Thread.currentThread().isInterrupted();
    }

    /**
     * Obtiene un servidor DNS configurado en la red activa.
     */
    private static String systemDns(Context context) {

        if (context == null) {
            return DEFAULT_DNS;
        }

        try {

            ConnectivityManager cm =
                    (ConnectivityManager) context.getSystemService(
                            Context.CONNECTIVITY_SERVICE
                    );

            if (cm == null) {
                return DEFAULT_DNS;
            }

            Network network = cm.getActiveNetwork();

            if (network == null) {
                return DEFAULT_DNS;
            }

            LinkProperties properties =
                    cm.getLinkProperties(network);

            if (properties == null
                    || properties.getDnsServers() == null
                    || properties.getDnsServers().isEmpty()) {

                return DEFAULT_DNS;
            }

            // Preferir IPv4 cuando esté disponible.
            for (InetAddress address : properties.getDnsServers()) {

                if (address instanceof Inet4Address) {
                    return address.getHostAddress();
                }
            }

            // Si no existe IPv4, utilizar el primer DNS IPv6.
            return properties.getDnsServers()
                    .get(0)
                    .getHostAddress();

        } catch (RuntimeException e) {

            return DEFAULT_DNS;
        }
    }

    /**
     * Obtiene el servidor seleccionado por el usuario.
     */
    private static String selectedServer(
            Context context,
            Map<String, String> input
    ) {

        String custom = NetUtil.hostOf(get(input, "custom"));

        if (!custom.isEmpty()) {
            return custom;
        }

        String selected = get(input, "server");

        if (selected == null || selected.trim().isEmpty()) {
            return systemDns(context);
        }

        Matcher matcher =
                SERVER_PATTERN.matcher(selected);

        if (matcher.find()) {
            return matcher.group(1).trim();
        }

        return systemDns(context);
    }

    /**
     * Valida que el servidor DNS sea una dirección IP.
     * No se permite un nombre de dominio como servidor,
     * para evitar depender de otra resolución DNS.
     */
    private static String validateServer(String server) {

        if (server == null || server.trim().isEmpty()) {

            throw new IllegalArgumentException(
                    "No se ha seleccionado un servidor DNS."
            );
        }

        server = NetUtil.stripZone(server.trim());

        if (!NetUtil.isIp(server)) {

            throw new IllegalArgumentException(
                    "El servidor DNS debe ser una dirección IP válida."
            );
        }

        return server;
    }

    @Override
    public void run(
            Context context,
            Map<String, String> input,
            Output out
    ) throws Exception {

        if (cancelled(out)) {
            return;
        }

        // -------------------------------------------------
        // 1. Obtener y validar el dominio o la IP.
        // -------------------------------------------------

        String name = NetUtil.hostOf(
                get(input, "name")
        );

        if (name.isEmpty()) {

            throw new IllegalArgumentException(
                    "Ingrese un dominio o una IP."
            );
        }

        String normalizedName = NetUtil.stripZone(name);

        // -------------------------------------------------
        // 2. Obtener y validar el servidor DNS.
        // -------------------------------------------------

        String server = validateServer(
                selectedServer(context, input)
        );

        String label;

        String custom = NetUtil.hostOf(
                get(input, "custom")
        );

        if (!custom.isEmpty()) {

            label = "personalizado";

        } else {

            String selected = get(input, "server");

            if (selected != null
                    && selected.startsWith("Sistema")) {

                label = "sistema";

            } else if (selected == null
                    || selected.trim().isEmpty()) {

                label = "sistema";

            } else {

                label = selected;
            }
        }

        if (cancelled(out)) {
            return;
        }

        // -------------------------------------------------
        // 3. Determinar los registros que se consultarán.
        // -------------------------------------------------

        String selectedType = get(input, "type");

        if (selectedType == null
                || selectedType.trim().isEmpty()) {

            selectedType = "A";
        }

        selectedType = selectedType.trim().toUpperCase(Locale.ROOT);

        List<String> types = new ArrayList<>();

        String queryName = normalizedName;

        if (NetUtil.isIp(normalizedName)) {

            // Las direcciones IP se convierten a consultas PTR.
            queryName = DnsClient.reverseName(normalizedName);

            types.add("PTR");

            out.println(
                    "(Se detectó una IP: búsqueda inversa PTR)"
            );

        } else if (selectedType.startsWith("TODOS")) {

            for (String type : ALL_TYPES) {
                types.add(type);
            }

        } else {

            // Validar el tipo antes de iniciar las consultas.
            DnsClient.typeCode(selectedType);

            types.add(selectedType);
        }

        if (cancelled(out)) {
            return;
        }

        // -------------------------------------------------
        // 4. Mostrar información de la consulta.
        // -------------------------------------------------

        out.println(
                "Servidor: " + server + "#53 (" + label + ")"
        );

        out.println(
                "Consulta: " + queryName
        );

        out.println(
                "Tiempo máximo por consulta: "
                        + DNS_TIMEOUT_MS
                        + " ms"
        );

        // -------------------------------------------------
        // 5. Ejecutar las consultas DNS.
        // -------------------------------------------------

        for (String type : types) {

            if (cancelled(out)) {
                return;
            }

            out.println("");
            out.println("── Registros " + type + " ──");

            try {

                DnsClient.Resp response =
                        DnsClient.query(
                                server,
                                queryName,
                                DnsClient.typeCode(type),
                                DNS_TIMEOUT_MS
                        );

                if (cancelled(out)) {
                    return;
                }

                // -----------------------------------------
                // Estado de la respuesta.
                // -----------------------------------------

                out.println(
                        "Estado: "
                                + DnsClient.rcodeName(response.rcode)
                                + " · "
                                + response.ms
                                + " ms · "
                                + (response.viaTcp ? "TCP" : "UDP")
                                + (response.aa
                                ? " · autoritativa"
                                : " · no autoritativa")
                );

                // -----------------------------------------
                // Registros de respuesta.
                // -----------------------------------------

                if (response.answers.isEmpty()) {

                    if (response.rcode == 0) {

                        out.println(
                                "(sin registros de este tipo)"
                        );
                    }

                } else {

                    out.println("Respuestas:");

                    for (DnsClient.Rec record : response.answers) {

                        if (cancelled(out)) {
                            return;
                        }

                        printRecord(out, record, false);
                    }
                }

                // -----------------------------------------
                // Registros de autoridad.
                // -----------------------------------------

                if (response.answers.isEmpty()
                        && !response.authority.isEmpty()) {

                    out.println("");
                    out.println("Autoridad:");

                    for (DnsClient.Rec record : response.authority) {

                        if (cancelled(out)) {
                            return;
                        }

                        printRecord(out, record, true);
                    }
                }

                // -----------------------------------------
                // Registros adicionales.
                // -----------------------------------------

                if (!response.additional.isEmpty()) {

                    out.println("");
                    out.println("Registros adicionales:");

                    for (DnsClient.Rec record : response.additional) {

                        if (cancelled(out)) {
                            return;
                        }

                        printRecord(out, record, true);
                    }
                }

                if (response.tc) {

                    out.println(
                            "Advertencia: la respuesta recibida "
                                    + "indica truncamiento."
                    );
                }

            } catch (SocketTimeoutException e) {

                out.println(
                        "Tiempo de espera agotado: "
                                + server
                                + " no respondió."
                );

            } catch (Exception e) {

                if (cancelled(out)) {
                    return;
                }

                String message = e.getMessage();

                out.println(
                        "Error: "
                                + (message == null
                                ? e.getClass().getSimpleName()
                                : message)
                );
            }
        }

        if (!cancelled(out)) {

            out.println("");
            out.println("Consulta DNS finalizada.");
        }
    }

    /**
     * Presenta un registro DNS con formato uniforme.
     */
    private static void printRecord(
            Output out,
            DnsClient.Rec record,
            boolean indented
    ) {

        String prefix = indented ? "  " : "";

        out.println(
                String.format(
                        Locale.ROOT,
                        "%s%-30s %6d  %-6s %s",
                        prefix,
                        trim(record.name),
                        record.ttl,
                        DnsClient.typeName(record.type),
                        record.data == null ? "" : record.data
                )
        );
    }

    /**
     * Elimina el punto final de los nombres DNS.
     */
    private static String trim(String name) {

        if (name == null) {
            return "";
        }

        return name.endsWith(".") && name.length() > 1
                ? name.substring(0, name.length() - 1)
                : name;
    }
}
