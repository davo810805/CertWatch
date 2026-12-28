
package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLPeerUnverifiedException;

public class HttpAnalyzerTool extends NetTool {

    @Override
    public String id() {
        return "http_analyzer";
    }

    @Override
    public String title() {
        return "Analizador HTTP / HTTPS";
    }

    @Override
    public String shortDesc() {
        return "Analiza respuestas HTTP, HTTPS, cabeceras y certificados SSL";
    }

    @Override
    public String help() {
        return "Analiza una dirección web mediante HTTP o HTTPS. "
                + "Muestra código de respuesta, tiempo de conexión, "
                + "cabeceras, tipo de contenido, tamaño de respuesta, "
                + "redirecciones y datos básicos del certificado SSL. "
                + "No descarga el contenido completo de la página.";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_http_analyzer;
    }

    @Override
    public List<Field> fields() {

        List<Field> fields = new ArrayList<>();

        fields.add(Field.text(
                "url",
                "Dirección web",
                "https://www.google.com"
        ));

        fields.add(Field.number(
                "timeout",
                "Timeout (ms)",
                "10000"
        ));

        fields.add(Field.number(
                "redirects",
                "Máximo de redirecciones (0-10)",
                "5"
        ));

        return fields;
    }

    @Override
    public void run(
            Context context,
            Map<String, String> input,
            Output out
    ) {

        String address = get(input, "url").trim();

        int timeout = parseNumber(
                get(input, "timeout"),
                10000
        );

        int maxRedirects = parseNumber(
                get(input, "redirects"),
                5
        );

        if (address.isEmpty()) {
            out.println("Error: introduce una dirección web.");
            return;
        }

        if (timeout < 1000 || timeout > 30000) {
            out.println("Error: el timeout debe estar entre 1000 y 30000 ms.");
            return;
        }

        if (maxRedirects < 0 || maxRedirects > 10) {
            out.println("Error: las redirecciones deben estar entre 0 y 10.");
            return;
        }

        if (!address.matches("(?i)^https?://.+")) {
            address = "https://" + address;
        }

        out.println("================================");
        out.println("      ANALIZADOR HTTP / HTTPS");
        out.println("================================");
        out.println("URL inicial: " + address);
        out.println("Timeout: " + timeout + " ms");
        out.println("Máximo de redirecciones: " + maxRedirects);
        out.println("--------------------------------");

        HttpURLConnection connection = null;

        String currentUrl = address;
        int redirectsFollowed = 0;

        try {

            while (true) {

                if (out.isCancelled()) {
                    out.println("Análisis cancelado.");
                    return;
                }

                URL url = new URL(currentUrl);

                String protocol = url.getProtocol().toLowerCase(Locale.US);

                if (!protocol.equals("http") && !protocol.equals("https")) {
                    out.println("Error: protocolo no permitido.");
                    return;
                }

                out.println("Consultando: " + currentUrl);

                long start = System.nanoTime();

                connection = (HttpURLConnection) url.openConnection();

                connection.setRequestMethod("GET");
                connection.setConnectTimeout(timeout);
                connection.setReadTimeout(timeout);
                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);
                connection.setRequestProperty(
                        "User-Agent",
                        "CertWatch-NetworkAnalyzer/1.0"
                );
                connection.setRequestProperty(
                        "Accept",
                        "*/*"
                );
                connection.setRequestProperty(
                        "Connection",
                        "close"
                );

                connection.connect();

                int responseCode = connection.getResponseCode();

                long elapsed =
                        (System.nanoTime() - start) / 1_000_000;

                out.println("--------------------------------");
                out.println("          RESPUESTA");
                out.println("--------------------------------");

                out.println("Protocolo: " + protocol.toUpperCase(Locale.US));
                out.println("Código HTTP: " + responseCode);
                out.println("Mensaje: " + connection.getResponseMessage());
                out.println("Tiempo de solicitud: " + elapsed + " ms");

                String finalUrl = connection.getURL().toString();

                out.println("URL consultada: " + finalUrl);

                if (connection instanceof HttpsURLConnection) {

                    analyzeCertificate(
                            (HttpsURLConnection) connection,
                            out
                    );
                }

                if (isRedirect(responseCode)) {

                    String location = connection.getHeaderField("Location");

                    out.println("--------------------------------");
                    out.println("       REDIRECCIÓN DETECTADA");
                    out.println("--------------------------------");

                    if (location == null || location.trim().isEmpty()) {
                        out.println("No se recibió una dirección de destino.");
                        break;
                    }

                    out.println("Destino: " + location);

                    if (redirectsFollowed >= maxRedirects) {
                        out.println("Se alcanzó el límite de redirecciones.");
                        break;
                    }

                    URL redirectedUrl = new URL(url, location);

                    if (!redirectedUrl.getProtocol().equalsIgnoreCase("http")
                            && !redirectedUrl.getProtocol().equalsIgnoreCase("https")) {
                        out.println("Redirección bloqueada: protocolo no permitido.");
                        break;
                    }

                    redirectsFollowed++;

                    connection.disconnect();
                    connection = null;

                    currentUrl = redirectedUrl.toString();

                    out.println("Continuando con la redirección...");
                    continue;
                }

                printHeaders(connection, out);

                printContentInformation(connection, out);

                inspectResponseBody(connection, out);

                break;
            }

            out.println("--------------------------------");
            out.println("Redirecciones seguidas: " + redirectsFollowed);
            out.println("Análisis HTTP/HTTPS finalizado.");

        } catch (Exception e) {

            out.println("--------------------------------");
            out.println("ERROR DURANTE EL ANÁLISIS");
            out.println("--------------------------------");
            out.println(e.getClass().getSimpleName()
                    + ": "
                    + (e.getMessage() != null
                    ? e.getMessage()
                    : "Error desconocido."));

        } finally {

            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private void analyzeCertificate(
            HttpsURLConnection connection,
            Output out
    ) {

        out.println("--------------------------------");
        out.println("       CERTIFICADO SSL/TLS");
        out.println("--------------------------------");

        try {

            Certificate[] certificates =
                    connection.getServerCertificates();

            if (certificates.length == 0) {
                out.println("No se recibió certificado.");
                return;
            }

            Certificate certificate = certificates[0];

            if (!(certificate instanceof X509Certificate)) {
                out.println("Tipo de certificado no reconocido.");
                return;
            }

            X509Certificate x509 = (X509Certificate) certificate;

            SimpleDateFormat format = new SimpleDateFormat(
                    "yyyy-MM-dd HH:mm:ss",
                    Locale.US
            );

            Date now = new Date();

            Date expiration = x509.getNotAfter();
            Date issued = x509.getNotBefore();

            long remaining = expiration.getTime() - now.getTime();

            long remainingDays =
                    remaining / (24L * 60 * 60 * 1000);

            out.println("Emisor: "
                    + x509.getIssuerX500Principal().getName());

            out.println("Titular: "
                    + x509.getSubjectX500Principal().getName());

            out.println("Número de serie: "
                    + x509.getSerialNumber().toString(16));

            out.println("Válido desde: " + format.format(issued));

            out.println("Válido hasta: " + format.format(expiration));

            out.println("Días restantes: " + remainingDays);

            if (remaining < 0) {
                out.println("Estado: CERTIFICADO CADUCADO.");
            } else if (remainingDays <= 30) {
                out.println("Estado: CERTIFICADO PRÓXIMO A VENCER.");
            } else {
                out.println("Estado: VIGENTE.");
            }

            out.println("Versión: " + x509.getVersion());

            out.println("Algoritmo de firma: "
                    + x509.getSigAlgName());

        } catch (SSLPeerUnverifiedException e) {

            out.println("No se pudo verificar el certificado SSL.");

        } catch (Exception e) {

            out.println("Error leyendo certificado: "
                    + e.getMessage());
        }
    }

    private void printHeaders(
            HttpURLConnection connection,
            Output out
    ) {

        out.println("--------------------------------");
        out.println("       CABECERAS HTTP");
        out.println("--------------------------------");

        String[] headers = {
                "Server",
                "Date",
                "Content-Type",
                "Content-Length",
                "Cache-Control",
                "Connection",
                "Strict-Transport-Security",
                "X-Content-Type-Options",
                "X-Frame-Options",
                "Content-Security-Policy",
                "Location"
        };

        for (String header : headers) {

            String value = connection.getHeaderField(header);

            if (value != null) {
                out.println(header + ": " + value);
            }
        }
    }

    private void printContentInformation(
            HttpURLConnection connection,
            Output out
    ) {

        out.println("--------------------------------");
        out.println("       INFORMACIÓN DEL CONTENIDO");
        out.println("--------------------------------");

        String contentType = connection.getContentType();

        int contentLength = connection.getContentLength();

        out.println("Tipo de contenido: "
                + (contentType != null ? contentType : "No informado"));

        if (contentLength >= 0) {

            out.println("Tamaño declarado: "
                    + contentLength + " bytes");

            out.println(String.format(
                    Locale.US,
                    "Tamaño aproximado: %.2f KB",
                    contentLength / 1024.0
            ));

        } else {
            out.println("Tamaño: No declarado.");
        }

        out.println("Codificación: "
                + (connection.getContentEncoding() != null
                ? connection.getContentEncoding()
                : "No especificada"));
    }

    private void inspectResponseBody(
            HttpURLConnection connection,
            Output out
    ) {

        out.println("--------------------------------");
        out.println("       RESPUESTA DEL SERVIDOR");
        out.println("--------------------------------");

        InputStream stream = null;

        try {

            int code = connection.getResponseCode();

            if (code >= 400) {
                stream = connection.getErrorStream();
            } else {
                stream = connection.getInputStream();
            }

            if (stream == null) {
                out.println("El servidor no proporcionó contenido.");
                return;
            }

            int total = 0;
            byte[] buffer = new byte[4096];

            try (BufferedInputStream input =
                         new BufferedInputStream(stream)) {

                int read;

                while (total < 65536
                        && (read = input.read(
                        buffer,
                        0,
                        Math.min(buffer.length, 65536 - total)
                )) != -1) {

                    total += read;
                }
            }

            out.println("Contenido leído: " + total + " bytes");

            if (total >= 65536) {
                out.println("Lectura limitada a 64 KB.");
            }

        } catch (IOException e) {

            out.println("No se pudo leer el contenido: "
                    + e.getMessage());

        }
    }

    private boolean isRedirect(int code) {

        return code == 301
                || code == 302
                || code == 303
                || code == 307
                || code == 308;
    }

    private int parseNumber(
            String value,
            int defaultValue
    ) {

        try {
            return Integer.parseInt(value.trim());
        } catch (Exception e) {
            return defaultValue;
        }
    }
}
