
package com.certwatch.net.data;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public final class ServiceBackup {

    private static final String FORMAT = "CertWatchServices";
    private static final int VERSION = 2;
    private static final int MIN_VERSION = 1;
    private static final int MAX_BYTES = 5 * 1024 * 1024;

    private ServiceBackup() {
    }

    /**
     * Exporta servicios e intervalo de supervisión.
     */
    public static void exportServices(
            Context context,
            Uri destination,
            JSONArray services,
            int intervalSeconds
    ) throws IOException, JSONException {

        if (destination == null || services == null) {
            throw new IllegalArgumentException(
                    "Falta el destino o la lista de servicios."
            );
        }

        int interval = Math.max(15, Math.min(3600, intervalSeconds));

        JSONObject backup = new JSONObject();
        backup.put("format", FORMAT);
        backup.put("version", VERSION);
        backup.put("interval_seconds", interval);
        backup.put("services", services);

        byte[] data = backup.toString(2)
                .getBytes(StandardCharsets.UTF_8);

        if (data.length > MAX_BYTES) {
            throw new IOException(
                    "El respaldo supera el tamaño permitido."
            );
        }

        ContentResolver resolver = context.getContentResolver();

        try (OutputStream output =
                     resolver.openOutputStream(destination, "wt")) {

            if (output == null) {
                throw new IOException(
                        "No se pudo abrir el archivo de destino."
                );
            }

            output.write(data);
            output.flush();
        }
    }

    /**
     * Importa y valida un respaldo.
     * Acepta versiones 1 y 2.
     */
    public static JSONObject importBackup(
            Context context,
            Uri source
    ) throws IOException, JSONException {

        if (source == null) {
            throw new IllegalArgumentException(
                    "No se seleccionó un archivo."
            );
        }

        ContentResolver resolver = context.getContentResolver();
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();

        try (InputStream input = resolver.openInputStream(source)) {

            if (input == null) {
                throw new IOException(
                        "No se pudo abrir el respaldo."
                );
            }

            byte[] chunk = new byte[8192];
            int count;

            while ((count = input.read(chunk)) != -1) {

                if (buffer.size() + count > MAX_BYTES) {
                    throw new IOException(
                            "El respaldo supera el tamaño permitido."
                    );
                }

                buffer.write(chunk, 0, count);
            }
        }

        String json = new String(
                buffer.toByteArray(),
                StandardCharsets.UTF_8
        );

        JSONObject backup = new JSONObject(json);

        if (!FORMAT.equals(backup.optString("format"))) {
            throw new IOException(
                    "El archivo no es un respaldo de servicios."
            );
        }

        int version = backup.optInt("version", -1);

        if (version < MIN_VERSION || version > VERSION) {
            throw new IOException(
                    "Versión de respaldo no compatible."
            );
        }

        JSONArray services = backup.getJSONArray("services");

        for (int i = 0; i < services.length(); i++) {

            if (services.optJSONObject(i) == null) {
                throw new IOException(
                        "Registro de servicio inválido en la posición "
                                + (i + 1)
                );
            }
        }

        // Los respaldos antiguos no contienen intervalo.
        if (version == 1) {
            backup.put("interval_seconds", 60);
        }

        int interval = backup.optInt("interval_seconds", 60);

        if (interval < 15 || interval > 3600) {
            throw new IOException(
                    "El intervalo del respaldo no es válido."
            );
        }

        return backup;
    }

    /**
     * Compatibilidad con el método anterior.
     */
    public static JSONArray importServices(
            Context context,
            Uri source
    ) throws IOException, JSONException {

        return importBackup(context, source)
                .getJSONArray("services");
    }
}
