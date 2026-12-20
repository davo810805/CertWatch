package com.certwatch.net;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.appcompat.app.AppCompatDelegate;

/** Preferencias de la aplicación (intervalos, timeouts, estado del monitor, tema). */
public final class Prefs {
    public static final String STATE_STOPPED = "STOPPED";
    public static final String STATE_RUNNING = "RUNNING";
    public static final String STATE_PAUSED = "PAUSED";

    private static final String FILE = "certwatch_prefs";

    private Prefs() {}

    public static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static int intervalMin(Context c) { return sp(c).getInt("interval_min", 60); }
    public static void setIntervalMin(Context c, int v) { sp(c).edit().putInt("interval_min", v).apply(); }

    public static int timeoutSec(Context c) { return sp(c).getInt("timeout_sec", 10); }
    public static void setTimeoutSec(Context c, int v) { sp(c).edit().putInt("timeout_sec", v).apply(); }

    public static int warnDays(Context c) { return sp(c).getInt("warn_days", 30); }
    public static void setWarnDays(Context c, int v) { sp(c).edit().putInt("warn_days", v).apply(); }

    public static int critDays(Context c) { return sp(c).getInt("crit_days", 7); }
    public static void setCritDays(Context c, int v) { sp(c).edit().putInt("crit_days", v).apply(); }

    public static int nightMode(Context c) {
        return sp(c).getInt("night_mode", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
    }
    public static void setNightMode(Context c, int v) { sp(c).edit().putInt("night_mode", v).apply(); }

    public static String state(Context c) { return sp(c).getString("monitor_state", STATE_STOPPED); }
    public static void setState(Context c, String v) { sp(c).edit().putString("monitor_state", v).apply(); }

    public static long nextRun(Context c) { return sp(c).getLong("next_run", 0L); }
    public static void setNextRun(Context c, long v) { sp(c).edit().putLong("next_run", v).apply(); }

    public static long lastRun(Context c) { return sp(c).getLong("last_run", 0L); }
    public static void setLastRun(Context c, long v) { sp(c).edit().putLong("last_run", v).apply(); }
}
