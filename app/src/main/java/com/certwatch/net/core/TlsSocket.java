```java
package com.certwatch.net.core;

import java.net.Socket;
import java.util.ArrayList;
import java.util.List;

import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Crea sockets TLS con validación estándar por defecto.
 *
 * El modo permisivo requiere selección explícita para diagnóstico.
 * Nunca debe utilizarse para autenticar conexiones sensibles.
 */
public final class TlsSocket {

    private TlsSocket() {
    }

    /**
     * Crea un socket TLS sobre una conexión TCP existente.
     *
     * @param raw Socket TCP previamente conectado.
     * @param host Nombre del servidor.
     * @param port Puerto de destino.
     * @param diagnosticWithoutValidation Si es true, desactiva
     *                                    la validación TLS únicamente
     *                                    para diagnóstico explícito.
     */
    public static SSLSocket create(
            Socket raw,
            String host,
            int port,
            boolean diagnosticWithoutValidation
    ) throws Exception {

        if (raw == null) {
            throw new IllegalArgumentException(
                    "El socket de origen no puede ser null."
            );
        }

        if (host == null || host.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "El host no puede estar vacío."
            );
        }

        String targetHost = host.trim();

        if (containsInvalidHostCharacters(targetHost)) {
            throw new IllegalArgumentException(
                    "El nombre del host contiene caracteres no válidos."
            );
        }

        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException(
                    "Puerto no válido."
            );
        }

        if (raw.isClosed()
                || !raw.isConnected()
                || raw.isInputShutdown()
                || raw.isOutputShutdown()) {

            throw new IllegalArgumentException(
                    "El socket de origen debe estar conectado y abierto."
            );
        }

        SSLSocket socket = null;

        try {

            SSLSocketFactory factory = diagnosticWithoutValidation
                    ? TrustAll.factory()
                    : (SSLSocketFactory) SSLSocketFactory.getDefault();

            socket = (SSLSocket) factory.createSocket(
                    raw,
                    targetHost,
                    port,
                    true
            );

            configureProtocols(socket);

            if (!diagnosticWithoutValidation) {

                SSLParameters parameters = socket.getSSLParameters();

                // Comprueba que el certificado corresponda al host.
                parameters.setEndpointIdentificationAlgorithm("HTTPS");

                socket.setSSLParameters(parameters);
            }

            return socket;

        } catch (Exception e) {

            if (socket != null) {
                try {
                    socket.close();
                } catch (Exception closeError) {
                    e.addSuppressed(closeError);
                }
            }

            try {
                raw.close();
            } catch (Exception closeError) {
                e.addSuppressed(closeError);
            }

            throw e;
        }
    }

    /**
     * Habilita exclusivamente TLS 1.2 y TLS 1.3.
     *
     * Si ninguno está disponible, falla de forma segura.
     */
    private static void configureProtocols(SSLSocket socket)
            throws IllegalStateException {

        String[] supported = socket.getSupportedProtocols();

        List<String> enabled = new ArrayList<>();

        for (String protocol : supported) {

            if ("TLSv1.3".equals(protocol)
                    || "TLSv1.2".equals(protocol)) {

                enabled.add(protocol);
            }
        }

        if (enabled.isEmpty()) {

            throw new IllegalStateException(
                    "El dispositivo no admite TLS 1.2 ni TLS 1.3."
            );
        }

        socket.setEnabledProtocols(
                enabled.toArray(new String[0])
        );
    }

    /**
     * Comprueba caracteres de control y espacios en el host.
     */
    private static boolean containsInvalidHostCharacters(String host) {

        for (int i = 0; i < host.length(); i++) {

            char c = host.charAt(i);

            if (Character.isWhitespace(c)
                    || Character.isISOControl(c)) {

                return true;
            }
        }

        return false;
    }
}
```
