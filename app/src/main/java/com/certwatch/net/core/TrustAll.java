
package com.certwatch.net.core;

import java.security.SecureRandom;
import java.security.cert.X509Certificate;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Contexto TLS permisivo.
 *
 * IMPORTANTE:
 * Solo debe utilizarse en diagnósticos seleccionados explícitamente
 * por el usuario.
 *
 * Nunca debe utilizarse para:
 * - Conexiones normales de la aplicación.
 * - Autenticar servidores.
 * - Enviar contraseñas o datos sensibles.
 * - Descargar o ejecutar contenido confiando en el servidor.
 */
public final class TrustAll {

    private TrustAll() {}

    /**
     * Verificador que acepta cualquier nombre de servidor.
     *
     * Exclusivo para diagnósticos TLS.
     * No utilizar en conexiones normales.
     */
    public static final HostnameVerifier VERIFIER =
            (hostname, session) -> true;

    /**
     * Crea un contexto TLS que no valida certificados.
     */
    public static SSLContext context() throws Exception {

        TrustManager[] trustManagers = {
                new X509TrustManager() {

                    @Override
                    public void checkClientTrusted(
                            X509Certificate[] chain,
                            String authType
                    ) {
                        // Diagnóstico: no se valida el certificado del cliente.
                    }

                    @Override
                    public void checkServerTrusted(
                            X509Certificate[] chain,
                            String authType
                    ) {
                        // Diagnóstico: no se valida la cadena del servidor.
                    }

                    @Override
                    public X509Certificate[] getAcceptedIssuers() {
                        return new X509Certificate[0];
                    }
                }
        };

        SSLContext sslContext = SSLContext.getInstance("TLS");

        sslContext.init(
                null,
                trustManagers,
                new SecureRandom()
        );

        return sslContext;
    }

    /**
     * Obtiene una fábrica de sockets TLS permisivos.
     * Exclusiva para el modo de diagnóstico.
     */
    public static SSLSocketFactory factory() throws Exception {
        return context().getSocketFactory();
    }
}
