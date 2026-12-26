
package com.certwatch.net;

import android.content.Context;
import android.content.SharedPreferences;

import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Configuración central de proxy de CertWatch.
 * Mantiene perfiles independientes para Certificados y Redes.
 *
 * Los proxies HTTP se utilizan también para destinos HTTPS mediante CONNECT.
 * El campo "Proxy HTTPS" identifica el proxy que se utilizará al acceder
 * a direcciones https://; no significa que el transporte hasta el proxy
 * utilice TLS.
 */
public final class ProxySettings {

    public static final String PROFILE_CERTS = "certs";
    public static final String PROFILE_NETWORK = "network";

    public static final String MODE_NONE = "NONE";
    public static final String MODE_SYSTEM = "SYSTEM";
    public static final String MODE_MANUAL = "MANUAL";

    public static final String TYPE_HTTP = "HTTP";
    public static final String TYPE_SOCKS = "SOCKS";

    private static final String PREF_FILE = "certwatch_proxy_settings";

    private static final int DEFAULT_HTTP_PORT = 8080;
    private static final int DEFAULT_HTTPS_PORT = 8080;
    private static final int DEFAULT_SOCKS_PORT = 1080;

    private ProxySettings() {
    }

    private static SharedPreferences prefs(Context context) {
        if (context == null) {
            throw new IllegalArgumentException(
                    "El contexto no puede ser null"
            );
        }

        Context app = context.getApplicationContext();

        if (app == null) {
            app = context;
        }

        return app.getSharedPreferences(
                PREF_FILE,
                Context.MODE_PRIVATE
        );
    }

    private static String key(String profile, String name) {
        String p = normalizeProfile(profile);
        return p + "_" + name;
    }

    private static String normalizeProfile(String profile) {
        return PROFILE_CERTS.equals(profile)
                ? PROFILE_CERTS
                : PROFILE_NETWORK;
    }

    public static void setMode(
            Context context,
            String profile,
            String mode
    ) {

        String value = MODE_MANUAL.equals(mode)
                ? MODE_MANUAL
                : MODE_SYSTEM.equals(mode)
                ? MODE_SYSTEM
                : MODE_NONE;

        prefs(context).edit()
                .putString(key(profile, "mode"), value)
                .apply();
    }

    public static String getMode(
            Context context,
            String profile
    ) {

        String value = prefs(context).getString(
                key(profile, "mode"),
                MODE_NONE
        );

        if (MODE_MANUAL.equals(value)) return MODE_MANUAL;
        if (MODE_SYSTEM.equals(value)) return MODE_SYSTEM;

        return MODE_NONE;
    }

    public static void setProxyType(
            Context context,
            String profile,
            String type
    ) {

        String value = TYPE_SOCKS.equals(type)
                ? TYPE_SOCKS
                : TYPE_HTTP;

        prefs(context).edit()
                .putString(key(profile, "type"), value)
                .apply();
    }

    public static String getProxyType(
            Context context,
            String profile
    ) {

        String value = prefs(context).getString(
                key(profile, "type"),
                TYPE_HTTP
        );

        return TYPE_SOCKS.equals(value)
                ? TYPE_SOCKS
                : TYPE_HTTP;
    }

    public static void setHttpProxy(
            Context context,
            String profile,
            String host,
            int port
    ) {

        saveEndpoint(
                context,
                profile,
                "http",
                host,
                port,
                DEFAULT_HTTP_PORT
        );
    }

    public static void setHttpsProxy(
            Context context,
            String profile,
            String host,
            int port
    ) {

        saveEndpoint(
                context,
                profile,
                "https",
                host,
                port,
                DEFAULT_HTTPS_PORT
        );
    }

    public static void setSocksProxy(
            Context context,
            String profile,
            String host,
            int port
    ) {

        saveEndpoint(
                context,
                profile,
                "socks",
                host,
                port,
                DEFAULT_SOCKS_PORT
        );
    }

    private static void saveEndpoint(
            Context context,
            String profile,
            String name,
            String host,
            int port,
            int defaultPort
    ) {

        String cleanHost = host == null
                ? ""
                : host.trim();

        int cleanPort = port >= 1 && port <= 65535
                ? port
                : defaultPort;

        prefs(context).edit()
                .putString(
                        key(profile, name + "_host"),
                        cleanHost
                )
                .putInt(
                        key(profile, name + "_port"),
                        cleanPort
                )
                .apply();
    }

    public static String getHttpHost(
            Context context,
            String profile
    ) {
        return getHost(context, profile, "http");
    }

    public static int getHttpPort(
            Context context,
            String profile
    ) {
        return getPort(
                context,
                profile,
                "http",
                DEFAULT_HTTP_PORT
        );
    }

    public static String getHttpsHost(
            Context context,
            String profile
    ) {
        return getHost(context, profile, "https");
    }

    public static int getHttpsPort(
            Context context,
            String profile
    ) {
        return getPort(
                context,
                profile,
                "https",
                DEFAULT_HTTPS_PORT
        );
    }

    public static String getSocksHost(
            Context context,
            String profile
    ) {
        return getHost(context, profile, "socks");
    }

    public static int getSocksPort(
            Context context,
            String profile
    ) {
        return getPort(
                context,
                profile,
                "socks",
                DEFAULT_SOCKS_PORT
        );
    }

    private static String getHost(
            Context context,
            String profile,
            String name
    ) {

        return prefs(context)
                .getString(key(profile, name + "_host"), "")
                .trim();
    }

