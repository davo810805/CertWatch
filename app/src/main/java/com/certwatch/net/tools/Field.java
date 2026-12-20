
package com.certwatch.net.tools;

import java.util.Arrays;

/**
 * Descripción de un campo de entrada de una herramienta.
 */
public class Field {

    public static final int TEXT = 0;
    public static final int NUMBER = 1;
    public static final int SPINNER = 2;

    public final String key;
    public final String label;
    public final String def;
    public final int type;
    public final String[] options;

    private Field(
            String key,
            String label,
            String def,
            int type,
            String[] options
    ) {

        this.key = key == null ? "" : key;
        this.label = label == null ? "" : label;
        this.def = def == null ? "" : def;
        this.type = type;

        this.options = options == null
                ? null
                : Arrays.copyOf(options, options.length);
    }

    /**
     * Crea un campo de texto.
     */
    public static Field text(
            String key,
            String label,
            String def
    ) {

        return new Field(key, label, def, TEXT, null);
    }

    /**
     * Crea un campo numérico.
     */
    public static Field number(
            String key,
            String label,
            String def
    ) {

        return new Field(key, label, def, NUMBER, null);
    }

    /**
     * Crea un campo de selección.
     */
    public static Field spinner(
            String key,
            String label,
            String... options
    ) {

        String[] safeOptions =
                options == null
                        ? new String[0]
                        : Arrays.copyOf(options, options.length);

        String defaultValue = safeOptions.length > 0
                ? safeOptions[0]
                : "";

        return new Field(
                key,
                label,
                defaultValue,
                SPINNER,
                safeOptions
        );
    }
}
