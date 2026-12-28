
package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class PowerBudgetTool extends NetTool {

    @Override
    public String id() {
        return "power_budget";
    }

    @Override
    public String title() {
        return "Presupuesto de potencia";
    }

    @Override
    public String shortDesc() {
        return "Calcula la potencia recibida y el margen del enlace";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_power_budget;
    }

    @Override
    public String help() {
        return "Calcula la potencia recibida en un enlace inalámbrico "
                + "considerando potencia de transmisión, ganancias "
                + "de antenas y pérdidas del sistema. Opcionalmente "
                + "calcula el margen respecto a la sensibilidad "
                + "del receptor.";
    }

    @Override
    public List<Field> fields() {
        List<Field> fields = new ArrayList<>();

        fields.add(Field.number(
                "tx_power",
                "Potencia de transmisión (dBm)",
                "20"
        ));

        fields.add(Field.number(
                "tx_gain",
                "Ganancia de antena transmisora (dBi)",
                "15"
        ));

        fields.add(Field.number(
                "tx_loss",
                "Pérdidas del cable transmisor (dB)",
                "2"
        ));

        fields.add(Field.number(
                "path_loss",
                "Pérdidas de propagación (dB)",
                "120"
        ));

        fields.add(Field.number(
                "rx_gain",
                "Ganancia de antena receptora (dBi)",
                "15"
        ));

        fields.add(Field.number(
                "rx_loss",
                "Pérdidas del cable receptor (dB)",
                "2"
        ));

        fields.add(Field.number(
                "sensitivity",
                "Sensibilidad del receptor (dBm)",
                "-90"
        ));

        return fields;
    }

    @Override
    public void run(
            Context context,
            Map<String, String> input,
            Output out
    ) throws Exception {

        double txPower = parseNumber(
                input.get("tx_power"),
                "potencia de transmisión"
        );

        double txGain = parseNumber(
                input.get("tx_gain"),
                "ganancia de antena transmisora"
        );

        double txLoss = parseNonNegative(
                input.get("tx_loss"),
                "pérdidas del cable transmisor"
        );

        double pathLoss = parseNonNegative(
                input.get("path_loss"),
                "pérdidas de propagación"
        );

        double rxGain = parseNumber(
                input.get("rx_gain"),
                "ganancia de antena receptora"
        );

        double rxLoss = parseNonNegative(
                input.get("rx_loss"),
                "pérdidas del cable receptor"
        );

        double sensitivity = parseNumber(
                input.get("sensitivity"),
                "sensibilidad del receptor"
        );

        // Presupuesto de potencia del enlace.
        double receivedPower =
                txPower
                        + txGain
                        - txLoss
                        - pathLoss
                        + rxGain
                        - rxLoss;

        // Margen disponible respecto a la sensibilidad.
        double linkMargin = receivedPower - sensitivity;

        out.println("── PRESUPUESTO DE POTENCIA ──");
        out.println("");

        out.println("Datos del sistema:");
        out.println("Potencia de transmisión: "
                + format(txPower) + " dBm");
        out.println("Ganancia antena transmisora: "
                + format(txGain) + " dBi");
        out.println("Pérdidas cable transmisor: "
                + format(txLoss) + " dB");
        out.println("Pérdidas de propagación: "
                + format(pathLoss) + " dB");
        out.println("Ganancia antena receptora: "
                + format(rxGain) + " dBi");
        out.println("Pérdidas cable receptor: "
                + format(rxLoss) + " dB");

        out.println("");
        out.println("Resultados:");
        out.println("Potencia recibida: "
                + format(receivedPower) + " dBm");

        out.println("Sensibilidad del receptor: "
                + format(sensitivity) + " dBm");

        out.println("Margen del enlace: "
                + format(linkMargin) + " dB");

        out.println("");

        if (linkMargin > 0) {
            out.println("Evaluación: la potencia recibida "
                    + "supera la sensibilidad del receptor.");

        } else if (linkMargin == 0) {
            out.println("Evaluación: la potencia recibida "
                    + "coincide con la sensibilidad del receptor.");

        } else {
            out.println("Evaluación: la potencia recibida "
                    + "está por debajo de la sensibilidad del receptor.");
        }

        out.println("");
        out.println("Fórmula utilizada:");
        out.println("Pr = Pt + Gt - Lt - Lp + Gr - Lr");

        out.println("");
        out.println("Pr = Potencia recibida (dBm)");
        out.println("Pt = Potencia transmitida (dBm)");
        out.println("Gt = Ganancia antena transmisora (dBi)");
        out.println("Lt = Pérdidas cable transmisor (dB)");
        out.println("Lp = Pérdidas de propagación (dB)");
        out.println("Gr = Ganancia antena receptora (dBi)");
        out.println("Lr = Pérdidas cable receptor (dB)");

        out.println("");
        out.println("Cálculo finalizado.");
    }

    private static double parseNumber(
            String value,
            String fieldName
    ) {

        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Introduzca " + fieldName + "."
            );
        }

        try {
            double number = Double.parseDouble(
                    value.trim().replace(',', '.')
            );

            if (Double.isNaN(number)
                    || Double.isInfinite(number)) {
                throw new IllegalArgumentException();
            }

            return number;

        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "El valor de " + fieldName
                            + " no es válido."
            );
        }
    }

    private static double parseNonNegative(
            String value,
            String fieldName
    ) {

        double number = parseNumber(value, fieldName);

        if (number < 0) {
            throw new IllegalArgumentException(
                    "El valor de " + fieldName
                            + " no puede ser negativo."
            );
        }

        return number;
    }

    private static String format(double value) {
        return String.format(Locale.US, "%.2f", value);
    }
}
