package com.certwatch.net.data;

import android.content.Context;
import android.content.SharedPreferences;

import com.certwatch.net.Prefs;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Persistencia simple (SharedPreferences + JSON) de sitios y eventos. Thread-safe. */
public final class SiteStore {
    private static final String K_SITES = "sites_json";
    private static final String K_EVENTS = "events_json";
    private static final int MAX_EVENTS = 300;
    private static final Object LOCK = new Object();

    private SiteStore() {}

    public static List<SiteEntry> load(Context c) {
        synchronized (LOCK) {
            return loadLocked(c);
        }
    }

    private static List<SiteEntry> loadLocked(Context c) {
        List<SiteEntry> out = new ArrayList<>();
        String raw = Prefs.sp(c).getString(K_SITES, "[]");
        try {
            JSONArray a = new JSONArray(raw);
            for (int i = 0; i < a.length(); i++) {
                out.add(SiteEntry.fromJson(a.getJSONObject(i)));
            }
        } catch (Exception ignored) {
            // datos corruptos: se ignoran
        }
        return out;
    }

    private static void saveLocked(Context c, List<SiteEntry> list) {
        try {
            JSONArray a = new JSONArray();
            for (SiteEntry s : list) a.put(s.toJson());
            Prefs.sp(c).edit().putString(K_SITES, a.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    public static SiteEntry find(Context c, String id) {
        synchronized (LOCK) {
            for (SiteEntry s : loadLocked(c)) if (s.id.equals(id)) return s;
        }
        return null;
    }

    public static boolean exists(Context c, String host, int port, String exceptId) {
        synchronized (LOCK) {
            for (SiteEntry s : loadLocked(c)) {
                if (s.host.equalsIgnoreCase(host) && s.port == port && !s.id.equals(exceptId)) return true;
            }
        }
        return false;
    }

    /** Agrega un sitio. Devuelve false si ya existía el mismo host:puerto. */
    public static boolean add(Context c, SiteEntry s) {
        synchronized (LOCK) {
            List<SiteEntry> l = loadLocked(c);
            for (SiteEntry o : l) {
                if (o.host.equalsIgnoreCase(s.host) && o.port == s.port) return false;
            }
            l.add(s);
            saveLocked(c, l);
            return true;
        }
    }

    /** Guarda cambios de configuración (nombre, host, puerto, activo). Si cambió el destino, borra resultados. */
    public static boolean updateConfig(Context c, SiteEntry edited) {
        synchronized (LOCK) {
            List<SiteEntry> l = loadLocked(c);
            for (SiteEntry o : l) {
                if (!o.id.equals(edited.id)
                        && o.host.equalsIgnoreCase(edited.host) && o.port == edited.port) return false;
            }
            for (SiteEntry o : l) {
                if (o.id.equals(edited.id)) {
                    boolean moved = !o.host.equalsIgnoreCase(edited.host) || o.port != edited.port;
                    o.name = edited.name; o.host = edited.host; o.port = edited.port; o.enabled = edited.enabled;
                    if (moved) o.resetResult();
                    saveLocked(c, l);
                    return true;
                }
            }
        }
        return false;
    }

    public static void remove(Context c, String id) {
        synchronized (LOCK) {
            List<SiteEntry> l = loadLocked(c);
            for (int i = 0; i < l.size(); i++) {
                if (l.get(i).id.equals(id)) { l.remove(i); break; }
            }
            saveLocked(c, l);
        }
    }

    /** Aplica sólo el resultado de una verificación al registro actual (evita pisar ediciones). */
    public static void applyResult(Context c, SiteEntry result) {
        synchronized (LOCK) {
            List<SiteEntry> l = loadLocked(c);
            for (SiteEntry o : l) {
                if (o.id.equals(result.id) && o.host.equalsIgnoreCase(result.host) && o.port == result.port) {
                    o.copyResultFrom(result);
                    saveLocked(c, l);
                    return;
                }
            }
        }
    }

    // ---------------- Eventos ----------------

    public static List<EventItem> events(Context c) {
        synchronized (LOCK) {
            List<EventItem> out = new ArrayList<>();
            try {
                JSONArray a = new JSONArray(Prefs.sp(c).getString(K_EVENTS, "[]"));
                for (int i = 0; i < a.length(); i++) {
                    JSONObject j = a.getJSONObject(i);
                    out.add(EventItem.fromJson(j));
                }
            } catch (Exception ignored) {
            }
            return out; // orden cronológico (más antiguo primero)
        }
    }

    public static void addEvent(Context c, String level, String site, String message) {
        synchronized (LOCK) {
            List<EventItem> l = events(c);
            EventItem e = new EventItem();
            e.time = System.currentTimeMillis();
            e.level = level;
            e.site = site;
            e.message = message;
            l.add(e);
            while (l.size() > MAX_EVENTS) l.remove(0);
            try {
                JSONArray a = new JSONArray();
                for (EventItem x : l) a.put(x.toJson());
                SharedPreferences.Editor ed = Prefs.sp(c).edit();
                ed.putString(K_EVENTS, a.toString()).apply();
            } catch (Exception ignored) {
            }
        }
    }

    public static void clearEvents(Context c) {
        synchronized (LOCK) {
            Prefs.sp(c).edit().putString(K_EVENTS, "[]").apply();
        }
    }
}
