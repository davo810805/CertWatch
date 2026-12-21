
package com.certwatch.net.data;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Almacenamiento independiente de los servicios TCP/UDP.
 * No modifica la persistencia del monitoreo SSL.
 */
public final class ServiceStore {

    private static final String FILE = "certwatch_services";
    private static final String KEY = "entries";
    private static final String KEY_INTERVAL = "interval_seconds";
    private static final String KEY_STATE = "state";

    private static final Object LOCK = new Object();

    private ServiceStore() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext()
                .getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static List<ServiceEntry> load(Context c) {
        synchronized (LOCK) {
            return loadLocked(c);
        }
    }

    public static void save(Context c, List<ServiceEntry> entries) {
        synchronized (LOCK) {
            saveLocked(c, entries);
        }
    }

    private static void saveLocked(Context c, List<ServiceEntry> entries) {
        JSONArray array = new JSONArray();

        if (entries != null) {
            for (ServiceEntry entry : entries) {
                if (entry != null && entry.isValid()) {
                    array.put(entry.toJson());
                }
            }
        }

        prefs(c).edit()
                .putString(KEY, array.toString())
                .apply();
    }

    public static boolean add(Context c, ServiceEntry entry) {

        if (entry == null || !entry.isValid()) {
            return false;
        }

        synchronized (LOCK) {
            List<ServiceEntry> entries = loadLocked(c);

            for (ServiceEntry current : entries) {
                if (current.host.equalsIgnoreCase(entry.host)
                        && current.port == entry.port
                        && current.protocol.equals(entry.protocol)) {
                    return false;
                }
            }

            entries.add(entry);
            saveLocked(c, entries);

            return true;
        }
    }

    public static boolean update(Context c, ServiceEntry edited) {

        if (edited == null || !edited.isValid()) {
            return false;
        }

        synchronized (LOCK) {
            List<ServiceEntry> entries = loadLocked(c);

            for (ServiceEntry current : entries) {
                if (!current.id.equals(edited.id)
                        && current.host.equalsIgnoreCase(edited.host)
                        && current.port == edited.port
                        && current.protocol.equals(edited.protocol)) {
                    return false;
                }
            }

            for (ServiceEntry current : entries) {

                if (current.id.equals(edited.id)) {

                    boolean endpointChanged =
                            !current.host.equalsIgnoreCase(edited.host)
                                    || current.port != edited.port
                                    || !current.protocol.equals(edited.protocol);

                    current.name = edited.name;
                    current.host = edited.host;
                    current.port = edited.port;
                    current.protocol = edited.protocol;

                    // Solo reinicia estadísticas si cambia el destino.
                    if (endpointChanged) {
                        current.resetResult();
                    }

                    saveLocked(c, entries);
                    return true;
                }
            }

            return false;
        }
    }

    public static boolean remove(Context c, String id) {

        if (id == null) {
            return false;
        }

        synchronized (LOCK) {
            List<ServiceEntry> entries = loadLocked(c);

            for (int i = 0; i < entries.size(); i++) {

                if (entries.get(i).id.equals(id)) {
                    entries.remove(i);
                    saveLocked(c, entries);
                    return true;
                }
            }

            return false;
        }
    }

    /**
     * Aplica un resultado únicamente si el servicio
     * conserva la misma configuración.
     */
    public static boolean updateResult(Context c, ServiceEntry result) {

        if (result == null || result.id == null) {
            return false;
        }

        synchronized (LOCK) {
            List<ServiceEntry> entries = loadLocked(c);

            for (ServiceEntry current : entries) {

                if (current.id.equals(result.id)) {

                    // Evita aplicar resultados de una configuración anterior.
                    if (!current.host.equalsIgnoreCase(result.host)
                            || current.port != result.port
                            || !current.protocol.equals(result.protocol)) {
                        return false;
                    }

                    current.status = result.status;
                    current.responseMs = result.responseMs;
                    current.lastCheck = result.lastCheck;
                    current.checks = result.checks;
                    current.failures = result.failures;

                    saveLocked(c, entries);
                    return true;
                }
            }

            return false;
        }
    }

    public static int intervalSeconds(Context c) {
        return Math.max(
                15,
                Math.min(3600, prefs(c).getInt(KEY_INTERVAL, 60))
        );
    }

    public static void setIntervalSeconds(Context c, int seconds) {

        int value = Math.max(15, Math.min(3600, seconds));

        prefs(c).edit()
                .putInt(KEY_INTERVAL, value)
                .apply();
    }

    public static String state(Context c) {

        String value = prefs(c).getString(KEY_STATE, "STOPPED");

        if ("RUNNING".equals(value)
                || "PAUSED".equals(value)
                || "STOPPED".equals(value)) {
            return value;
        }

        return "STOPPED";
    }

    public static void setState(Context c, String state) {

        if (!"RUNNING".equals(state)
                && !"PAUSED".equals(state)
                && !"STOPPED".equals(state)) {
            state = "STOPPED";
        }

        prefs(c).edit()
                .putString(KEY_STATE, state)
                .apply();
    }

    private static List<ServiceEntry> loadLocked(Context c) {

        List<ServiceEntry> out = new ArrayList<>();

        try {
            JSONArray array = new JSONArray(
                    prefs(c).getString(KEY, "[]")
            );

            for (int i = 0; i < array.length(); i++) {

                JSONObject object = array.optJSONObject(i);

                if (object == null) {
                    continue;
                }

                ServiceEntry entry = ServiceEntry.fromJson(object);

                if (entry != null && entry.isValid()) {
                    out.add(entry);
                }
            }

        } catch (Exception ignored) {
        }

        return out;
    }
}
