package com.certwatch.net.data;

import org.json.JSONException;
import org.json.JSONObject;

import java.net.IDN;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** Un sitio monitoreado y el resultado de su última verificación. */
public class SiteEntry {
    public static final String UNKNOWN = "UNKNOWN";
    public static final String OK = "OK";
    public static final String WARNING = "WARNING";
    public static final String CRITICAL = "CRITICAL";
    public static final String EXPIRED = "EXPIRED";
    public static final String INVALID = "INVALID";
    public static final String ERROR = "ERROR";

    private static final Pattern DOMAIN = Pattern.compile(
            "^([a-z0-9_]([a-z0-9_-]{0,61}[a-z0-9_])?\\.)+[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$");
    private static final Pattern IPV4 = Pattern.compile("^(\\d{1,3}\\.){3}\\d{1,3}$");
    private static final Pattern IPV6 = Pattern.compile("^[0-9a-f:]{2,45}$");

    public String id = UUID.randomUUID().toString();
    public String name = "";
    public String host = "";
    public int port = 443;
    public boolean enabled = true;

    // Resultado SSL
    public String status = UNKNOWN;
    public boolean hasCert;
    public long notBefore, notAfter, lastCheck, lastNotify;
    public int daysLeft;
    public String issuer = "", subject = "", details = "", error = "", protocol = "";

    // Resultado de disponibilidad (HTTP)
    public String reach = "";
    public int httpCode, httpMs;
    public long lastReach;

    public String displayUrl() {
        String h = host.indexOf(':') >= 0 ? "[" + host + "]" : host;
        return port == 443 ? h : h + ":" + port;
    }

    public String title() {
        return (name == null || name.isEmpty()) ? displayUrl() : name + " (" + displayUrl() + ")";
    }

    /** Copia únicamente los campos de resultado (no la configuración) desde otro objeto. */
    public void copyResultFrom(SiteEntry o) {
        status = o.status; hasCert = o.hasCert; notBefore = o.notBefore; notAfter = o.notAfter;
        lastCheck = o.lastCheck; lastNotify = o.lastNotify; daysLeft = o.daysLeft;
        issuer = o.issuer; subject = o.subject; details = o.details; error = o.error; protocol = o.protocol;
        reach = o.reach; httpCode = o.httpCode; httpMs = o.httpMs; lastReach = o.lastReach;
    }

    public void resetResult() {
        copyResultFrom(new SiteEntry());
    }

    public JSONObject toJson() throws JSONException {
        JSONObject j = new JSONObject();
        j.put("id", id); j.put("name", name); j.put("host", host); j.put("port", port);
        j.put("enabled", enabled); j.put("status", status); j.put("hasCert", hasCert);
        j.put("notBefore", notBefore); j.put("notAfter", notAfter); j.put("lastCheck", lastCheck);
        j.put("lastNotify", lastNotify); j.put("daysLeft", daysLeft);
        j.put("issuer", issuer); j.put("subject", subject); j.put("details", details);
        j.put("error", error); j.put("protocol", protocol);
        j.put("reach", reach); j.put("httpCode", httpCode); j.put("httpMs", httpMs);
        j.put("lastReach", lastReach);
        return j;
    }

    public static SiteEntry fromJson(JSONObject j) {
        SiteEntry s = new SiteEntry();
        s.id = j.optString("id", s.id);
        s.name = j.optString("name", "");
        s.host = j.optString("host", "");
        s.port = j.optInt("port", 443);
        s.enabled = j.optBoolean("enabled", true);
        s.status = j.optString("status", UNKNOWN);
        s.hasCert = j.optBoolean("hasCert", false);
        s.notBefore = j.optLong("notBefore", 0);
        s.notAfter = j.optLong("notAfter", 0);
        s.lastCheck = j.optLong("lastCheck", 0);
        s.lastNotify = j.optLong("lastNotify", 0);
        s.daysLeft = j.optInt("daysLeft", 0);
        s.issuer = j.optString("issuer", "");
        s.subject = j.optString("subject", "");
        s.details = j.optString("details", "");
        s.error = j.optString("error", "");
        s.protocol = j.optString("protocol", "");
        s.reach = j.optString("reach", "");
        s.httpCode = j.optInt("httpCode", 0);
        s.httpMs = j.optInt("httpMs", 0);
        s.lastReach = j.optLong("lastReach", 0);
        return s;
    }

    /**
     * Interpreta una línea como URL/dominio. Acepta "https://sitio.com:8443/ruta", "sitio.com",
     * "1.2.3.4:443", "[::1]:443" y opcionalmente "url,nombre". Devuelve null si no es válida.
     */
    public static SiteEntry parse(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.isEmpty() || s.startsWith("#")) return null;
        String name = "";
        int comma = s.indexOf(',');
        if (comma > 0) {
            name = s.substring(comma + 1).trim();
            s = s.substring(0, comma).trim();
        }
        String lower = s.toLowerCase(Locale.ROOT);
        if (lower.startsWith("https://")) s = s.substring(8);
        else if (lower.startsWith("http://")) s = s.substring(7);
        int cut = -1;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '/' || c == '?' || c == '#') { cut = i; break; }
        }
        if (cut >= 0) s = s.substring(0, cut);
        int at = s.lastIndexOf('@');
        if (at >= 0) s = s.substring(at + 1);

        String host = s;
        int port = 443;
        if (s.startsWith("[")) {
            int e = s.indexOf(']');
            if (e < 0) return null;
            host = s.substring(1, e);
            String rest = s.substring(e + 1);
            if (rest.startsWith(":")) {
                port = parsePort(rest.substring(1));
                if (port < 0) return null;
            }
        } else {
            int c = s.lastIndexOf(':');
            if (c >= 0 && s.indexOf(':') == c) {
                host = s.substring(0, c);
                port = parsePort(s.substring(c + 1));
                if (port < 0) return null;
            }
        }
        host = host.trim().toLowerCase(Locale.ROOT);
        while (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        try {
            host = IDN.toASCII(host);
        } catch (Exception ignored) {
            return null;
        }
        if (!isValidHost(host)) return null;

        SiteEntry e = new SiteEntry();
        e.host = host;
        e.port = port;
        e.name = name;
        return e;
    }

    private static boolean isValidHost(String h) {
        if (h.isEmpty() || h.length() > 253) return false;
        if (h.equals("localhost")) return true;
        if (IPV4.matcher(h).matches()) {
            for (String p : h.split("\\.")) {
                if (Integer.parseInt(p) > 255) return false;
            }
            return true;
        }
        if (h.indexOf(':') >= 0) {
            return IPV6.matcher(h).matches();
        }
        return DOMAIN.matcher(h).matches();
    }

    private static int parsePort(String p) {
        try {
            int v = Integer.parseInt(p.trim());
            return (v >= 1 && v <= 65535) ? v : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
