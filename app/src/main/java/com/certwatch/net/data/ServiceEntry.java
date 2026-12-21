package com.certwatch.net.data;

import org.json.JSONObject;

/** Configuración y último resultado de un servicio de red supervisado. */
public class ServiceEntry {
    public static final String TCP = "TCP";
    public static final String UDP = "UDP";
    public static final int UNKNOWN = 0;
    public static final int UP = 1;
    public static final int DOWN = 2;
    public static final int INCONCLUSIVE = 3;

    public String id;
    public String name;
    public String host;
    public int port;
    public String protocol;
    public int status = UNKNOWN;
    public long responseMs = -1L;
    public long lastCheck = 0L;
    public int checks = 0;
    public int failures = 0;

    public ServiceEntry(String id, String name, String host, int port, String protocol) {
        this.id = id;
        this.name = name;
        this.host = host;
        this.port = port;
        this.protocol = TCP.equals(protocol) ? TCP : UDP;
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("id", id); o.put("name", name); o.put("host", host);
            o.put("port", port); o.put("protocol", protocol); o.put("status", status);
            o.put("responseMs", responseMs); o.put("lastCheck", lastCheck);
            o.put("checks", checks); o.put("failures", failures);
        } catch (Exception ignored) { }
        return o;
    }

    public static ServiceEntry fromJson(JSONObject o) {
        ServiceEntry e = new ServiceEntry(o.optString("id"), o.optString("name"),
                o.optString("host"), o.optInt("port"), o.optString("protocol", TCP));
        e.status = o.optInt("status", UNKNOWN);
        e.responseMs = o.optLong("responseMs", -1L);
        e.lastCheck = o.optLong("lastCheck", 0L);
        e.checks = o.optInt("checks", 0);
        e.failures = o.optInt("failures", 0);
        return e;
    }
}
