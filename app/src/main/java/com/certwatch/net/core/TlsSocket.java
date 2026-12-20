
package com.certwatch.net.core;

import java.net.Socket;

import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Crea sockets TLS con validación estándar por defecto.
 * El modo permisivo requiere selección explícita para diagnóstico.
 */
public final class TlsSocket {

    private TlsSocket() {}

    public static SSLSocket create(
            Socket raw,
            String host,
            int port,
            boolean diagnosticWithoutValidation
    ) throws Exception {

        if (raw == null) {
            throw new IllegalArgumentException("El socket de origen no puede ser null");
        }

        if (host == null || host.trim().isEmpty()) {
            throw new IllegalArgumentException("El host no puede estar vacío");
        }

        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Puerto no válido");
        }

        if (raw.isClosed() || !raw.isConnected()) {
            throw new IllegalArgumentException(
                    "El socket de origen debe estar conectado y abierto"
            );
        }

        try {
            SSLSocketFactory factory = diagnosticWithoutValidation
                    ? TrustAll.factory()
                    : (SSLSocketFactory) SSLSocketFactory.getDefault();

            SSLSocket socket = (SSLSocket) factory.createSocket(
                    raw,
                    host,
                    port,
                    true
            );

            if (!diagnosticWithoutValidation) {
                SSLParameters parameters = socket.getSSLParameters();

                // Activa la verificación del nombre del servidor.
                parameters.setEndpointIdentificationAlgorithm("HTTPS");

                socket.setSSLParameters(parameters);
            }

            return socket;

        } catch (Exception e) {
            // Evita dejar abierto el socket original si falla la creación TLS.
            try {
                raw.close();
            } catch (Exception closeError) {
                e.addSuppressed(closeError);
            }

            throw e;
        }
    }
}
