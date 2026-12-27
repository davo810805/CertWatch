
package com.certwatch.net.data;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class ServiceStore {

    private static final String FILE = "certwatch_services";
    private static final String KEY = "entries";
    private static final String KEY_INTERVAL = "interval_seconds";
    private static final String KEY_STATE = "state";

    private static final Object LOCK = new Object();

    private ServiceStore() {
    }

    /**
     * Resultado de una actualización automática atómica.
     * Contiene los estados anteriores y el registro actualizado.
     */
    public static final class AutomaticUpdate {

        public final int previousStatus;
        public final int previousAvailabilityStatus;
        public final ServiceEntry entry;

        private AutomaticUpdate(
                int previousStatus,
                int previousAvailabilityStatus,
                ServiceEntry entry
        ) {
            this.previousStatus = previousStatus;
            this.previousAvailabilityStatus =
                    previousAvailabilityStatus;
            this.entry = entry;
        }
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

    private static void saveLocked(
            Context c,
            List<ServiceEntry> entries
    ) {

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

    private static boolean sameEndpoint(
            ServiceEntry a,
            ServiceEntry b
    ) {

        if (a == null || b == null
                || a.host == null || b.host == null
                || a.protocol == null || b.protocol == null) {
            return false;
        }

        return a.host.equalsIgnoreCase(b.host)
                && a.port == b.port
                && ServiceEntry.normalizeProtocol(a.protocol)
                .equals(ServiceEntry.normalizeProtocol(b.protocol));
    }

    public static boolean add(Context c, ServiceEntry entry) {

        if (c == null || entry == null || !entry.isValid()) {
            return false;
        }

        synchronized (LOCK) {

            List<ServiceEntry> entries = loadLocked(c);

            for (ServiceEntry current : entries) {

                if (current.id.equals(entry.id)
                        || sameEndpoint(current, entry)) {
                    return false;
                }
            }

            entries.add(entry);
            saveLocked(c, entries);

            return true;
        }
    }

    public static boolean update(Context c, ServiceEntry edited) {

        if (c == null || edited == null || !edited.isValid()) {
            return false;
        }

        synchronized (LOCK) {

            List<ServiceEntry> entries = loadLocked(c);

            for (ServiceEntry current : entries) {

                if (!current.id.equals(edited.id)
                        && sameEndpoint(current, edited)) {
                    return false;
                }
            }

            for (ServiceEntry current : entries) {

                if (current.id.equals(edited.id)) {

                    boolean endpointChanged =
                            !sameEndpoint(current, edited);

                    current.name = edited.name;
                    current.host = edited.host;
                    current.port = edited.port;
                    current.protocol = edited.protocol;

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

        if (c == null || id == null) {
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
     * Actualización automática atómica.
     *
     * Recarga el registro más reciente dentro del bloqueo,
     * comprueba que el endpoint no haya cambiado y aplica
     * recordCheck() directamente sobre el registro actual.
     *
     * De esta forma no se pierden estadísticas ni resultados
     * manuales por trabajar con una copia antigua.
     *
     * Devuelve null si el resultado no puede aplicarse.
     */
    public static AutomaticUpdate updateAutomaticResult(
            Context c,
            String id,
            String host,
            int port,
            String protocol,
            int status,
            long responseMs,
            long checkedAt,
            int httpCode
    ) {

        if (c == null
                || id == null
                || id.trim().isEmpty()
                || host == null
                || protocol == null
                || checkedAt <= 0L) {
            return null;
        }

        synchronized (LOCK) {

            List<ServiceEntry> entries = loadLocked(c);

            for (ServiceEntry current : entries) {

                if (!id.equals(current.id)) {
                    continue;
                }

                /*
                 * Evita guardar resultados de un endpoint
                 * que haya sido modificado mientras se comprobaba.
                 */
                if (!current.host.equalsIgnoreCase(host)
                        || current.port != port
                        || !current.protocol.equals(
                        ServiceEntry.normalizeProtocol(protocol))) {
                    return null;
                }

                /*
                 * Rechaza resultados anteriores o repetidos.
                 */
                if (checkedAt <= current.lastCheck) {
                    return null;
                }

                int previousStatus = current.status;

                int previousAvailabilityStatus =
                        current.availabilityStatus;

                /*
                 * La actualización estadística se realiza
                 * sobre el registro más reciente, dentro del LOCK.
                 */
                current.recordCheck(
                        status,
                        responseMs,
                        checkedAt,
                        httpCode
                );

                saveLocked(c, entries);

                return new AutomaticUpdate(
                        previousStatus,
                        previousAvailabilityStatus,
                        current
                );
            }

            return null;
        }
    }

    /**
     * Guarda resultados automáticos recibidos desde otras
     * partes del proyecto.
     *
     * Rechaza resultados antiguos.
     */
    public static boolean updateResult(
            Context c,
            ServiceEntry result
    ) {

        if (c == null
                || result == null
                || result.id == null
                || result.lastCheck <= 0L) {
            return false;
        }

        synchronized (LOCK) {

            List<ServiceEntry> entries = loadLocked(c);

            for (int i = 0; i < entries.size(); i++) {

                ServiceEntry current = entries.get(i);

                if (!current.id.equals(result.id)) {
                    continue;
                }

                if (!sameEndpoint(current, result)) {
                    return false;
                }

                if (result.lastCheck <= current.lastCheck) {
                    return false;
                }

                ServiceEntry updated;

                try {
                    updated = ServiceEntry.fromJson(
                            result.toJson()
                    );
                } catch (Exception e) {
                    return false;
                }

                if (updated == null || !updated.isValid()) {
                    return false;
                }

                entries.set(i, updated);

                saveLocked(c, entries);

                return true;
            }

            return false;
        }
    }

    /**
     * Actualiza el resultado de una comprobación manual.
     *
     * No modifica las estadísticas de disponibilidad ni
     * el periodo activo del monitoreo automático.
     */
    public static boolean updateManualResult(
            Context c,
            String id,
            String host,
            int port,
            String protocol,
            int status,
            long responseMs,
            long checkedAt,
            int httpCode
    ) {

        if (c == null
                || id == null
                || id.trim().isEmpty()
                || host == null
                || protocol == null
                || checkedAt <= 0L) {
            return false;
        }

        synchronized (LOCK) {

            List<ServiceEntry> entries = loadLocked(c);

            for (ServiceEntry current : entries) {

                if (!current.id.equals(id)) {
                    continue;
                }

                if (!current.host.equalsIgnoreCase(host)
                        || current.port != port
                        || !current.protocol.equals(
                        ServiceEntry.normalizeProtocol(protocol))) {
                    return false;
                }

                if (checkedAt <= current.lastCheck) {
                    return false;
                }

                current.recordManualCheck(
                        status,
                        responseMs,
                        checkedAt,
                        httpCode
                );

                saveLocked(c, entries);

                return true;
            }

            return false;
        }
    }

    /**
     * Exporta únicamente la configuración de los servicios.
     */
    public static JSONArray exportConfig(Context c) {

        synchronized (LOCK) {

            JSONArray array = new JSONArray();

            for (ServiceEntry entry : loadLocked(c)) {

                JSONObject object = new JSONObject();

                try {
                    object.put("name", entry.name);
                    object.put("host", entry.host);
                    object.put("port", entry.port);
                    object.put("protocol", entry.protocol);

                    array.put(object);

                } catch (org.json.JSONException e) {

                    throw new IllegalStateException(
                            "No se pudo preparar el respaldo.", e
                    );
                }
            }

            return array;
        }
    }

    /**
     * Devuelve la configuración completa para exportar.
     */
    public static JSONObject exportFullConfig(Context c) {

        synchronized (LOCK) {

            JSONObject config = new JSONObject();

            try {
                config.put("interval_seconds", intervalSeconds(c));
                config.put("services", exportConfig(c));

            } catch (org.json.JSONException e) {

                throw new IllegalStateException(
                        "No se pudo preparar el respaldo.", e
                );
            }

            return config;
        }
    }

    /**
     * Importa servicios nuevos sin sobrescribir los existentes.
     */
    public static int importConfig(Context c, JSONArray array) {

        if (c == null || array == null) {
            return 0;
        }

        synchronized (LOCK) {

            List<ServiceEntry> entries = loadLocked(c);
            int added = 0;

            for (int i = 0; i < array.length(); i++) {

                JSONObject object = array.optJSONObject(i);

                if (object == null) {
                    continue;
                }

                String name = object.optString("name", "").trim();
                String host = object.optString("host", "").trim();
                int port = object.optInt("port", 0);

                String protocol = ServiceEntry.normalizeProtocol(
                        object.optString("protocol", "")
                );

                if (!ServiceEntry.TCP.equals(protocol)
                        && !ServiceEntry.UDP.equals(protocol)
                        && !ServiceEntry.HTTP.equals(protocol)
                        && !ServiceEntry.HTTPS.equals(protocol)) {
                    continue;
                }

                ServiceEntry entry = new ServiceEntry(
                        UUID.randomUUID().toString(),
                        name,
                        host,
                        port,
                        protocol
                );

                if (!entry.isValid()) {
                    continue;
                }

                boolean duplicate = false;

                for (ServiceEntry current : entries) {

                    if (sameEndpoint(current, entry)) {
                        duplicate = true;
                        break;
                    }
                }

                if (duplicate) {
                    continue;
                }

                entry.resetResult();
                entries.add(entry);
                added++;
            }

            if (added > 0) {
                saveLocked(c, entries);
            }

            return added;
        }
    }

    public static void importInterval(Context c, int seconds) {
        setIntervalSeconds(c, seconds);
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
