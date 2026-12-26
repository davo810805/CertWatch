
package com.certwatch.net.data;

import org.json.JSONException;
import org.json.JSONObject;

import java.net.IDN;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Un sitio monitoreado y el resultado de su última verificación.
 */
public class SiteEntry {

    public static final String UNKNOWN = "UNKNOWN";
    public static final String OK = "OK";
    public static final String WARNING = "WARNING";
    public static final String CRITICAL = "CRITICAL";
    public static final String EXPIRED = "EXPIRED";
    public static final String INVALID = "INVALID";
    public static final String ERROR = "ERROR";

    private static final Pattern DOMAIN = Pattern.compile(
            "^(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+"
                    + "[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$"
    );

    private static final Pattern IPV4 = Pattern.compile(
            "^(\\d{1,3}\\.){3}\\d{1,3}$"
    );

    private static final Pattern IPV6_CHARS = Pattern.compile(
            "^[0-9a-fA-F:.]+$"
    );

    private static final Pattern IPV6_ZONE = Pattern.compile(
            "^[a-zA-Z0-9_.-]+$"
    );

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

    // Último hito de vencimiento notificado (15, 3 o 1).
    public int lastMilestoneNotified;

    public String issuer = "";
    public String subject = "";
    public String details = "";
    public String error = "";
    public String protocol = "";

    // Datos para detectar cambios de certificado
    public String certFingerprint = "";
    public String certSerial = "";

    // Datos para analizar la seguridad TLS
    public String cipherSuite = "";
    public boolean tlsWeak;
    public String tlsWarning = "";

    // Resultado de disponibilidad HTTP
    public String reach = "";
    public int httpCode, httpMs;
    public long lastReach;

    public String displayUrl() {
        String h = host.indexOf(':') >= 0 ? "[" + host + "]" : host;
        return port == 443 ? h : h + ":" + port;
    }

    public String title() {
        return (name == null || name.isEmpty())
                ? displayUrl()
                : name + " (" + displayUrl() + ")";
    }

    /**
     * Copia únicamente los campos de resultado, no la configuración.
     */
    public void copyResultFrom(SiteEntry o) {
        if (o == null) return;

        status = o.status;
        hasCert = o.hasCert;
        notBefore = o.notBefore;
        notAfter = o.notAfter;
        lastCheck = o.lastCheck;
        lastNotify = o.lastNotify;
        daysLeft = o.daysLeft;
        lastMilestoneNotified = o.lastMilestoneNotified;

        issuer = o.issuer;
        subject = o.subject;
        details = o.details;
        error = o.error;
        protocol = o.protocol;

        certFingerprint = o.certFingerprint;
        certSerial = o.certSerial;

        cipherSuite = o.cipherSuite;
        tlsWeak = o.tlsWeak;
        tlsWarning = o.tlsWarning;

        reach = o.reach;
        httpCode = o.httpCode;
        httpMs = o.httpMs;
        lastReach = o.lastReach;
    }

    public void resetResult() {
        copyResultFrom(new SiteEntry());
    }

    public JSONObject toJson() throws JSONException {
        JSONObject j = new JSONObject();

        j.put("id", id);
        j.put("name", name);
        j.put("host", host);
        j.put("port", port);
        j.put("enabled", enabled);

        j.put("status", status);
        j.put("hasCert", hasCert);
        j.put("notBefore", notBefore);
        j.put("notAfter", notAfter);
        j.put("lastCheck", lastCheck);
        j.put("lastNotify", lastNotify);
        j.put("daysLeft", daysLeft);
        j.put("lastMilestoneNotified", lastMilestoneNotified);

        j.put("issuer", issuer);
        j.put("subject", subject);
        j.put("details", details);
        j.put("error", error);
        j.put("protocol", protocol);

        j.put("certFingerprint", certFingerprint);
        j.put("certSerial", certSerial);

        j.put("cipherSuite", cipherSuite);
        j.put("tlsWeak", tlsWeak);
        j.put("tlsWarning", tlsWarning);

        j.put("reach", reach);
        j.put("httpCode", httpCode);
        j.put("httpMs", httpMs);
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
        s.lastMilestoneNotified = j.optInt("lastMilestoneNotified", 0);

        s.issuer = j.optString("issuer", "");
        s.subject = j.optString("subject", "");
        s.details = j.optString("details", "");
        s.error = j.optString("error", "");
        s.protocol = j.optString("protocol", "");

        s.certFingerprint = j.optString("certFingerprint", "");
        s.certSerial = j.optString("certSerial", "");

        s.cipherSuite = j.optString("cipherSuite", "");
        s.tlsWeak = j.optBoolean("tlsWeak", false);
        s.tlsWarning = j.optString("tlsWarning", "");

        s.reach = j.optString("reach", "");
        s.httpCode = j.optInt("httpCode", 0);
        s.httpMs = j.optInt("httpMs", 0);
        s.lastReach = j.optLong("lastReach", 0);

        return s;
    }

