package com.certwatch.net.tools;

/** Descripción de un campo de entrada de una herramienta. */
public class Field {
    public static final int TEXT = 0, NUMBER = 1, SPINNER = 2;

    public final String key, label, def;
    public final int type;
    public final String[] options;

    private Field(String key, String label, String def, int type, String[] options) {
        this.key = key; this.label = label; this.def = def; this.type = type; this.options = options;
    }

    public static Field text(String key, String label, String def) { return new Field(key, label, def, TEXT, null); }
    public static Field number(String key, String label, String def) { return new Field(key, label, def, NUMBER, null); }
    public static Field spinner(String key, String label, String... options) {
        return new Field(key, label, options[0], SPINNER, options);
    }
}
