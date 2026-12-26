
package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;

import org.json.JSONObject;

import java.net.InetAddress;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Geolocalización de una IP o dominio mediante APIs públicas HTTPS.
 *
 * Proveedor principal: ipwho.is.
 * Proveedor alternativo: ipapi.co.
 *
 * La ubicación obtenida es aproximada y depende de la información
 * publicada por los proveedores de geolocalización.
 */
public class IpGeoTool extends NetTool {

    private static final int TIMEOUT_MS = 10000;

    @Override
    public String id() {
        return "ipgeo";
    }

    @Override
    public String title() {
        return "Geolocalizar IP";
    }

    @Override
    public String shortDesc() {
        return "País, ciudad, ISP, ASN";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_location;
    }

    @Override
    public String help() {
        return "Escriba una IP o un dominio. Déjelo vacío para consultar "
                + "su IP pública. La ubicación es aproximada, depende del "
                + "proveedor y requiere conexión a Internet.";
    }

    @Override
    public List<Field> fields() {

        List<Field> f = new ArrayList<>();

        f.add(Field.text(
                "target",
                "IP o dominio (vacío = mi IP pública)",
                ""
        ));

        return f;
    }

    @Override
    public void run(
            Context ctx,
            Map<String, String> in,
            Output out
    ) throws Exception {

        String target = get(in, "target");

        if (target == null) {
            target = "";
        }

        target = target.trim();

        String ip = "";

        // =====================================================
        // Resolver dominio o utilizar directamente la IP
        // =====================================================

        if (!target.isEmpty()) {

            String host = NetUtil.hostOf(target);

            if (host == null || host.trim().isEmpty()) {
                throw new IllegalArgumentException(
                        "Introduzca una dirección IP o un dominio válido."
                );
            }

            host = host.trim();

            if (NetUtil.isIp(host)) {

                /*
                 * Los proveedores externos no necesitan ni suelen
                 * aceptar identificadores de interfaz IPv6.
                 *
                 * Se conserva la dirección numérica, eliminando
                 * únicamente la zona.
                 */
                ip = NetUtil.stripZone(host);

            } else {

                try {

                    checkCancelled();

                    InetAddress address = resolveWithTimeout(host);

                    checkCancelled();

                    ip = address.getHostAddress();

                    ip = NetUtil.stripZone(ip);

                    if (ip == null
                            || ip.isEmpty()
                            || !NetUtil.isIp(ip)) {

                        throw new IllegalArgumentException(
                                "No se pudo obtener una dirección IP válida del dominio."
                        );
                    }

                    out.println("Dominio: " + host);
                    out.println("IP resuelta: " + ip);

                } catch (InterruptedException e) {

                    Thread.currentThread().interrupt();
                    throw e;

                } catch (Exception e) {

                    throw new IllegalArgumentException(
                            "No se pudo resolver el dominio: "
                                    + host + ". "
                                    + clean(e.getMessage()),
                            e
                    );
                }
            }
        }

        checkCancelled();

        out.println("");
        out.println("Consultando servicio de geolocalización...");
        out.println(
                "Ubicación aproximada; no identifica una dirección física exacta."
        );
        out.println("");

        // =====================================================
        // Primer proveedor: ipwho.is
        // =====================================================

        try {

            String encodedIp = encodePath(ip);

            String url = "https://ipwho.is/" + encodedIp;

            JSONObject json = new JSONObject(
                    Http.get(ctx, url, TIMEOUT_MS)
            );

            checkCancelled();

            if (!json.optBoolean("success", false)) {

                throw new Exception(
                        clean(json.optString(
                                "message",
                                "El servicio no devolvió información."
                        ))
                );
            }

            showIpWho(json, ip, out);

            return;

        } catch (Exception first) {

            if (first instanceof InterruptedException
                    || Thread.currentThread().isInterrupted()) {

                Thread.currentThread().interrupt();
                throw first;
            }

            out.println(
                    "ipwho.is no respondió correctamente. "
                            + "Se intentará utilizar ipapi.co."
            );

            out.println("");
        }

        // =====================================================
        // Segundo proveedor: ipapi.co
        // =====================================================

        try {

            String encodedIp = encodePath(ip);

            String url = "https://ipapi.co/"
                    + (ip.isEmpty() ? "" : encodedIp + "/")
                    + "json/";

            JSONObject json = new JSONObject(
                    Http.get(ctx, url, TIMEOUT_MS)
            );

            checkCancelled();

            if (json.optBoolean("error", false)) {

                throw new Exception(
                        clean(json.optString(
                                "reason",
                                "El servicio no devolvió información."
                        ))
                );
            }

            showIpApi(json, ip, out);

        } catch (Exception second) {

            if (second instanceof InterruptedException
                    || Thread.currentThread().isInterrupted()) {

                Thread.currentThread().interrupt();
                throw second;
            }

            throw new Exception(
                    "No fue posible obtener la geolocalización. "
                            + "Los dos proveedores fallaron. "
                            + "Compruebe la conexión a Internet e inténtelo nuevamente. "
                            + "Detalle: " + clean(second.getMessage()),
                    second
            );
        }
    }

