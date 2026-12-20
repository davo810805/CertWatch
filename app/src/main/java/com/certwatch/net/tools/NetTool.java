
package com.certwatch.net.tools;

import android.content.Context;

import java.util.List;
import java.util.Map;

/**
 * Herramienta de red.
 *
 * Cada herramienta declara sus campos y una función run()
 * que ejecuta la operación y escribe los resultados en Output.
 */
public abstract class NetTool {

    public abstract String id();

    public abstract String title();

    public abstract String shortDesc();

    public abstract String help();

    public abstract int iconRes();

    public abstract List<Field> fields();

    public abstract void run(
            Context ctx,
            Map<String, String> in,
            Output out
    ) throws Exception;

    /**
     * Permisos de ejecución que necesita la herramienta.
     *
     * Las herramientas que no requieren permisos especiales
     * pueden utilizar el valor predeterminado.
     */
    public String[] permissions() {
        return new String[0];
    }

    /**
     * Obtiene un parámetro de entrada.
     *
     * Devuelve una cadena vacía si el mapa, la clave
     * o el valor no existen.
     */
    protected static String get(
            Map<String, String> in,
            String key
    ) {

        if (in == null || key == null || key.isEmpty()) {
            return "";
        }

        String value = in.get(key);

        return value == null ? "" : value.trim();
    }

    /**
     * Obtiene un entero dentro de un intervalo permitido.
     *
     * Si el valor no es válido o está fuera del intervalo,
     * utiliza el valor predeterminado.
     */
    protected static int getInt(
            Map<String, String> in,
            String key,
            int def,
            int min,
            int max
    ) {

        if (min > max) {
            int temp = min;
            min = max;
            max = temp;
        }

        int defaultValue = Math.max(
                min,
                Math.min(max, def)
        );

        String raw = get(in, key);

        if (raw.isEmpty()) {
            return defaultValue;
        }

        try {

            int value = Integer.parseInt(raw);

            if (value < min || value > max) {
                return defaultValue;
            }

            return value;

        } catch (NumberFormatException e) {

            return defaultValue;
        }
    }
}
