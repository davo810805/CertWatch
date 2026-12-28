
package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.ProxySettings;
import com.certwatch.net.R;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Consulta el fabricante asociado a una dirección MAC
 * mediante el servicio HTTPS de MACVendors.
 *
 * Utiliza la configuración de proxy del perfil Redes.
 */
public class MacVendorTool extends NetTool {

    private static final int CONNECT_TIMEOUT_MS = 5000;
    private static final int READ_TIMEOUT_MS = 5000;

    private static final String API_URL =
            "https://api.macvendors.com/";

    private static final String API_HOST =
            "api.macvendors.com";

    @Override
    public String id() {
        return "mac_vendor";
    }

    @Override
    public String title() {
        return "Fabricantes MAC";
    }

    @Override
    public String shortDesc() {
        return "Identifica el fabricante de una MAC";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_mac_vendor;
    }

    @Override
    public String help() {
        return "Introduce una dirección MAC para consultar "
                + "el fabricante asociado a su prefijo OUI. "
                + "Requiere conexión a Internet. Las MAC privadas "
                + "o aleatorias pueden no tener un fabricante identificable.";
    }

    @Override
    public List<Field> fields() {

        List<Field> fields = new ArrayList<>();

        fields.add(Field.text(
                "mac",
                "Dirección MAC",
                "A4:5E:60:12:34:56"
        ));

        return fields;
    }

    /**
     * Comprueba si la ejecución ha sido cancelada.
     */
    private static boolean cancelled(Output out) {

        return out.isCancelled()
                || Thread.currentThread().isInterrupted();
    }

