package com.certwatch.net.core;

import java.security.SecureRandom;
import java.security.cert.X509Certificate;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Contexto TLS permisivo. Solo debe invocarse desde una opción de diagnóstico elegida
 * explícitamente por el usuario; nunca debe utilizarse para autenticar servidores o enviar datos sensibles.
 */
public final class TrustAll {
    private TrustAll() {}

    public static final HostnameVerifier VERIFIER = (hostname, session) -> true;

    public static SSLContext context() throws Exception {
        TrustManager[] tm = {new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] chain, String authType) {}
            @Override public void checkServerTrusted(X509Certificate[] chain, String authType) {}
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        }};
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(null, tm, new SecureRandom());
        return ctx;
    }

    public static SSLSocketFactory factory() throws Exception {
        return context().getSocketFactory();
    }
}
