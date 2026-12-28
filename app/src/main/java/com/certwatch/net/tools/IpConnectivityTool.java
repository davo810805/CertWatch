
package com.certwatch.net.tools;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;

import com.certwatch.net.R;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class IpConnectivityTool extends NetTool {

    private static final String IPV4_TEST_HOST = "1.1.1.1";
    private static final String IPV6_TEST_HOST = "2606:4700:4700::1111";

    private static final int TEST_PORT = 443;
    private static final int DEFAULT_TIMEOUT = 4000;

    @Override
    public String id() {
        return "ip_connectivity";
    }

    @Override
    public String title() {
        return "Prueba IPv4 / IPv6";
    }

    @Override
    public String shortDesc() {
        return "Comprueba la conectividad real mediante IPv4 e IPv6";
    }

    @Override
    public String help() {
        return "Comprueba la conectividad TCP hacia servidores externos "
                + "mediante IPv4 e IPv6. También muestra las direcciones "
                + "locales asignadas a las interfaces de red. "
                + "No confunde tener una dirección IPv6 con disponer "
                + "de conectividad IPv6 a Internet.";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_ip_connectivity;
    }

    @Override
    public List<Field> fields() {

        List<Field> fields = new ArrayList<>();

        fields.add(Field.number(
                "timeout",
                "Tiempo máximo por prueba (ms)",
                "4000"
        ));

        return fields;
    }

    @Override
    public void run(
            Context context,
            Map<String, String> input,
            Output out
    ) {

        int timeout = parseNumber(
                get(input, "timeout"),
                DEFAULT_TIMEOUT
        );

        if (timeout < 1000 || timeout > 15000) {
            out.println("Error: el timeout debe estar entre 1000 y 15000 ms.");
            return;
        }

        out.println("================================");
        out.println("       CONECTIVIDAD IPv4 / IPv6");
        out.println("================================");

        ConnectivityManager manager =
                (ConnectivityManager) context.getSystemService(
                        Context.CONNECTIVITY_SERVICE
                );

        if (manager == null) {
            out.println("No se pudo acceder al servicio de red.");
            return;
        }

        Network network = manager.getActiveNetwork();

        if (network == null) {
            out.println("No se detecta una red activa.");
            return;
        }

        NetworkCapabilities capabilities =
                manager.getNetworkCapabilities(network);

        if (capabilities == null) {
            out.println("No se pudieron obtener las capacidades de red.");
            return;
        }

        out.println("--------------------------------");
        out.println("        RED ACTIVA");
        out.println("--------------------------------");

        boolean wifi = capabilities.hasTransport(
                NetworkCapabilities.TRANSPORT_WIFI
        );

        boolean mobile = capabilities.hasTransport(
                NetworkCapabilities.TRANSPORT_CELLULAR
        );

        boolean ethernet = capabilities.hasTransport(
                NetworkCapabilities.TRANSPORT_ETHERNET
        );

        boolean vpn = capabilities.hasTransport(
                NetworkCapabilities.TRANSPORT_VPN
        );

        if (vpn) {
            out.println("Transporte: VPN");
        } else if (wifi) {
            out.println("Transporte: Wi-Fi");
        } else if (mobile) {
            out.println("Transporte: Datos móviles");
        } else if (ethernet) {
            out.println("Transporte: Ethernet");
        } else {
            out.println("Transporte: Otro o desconocido");
        }

        out.println("Acceso a Internet: "
                + (capabilities.hasCapability(
                        NetworkCapabilities.NET_CAPABILITY_INTERNET
                ) ? "Disponible" : "No anunciado"));

        out.println("Internet validado: "
                + (capabilities.hasCapability(
                        NetworkCapabilities.NET_CAPABILITY_VALIDATED
                ) ? "Sí" : "No"));

        LinkProperties properties =
                manager.getLinkProperties(network);

        boolean hasIpv4 = false;
        boolean hasIpv6 = false;

        out.println("--------------------------------");
        out.println("      DIRECCIONES LOCALES");
        out.println("--------------------------------");

        if (properties != null) {

            List<LinkAddress> addresses =
                    properties.getLinkAddresses();

            for (LinkAddress linkAddress : addresses) {

                InetAddress address = linkAddress.getAddress();

                if (address instanceof Inet4Address) {
                    hasIpv4 = true;
                    out.println("IPv4 local: " + address.getHostAddress());
                } else if (address instanceof Inet6Address) {

                    if (!address.isLoopbackAddress()
                            && !address.isLinkLocalAddress()) {

                        hasIpv6 = true;

                        out.println("IPv6 local: "
                                + address.getHostAddress());
                    }
                }
            }

            out.println("Interfaz: " + properties.getInterfaceName());

        } else {
            out.println("No se pudieron consultar las direcciones locales.");
        }

        out.println("--------------------------------");
        out.println("      PRUEBAS DE CONECTIVIDAD");
        out.println("--------------------------------");

        if (out.isCancelled()) {
            out.println("Prueba cancelada.");
            return;
        }

        out.println("Probando conectividad IPv4...");

        TestResult ipv4 = testConnection(
                IPV4_TEST_HOST,
                timeout
        );

        printResult(out, "IPv4", ipv4);

        if (out.isCancelled()) {
            out.println("Prueba cancelada.");
            return;
        }

        out.println("Probando conectividad IPv6...");

        TestResult ipv6 = testConnection(
                IPV6_TEST_HOST,
                timeout
        );

        printResult(out, "IPv6", ipv6);

        out.println("--------------------------------");
        out.println("          RESUMEN");
        out.println("--------------------------------");

        out.println("Dirección IPv4 local: "
                + (hasIpv4 ? "Detectada" : "No detectada"));

        out.println("Dirección IPv6 global/local: "
                + (hasIpv6 ? "Detectada" : "No detectada"));

        out.println("Conectividad IPv4: "
                + (ipv4.success ? "FUNCIONA" : "NO DISPONIBLE"));

        out.println("Conectividad IPv6: "
                + (ipv6.success ? "FUNCIONA" : "NO DISPONIBLE"));

        out.println("--------------------------------");

        if (ipv4.success && ipv6.success) {
            out.println("Resultado: IPv4 e IPv6 disponibles.");
        } else if (ipv4.success) {
            out.println("Resultado: solamente IPv4 comprobado.");
        } else if (ipv6.success) {
            out.println("Resultado: solamente IPv6 comprobado.");
        } else {
            out.println("Resultado: no se pudo comprobar conectividad");
            out.println("con ninguno de los dos protocolos.");
        }

        out.println("--------------------------------");
        out.println("Nota: las pruebas utilizan conexiones");
        out.println("TCP al puerto 443 de servidores externos.");
        out.println("Un fallo puede deberse a filtros, firewall");
        out.println("o restricciones de la red.");
    }

    private TestResult testConnection(
            String host,
            int timeout
    ) {

        long start = System.nanoTime();

        try {

            InetAddress address = InetAddress.getByName(host);

            if (host.equals(IPV4_TEST_HOST)
                    && !(address instanceof Inet4Address)) {

                return new TestResult(
                        false,
                        0,
                        "No se obtuvo una dirección IPv4."
                );
            }

            if (host.equals(IPV6_TEST_HOST)
                    && !(address instanceof Inet6Address)) {

                return new TestResult(
                        false,
                        0,
                        "No se obtuvo una dirección IPv6."
                );
            }

            try (Socket socket = new Socket()) {

                socket.connect(
                        new InetSocketAddress(address, TEST_PORT),
                        timeout
                );
            }

            long elapsed =
                    (System.nanoTime() - start) / 1_000_000;

            return new TestResult(
                    true,
                    elapsed,
                    "Conexión TCP establecida."
            );

        } catch (IOException | IllegalArgumentException e) {

            long elapsed =
                    (System.nanoTime() - start) / 1_000_000;

            return new TestResult(
                    false,
                    elapsed,
                    e.getMessage() != null
                            ? e.getMessage()
                            : "No se pudo establecer la conexión."
            );
        }
    }

    private void printResult(
            Output out,
            String protocol,
            TestResult result
    ) {

        out.println(protocol + ": "
                + (result.success ? "CONECTADO" : "FALLIDO"));

        out.println("Tiempo: " + result.elapsed + " ms");

        if (!result.success) {
            out.println("Detalle: " + result.message);
        }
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

    private static class TestResult {

        final boolean success;
        final long elapsed;
        final String message;

        TestResult(
                boolean success,
                long elapsed,
                String message
        ) {
            this.success = success;
            this.elapsed = elapsed;
            this.message = message;
        }
    }
}
