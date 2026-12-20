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

/** nslookup: consulta registros DNS eligiendo el servidor DNS al que se pregunta. */
public class DnsTool extends NetTool {
    @Override public String id() { return "dns"; }
    @Override public String title() { return "DNS / nslookup"; }
    @Override public String shortDesc() { return "Elija el servidor DNS"; }
    @Override public int iconRes() { return R.drawable.ic_dns; }

    @Override public String help() {
        return "Consulta A, AAAA, MX, NS, TXT, CNAME, SOA y PTR (si escribe una IP se hace búsqueda inversa). "
                + "Elija un servidor de la lista o escriba uno propio en «Servidor personalizado».";
    }

    @Override public List<Field> fields() {
        List<Field> f = new ArrayList<>();
        f.add(Field.text("name", "Dominio o IP", "example.com"));
        f.add(Field.spinner("type", "Tipo de registro", "A", "AAAA", "MX", "NS", "TXT", "CNAME", "SOA", "PTR",
                "TODOS (A, AAAA, MX, NS, TXT)"));
        f.add(Field.spinner("server", "Servidor DNS", "Sistema (red actual)", "Google (8.8.8.8)", "Google (8.8.4.4)",
                "Cloudflare (1.1.1.1)", "Cloudflare (1.0.0.1)", "Quad9 (9.9.9.9)", "OpenDNS (208.67.222.222)",
                "AdGuard (94.140.14.14)"));
        f.add(Field.text("custom", "Servidor personalizado (opcional, tiene prioridad)", ""));
        return f;
    }

    private static String systemDns(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n = cm.getActiveNetwork();
            LinkProperties lp = n == null ? null : cm.getLinkProperties(n);
            if (lp != null && !lp.getDnsServers().isEmpty()) {
                for (InetAddress a : lp.getDnsServers()) if (a instanceof Inet4Address) return a.getHostAddress();
                return lp.getDnsServers().get(0).getHostAddress();
            }
        } catch (Exception ignored) {
        }
        return "8.8.8.8";
    }

    @Override
    public void run(Context ctx, Map<String, String> in, Output out) throws Exception {
        String name = NetUtil.hostOf(get(in, "name"));
        if (name.isEmpty()) throw new IllegalArgumentException("Ingrese un dominio o una IP");
        String custom = NetUtil.hostOf(get(in, "custom"));
        String server;
        String label;
        if (!custom.isEmpty()) {
            server = custom;
            label = "personalizado";
        } else {
            String sel = get(in, "server");
            Matcher m = Pattern.compile("\\(([^)]+)\\)").matcher(sel);
            if (m.find()) { server = m.group(1); label = sel; }
            else { server = systemDns(ctx); label = "sistema"; }
        }
        String typeSel = get(in, "type");
        List<String> types = new ArrayList<>();
        String qname = name;
        if (NetUtil.isIp(name)) {
            qname = DnsClient.reverseName(NetUtil.stripZone(name));
            types.add("PTR");
            out.println("(Se detectó una IP: búsqueda inversa PTR)");
        } else if (typeSel.startsWith("TODOS")) {
            for (String t : new String[]{"A", "AAAA", "MX", "NS", "TXT"}) types.add(t);
        } else {
            types.add(typeSel);
        }

        out.println("Servidor:  " + server + "#53  (" + label + ")");
        out.println("Consulta:  " + qname);
        for (String t : types) {
            if (out.isCancelled()) return;
            out.println("");
            out.println("── Registros " + t + " ──");
            try {
                DnsClient.Resp r = DnsClient.query(server, qname, DnsClient.typeCode(t), 4000);
                out.println("Estado: " + DnsClient.rcodeName(r.rcode) + " · " + r.ms + " ms · "
                        + (r.viaTcp ? "TCP" : "UDP") + (r.aa ? " · autoritativa" : " · no autoritativa"));
                if (r.answers.isEmpty()) {
                    if (r.rcode == 0) out.println("(sin registros de este tipo)");
                }
                for (DnsClient.Rec x : r.answers) {
                    out.println(String.format(Locale.ROOT, "%-30s %6d  %-6s %s", trim(x.name), x.ttl, DnsClient.typeName(x.type), x.data));
                }
                if (r.answers.isEmpty() && !r.authority.isEmpty()) {
                    out.println("Autoridad:");
                    for (DnsClient.Rec x : r.authority) {
                        out.println(String.format(Locale.ROOT, "  %-28s %6d  %-6s %s", trim(x.name), x.ttl, DnsClient.typeName(x.type), x.data));
                    }
                }
            } catch (java.net.SocketTimeoutException e) {
                out.println("Tiempo de espera agotado: " + server + " no respondió.");
            } catch (Exception e) {
                out.println("Error: " + e.getMessage());
            }
        }
    }

    private static String trim(String n) {
        return n.endsWith(".") && n.length() > 1 ? n.substring(0, n.length() - 1) : n;
    }
}