    // =========================================================
    // Cancelación
    // =========================================================

    private static void checkCancelled()
            throws InterruptedException {

        if (Thread.currentThread().isInterrupted()) {

            throw new InterruptedException(
                    "Operación cancelada."
            );
        }
    }

    // =========================================================
    // Resolución DNS con límite de tiempo
    // =========================================================

    private static InetAddress resolveWithTimeout(String host)
            throws Exception {

        FutureTask<InetAddress> task =
                new FutureTask<>(() -> InetAddress.getByName(host));

        Thread resolver = new Thread(
                task,
                "IpGeo-DNS"
        );

        resolver.setDaemon(true);
        resolver.start();

        try {

            return task.get(
                    TIMEOUT_MS,
                    TimeUnit.MILLISECONDS
            );

        } catch (TimeoutException e) {

            task.cancel(true);

            throw new Exception(
                    "La resolución DNS superó el límite de "
                            + (TIMEOUT_MS / 1000) + " segundos.",
                    e
            );

        } catch (InterruptedException e) {

            task.cancel(true);

            Thread.currentThread().interrupt();

            throw e;

        } catch (ExecutionException e) {

            Throwable cause = e.getCause();

            if (cause instanceof Exception) {
                throw (Exception) cause;
            }

            throw new Exception(
                    "Error durante la resolución DNS.",
                    cause
            );
        }
    }

    // =========================================================
    // Codificación segura del parámetro de la URL
    // =========================================================

    private static String encodePath(String value)
            throws Exception {

        if (value == null || value.isEmpty()) {
            return "";
        }

        return URLEncoder.encode(value, "UTF-8");
    }

    // =========================================================
    // Resultado de ipwho.is
    // =========================================================

    private static void showIpWho(
            JSONObject json,
            String expectedIp,
            Output out
    ) throws Exception {

        String returnedIp = json.optString("ip", "").trim();

        validateReturnedIp(returnedIp, expectedIp);

        out.println("═══ GEOLOCALIZACIÓN IP ═══");

        row(out, "Proveedor", "ipwho.is");
        row(out, "IP", returnedIp);
        row(out, "Tipo", json.optString("type"));

        row(out, "Continente", json.optString("continent"));

        String country = json.optString("country");
        String countryCode = json.optString("country_code");

        row(
                out,
                "País",
                country + (
                        countryCode.isEmpty()
                                ? ""
                                : " (" + countryCode + ")"
                )
        );

        row(out, "Región", json.optString("region"));
        row(out, "Ciudad", json.optString("city"));
        row(out, "Código postal", json.optString("postal"));

        double latitude = json.optDouble("latitude", Double.NaN);
        double longitude = json.optDouble("longitude", Double.NaN);

        showCoordinates(latitude, longitude, out);

        JSONObject connection = json.optJSONObject("connection");

        if (connection != null) {

            String asn = normalizeAsn(
                    connection.optString("asn")
            );

            row(out, "ASN", asn);
            row(out, "Organización", connection.optString("org"));
            row(out, "ISP", connection.optString("isp"));
            row(out, "Dominio", connection.optString("domain"));
        }

        JSONObject timezone = json.optJSONObject("timezone");

        if (timezone != null) {

            String zone = timezone.optString("id");
            String utc = timezone.optString("utc");

            String value = zone;

            if (!utc.isEmpty() && !utc.equals("null")) {
                value += " (UTC" + utc + ")";
            }

            row(out, "Zona horaria", value);
        }

        out.println("");
    }

    // =========================================================
    // Resultado de ipapi.co
    // =========================================================

