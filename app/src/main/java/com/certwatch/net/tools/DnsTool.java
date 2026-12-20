
package com.certwatch.net.tools;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;

import com.certwatch.net.R;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Consulta registros DNS utilizando el servidor seleccionado.
 */
public class DnsTool extends NetTool {

    private static final int DNS_TIMEOUT_MS = 4000;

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

        List<Field> f = new ArrayList<>();

        f.add(Field.text(
                "name",
                "Dominio o IP",
                "example.com"
        ));

        f.add(Field.spinner(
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

        f.add(Field.spinner(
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

        f.add(Field.text(
                "custom",
                "Servidor personalizado (opcional, tiene prioridad)",
                ""
        ));

        return f;
    }

    /**
     * Obtiene un DNS configurado en la red activa.
     */
    private static String systemDns(Context ctx) {

        if (ctx == null) {
            return "8.8.8.8";
        }

        try {

            ConnectivityManager cm =
                    (ConnectivityManager) ctx.getSystemService(
                            Context.CONNECTIVITY_SERVICE
                    );

            if (cm == null) {
                return "8.8.8.8";
            }

            Network network = cm.getActiveNetwork();

            if (network == null) {
                return "8.8.8.8";
            }

            LinkProperties lp = cm.getLinkProperties(network);

            if (lp == null || lp.getDnsServers().isEmpty()) {
                return "8.8.8.8";
            }

            for (InetAddress address : lp.getDnsServers()) {

                if (address instanceof Inet4Address) {
                    return address.getHostAddress();
                }
            }

            return lp.getDnsServers().get(0).getHostAddress();

        } catch (SecurityException | RuntimeException e) {
            return "8.8.8.8";
        }
    }

    @Override
    public void run(
            Context ctx,
            Map<String, String> in,
            Output out
    ) throws Exception {

        String name = NetUtil.hostOf(get(in, "name"));

        if (name.isEmpty()) {
            throw new IllegalArgumentException(
                    "Ingrese un dominio o una IP"
            );
        }

        String custom = NetUtil.hostOf(get(in, "custom"));

        String server;
        String label;

        if (!custom.isEmpty()) {

            server = custom;
            label = "personalizado";

        } else {

            String selected = get(in, "server");

            Matcher matcher =
                    SERVER_PATTERN.matcher(selected);

            if (matcher.find()) {

                server = matcher.group(1);
                label = selected;

            } else {

                server = systemDns(ctx);
                label = "sistema";
            }
        }

        /*
         * Validar el servidor DNS sin realizar una resolución DNS
         * que dependa del propio servidor que queremos consultar.
         */
        if (!NetUtil.isIp(server)) {
            throw new IllegalArgumentException(
                    "El servidor DNS debe ser una dirección IP válida."
            );
        }

        if (out.isCancelled()
                || Thread.currentThread().isInterrupted()) {
            return;
        }

        String typeSelected = get(in, "type");

        List<String> types = new ArrayList<>();

        String queryName = name;

        if (NetUtil.isIp(name)) {

            queryName = DnsClient.reverseName(
                    NetUtil.stripZone(name)
            );

            types.add("PTR");

            out.println(
                    "(Se detectó una IP: búsqueda inversa PTR)"
            );

        } else if (typeSelected.startsWith("TODOS")) {

            for (String type : ALL_TYPES) {
                types.add(type);
            }

        } else {

            types.add(typeSelected);
        }

        out.println(
                "Servidor: " + server + "#53 (" + label + ")"
        );

        out.println("Consulta: " + queryName);

        for (String type : types) {

            if (out.isCancelled()
                    || Thread.currentThread().isInterrupted()) {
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

                if (out.isCancelled()
                        || Thread.currentThread().isInterrupted()) {
                    return;
                }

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

                if (response.answers.isEmpty()) {

                    if (response.rcode == 0) {
                        out.println("(sin registros de este tipo)");
                    }

                } else {

                    for (DnsClient.Rec record : response.answers) {

                        if (out.isCancelled()) {
                            return;
                        }

                        out.println(
                                String.format(
                                        Locale.ROOT,
                                        "%-30s %6d  %-6s %s",
                                        trim(record.name),
                                        record.ttl,
                                        DnsClient.typeName(record.type),
                                        record.data
                                )
                        );
                    }
                }

                if (response.answers.isEmpty()
                        && !response.authority.isEmpty()) {

                    out.println("Autoridad:");

                    for (DnsClient.Rec record : response.authority) {

                        if (out.isCancelled()) {
                            return;
                        }

                        out.println(
                                String.format(
                                        Locale.ROOT,
                                        "  %-28s %6d  %-6s %s",
                                        trim(record.name),
                                        record.ttl,
                                        DnsClient.typeName(record.type),
                                        record.data
                                )
                        );
                    }
                }

            } catch (java.net.SocketTimeoutException e) {

                out.println(
                        "Tiempo de espera agotado: "
                                + server
                                + " no respondió."
                );

            } catch (Exception e) {

                if (out.isCancelled()
                        || Thread.currentThread().isInterrupted()) {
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
    }

    private static String trim(String name) {

        if (name == null) {
            return "";
        }

        return name.endsWith(".") && name.length() > 1
                ? name.substring(0, name.length() - 1)
                : name;
    }
}
