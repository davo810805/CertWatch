
package com.certwatch.net;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.appcompat.app.AppCompatDelegate;

/**
 * Preferencias de la aplicación:
 * intervalos, timeouts, estado del monitor y tema.
 */
public final class Prefs {

    public static final String STATE_STOPPED = "STOPPED";
    public static final String STATE_RUNNING = "RUNNING";
    public static final String STATE_PAUSED = "PAUSED";

    private static final String FILE = "certwatch_prefs";

    private static final int DEFAULT_INTERVAL = 60;
    private static final int DEFAULT_TIMEOUT = 10;
    private static final int DEFAULT_WARN_DAYS = 30;
    private static final int DEFAULT_CRIT_DAYS = 7;

    private Prefs() {}

    /**
     * Obtiene las preferencias usando el contexto de aplicación.
     */
    public static SharedPreferences sp(Context c) {
        if (c == null) {
            throw new IllegalArgumentException("El contexto no puede ser null");
        }

        Context appContext = c.getApplicationContext();

        if (appContext == null) {
            appContext = c;
        }

        return appContext.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    // Intervalo de monitoreo en minutos.

    public static int intervalMin(Context c) {
        return clamp(
                sp(c).getInt("interval_min", DEFAULT_INTERVAL),
                1,
                1440
        );
    }

    public static void setIntervalMin(Context c, int v) {
        sp(c).edit()
                .putInt("interval_min", clamp(v, 1, 1440))
                .apply();
    }

    // Tiempo máximo de espera de las conexiones en segundos.

    public static int timeoutSec(Context c) {
        return clamp(
                sp(c).getInt("timeout_sec", DEFAULT_TIMEOUT),
                1,
                120
        );
    }

    public static void setTimeoutSec(Context c, int v) {
        sp(c).edit()
                .putInt("timeout_sec", clamp(v, 1, 120))
                .apply();
    }

    // Días de anticipación para las advertencias.

    public static int warnDays(Context c) {
        return clamp(
                sp(c).getInt("warn_days", DEFAULT_WARN_DAYS),
                1,
                365
        );
    }

    public static void setWarnDays(Context c, int v) {
        sp(c).edit()
                .putInt("warn_days", clamp(v, 1, 365))
                .apply();
    }

    // Días de anticipación para las alertas críticas.

    public static int critDays(Context c) {
        return clamp(
                sp(c).getInt("crit_days", DEFAULT_CRIT_DAYS),
                0,
                365
        );
    }

    public static void setCritDays(Context c, int v) {
        sp(c).edit()
                .putInt("crit_days", clamp(v, 0, 365))
                .apply();
    }

    // Tema de la aplicación.

    public static int nightMode(Context c) {
        int mode = sp(c).getInt(
                "night_mode",
                AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        );

        switch (mode) {
            case AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM:
            case AppCompatDelegate.MODE_NIGHT_NO:
            case AppCompatDelegate.MODE_NIGHT_YES:
            case AppCompatDelegate.MODE_NIGHT_AUTO_BATTERY:
                return mode;

            default:
                return AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
        }
    }

    public static void setNightMode(Context c, int v) {
        int mode;

        switch (v) {
            case AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM:
            case AppCompatDelegate.MODE_NIGHT_NO:
            case AppCompatDelegate.MODE_NIGHT_YES:
            case AppCompatDelegate.MODE_NIGHT_AUTO_BATTERY:
                mode = v;
                break;

            default:
                mode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
                break;
        }

        sp(c).edit()
                .putInt("night_mode", mode)
                .apply();
    }

    // Estado del monitor.

    public static String state(Context c) {
        String value = sp(c).getString("monitor_state", STATE_STOPPED);

        if (STATE_RUNNING.equals(value)
                || STATE_PAUSED.equals(value)
                || STATE_STOPPED.equals(value)) {
            return value;
        }

        return STATE_STOPPED;
    }

    public static void setState(Context c, String v) {
        String value;

        if (STATE_RUNNING.equals(v)
                || STATE_PAUSED.equals(v)
                || STATE_STOPPED.equals(v)) {
            value = v;
        } else {
            value = STATE_STOPPED;
        }

        sp(c).edit()
                .putString("monitor_state", value)
                .apply();
    }

    // Próxima ejecución programada.

    public static long nextRun(Context c) {
        return Math.max(0L, sp(c).getLong("next_run", 0L));
    }

    public static void setNextRun(Context c, long v) {
        sp(c).edit()
                .putLong("next_run", Math.max(0L, v))
                .apply();
    }

    // Última ejecución del monitor.

    public static long lastRun(Context c) {
        return Math.max(0L, sp(c).getLong("last_run", 0L));
    }

    public static void setLastRun(Context c, long v) {
        sp(c).edit()
                .putLong("last_run", Math.max(0L, v))
                .apply();
    }

    /**
     * Limita un valor entero a un rango permitido.
     */
    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
