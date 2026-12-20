package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Cliente WHOIS (puerto 43): localiza el servidor correcto vía IANA y sigue la referencia del registrador. */
public class WhoisTool extends NetTool {
    @Override public String id() { return "whois"; }
    @Override public String title() { return "Whois"; }
    @Override public String shortDesc() { return "Dominios e IPs"; }
    @Override public int iconRes() { return R.drawable.ic_info; }

    @Override public String help() {
        return "Consulta el propietario/registro de un dominio o de una IP. Se detecta automáticamente el servidor WHOIS "
                + "(IANA → registro → registrador). Puede indicar un servidor propio.";
    }

    @Override public List<Field> fields() {
        List<Field> f = new ArrayList<>();
        f.add(Field.text("query", "Dominio o IP", "example.com"));
        f.add(Field.text("server", "Servidor WHOIS (opcional)", ""));
        return f;
    }

    @Override
    public void run(Context ctx, Map<String, String> in, Output out) throws Exception {
        String q = NetUtil.hostOf(get(in, "query"));
        if (q.isEmpty()) throw new IllegalArgumentException("Ingrese un dominio o IP");
        String server = NetUtil.hostOf(get(in, "server"));
        if (server.isEmpty()) {
            out.println("Consultando IANA para localizar el servidor WHOIS…");
            String r = query("whois.iana.org", q);
            server = field(r, "whois");
            if (server.isEmpty()) server = field(r, "refer");
            if (server.isEmpty()) {
                out.println("IANA no indicó servidor específico. Respuesta:\n\n" + r);
                return;
            }
        }
        out.println("Servidor: " + server + "\n");
        String r = query(server, q);
        out.println(r);
        String ref = field(r, "Registrar WHOIS Server");
        if (ref.isEmpty()) ref = field(r, "ReferralServer").replace("whois://", "").replace("rwhois://", "");
        if (!ref.isEmpty() && !ref.equalsIgnoreCase(server) && !out.isCancelled()) {
            out.println("\n──────── Registrador: " + ref + " ────────\n");
            try {
                out.println(query(ref, q));
            } catch (Exception e) {
                out.println("(No se pudo consultar el registrador: " + e.getMessage() + ")");
            }
        }
    }

    private static String field(String text, String name) {
        for (String l : text.split("\\r?\\n")) {
            int i = l.indexOf(':');
            if (i > 0 && l.substring(0, i).trim().equalsIgnoreCase(name)) {
                String v = l.substring(i + 1).trim();
                if (!v.isEmpty()) return v;
            }
        }
        return "";
    }

    private static String query(String server, String q) throws Exception {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(server, 43), 8000);
            s.setSoTimeout(10000);
            String line = q;
            String sl = server.toLowerCase(Locale.ROOT);
            if (sl.equals("whois.arin.net") && NetUtil.isIp(q)) line = "n + " + q;
            else if (sl.equals("whois.verisign-grs.com")) line = "domain " + q;
            s.getOutputStream().write((line + "\r\n").getBytes(StandardCharsets.UTF_8));
            s.getOutputStream().flush();
            InputStream is = s.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0 && bo.size() < 96 * 1024) bo.write(buf, 0, n);
            String r = new String(bo.toByteArray(), StandardCharsets.UTF_8);
            return r.isEmpty() ? "(respuesta vacía)" : r;
        }
    }
}