    private static void showIpApi(
            JSONObject json,
            String expectedIp,
            Output out
    ) throws Exception {

        String returnedIp = json.optString("ip", "").trim();

        validateReturnedIp(returnedIp, expectedIp);

        out.println("═══ GEOLOCALIZACIÓN IP ═══");

        row(out, "Proveedor", "ipapi.co");
        row(out, "IP", returnedIp);

        String country = json.optString("country_name");
        String countryCode = json.optString("country_code");

        row(
                out,
                "País",
                country + (
                        countryCode.isEmpty()
                                ? ""
                                : " (" + countryCode + ")"
                )
        );

        row(out, "Región", json.optString("region"));
        row(out, "Ciudad", json.optString("city"));
        row(out, "Código postal", json.optString("postal"));

        double latitude = json.optDouble("latitude", Double.NaN);
        double longitude = json.optDouble("longitude", Double.NaN);

        showCoordinates(latitude, longitude, out);

        row(
                out,
                "ASN",
                normalizeAsn(json.optString("asn"))
        );

        row(out, "Organización", json.optString("org"));
        row(out, "Zona horaria", json.optString("timezone"));

        out.println("");
    }

    // =========================================================
    // Validación de la IP devuelta por los proveedores
    // =========================================================

    private static void validateReturnedIp(
            String returnedIp,
            String expectedIp
    ) throws Exception {

        if (returnedIp == null
                || returnedIp.trim().isEmpty()
                || !NetUtil.isIp(returnedIp.trim())) {

            throw new Exception(
                    "El proveedor devolvió una dirección IP no válida."
            );
        }

        if (expectedIp == null || expectedIp.isEmpty()) {
            return;
        }

        if (!sameIp(returnedIp.trim(), expectedIp.trim())) {

            throw new Exception(
                    "El proveedor devolvió una IP diferente "
                            + "de la dirección solicitada."
            );
        }
    }

    /**
     * Compara direcciones IP numéricas.
     *
     * Ignora la zona IPv6 porque no forma parte de la dirección
     * utilizada por los proveedores externos.
     *
     * Normaliza IPv4 como IPv4-mapped IPv6 para permitir
     * comparaciones equivalentes.
     */
    private static boolean sameIp(
            String first,
            String second
    ) {

        try {

            byte[] a = normalizedAddress(first);
            byte[] b = normalizedAddress(second);

            return Arrays.equals(a, b);

        } catch (Exception e) {

            return false;
        }
    }

    private static byte[] normalizedAddress(String value)
            throws Exception {

        InetAddress address = InetAddress.getByName(
                NetUtil.stripZone(value)
        );

        byte[] bytes = address.getAddress();

        if (bytes.length == 16) {
            return bytes;
        }

        if (bytes.length == 4) {

            byte[] mapped = new byte[16];

            mapped[10] = (byte) 0xFF;
            mapped[11] = (byte) 0xFF;

            System.arraycopy(
                    bytes,
                    0,
                    mapped,
                    12,
                    4
            );

            return mapped;
        }

        throw new IllegalArgumentException(
                "Familia de dirección IP no reconocida."
        );
    }

    // =========================================================
    // Normalización del ASN
    // =========================================================

    private static String normalizeAsn(String asn) {

        if (asn == null) {
            return "";
        }

        asn = asn.trim();

        if (asn.isEmpty() || asn.equalsIgnoreCase("null")) {
            return "";
        }

        if (!asn.toUpperCase(Locale.ROOT).startsWith("AS")) {
            asn = "AS" + asn;
        }

        return asn;
    }

    // =========================================================
    // Coordenadas y mapa
    // =========================================================

    private static void showCoordinates(
            double latitude,
            double longitude,
            Output out
    ) {

        boolean valid = !Double.isNaN(latitude)
                && !Double.isNaN(longitude)
                && !Double.isInfinite(latitude)
                && !Double.isInfinite(longitude)
                && latitude >= -90
                && latitude <= 90
                && longitude >= -180
                && longitude <= 180;

        if (!valid) {

            row(out, "Coordenadas", "No disponibles");
            return;
        }

        row(
                out,
                "Coordenadas",
                String.format(
                        Locale.ROOT,
                        "%.6f, %.6f",
                        latitude,
                        longitude
                )
        );

        out.println("");

        out.println(
                String.format(
                        Locale.ROOT,
                        "Mapa: https://www.openstreetmap.org/"
                                + "?mlat=%f&mlon=%f#map=11/%f/%f",
                        latitude,
                        longitude,
                        latitude,
                        longitude
                )
        );
    }

    // =========================================================
    // Utilidades
    // =========================================================

    private static void row(
            Output out,
            String key,
            String value
    ) {

        if (value == null) {
            return;
        }

        value = value.trim();

        if (value.isEmpty() || value.equalsIgnoreCase("null")) {
            return;
        }

        out.println(
                String.format(
                        Locale.ROOT,
                        "%-18s %s",
                        key + ":",
                        value
                )
        );
    }

    private static String clean(String value) {

        if (value == null || value.trim().isEmpty()) {
            return "Error desconocido";
        }

        return value.trim();
    }
}
