
package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class FreeSpaceLossTool extends NetTool {

    @Override
    public String id() {
        return "free_space_loss";
    }

    @Override
    public String title() {
        return "Pérdida en espacio libre";
    }

    @Override
    public String shortDesc() {
        return "Calcula la pérdida de propagación de una señal";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_info;
    }

    @Override
    public String help() {
        return "Calcula la pérdida de propagación en espacio libre "
                + "a partir de la frecuencia y la distancia entre antenas. "
                + "El resultado se expresa en decibelios (dB).";
    }

    @Override
    public List<Field> fields() {
        List<Field> fields = new ArrayList<>();

        fields.add(Field.number(
                "frequency",
                "Frecuencia",
                "2400"
        ));

        fields.add(Field.spinner(
                "frequency_unit",
                "Unidad de frecuencia",
                "MHz",
                "GHz"
        ));

        fields.add(Field.number(
                "distance",
                "Distancia",
                "5"
        ));

        fields.add(Field.spinner(
                "distance_unit",
                "Unidad de distancia",
                "km",
                "m"
        ));

        return fields;
    }

    @Override
    public void run(
            Context context,
            Map<String, String> input,
            Output out
    ) throws Exception {

        double frequency = parsePositive(
                input.get("frequency"),
                "frecuencia"
        );

        double distance = parsePositive(
                input.get("distance"),
                "distancia"
        );

        String frequencyUnit = input.get("frequency_unit");
        String distanceUnit = input.get("distance_unit");

        if ("GHz".equals(frequencyUnit)) {
            frequency *= 1000.0;
        }

        if ("m".equals(distanceUnit)) {
            distance /= 1000.0;
        }

        // Fórmula: FSPL = 32.44 + 20 log10(f) + 20 log10(d)
        // Frecuencia en MHz y distancia en km.

        double loss = 32.44
                + (20.0 * Math.log10(frequency))
                + (20.0 * Math.log10(distance));

        out.println("── PÉRDIDA EN ESPACIO LIBRE ──");
        out.println("");
        out.println("Datos de entrada:");
        out.println("Frecuencia: "
                + String.format(Locale.US, "%.4f", frequency)
                + " MHz");
        out.println("Distancia: "
                + String.format(Locale.US, "%.4f", distance)
                + " km");

        out.println("");
        out.println("Resultado:");
        out.println("Pérdida de propagación: "
                + String.format(Locale.US, "%.2f", loss)
                + " dB");

        out.println("");
        out.println("Fórmula utilizada:");
        out.println("FSPL = 32.44 + 20 log10(f) + 20 log10(d)");
        out.println("f = frecuencia en MHz");
        out.println("d = distancia en km");

        out.println("");
        out.println("Cálculo finalizado.");
    }

    private static double parsePositive(
            String value,
            String fieldName
    ) {

        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Introduzca la " + fieldName + "."
            );
        }

        try {
            double number = Double.parseDouble(
                    value.trim().replace(',', '.')
            );

            if (Double.isNaN(number)
                    || Double.isInfinite(number)
                    || number <= 0) {
                throw new IllegalArgumentException();
            }

            return number;

        } catch (NumberFormatException
                 | IllegalArgumentException e) {

            throw new IllegalArgumentException(
                    "El valor de " + fieldName
                            + " debe ser un número mayor que cero."
            );
        }
    }
}
