package com.certwatch.net.core;

import java.net.Socket;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** Crea sockets TLS con validación estándar por defecto. El modo permisivo requiere selección explícita. */
public final class TlsSocket {
    private TlsSocket() {}

    public static SSLSocket create(Socket raw, String host, int port, boolean diagnosticWithoutValidation)
            throws Exception {
        SSLSocketFactory factory = diagnosticWithoutValidation
                ? TrustAll.factory()
                : (SSLSocketFactory) SSLSocketFactory.getDefault();
        SSLSocket socket = (SSLSocket) factory.createSocket(raw, host, port, true);
        if (!diagnosticWithoutValidation) {
            SSLParameters parameters = socket.getSSLParameters();
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            socket.setSSLParameters(parameters);
        }
        return socket;
    }
}
