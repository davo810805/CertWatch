package com.certwatch.net.data;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** Almacenamiento local independiente para los servicios TCP/UDP. */
public final class ServiceStore {
    private static final String FILE = "certwatch_services";
    private static final String KEY = "entries";
    private ServiceStore() { }
    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }
    public static synchronized List<ServiceEntry> load(Context c) {
        List<ServiceEntry> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString(KEY, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null) out.add(ServiceEntry.fromJson(o));
            }
        } catch (Exception ignored) { }
        return out;
    }
    public static synchronized void save(Context c, List<ServiceEntry> entries) {
        JSONArray a = new JSONArray();
        for (ServiceEntry e : entries) a.put(e.toJson());
        prefs(c).edit().putString(KEY, a.toString()).apply();
    }
    public static int intervalSeconds(Context c) {
        return Math.max(15, Math.min(3600, prefs(c).getInt("interval_seconds", 60)));
    }
    public static void setIntervalSeconds(Context c, int seconds) {
        prefs(c).edit().putInt("interval_seconds", Math.max(15, Math.min(3600, seconds))).apply();
    }
    public static String state(Context c) { return prefs(c).getString("state", "STOPPED"); }
    public static void setState(Context c, String state) { prefs(c).edit().putString("state", state).apply(); }
}
