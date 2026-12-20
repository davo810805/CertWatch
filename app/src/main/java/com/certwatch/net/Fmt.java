package com.certwatch.net;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Utilidades de formato de fecha (SimpleDateFormat no es thread-safe, se crea por llamada). */
public final class Fmt {
    private Fmt() {}

    public static String dateTime(long t) {
        if (t <= 0) return "—";
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(new Date(t));
    }

    public static String dateTimeSec(long t) {
        if (t <= 0) return "—";
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(new Date(t));
    }

    public static String day(long t) {
        if (t <= 0) return "—";
        return new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(new Date(t));
    }

    public static String time(long t) {
        if (t <= 0) return "—";
        return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(t));
    }
}
