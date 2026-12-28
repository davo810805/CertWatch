
package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MtuTestTool extends NetTool {

    @Override
    public String id() {
        return "mtu_test";
    }

    @Override
    public String title() {
        return "Prueba de MTU";
    }

    @Override
    public String shortDesc() {
        return "Comprueba tamaños de paquetes y posibles problemas de MTU";
    }

    @Override
    public String help() {
        return "Realiza pruebas ICMP IPv4 con diferentes tamaños de paquetes "
                + "y la opción de no fragmentar. Permite identificar el mayor "
                + "tamaño que responde correctamente. Requiere que el sistema "
                + "admita el comando ping y la opción -M do.";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_mtu_test;
    }

    @Override
    public List<Field> fields() {
        List<Field> fields = new ArrayList<>();

        fields.add(Field.text(
                "host",
                "Servidor o dirección IPv4",
                "1.1.1.1"
        ));

        fields.add(Field.number(
                "min_size",
                "Tamaño mínimo de datos ICMP (bytes)",
                "1200"
        ));

        fields.add(Field.number(
                "max_size",
                "Tamaño máximo de datos ICMP (bytes)",
                "1472"
        ));

        fields.add(Field.number(
                "step",
                "Incremento entre pruebas (bytes)",
                "20"
        ));

        fields.add(Field.number(
                "timeout",
                "Timeout por prueba (segundos)",
                "2"
        ));

        return fields;
    }

    @Override
    public void run(
            Context context,
            Map<String, String> input,
            Output out
    ) {

        String host = get(input, "host").trim();

        int minSize = parseNumber(get(input, "min_size"), 1200);
        int maxSize = parseNumber(get(input, "max_size"), 1472);
        int step = parseNumber(get(input, "step"), 20);
        int timeout = parseNumber(get(input, "timeout"), 2);

        if (host.isEmpty()) {
            out.println("Error: introduce un servidor IPv4.");
            return;
        }

        if (minSize < 0 || minSize > 65000) {
            out.println("Error: tamaño mínimo no válido.");
            return;
        }

        if (maxSize < 0 || maxSize > 65000) {
            out.println("Error: tamaño máximo no válido.");
            return;
        }

        if (maxSize < minSize) {
            out.println("Error: el máximo debe ser mayor o igual al mínimo.");
            return;
        }

        if (step < 1 || step > 1000) {
            out.println("Error: el incremento debe estar entre 1 y 1000.");
            return;
        }

        if (timeout < 1 || timeout > 10) {
            out.println("Error: el timeout debe estar entre 1 y 10 segundos.");
            return;
        }

        out.println("================================");
        out.println("          PRUEBA DE MTU");
        out.println("================================");
        out.println("Destino: " + host);
        out.println("Tamaño mínimo: " + minSize + " bytes");
        out.println("Tamaño máximo: " + maxSize + " bytes");
        out.println("Incremento: " + step + " bytes");
        out.println("Timeout: " + timeout + " segundos");
        out.println("--------------------------------");
        out.println("Protocolo: ICMP IPv4");
        out.println("Fragmentación: deshabilitada");
        out.println("--------------------------------");

        int successful = 0;
        int failed = 0;
        int largestSuccessful = -1;

        for (int size = minSize; size <= maxSize; ) {

            if (out.isCancelled()) {
                out.println("Prueba cancelada por el usuario.");
                return;
            }

            int totalPacketSize = size + 28;

            out.println("Probando " + size
                    + " bytes de datos ICMP"
                    + " (paquete IPv4: " + totalPacketSize + " bytes)...");

            PingResult result = executePing(host, size, timeout);

            if (result.unsupported) {
                out.println("ERROR: el comando ping no admite la opción");
                out.println("necesaria para impedir la fragmentación (-M do).");
                out.println("No se puede realizar esta prueba de MTU.");
                return;
            }

            if (result.success) {

                successful++;
                largestSuccessful = size;

                out.println("  RESULTADO: RESPUESTA RECIBIDA");

            } else {

                failed++;

                out.println("  RESULTADO: SIN RESPUESTA");

                if (!result.message.isEmpty()) {
                    out.println("  Detalle: " + result.message);
                }
            }

            if (size > maxSize - step) {
                break;
            }

            size += step;
        }

        out.println("--------------------------------");
        out.println("          RESULTADOS");
        out.println("--------------------------------");

        out.println("Pruebas exitosas: " + successful);
        out.println("Pruebas fallidas: " + failed);

        if (largestSuccessful >= 0) {

            out.println("Mayor tamaño de datos ICMP exitoso: "
                    + largestSuccessful + " bytes");

            out.println("Tamaño total del paquete IPv4: "
                    + (largestSuccessful + 28) + " bytes");

            out.println("--------------------------------");

            if (largestSuccessful == maxSize) {
                out.println("Se alcanzó el tamaño máximo configurado.");
                out.println("No se ha determinado el límite real de MTU.");
            } else {
                out.println("Se encontró un límite entre los tamaños");
                out.println("probados, pero puede requerir pruebas más");
                out.println("precisas para determinar la MTU exacta.");
            }

        } else {

            out.println("No se obtuvo ninguna respuesta.");
            out.println("Comprueba el destino, la conexión y si la red");
            out.println("permite paquetes ICMP.");
        }

        out.println("--------------------------------");
        out.println("NOTA:");
        out.println("Una prueba fallida no demuestra por sí sola");
        out.println("un problema de MTU. El destino o la red");
        out.println("pueden bloquear paquetes ICMP.");
        out.println("La prueba utiliza paquetes IPv4.");
    }

    private PingResult executePing(
            String host,
            int payloadSize,
            int timeout
    ) {

        Process process = null;

        try {

            ProcessBuilder builder = new ProcessBuilder(
                    "ping",
                    "-c", "1",
                    "-W", String.valueOf(timeout),
                    "-M", "do",
                    "-s", String.valueOf(payloadSize),
                    host
            );

            builder.redirectErrorStream(true);
            process = builder.start();

            StringBuilder output = new StringBuilder();

            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream()))) {

                String line;

                while ((line = reader.readLine()) != null) {
                    output.append(line).append('\n');
                }
            }

            int exitCode = process.waitFor();

            String message = output.toString().trim();

            String lower = message.toLowerCase(Locale.US);

            if (lower.contains("invalid option")
                    || lower.contains("unrecognized option")
                    || lower.contains("unknown option")
                    || lower.contains("bad option")
                    || lower.contains("invalid argument")) {

                return new PingResult(
                        false,
                        true,
                        message
                );
            }

            return new PingResult(
                    exitCode == 0,
                    false,
                    message
            );

        } catch (IOException e) {

            return new PingResult(
                    false,
                    true,
                    e.getMessage() != null
                            ? e.getMessage()
                            : "No se pudo ejecutar ping."
            );

        } catch (InterruptedException e) {

            Thread.currentThread().interrupt();

            return new PingResult(
                    false,
                    false,
                    "Prueba interrumpida."
            );

        } finally {

            if (process != null) {
                process.destroy();
            }
        }
    }

    private int parseNumber(String value, int defaultValue) {

        try {
            return Integer.parseInt(value.trim());
        } catch (Exception e) {
            return defaultValue;
        }
    }

    private static class PingResult {

        final boolean success;
        final boolean unsupported;
        final String message;

        PingResult(
                boolean success,
                boolean unsupported,
                String message
        ) {
            this.success = success;
            this.unsupported = unsupported;
            this.message = message != null ? message : "";
        }
    }
}
