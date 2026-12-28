
package com.certwatch.net.tools;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;

import com.certwatch.net.R;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class NetworkDetectionTool extends NetTool {

    @Override
    public String id() {
        return "network_detection";
    }

    @Override
    public String title() {
        return "Detección de red";
    }

    @Override
    public String shortDesc() {
        return "Interfaces y conexiones de red del dispositivo";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_network_detection;
    }

    @Override
    public String help() {
        return "Identifica el tipo de conexión activa, el estado de Internet, "
                + "las interfaces de red, las direcciones IPv4 e IPv6, "
                + "las puertas de enlace y los servidores DNS configurados.";
    }

    @Override
    public List<Field> fields() {
        return new ArrayList<>();
    }

    private static void line(Output out, String text) {
        out.println(text);
    }

    private static String connectionType(NetworkCapabilities caps) {

        if (caps == null) {
            return "Desconocido";
        }

        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
            return "VPN";
        }

        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            return "Wi-Fi";
        }

        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
            return "Datos móviles";
        }

        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
            return "Ethernet";
        }

        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)) {
            return "Bluetooth";
        }

        return "Otra conexión";
    }

    private static String interfaceAddresses(String interfaceName) {

        if (interfaceName == null || interfaceName.isEmpty()) {
            return "No disponible";
        }

        try {
            NetworkInterface ni =
                    NetworkInterface.getByName(interfaceName);

            if (ni == null) {
                return "No disponible";
            }

            List<String> addresses = new ArrayList<>();

            Enumeration<InetAddress> enumeration =
                    ni.getInetAddresses();

            while (enumeration.hasMoreElements()) {

                InetAddress address = enumeration.nextElement();

                if (address.isLoopbackAddress()
                        || address.isLinkLocalAddress()) {
                    continue;
                }

                if (address instanceof Inet4Address) {
                    addresses.add("IPv4: " + address.getHostAddress());
                } else if (address instanceof Inet6Address) {
                    addresses.add("IPv6: " + address.getHostAddress());
                }
            }

            return addresses.isEmpty()
                    ? "No disponibles"
                    : join(addresses);

        } catch (Exception e) {
            return "No disponibles";
        }
    }

    private static String join(List<String> values) {

        StringBuilder result = new StringBuilder();

        for (String value : values) {

            if (result.length() > 0) {
                result.append("\n              ");
            }

            result.append(value);
        }

        return result.toString();
    }

    @Override
    public void run(
            Context ctx,
            Map<String, String> in,
            Output out
    ) throws Exception {

        if (ctx == null || out == null) {
            throw new IllegalArgumentException(
                    "El contexto y la salida son obligatorios."
            );
        }

        if (out.isCancelled()) {
            return;
        }

        ConnectivityManager cm =
                (ConnectivityManager) ctx.getSystemService(
                        Context.CONNECTIVITY_SERVICE
                );

        if (cm == null) {
            throw new IllegalStateException(
                    "No se pudo acceder al servicio de conectividad."
            );
        }

        line(out, "═══ DETECCIÓN DE RED ═══");

        Network activeNetwork = cm.getActiveNetwork();

        if (activeNetwork == null) {
            line(out, "Estado: sin conexión de red activa.");
            return;
        }

        NetworkCapabilities caps =
                cm.getNetworkCapabilities(activeNetwork);

        LinkProperties properties =
                cm.getLinkProperties(activeNetwork);

        line(out, "");
        line(out, "═══ CONEXIÓN ACTIVA ═══");

        line(out, "Tipo: "
                + connectionType(caps));

        boolean connected = caps != null
                && caps.hasCapability(
                        NetworkCapabilities.NET_CAPABILITY_INTERNET
                );

        boolean validated = caps != null
                && caps.hasCapability(
                        NetworkCapabilities.NET_CAPABILITY_VALIDATED
                );

        line(out, "Acceso a Internet: "
                + (connected ? "Disponible" : "No confirmado"));

        line(out, "Internet verificado: "
                + (validated ? "Sí" : "No"));

        if (caps != null) {

            line(out, "Red no restringida: "
                    + (caps.hasCapability(
                    NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED
            ) ? "Sí" : "No"));

            line(out, "Conexión medida: "
                    + (caps.hasCapability(
                    NetworkCapabilities.NET_CAPABILITY_NOT_METERED
            ) ? "No" : "Sí"));
        }

        if (out.isCancelled()) {
            return;
        }

        line(out, "");
        line(out, "═══ INTERFAZ ACTIVA ═══");

        String interfaceName = "";

        if (properties != null) {

            interfaceName = properties.getInterfaceName();

            line(out, "Nombre: "
                    + (interfaceName == null
                    ? "No disponible"
                    : interfaceName));

            line(out, "Direcciones IP:");
            line(out, interfaceAddresses(interfaceName));

        } else {
            line(out, "Propiedades de red no disponibles.");
        }

        if (out.isCancelled()) {
            return;
        }

        line(out, "");
        line(out, "═══ CONFIGURACIÓN IP ═══");

        if (properties != null) {

            List<LinkAddress> addresses =
                    properties.getLinkAddresses();

            for (LinkAddress address : addresses) {

                InetAddress ip = address.getAddress();

                String version = ip instanceof Inet4Address
                        ? "IPv4"
                        : "IPv6";

                line(out, version + ": "
                        + ip.getHostAddress()
                        + "/" + address.getPrefixLength());
            }

            List<RouteInfo> routes =
                    properties.getRoutes();

            boolean gatewayFound = false;

            for (RouteInfo route : routes) {

                if (route.isDefaultRoute()
                        && route.getGateway() != null) {

                    line(out, "Puerta de enlace: "
                            + route.getGateway().getHostAddress());

                    gatewayFound = true;
                }
            }

            if (!gatewayFound) {
                line(out, "Puerta de enlace: No disponible");
            }

            List<InetAddress> dnsServers =
                    properties.getDnsServers();

            line(out, "Servidores DNS:");

            if (dnsServers.isEmpty()) {

                line(out, "No disponibles");

            } else {

                for (InetAddress dns : dnsServers) {
                    line(out, "  " + dns.getHostAddress());
                }
            }

            line(out, "Dominio de búsqueda: "
                    + (properties.getDomains() == null
                    || properties.getDomains().isEmpty()
                    ? "No configurado"
                    : properties.getDomains()));

            line(out, "MTU: " + properties.getMtu());

        } else {

            line(out, "Configuración IP no disponible.");
        }

        if (out.isCancelled()) {
            return;
        }

        line(out, "");
        line(out, "═══ INFORMACIÓN WI-FI ═══");

        if (caps != null
                && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {

            try {

                WifiManager wm = (WifiManager)
                        ctx.getApplicationContext().getSystemService(
                                Context.WIFI_SERVICE
                        );

                if (wm != null && Build.VERSION.SDK_INT < 31) {

                    WifiInfo info = wm.getConnectionInfo();

                    if (info != null) {

                        String ssid = info.getSSID();

                        if (ssid != null) {
                            line(out, "SSID: "
                                    + ssid.replace("\"", ""));
                        }

                        line(out, "Señal: "
                                + info.getRssi() + " dBm");
                    }
                } else {
                    line(out, "Detalles Wi-Fi adicionales no disponibles.");
                }

            } catch (SecurityException e) {
                line(out, "Android restringió los detalles adicionales de Wi-Fi.");
            }

        } else {

            line(out, "La conexión activa no es Wi-Fi.");
        }

        line(out, "");
        line(out, "═══ RESULTADO ═══");

        line(out, "Interfaz: "
                + (interfaceName == null || interfaceName.isEmpty()
                ? "No identificada"
                : interfaceName));

        line(out, "Tipo de red: "
                + connectionType(caps));

        line(out, validated
                ? "La conexión tiene acceso a Internet verificado."
                : "No se ha podido verificar el acceso a Internet.");

        line(out, "");
        line(out, "Detección finalizada.");
    }
}
