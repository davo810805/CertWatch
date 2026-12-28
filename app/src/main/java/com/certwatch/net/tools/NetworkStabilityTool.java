
package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class NetworkStabilityTool extends NetTool {

    @Override
    public String id() {
        return "network_stability";
    }

    @Override
    public String title() {
        return "Estabilidad de red";
    }

    @Override
    public String shortDesc() {
        return "Mide latencia, jitter y pérdida de conexiones";
    }

    @Override
    public String help() {
        return "Realiza múltiples pruebas de conexión TCP hacia un servidor. "
                + "Calcula el tiempo mínimo, máximo y promedio de conexión, "
                + "el jitter y el porcentaje de conexiones fallidas. "
                + "Los resultados representan tiempos de conexión TCP, "
                + "no mediciones ICMP de ping.";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_network_stability;
    }

    @Override
    public List<Field> fields() {
        List<Field> fields = new ArrayList<>();

        fields.add(Field.text(
                "host",
                "Servidor o dirección IP",
                "1.1.1.1"
        ));

        fields.add(Field.number(
                "port",
                "Puerto TCP",
                "443"
        ));

        fields.add(Field.number(
                "samples",
                "Número de pruebas (5-100)",
                "20"
        ));

        fields.add(Field.number(
                "interval",
                "Intervalo entre pruebas (ms)",
                "500"
        ));

        fields.add(Field.number(
                "timeout",
                "Tiempo máximo por prueba (ms)",
                "2000"
        ));

        return fields;
    }

    @Override
    public void run(
            Context context,
            java.util.Map<String, String> input,
            Output out
    ) {

        String host = get(input, "host").trim();

        int port = parseNumber(get(input, "port"), 443);
        int samples = parseNumber(get(input, "samples"), 20);
        int interval = parseNumber(get(input, "interval"), 500);
        int timeout = parseNumber(get(input, "timeout"), 2000);

        if (host.isEmpty()) {
            out.println("Error: introduce un servidor o dirección IP.");
            return;
        }

        if (port < 1 || port > 65535) {
            out.println("Error: el puerto debe estar entre 1 y 65535.");
            return;
        }

        if (samples < 5 || samples > 100) {
            out.println("Error: utiliza entre 5 y 100 pruebas.");
            return;
        }

        if (interval < 100 || interval > 5000) {
            out.println("Error: el intervalo debe estar entre 100 y 5000 ms.");
            return;
        }

        if (timeout < 500 || timeout > 10000) {
            out.println("Error: el timeout debe estar entre 500 y 10000 ms.");
            return;
        }

        out.println("================================");
        out.println("       ESTABILIDAD DE RED");
        out.println("================================");
        out.println("Servidor: " + host);
        out.println("Puerto TCP: " + port);
        out.println("Número de pruebas: " + samples);
        out.println("Intervalo: " + interval + " ms");
        out.println("Timeout: " + timeout + " ms");
        out.println("--------------------------------");

        List<Long> successfulTimes = new ArrayList<>();

        int successful = 0;
        int failed = 0;

        long totalTime = 0;
        long minTime = Long.MAX_VALUE;
        long maxTime = 0;

        for (int i = 1; i <= samples; i++) {

            if (out.isCancelled()) {
                out.println("Prueba cancelada por el usuario.");
                return;
            }

            long start = System.nanoTime();
            boolean connected = false;
            long elapsed = 0;

            try (Socket socket = new Socket()) {

                socket.connect(
                        new InetSocketAddress(host, port),
                        timeout
                );

                elapsed = (System.nanoTime() - start) / 1_000_000;
                connected = true;

            } catch (IOException | IllegalArgumentException e) {
                elapsed = (System.nanoTime() - start) / 1_000_000;
            }

            if (connected) {

                successful++;
                successfulTimes.add(elapsed);

                totalTime += elapsed;
                minTime = Math.min(minTime, elapsed);
                maxTime = Math.max(maxTime, elapsed);

                out.println(
                        "Prueba " + i + "/" + samples
                                + ": CONECTADO - "
                                + elapsed + " ms"
                );

            } else {

                failed++;

                out.println(
                        "Prueba " + i + "/" + samples
                                + ": FALLIDA - "
                                + elapsed + " ms"
                );
            }

            if (i < samples) {
                try {
                    Thread.sleep(interval);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    out.println("Prueba interrumpida.");
                    return;
                }
            }
        }

        double loss = (failed * 100.0) / samples;

        double average = successful > 0
                ? (double) totalTime / successful
                : 0;

        double jitter = calculateJitter(successfulTimes);

        out.println("--------------------------------");
        out.println("          RESULTADOS");
        out.println("--------------------------------");

        out.println("Pruebas realizadas: " + samples);
        out.println("Conexiones exitosas: " + successful);
        out.println("Conexiones fallidas: " + failed);

        out.println(String.format(
                Locale.US,
                "Pérdida de conexiones: %.2f%%",
                loss
        ));

        if (successful > 0) {

            out.println("Tiempo mínimo: " + minTime + " ms");
            out.println("Tiempo máximo: " + maxTime + " ms");

            out.println(String.format(
                    Locale.US,
                    "Tiempo promedio: %.2f ms",
                    average
            ));

            out.println(String.format(
                    Locale.US,
                    "Jitter promedio: %.2f ms",
                    jitter
            ));

        } else {

            out.println("No se pudo establecer ninguna conexión.");
        }

        out.println("--------------------------------");
        out.println("       EVALUACIÓN");
        out.println("--------------------------------");

        if (successful == 0) {
            out.println("Estado: SIN CONECTIVIDAD TCP.");
        } else if (loss > 20 || jitter > 100) {
            out.println("Estado: CONEXIÓN INESTABLE.");
        } else if (loss > 5 || jitter > 30) {
            out.println("Estado: ESTABILIDAD MODERADA.");
        } else {
            out.println("Estado: CONEXIÓN ESTABLE.");
        }

        out.println("--------------------------------");
        out.println("Nota: las mediciones corresponden");
        out.println("al establecimiento de conexiones TCP.");
        out.println("No equivalen a ping ICMP.");
    }

    private double calculateJitter(List<Long> times) {

        if (times.size() < 2) {
            return 0;
        }

        double differences = 0;

        for (int i = 1; i < times.size(); i++) {

            differences += Math.abs(
                    times.get(i) - times.get(i - 1)
            );
        }

        return differences / (times.size() - 1);
    }

    private int parseNumber(String value, int defaultValue) {

        try {
            return Integer.parseInt(value.trim());
        } catch (Exception e) {
            return defaultValue;
        }
    }
}
