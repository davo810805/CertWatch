package com.certwatch.net.tools;

import android.content.Context;

import java.util.List;
import java.util.Map;

/** Herramienta de red. Cada una declara sus campos y una función run() que escribe en Output. */
public abstract class NetTool {
    public abstract String id();

    public abstract String title();

    public abstract String shortDesc();

    public abstract String help();

    public abstract int iconRes();

    public abstract List<Field> fields();

    public abstract void run(Context ctx, Map<String, String> in, Output out) throws Exception;

    /** Permisos de runtime que necesita (vacío = ninguno). */
    public String[] permissions() { return new String[0]; }

    protected static String get(Map<String, String> in, String k) {
        String v = in.get(k);
        return v == null ? "" : v.trim();
    }

    protected static int getInt(Map<String, String> in, String k, int def, int min, int max) {
        try {
            int v = Integer.parseInt(get(in, k));
            return Math.max(min, Math.min(max, v));
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
