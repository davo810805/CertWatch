
package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class FresnelZoneTool extends NetTool {

    @Override
    public String id() {
        return "fresnel_zone";
    }

    @Override
    public String title() {
        return "Zona de Fresnel";
    }

    @Override
    public String shortDesc() {
        return "Calcula el despeje necesario entre antenas";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_fresnel_zone;
    }

    @Override
    public String help() {
        return "Calcula el radio de la primera zona de Fresnel "
                + "y el despeje recomendado del 60% en un enlace "
                + "inalámbrico.";
    }

    @Override
    public List<Field> fields() {
        List<Field> fields = new ArrayList<>();

        fields.add(Field.number(
                "distance",
                "Distancia total entre antenas",
                "10"
        ));

        fields.add(Field.spinner(
                "distance_unit",
                "Unidad de distancia",
                "km",
                "m"
        ));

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
                "position",
                "Distancia desde la primera antena",
                "5"
        ));

        fields.add(Field.spinner(
                "position_unit",
                "Unidad de posición",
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

        double distance = parsePositive(
                input.get("distance"),
                "distancia total"
        );

        double frequency = parsePositive(
                input.get("frequency"),
                "frecuencia"
        );

        double position = parsePositive(
                input.get("position"),
                "posición"
        );

        if ("m".equals(input.get("distance_unit"))) {
            distance /= 1000.0;
        }

        if ("m".equals(input.get("position_unit"))) {
            position /= 1000.0;
        }

        if ("GHz".equals(input.get("frequency_unit"))) {
            frequency *= 1000.0;
        }

        if (position >= distance) {
            throw new IllegalArgumentException(
                    "La posición debe ser menor que la distancia total."
            );
        }

        // Radio de la primera zona de Fresnel.
        // f en GHz, distancias en km, resultado en metros.

        double d1 = position;
        double d2 = distance - position;
        double frequencyGHz = frequency / 1000.0;

        double radius = 17.32 * Math.sqrt(
                (d1 * d2) / (frequencyGHz * distance)
        );

        double clearance = radius * 0.60;

        // Cálculo adicional en el punto medio.
        double midpointRadius = 17.32 * Math.sqrt(
                distance / (4.0 * frequencyGHz)
        );

        out.println("── ZONA DE FRESNEL ──");
        out.println("");

        out.println("Datos del enlace:");
        out.println("Distancia total: "
                + format(distance * 1000.0) + " m");
        out.println("Frecuencia: "
                + format(frequency) + " MHz");
        out.println("Punto de cálculo: "
                + format(position * 1000.0) + " m");

        out.println("");
        out.println("Resultados en el punto seleccionado:");
        out.println("Radio de la primera zona: "
                + format(radius) + " m");
        out.println("Despeje recomendado (60%): "
                + format(clearance) + " m");

        out.println("");
        out.println("Resultado en el punto medio:");
        out.println("Radio de Fresnel: "
                + format(midpointRadius) + " m");
        out.println("Despeje del 60%: "
                + format(midpointRadius * 0.60) + " m");

        out.println("");
        out.println("Fórmula utilizada:");
        out.println("r = 17.32 x √(d1 x d2 / (f x D))");
        out.println("r = radio en metros");
        out.println("d1 y d2 = distancias en km");
        out.println("D = distancia total en km");
        out.println("f = frecuencia en GHz");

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

        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "El valor de " + fieldName
                            + " debe ser mayor que cero."
            );
        }
    }

    private static String format(double value) {
        return String.format(Locale.US, "%.2f", value);
    }
}
