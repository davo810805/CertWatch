
package com.certwatch.net.tools;

import java.util.Arrays;
import java.util.Locale;
import java.util.TreeSet;

/**
 * Interpreta especificaciones de puertos:
 * "22,80,443", "1-1024", "top25", "top100", "all".
 */
final class PortSpec {

    private static final int MIN_PORT = 1;
    private static final int MAX_PORT = 65535;
    private static final int MAX_PORTS = 65535;

    private PortSpec() {
    }

    static int[] parse(String spec) {

        if (spec == null || spec.trim().isEmpty()) {

            throw new IllegalArgumentException(
                    "Indique los puertos (ej: 22,80,443 o 1-1024)."
            );
        }

        String s = spec.trim().toLowerCase(Locale.ROOT);

        TreeSet<Integer> set = new TreeSet<>();

        String[] tokens = s.split("[,\\s;]+", -1);

        for (String token : tokens) {

            if (token.isEmpty()) {
                continue;
            }

            switch (token) {

                case "top25":
                    addPreset(set, Services.TOP25);
                    continue;

                case "top100":
                    addPreset(set, Services.TOP100);
                    continue;

                case "all":
                case "todos":
                    for (int p = MIN_PORT; p <= MAX_PORT; p++) {
                        set.add(p);
                    }
                    continue;

                default:
                    break;
            }

            if (token.contains("-")) {

                String[] range = token.split("-", -1);

                if (range.length != 2
                        || range[0].isEmpty()
                        || range[1].isEmpty()) {

                    throw new IllegalArgumentException(
                            "Rango de puertos incorrecto: " + token
                    );
                }

                int start;
                int end;

                try {

                    start = Integer.parseInt(range[0]);
                    end = Integer.parseInt(range[1]);

                } catch (NumberFormatException e) {

                    throw new IllegalArgumentException(
                            "Rango de puertos no válido: " + token
                    );
                }

                check(start);
                check(end);

                if (start > end) {

                    throw new IllegalArgumentException(
                            "El inicio del rango no puede ser mayor que el final: "
                                    + token
                    );
                }

                for (int p = start; p <= end; p++) {

                    set.add(p);

                    checkLimit(set);
                }

            } else {

                int port;

                try {

                    port = Integer.parseInt(token);

                } catch (NumberFormatException e) {

                    throw new IllegalArgumentException(
                            "Puerto no válido: " + token
                    );
                }

                check(port);

                set.add(port);

                checkLimit(set);
            }
        }

        if (set.isEmpty()) {

            throw new IllegalArgumentException(
                    "No se encontraron puertos válidos."
            );
        }

        int[] result = new int[set.size()];

        int index = 0;

        for (int port : set) {
            result[index++] = port;
        }

        return result;
    }

    /**
     * Añade una lista predefinida de puertos.
     */
    private static void addPreset(
            TreeSet<Integer> set,
            int[] preset
    ) {

        if (preset == null) {

            throw new IllegalStateException(
                    "La lista predefinida de puertos no está disponible."
            );
        }

        for (int port : preset) {

            check(port);

            set.add(port);

            checkLimit(set);
        }
    }

    /**
     * Comprueba que no se supere el máximo permitido.
     */
    private static void checkLimit(TreeSet<Integer> set) {

        if (set.size() > MAX_PORTS) {

            throw new IllegalArgumentException(
                    "Se ha superado el máximo de puertos permitido."
            );
        }
    }

    /**
     * Comprueba que un puerto esté dentro del intervalo válido.
     */
    private static void check(int port) {

        if (port < MIN_PORT || port > MAX_PORT) {

            throw new IllegalArgumentException(
                    "Puerto fuera de rango (1-65535): " + port
            );
        }
    }

    /**
     * Devuelve una descripción resumida de los puertos.
     */
    static String describe(int[] ports) {

        if (ports == null || ports.length == 0) {
            return "Sin puertos";
        }

        if (ports.length <= 12) {
            return Arrays.toString(ports);
        }

        return ports.length
                + " puertos ("
                + ports[0]
                + "…"
                + ports[ports.length - 1]
                + ")";
    }
}
