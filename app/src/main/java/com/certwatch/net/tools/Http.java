
package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.ProxySettings;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Cliente HTTP de CertWatch.
 *
 * Utiliza la configuración de proxy de Redes para consultas HTTP
 * y HTTPS, respetando las excepciones configuradas.
 *
 * Las redirecciones se procesan manualmente para aplicar nuevamente
 * las reglas de proxy en cada destino.
 */
final class Http {

    private static final int MAX_RESPONSE_SIZE = 512 * 1024;
    private static final int MAX_REDIRECTS = 5;

    private Http() {
    }

    /**
     * Realiza una petición HTTP o HTTPS utilizando el proxy configurado.
     */
    static String get(Context context, String url, int timeoutMs)
            throws IOException {

        if (context == null) {
            throw new IOException("El contexto no puede ser nulo");
        }

        if (url == null || url.trim().isEmpty()) {
            throw new IOException("La dirección URL está vacía");
        }

        int timeout = Math.max(1000, timeoutMs);

        URL target = new URL(url.trim());

        for (int redirect = 0; redirect <= MAX_REDIRECTS; redirect++) {

            String scheme = target.getProtocol();
            String host = target.getHost();

            if (!"http".equalsIgnoreCase(scheme)
                    && !"https".equalsIgnoreCase(scheme)) {
                throw new IOException(
                        "Protocolo no compatible: " + scheme
                );
            }

            if (host == null || host.trim().isEmpty()) {
                throw new IOException(
                        "El destino no tiene un host válido"
                );
            }

            Proxy proxy = ProxySettings.getProxy(
                    context,
                    ProxySettings.PROFILE_NETWORK,
                    scheme,
                    host
            );

            HttpURLConnection connection =
                    (HttpURLConnection) target.openConnection(proxy);

            try {

                connection.setRequestMethod("GET");
                connection.setConnectTimeout(timeout);
                connection.setReadTimeout(timeout);
                connection.setUseCaches(false);

                // Las redirecciones se controlan manualmente.
                connection.setInstanceFollowRedirects(false);

                connection.setRequestProperty(
                        "User-Agent",
                        "CertWatch/2.0 (Android)"
                );

                connection.setRequestProperty(
                        "Accept",
                        "application/json"
                );

                int responseCode = connection.getResponseCode();

                // Procesar redirecciones.
                if (responseCode == HttpURLConnection.HTTP_MOVED_PERM
                        || responseCode == HttpURLConnection.HTTP_MOVED_TEMP
                        || responseCode == HttpURLConnection.HTTP_SEE_OTHER
                        || responseCode == 307
                        || responseCode == 308) {

                    String location =
                            connection.getHeaderField("Location");

                    if (location == null || location.trim().isEmpty()) {
                        throw new IOException(
                                "El servidor indicó una redirección "
                                        + "sin proporcionar destino"
                        );
                    }

                    if (redirect >= MAX_REDIRECTS) {
                        throw new IOException(
                                "Se superó el límite de "
                                        + MAX_REDIRECTS
                                        + " redirecciones"
                        );
                    }

                    target = new URL(target, location);

                    continue;
                }

                InputStream input = responseCode >= 400
                        ? connection.getErrorStream()
                        : connection.getInputStream();

                if (input == null) {
                    throw new IOException(
                            "El servidor no devolvió contenido. HTTP "
                                    + responseCode
                    );
                }

                String body;

                try (InputStream in = input;
                     ByteArrayOutputStream output =
                             new ByteArrayOutputStream()) {

                    byte[] buffer = new byte[4096];
                    int count;

                    while ((count = in.read(buffer)) != -1) {

                        if (output.size() + count > MAX_RESPONSE_SIZE) {

                            int remaining =
                                    MAX_RESPONSE_SIZE - output.size();

                            if (remaining > 0) {
                                output.write(buffer, 0, remaining);
                            }

                            throw new IOException(
                                    "La respuesta supera el límite de 512 KB"
                            );
                        }

                        output.write(buffer, 0, count);
                    }

                    body = new String(
                            output.toByteArray(),
                            StandardCharsets.UTF_8
                    );
                }

                if (responseCode >= 400) {

                    String detail = body.substring(
                            0,
                            Math.min(200, body.length())
                    );

                    throw new IOException(
                            "Error HTTP " + responseCode + ": " + detail
                    );
                }

                return body;

            } finally {
                connection.disconnect();
            }
        }

        throw new IOException("No se pudo completar la petición HTTP");
    }
}