    /**
     * Interpreta una línea como URL o dominio.
     *
     * Acepta:
     * https://sitio.com:8443/ruta
     * sitio.com
     * 1.2.3.4:443
     * [::1]:443
     * y opcionalmente url,nombre.
     *
     * Devuelve null si la entrada no es válida.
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

        if (lower.startsWith("https://")) {
            s = s.substring(8);
        } else if (lower.startsWith("http://")) {
            s = s.substring(7);
        }

        // Elimina ruta, parámetros y fragmento.
        int cut = -1;

        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);

            if (c == '/' || c == '?' || c == '#') {
                cut = i;
                break;
            }
        }

        if (cut >= 0) {
            s = s.substring(0, cut);
        }

        // Elimina credenciales de URL, si existen.
        int at = s.lastIndexOf('@');
        if (at >= 0) {
            s = s.substring(at + 1);
        }

        if (s.isEmpty()) return null;

        String host;
        int port = 443;

        if (s.startsWith("[")) {
            // IPv6 entre corchetes.
            int end = s.indexOf(']');

            if (end < 0) return null;

            host = s.substring(1, end);

            String rest = s.substring(end + 1);

            if (!rest.isEmpty()) {
                if (!rest.startsWith(":")) return null;

                port = parsePort(rest.substring(1));
                if (port < 0) return null;
            }

            if (!isValidIpv6(host)) return null;

            host = normalizeIpv6(host);

        } else {
            int firstColon = s.indexOf(':');
            int lastColon = s.lastIndexOf(':');

            if (firstColon >= 0 && firstColon == lastColon) {
                // IPv4 o dominio con puerto.
                host = s.substring(0, lastColon);

                port = parsePort(s.substring(lastColon + 1));
                if (port < 0) return null;

            } else {
                // Dominio, IPv4 o IPv6 sin puerto.
                host = s;
            }

            if (host.isEmpty()) return null;

            if (host.indexOf(':') >= 0) {
                // IPv6 sin corchetes y sin puerto.
                if (!isValidIpv6(host)) return null;

                host = normalizeIpv6(host);

            } else {
                host = normalizeDomainOrIpv4(host);

                if (host == null || !isValidHost(host)) {
                    return null;
                }
            }
        }

        SiteEntry entry = new SiteEntry();
        entry.host = host;
        entry.port = port;
        entry.name = name;

        return entry;
    }

    private static String normalizeDomainOrIpv4(String value) {
        if (value == null || value.isEmpty()) return null;

        String host = value.trim();

        while (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }

        if (host.isEmpty()) return null;

        try {
            return IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES)
                    .toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean isValidHost(String host) {
        if (host == null || host.isEmpty() || host.length() > 253) {
            return false;
        }

        if (host.equals("localhost")) {
            return true;
        }

        if (IPV4.matcher(host).matches()) {
            String[] parts = host.split("\\.");

            for (String part : parts) {
                try {
                    int value = Integer.parseInt(part);
                    if (value > 255) return false;
                } catch (NumberFormatException e) {
                    return false;
                }
            }

            return true;
        }

        return DOMAIN.matcher(host).matches();
    }

    /**
     * Valida IPv6 sin realizar consultas DNS.
     * También admite identificadores de zona, por ejemplo fe80::1%wlan0.
     */
    private static boolean isValidIpv6(String host) {
        if (host == null || host.isEmpty()) return false;

        String address = host;

        int zoneIndex = host.indexOf('%');

        if (zoneIndex >= 0) {
            if (zoneIndex == 0 || zoneIndex == host.length() - 1) {
                return false;
            }

            if (host.indexOf('%', zoneIndex + 1) >= 0) {
                return false;
            }

            String zone = host.substring(zoneIndex + 1);

            if (!IPV6_ZONE.matcher(zone).matches()) {
                return false;
            }

            address = host.substring(0, zoneIndex);
        }

        if (address.indexOf(':') < 0
                || !IPV6_CHARS.matcher(address).matches()) {
            return false;
        }

        try {
            InetAddress parsed = InetAddress.getByName(address);
            return parsed instanceof Inet6Address;
        } catch (Exception e) {
            return false;
        }
    }

    private static String normalizeIpv6(String host) {
        int zoneIndex = host.indexOf('%');

        if (zoneIndex < 0) {
            return host.toLowerCase(Locale.ROOT);
        }

        String address = host.substring(0, zoneIndex)
                .toLowerCase(Locale.ROOT);

        // Conserva el identificador de zona tal como fue escrito.
        String zone = host.substring(zoneIndex + 1);

        return address + "%" + zone;
    }

    private static int parsePort(String value) {
        try {
            int port = Integer.parseInt(value.trim());

            return (port >= 1 && port <= 65535) ? port : -1;

        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
