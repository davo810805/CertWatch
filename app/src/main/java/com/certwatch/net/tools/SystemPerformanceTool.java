
package com.certwatch.net.tools;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class SystemPerformanceTool extends NetTool {

    public SystemPerformanceTool() {
        super(
                "system_performance",
                "Rendimiento del sistema",
                "Estima el rendimiento efectivo de un enlace de red",
                "Calcula el rendimiento efectivo a partir del ancho de banda "
                        + "nominal y la eficiencia del sistema."
        );
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_system_performance;
    }

    @Override
    public List<Field> fields() {
        List<Field> fields = new ArrayList<>();

        fields.add(Field.number(
                "bandwidth",
                "Ancho de banda nominal (Mbps)",
                "100"
        ));

        fields.add(Field.number(
                "efficiency",
                "Eficiencia del sistema (%)",
                "80"
        ));

        return fields;
    }

    @Override
    public void run(
            Context context,
            Map<String, String> values,
            Output output
    ) {
        try {
            double bandwidth = parseNumber(
                    get(values, "bandwidth"),
                    "Ancho de banda"
            );

            double efficiency = parseNumber(
                    get(values, "efficiency"),
                    "Eficiencia"
            );

            if (bandwidth <= 0) {
                throw new IllegalArgumentException(
                        "El ancho de banda debe ser mayor que cero."
                );
            }

            if (efficiency < 0 || efficiency > 100) {
                throw new IllegalArgumentException(
                        "La eficiencia debe estar entre 0 y 100 %."
                );
            }

            // Rendimiento efectivo estimado.
            double throughput = bandwidth * efficiency / 100.0;

            // Porcentaje de rendimiento no aprovechado.
            double loss = 100.0 - efficiency;

            // Capacidad aproximada de transferencia en un minuto.
            double dataPerMinute = throughput * 60.0 / 8.0;

            StringBuilder result = new StringBuilder();

            result.append("RESULTADO DEL RENDIMIENTO\n\n");

            result.append(String.format(
                    Locale.getDefault(),
                    "Ancho de banda nominal: %.2f Mbps\n",
                    bandwidth
            ));

            result.append(String.format(
                    Locale.getDefault(),
                    "Eficiencia del sistema: %.2f %%\n",
                    efficiency
            ));

            result.append(String.format(
                    Locale.getDefault(),
                    "Rendimiento efectivo estimado: %.2f Mbps\n",
                    throughput
            ));

            result.append(String.format(
                    Locale.getDefault(),
                    "Rendimiento no aprovechado: %.2f %%\n",
                    loss
            ));

            result.append(String.format(
                    Locale.getDefault(),
                    "Transferencia estimada por minuto: %.2f MB\n\n",
                    dataPerMinute
            ));

            result.append("EVALUACIÓN:\n");

            if (efficiency >= 90) {
                result.append(
                        "Excelente aprovechamiento del ancho de banda."
                );
            } else if (efficiency >= 75) {
                result.append(
                        "Buen aprovechamiento del ancho de banda."
                );
            } else if (efficiency >= 50) {
                result.append(
                        "Aprovechamiento moderado. "
                                + "Se puede mejorar el rendimiento."
                );
            } else {
                result.append(
                        "Bajo aprovechamiento. "
                                + "Conviene revisar la configuración del enlace."
                );
            }

            result.append(
                    "\n\nNota: es una estimación teórica basada en "
                            + "la eficiencia introducida, no una medición "
                            + "real de la velocidad de la red."
            );

            output.println(result.toString());

        } catch (IllegalArgumentException e) {
            output.println("Error: " + e.getMessage());
        } catch (Exception e) {
            output.println(
                    "No se pudo calcular el rendimiento del sistema."
            );
        }
    }

    private double parseNumber(String value, String fieldName) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Introduce el valor de " + fieldName + "."
            );
        }

        try {
            return Double.parseDouble(
                    value.trim().replace(",", ".")
            );
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(
                    "El valor de " + fieldName + " no es válido."
            );
        }
    }
}