    /**
     * Normaliza y valida una dirección MAC.
     */
    private static String normalizeMac(String value) {

        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Introduzca una dirección MAC."
            );
        }

        String mac = value.trim().toUpperCase(Locale.ROOT);

        if (mac.matches("^[0-9A-F]{12}$")) {

            StringBuilder formatted = new StringBuilder();

            for (int i = 0; i < 12; i += 2) {

                if (formatted.length() > 0) {
                    formatted.append(':');
                }

                formatted.append(mac, i, i + 2);
            }

            mac = formatted.toString();

        } else if (mac.matches(
                "^[0-9A-F]{2}(-[0-9A-F]{2}){5}$"
        )) {

            mac = mac.replace('-', ':');

        } else if (!mac.matches(
                "^[0-9A-F]{2}(:[0-9A-F]{2}){5}$"
        )) {

            throw new IllegalArgumentException(
                    "Formato MAC no válido.\n"
                            + "Ejemplo: A4:5E:60:12:34:56"
            );
        }

        return mac;
    }

    /**
     * Comprueba direcciones especiales.
     */
    private static void validateMacType(String mac) {

        if ("FF:FF:FF:FF:FF:FF".equals(mac)) {

            throw new IllegalArgumentException(
                    "La dirección introducida es una MAC broadcast."
            );
        }

        int first = Integer.parseInt(
                mac.substring(0, 2),
                16
        );

        if ((first & 0x01) != 0) {

            throw new IllegalArgumentException(
                    "La dirección MAC es multicast. "
                            + "No identifica un fabricante individual."
            );
        }

        if ((first & 0x02) != 0) {

            throw new IllegalArgumentException(
                    "La dirección MAC está administrada localmente. "
                            + "Puede ser privada o aleatoria y no permite "
                            + "identificar con fiabilidad al fabricante."
            );
        }
    }

    /**
     * Lee el contenido de una respuesta HTTP.
     */
    private static String readResponse(InputStream stream)
            throws Exception {

        if (stream == null) {
            return "";
        }

        StringBuilder result = new StringBuilder();

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(
                        stream,
                        StandardCharsets.UTF_8
                )
        )) {

            String line;

            while ((line = reader.readLine()) != null) {

                if (result.length() > 0) {
                    result.append('\n');
                }

                result.append(line);

                if (result.length() > 8192) {
                    break;
                }
            }
        }

        return result.toString().trim();
    }

    @Override
    public void run(
            Context context,
            Map<String, String> input,
            Output out
    ) throws Exception {

        if (context == null || out == null) {
            throw new IllegalArgumentException(
                    "No se pudo inicializar la consulta."
            );
        }

        if (cancelled(out)) {
            return;
        }

        // ---------------------------------------------
        // 1. Validar MAC.
        // ---------------------------------------------

        String mac = normalizeMac(
                get(input, "mac")
        );

        validateMacType(mac);

        if (cancelled(out)) {
            return;
        }

        // ---------------------------------------------
        // 2. Mostrar información.
        // ---------------------------------------------

        out.println("── Fabricantes MAC ──");
        out.println("Dirección MAC: " + mac);
        out.println("Prefijo consultado: " + mac.substring(0, 8));
        out.println("Servicio: MACVendors");
        out.println("Conexión: HTTPS");
        out.println("Perfil de proxy: Redes");

        if (cancelled(out)) {
            return;
        }

        HttpURLConnection connection = null;

        try {

            // -----------------------------------------
            // 3. Resolver proxy de CertWatch.
            // -----------------------------------------

            Proxy proxy = ProxySettings.getProxy(
                    context,
                    ProxySettings.PROFILE_NETWORK,
                    "https",
                    API_HOST
            );

            if (proxy == null) {
                proxy = Proxy.NO_PROXY;
            }

            // -----------------------------------------
            // 4. Abrir conexión HTTPS.
            // -----------------------------------------

            URL url = new URL(API_URL + mac);

            connection = (HttpURLConnection)
                    url.openConnection(proxy);

            connection.setRequestMethod("GET");

            connection.setConnectTimeout(
                    CONNECT_TIMEOUT_MS
            );

            connection.setReadTimeout(
                    READ_TIMEOUT_MS
            );

            connection.setUseCaches(false);
            connection.setDoInput(true);

            connection.setRequestProperty(
                    "Accept",
                    "text/plain"
            );

            connection.setRequestProperty(
                    "User-Agent",
                    "CertWatch-Android"
            );

            if (cancelled(out)) {
                return;
            }

            out.println("");
            out.println("Consultando fabricante...");

            // -----------------------------------------
            // 5. Obtener respuesta.
            // -----------------------------------------

            int responseCode = connection.getResponseCode();

            if (cancelled(out)) {
                return;
            }

            String response;

            if (responseCode >= 200 && responseCode < 300) {

                response = readResponse(
                        connection.getInputStream()
                );

            } else {

                response = readResponse(
                        connection.getErrorStream()
                );
            }

            if (cancelled(out)) {
                return;
            }

            // -----------------------------------------
            // 6. Interpretar resultado.
            // -----------------------------------------

            if (responseCode == HttpURLConnection.HTTP_OK
                    && !response.isEmpty()) {

                out.println("");
                out.println("Fabricante encontrado:");
                out.println(response);
                out.println("");
                out.println("Consulta finalizada correctamente.");

            } else if (responseCode == HttpURLConnection.HTTP_NOT_FOUND) {

                out.println("");
                out.println("No se encontró un fabricante asociado "
                        + "a esta dirección MAC.");

            } else if (responseCode == 429) {

                out.println("");
                out.println("Se alcanzó el límite de consultas "
                        + "del servicio. Inténtelo más tarde.");

            } else if (responseCode >= 500) {

                out.println("");
                out.println("El servicio de fabricantes MAC "
                        + "no está disponible temporalmente.");

            } else {

                out.println("");
                out.println("No se pudo completar la consulta.");
                out.println("Código HTTP: " + responseCode);

                if (!response.isEmpty()) {
                    out.println("Respuesta: " + response);
                }
            }

        } catch (SocketTimeoutException e) {

            if (!cancelled(out)) {
                out.println("");
                out.println("Tiempo de espera agotado. "
                        + "Compruebe su conexión o proxy.");
            }

        } catch (java.net.UnknownHostException e) {

            if (!cancelled(out)) {
                out.println("");
                out.println("No se pudo localizar el servicio. "
                        + "Compruebe su conexión a Internet.");
            }

        } finally {

            if (connection != null) {
                connection.disconnect();
            }
        }

        if (!cancelled(out)) {
            out.println("");
            out.println("Consulta de fabricante MAC finalizada.");
        }
    }
}
