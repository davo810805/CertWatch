
package com.certwatch.net.tools;

/**
 * Calcula una puntuación orientativa de reputación DNSBL.
 *
 * No modifica ni sustituye los resultados originales de DnsblChecker.
 * Las consultas no concluyentes nunca se consideran resultados limpios.
 */
public final class DnsblReputation {

    private DnsblReputation() {
    }

    public static final class Score {

        public final int value;
        public final int listed;
        public final int notListed;
        public final int inconclusive;
        public final int evaluated;
        public final boolean partial;
        public final String label;
        public final String explanation;

        private Score(
                int value,
                int listed,
                int notListed,
                int inconclusive,
                int evaluated,
                boolean partial,
                String label,
                String explanation
        ) {
            this.value = value;
            this.listed = listed;
            this.notListed = notListed;
            this.inconclusive = inconclusive;
            this.evaluated = evaluated;
            this.partial = partial;
            this.label = label;
            this.explanation = explanation;
        }

        public boolean isAvailable() {
            return value >= 0;
        }

        public String toText() {

            StringBuilder out = new StringBuilder();

            out.append("REPUTACIÓN DNSBL\n");
            out.append("----------------\n");

            if (!isAvailable()) {
                out.append("Puntuación: No disponible\n");
            } else {
                out.append("Puntuación: ")
                        .append(value)
                        .append("/100\n");
            }

            out.append("Evaluación: ")
                    .append(label)
                    .append('\n');

            out.append("Listados: ")
                    .append(listed)
                    .append('\n');

            out.append("No listados: ")
                    .append(notListed)
                    .append('\n');

            out.append("No concluyentes: ")
                    .append(inconclusive)
                    .append('\n');

            out.append("Resultados evaluables: ")
                    .append(evaluated)
                    .append('\n');

            out.append(explanation);

            return out.toString();
        }
    }

    /**
     * Calcula la reputación a partir de los resultados DNSBL.
     *
     * Fórmula:
     * resultados negativos / resultados concluyentes * 100.
     *
     * Los resultados inconclusos no participan en la puntuación.
     */
    public static Score calculate(DnsblChecker.Result result) {

        if (result == null) {
            throw new IllegalArgumentException(
                    "El resultado DNSBL es obligatorio."
            );
        }

        int listed = result.listed;
        int notListed = result.notListed;
        int inconclusive = result.inconclusive;

        int evaluated = listed + notListed;

        boolean partial = inconclusive > 0;

        if (evaluated == 0) {

            return new Score(
                    -1,
                    listed,
                    notListed,
                    inconclusive,
                    0,
                    true,
                    "Sin datos suficientes",
                    "No hay resultados concluyentes para calcular "
                            + "una puntuación."
            );
        }

        int score = (int) Math.round(
                notListed * 100.0 / evaluated
        );

        String label;
        String explanation;

        if (partial) {

            label = "Evaluación parcial";

            explanation = "La puntuación utiliza únicamente los "
                    + "resultados concluyentes. Hay consultas pendientes "
                    + "o no concluyentes, por lo que la evaluación está "
                    + "incompleta.";

        } else if (listed > 0) {

            label = "Con detecciones";

            explanation = "Se encontraron registros en una o más "
                    + "listas negras consultadas.";

        } else {

            label = "Sin detecciones";

            explanation = "No se encontraron registros en las listas "
                    + "negras consultadas. Esto no garantiza que la "
                    + "dirección esté libre de bloqueos en otras listas.";
        }

        return new Score(
                score,
                listed,
                notListed,
                inconclusive,
                evaluated,
                partial,
                label,
                explanation
        );
    }
}