    private static int getPort(
            Context context,
            String profile,
            String name,
            int fallback
    ) {

        int value = prefs(context).getInt(
                key(profile, name + "_port"),
                fallback
        );

        return value >= 1 && value <= 65535
                ? value
                : fallback;
    }

    public static void setBypassList(
            Context context,
            String profile,
            String value
    ) {

        prefs(context).edit()
                .putString(
                        key(profile, "bypass"),
                        value == null ? "" : value.trim()
                )
                .apply();
    }

    public static String getBypassList(
            Context context,
            String profile
    ) {

        return prefs(context).getString(
                key(profile, "bypass"),
                ""
        );
    }

    /**
     * Resuelve el proxy manual, del sistema Android
     * o conexión directa del perfil.
     *
     * La lista de exclusiones se comprueba antes de seleccionar
     * cualquier proxy, incluido el del sistema.
     */
    public static Proxy getProxy(
            Context context,
            String profile,
            String scheme,
            String host
    ) {

        String mode = getMode(context, profile);

        String cleanHost = host == null
                ? ""
                : stripBrackets(host.trim());

        if (cleanHost.isEmpty()) {
            return Proxy.NO_PROXY;
        }

        if (MODE_NONE.equals(mode)) {
            return Proxy.NO_PROXY;
        }

        // Exclusiones aplicables a todos los modos de proxy.
        if (isBypassed(context, profile, cleanHost)) {
            return Proxy.NO_PROXY;
        }

        // Proxy configurado en Android.
        if (MODE_SYSTEM.equals(mode)) {

            try {

                ProxySelector selector = ProxySelector.getDefault();

                if (selector == null) {
                    return Proxy.NO_PROXY;
                }

                String cleanScheme =
                        (scheme == null || scheme.trim().isEmpty())
                                ? "https"
                                : scheme.trim().toLowerCase(Locale.ROOT);

                URI uri = new URI(
                        cleanScheme,
                        null,
                        cleanHost,
                        -1,
                        null,
                        null,
                        null
                );

                List<Proxy> selected = selector.select(uri);

                if (selected != null) {

                    for (Proxy candidate : selected) {

                        if (candidate != null) {
                            return candidate;
                        }
                    }
                }

            } catch (Exception ignored) {
                return Proxy.NO_PROXY;
            }

            return Proxy.NO_PROXY;
        }

        // Proxy manual.
        if (!MODE_MANUAL.equals(mode)) {
            return Proxy.NO_PROXY;
        }

        String type = getProxyType(context, profile);

        if (TYPE_SOCKS.equals(type)) {

            String proxyHost = getSocksHost(context, profile);

            if (proxyHost.isEmpty()) {
                return Proxy.NO_PROXY;
            }

            return new Proxy(
                    Proxy.Type.SOCKS,
                    new InetSocketAddress(
                            proxyHost,
                            getSocksPort(context, profile)
                    )
            );
        }

        boolean https = scheme != null
                && "https".equalsIgnoreCase(scheme.trim());

        String proxyHost = https
                ? getHttpsHost(context, profile)
                : getHttpHost(context, profile);

        int proxyPort = https
                ? getHttpsPort(context, profile)
                : getHttpPort(context, profile);

        if (proxyHost.isEmpty()) {
            return Proxy.NO_PROXY;
        }

        return new Proxy(
                Proxy.Type.HTTP,
                new InetSocketAddress(proxyHost, proxyPort)
        );
    }

    /**
     * Comprueba si un destino debe conectarse directamente.
     *
     * Admite:
     * ejemplo.com
     * *.ejemplo.com
     * .ejemplo.com
     * 192.168.1.10
     * *
     *
     * Los separadores admitidos son coma, punto y coma y espacios.
     */
    public static boolean isBypassed(
            Context context,
            String profile,
            String host
    ) {

        if (host == null || host.trim().isEmpty()) {
            return false;
        }

        String target = stripBrackets(
                host.trim()
        ).toLowerCase(Locale.ROOT);

        String list = getBypassList(context, profile);

        if (list == null || list.trim().isEmpty()) {
            return false;
        }

        String[] patterns = list.split("[,;\\s]+");

        for (String raw : patterns) {

            String pattern = raw.trim().toLowerCase(Locale.ROOT);

            if (pattern.isEmpty()) {
                continue;
            }

            if (matchesHost(target, pattern)) {
                return true;
            }
        }

        return false;
    }

    private static boolean matchesHost(
            String host,
            String pattern
    ) {

        if ("*".equals(pattern)) {
            return true;
        }

        if (pattern.startsWith("*.")) {

            String suffix = pattern.substring(1);

            return host.endsWith(suffix)
                    || host.equals(pattern.substring(2));
        }

        if (pattern.startsWith(".")) {

            return host.endsWith(pattern)
                    || host.equals(pattern.substring(1));
        }

        return host.equals(pattern);
    }

    private static String stripBrackets(String host) {

        if (host.startsWith("[")
                && host.endsWith("]")
                && host.length() > 2) {

            return host.substring(1, host.length() - 1);
        }

        return host;
    }

    /** Borra únicamente la configuración del perfil indicado. */
    public static void clear(
            Context context,
            String profile
    ) {

        SharedPreferences p = prefs(context);

        String prefix = normalizeProfile(profile) + "_";

        SharedPreferences.Editor editor = p.edit();

        for (String name : new ArrayList<>(p.getAll().keySet())) {

            if (name.startsWith(prefix)) {
                editor.remove(name);
            }
        }

        editor.apply();
    }
}
