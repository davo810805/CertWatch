package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;

import org.json.JSONObject;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Geolocalización de una IP o dominio mediante APIs públicas HTTPS (ipwho.is, con respaldo ipapi.co). */
public class IpGeoTool extends NetTool {
    @Override public String id() { return "ipgeo"; }
    @Override public String title() { return "Geolocalizar IP"; }
    @Override public String shortDesc() { return "País, ciudad, ISP, ASN"; }
    @Override public int iconRes() { return R.drawable.ic_location; }

    @Override public String help() {
        return "Escriba una IP o un dominio. Déjelo vacío para consultar su IP pública. "
                + "La ubicación es aproximada (depende del proveedor) y requiere Internet.";
    }

    @Override public List<Field> fields() {
        List<Field> f = new ArrayList<>();
        f.add(Field.text("target", "IP o dominio (vacío = mi IP pública)", ""));
        return f;
    }

    @Override
    public void run(Context ctx, Map<String, String> in, Output out) throws Exception {
        String t = NetUtil.hostOf(get(in, "target"));
        String ip = "";
        if (!t.isEmpty()) {
            if (NetUtil.isIp(t)) ip = t;
            else {
                InetAddress a = InetAddress.getByName(t);
                ip = a.getHostAddress();
                out.println("Dominio " + t + " → " + ip);
            }
        }
        out.println("Consultando…");
        try {
            JSONObject j = new JSONObject(Http.get("https://ipwho.is/" + ip, 10000));
            if (!j.optBoolean("success", false)) throw new Exception(j.optString("message", "sin datos"));
            row(out, "IP", j.optString("ip"));
            row(out, "Tipo", j.optString("type"));
            row(out, "Continente", j.optString("continent"));
            row(out, "País", j.optString("country") + " (" + j.optString("country_code") + ")");
            row(out, "Región", j.optString("region"));
            row(out, "Ciudad", j.optString("city"));
            row(out, "Código postal", j.optString("postal"));
            double lat = j.optDouble("latitude"), lon = j.optDouble("longitude");
            row(out, "Coordenadas", lat + ", " + lon);
            JSONObject c = j.optJSONObject("connection");
            if (c != null) {
                row(out, "ASN", "AS" + c.optString("asn"));
                row(out, "Organización", c.optString("org"));
                row(out, "ISP", c.optString("isp"));
                row(out, "Dominio", c.optString("domain"));
            }
            JSONObject tz = j.optJSONObject("timezone");
            if (tz != null) row(out, "Zona horaria", tz.optString("id") + " (UTC" + tz.optString("utc") + ")");
            out.println("");
            out.println(String.format(Locale.ROOT, "Mapa: https://www.openstreetmap.org/?mlat=%f&mlon=%f#map=11/%f/%f", lat, lon, lat, lon));
            return;
        } catch (Exception first) {
            out.println("(ipwho.is no respondió: " + first.getMessage() + "; probando ipapi.co)");
        }
        JSONObject j = new JSONObject(Http.get("https://ipapi.co/" + (ip.isEmpty() ? "" : ip + "/") + "json/", 10000));
        if (j.has("error")) throw new Exception(j.optString("reason", "sin datos"));
        row(out, "IP", j.optString("ip"));
        row(out, "País", j.optString("country_name") + " (" + j.optString("country_code") + ")");
        row(out, "Región", j.optString("region"));
        row(out, "Ciudad", j.optString("city"));
        row(out, "Código postal", j.optString("postal"));
        row(out, "Coordenadas", j.optString("latitude") + ", " + j.optString("longitude"));
        row(out, "ASN", j.optString("asn"));
        row(out, "Organización", j.optString("org"));
        row(out, "Zona horaria", j.optString("timezone"));
    }

    private static void row(Output o, String k, String v) {
        if (v == null || v.isEmpty() || v.equals("null")) return;
        o.println(String.format(Locale.ROOT, "%-15s %s", k + ":", v));
    }
}
