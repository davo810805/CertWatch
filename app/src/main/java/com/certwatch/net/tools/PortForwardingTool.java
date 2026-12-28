package com.certwatch.net.tools;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.os.Build;

import com.certwatch.net.R;

import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class PortForwardingTool extends NetTool {

    @Override
    public String id() {
        return "port_forwarding";
    }

    @Override
    public String title() {
        return "Prueba de Port Forwarding";
    }

    @Override
    public String shortDesc() {
        return "Comprueba el acceso externo a un puerto de tu red";
    }

    @Override
    public String help() {
        return "Comprueba si un puerto externo de tu router es "
                + "accesible desde otra red.\n\n"
                + "IMPORTANTE:\n"
                + "1. Obtén la IP pública mientras estás conectado "
                + "al Wi-Fi de tu router.\n"
                + "2. Introduce esa IP y el puerto externo configurado "
                + "en el router.\n"
                + "3. Desactiva el Wi-Fi del teléfono y activa los "
                + "datos móviles.\n"
                + "4. Ejecuta la prueba.\n\n"
                + "El equipo interno debe estar encendido y tener "
                + "un servicio escuchando en el puerto correspondiente.\n\n"
                + "Esta prueba comprueba la accesibilidad TCP externa. "
                + "No modifica la configuración del router ni demuestra "
                + "por sí sola cuál es la causa de un fallo.";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_port_forwarding;
    }

    @Override
    public List<Field> fields() {
        List<Field> fields = new ArrayList<>();

        fields.add(Field.text(
                "public_ip",
                "IP pública del router",
                ""
        ));

        fields.add(Field.number(
                "external_port",
                "Puerto externo",
                "8080"
        ));

        fields.add(Field.text(
                "local_ip",
                "IP local del servidor (opcional)",
                ""
        ));

        fields.add(Field.number(
                "internal_port",
                "Puerto interno (informativo)",
                "8080"
        ));

        fields.add(Field.number(
                "timeout",
                "Tiempo de espera (ms)",
                "5000"
        ));

        return fields;
    }

    @Override
    public void run(
            Context ctx,
            Map<String, String> in,
            Output out
    ) throws Exception {

        String publicIp = get(in, "public_ip");
        String localIp = get(in, "local_ip");

        int externalPort = parseNumber(
                get(in, "external_port"), 8080
        );

        int internalPort = parseNumber(
                get(in, "internal_port"), 8080
        );

        int timeout = parseNumber(
                get(in, "timeout"), 5000
        );

        if (publicIp.isEmpty()) {
            throw new IllegalArgumentException(
                    "Debes introducir la IP pública del router."
            );
        }

        if (externalPort < 1 || externalPort > 65535) {
            throw new IllegalArgumentException(
                    "El puerto externo debe estar entre 1 y 65535."
            );
        }

        if (internalPort < 1 || internalPort > 65535) {
            throw new IllegalArgumentException(
                    "El puerto interno debe estar entre 1 y 65535."
            );
        }

        if (timeout < 1000 || timeout > 30000) {
            throw new IllegalArgumentException(
                    "El tiempo de espera debe estar entre 1000 y 30000 ms."
            );
        }

        if (out.isCancelled()) {
            return;
        }

        InetAddress target;

        try {
            target = InetAddress.getByName(publicIp);
        } catch (Exception e) {
            throw new IllegalArgumentException(
                    "La dirección IP pública no es válida."
            );
        }

        if (target.isAnyLocalAddress()
                || target.isLoopbackAddress()
                || target.isLinkLocalAddress()
                || target.isSiteLocalAddress()) {

            throw new IllegalArgumentException(
                    "Debes introducir una dirección IP pública, "
                            + "no una dirección privada o local."
            );
        }

        out.println("================================");
        out.println("   PRUEBA DE PORT FORWARDING");
        out.println("================================");
        out.println("");

        out.println("IP pública: " + target.getHostAddress());
        out.println("Puerto externo: " + externalPort);
        out.println("Puerto interno: " + internalPort);

        if (!localIp.isEmpty()) {
            out.println("Servidor interno: " + localIp);
        }

        out.println("Tiempo de espera: " + timeout + " ms");
        out.println("");

        if (out.isCancelled()) {
            return;
        }

        ConnectivityManager cm =
                (ConnectivityManager) ctx.getSystemService(
                        Context.CONNECTIVITY_SERVICE
                );

        if (cm == null) {
            out.println("ERROR: No se pudo obtener el estado de red.");
            return;
        }

        boolean cellular = false;
        boolean wifi = false;
        boolean ethernet = false;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {

            Network network = cm.getActiveNetwork();

            if (network == null) {
                out.println("ERROR: No hay una conexión activa.");
                return;
            }

            NetworkCapabilities caps =
                    cm.getNetworkCapabilities(network);

            if (caps == null) {
                out.println("ERROR: No se pudieron consultar "
                        + "las capacidades de red.");
                return;
            }

            cellular = caps.hasTransport(
                    NetworkCapabilities.TRANSPORT_CELLULAR
            );

            wifi = caps.hasTransport(
                    NetworkCapabilities.TRANSPORT_WIFI
            );

            ethernet = caps.hasTransport(
                    NetworkCapabilities.TRANSPORT_ETHERNET
            );

        } else {

            NetworkInfo info = cm.getActiveNetworkInfo();

            if (info != null && info.isConnected()) {
                cellular = info.getType()
                        == ConnectivityManager.TYPE_MOBILE;

                wifi = info.getType()
                        == ConnectivityManager.TYPE_WIFI;

                ethernet = info.getType()
                        == ConnectivityManager.TYPE_ETHERNET;
            }
        }

        out.println("Conexión actual:");

        if (cellular) {
            out.println("Datos móviles: activos");
        }

        if (wifi) {
            out.println("Wi-Fi: activo");
        }

        if (ethernet) {
            out.println("Ethernet: activo");
        }

        out.println("");

        if (!cellular || wifi || ethernet) {
            out.println("PRUEBA NO EJECUTADA");
            out.println("");
            out.println("Para comprobar el reenvío desde Internet:");
            out.println("1. Desactiva el Wi-Fi.");
            out.println("2. Activa los datos móviles.");
            out.println("3. Comprueba que el teléfono tiene Internet.");
            out.println("4. Ejecuta nuevamente la prueba.");
            out.println("");
            out.println("No se ha intentado conectar al puerto.");
            return;
        }

        if (out.isCancelled()) {
            return;
        }

        out.println("Conexión externa detectada.");
        out.println("Iniciando comprobación TCP...");
        out.println("");

        Socket socket = new Socket();
        long start = System.currentTimeMillis();

        try {
            socket.connect(
                    new InetSocketAddress(target, externalPort),
                    timeout
            );

            long elapsed = System.currentTimeMillis() - start;

            out.println("================================");
            out.println("RESULTADO: PUERTO ACCESIBLE");
            out.println("================================");
            out.println("La conexión TCP se estableció correctamente.");
            out.println("IP pública: " + target.getHostAddress());
            out.println("Puerto: " + externalPort);
            out.println("Tiempo de conexión: " + elapsed + " ms");
            out.println("");
            out.println("El puerto responde desde la red móvil.");
            out.println("El servicio es accesible desde esta conexión.");

        } catch (SocketTimeoutException e) {

            out.println("================================");
            out.println("RESULTADO: SIN RESPUESTA");
            out.println("================================");
            out.println("Se agotó el tiempo de espera.");
            out.println("");
            out.println("Posibles causas:");
            out.println("- Regla de Port Forwarding incorrecta.");
            out.println("- Firewall bloqueando el puerto.");
            out.println("- Servicio interno apagado.");
            out.println("- Puerto externo no accesible.");
            out.println("- Restricciones del operador o CGNAT.");

        } catch (ConnectException e) {

            out.println("================================");
            out.println("RESULTADO: CONEXIÓN RECHAZADA");
            out.println("================================");
            out.println("El destino rechazó la conexión TCP.");
            out.println("");
            out.println("Comprueba:");
            out.println("- Que el servicio esté escuchando.");
            out.println("- Que el puerto interno sea correcto.");
            out.println("- Que la regla del router esté activa.");
            out.println("- Que el firewall permita la conexión.");

        } catch (NoRouteToHostException e) {

            out.println("ERROR: No existe una ruta disponible "
                    + "hacia el destino.");
            out.println("Comprueba la IP pública y la conectividad.");

        } catch (Exception e) {

            out.println("ERROR DURANTE LA PRUEBA");
            out.println(e.getClass().getSimpleName()
                    + ": " + e.getMessage());

        } finally {
            try {
                socket.close();
            } catch (Exception ignored) {
            }
        }
    }

    private int parseNumber(String value, int defaultValue) {
        try {
            if (value == null || value.trim().isEmpty()) {
                return defaultValue;
            }

            return Integer.parseInt(value.trim());

        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }
}
