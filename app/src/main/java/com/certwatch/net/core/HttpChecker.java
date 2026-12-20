package com.certwatch.net.core;

import com.certwatch.net.data.SiteEntry;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;

import javax.net.ssl.HttpsURLConnection;

/** Comprueba disponibilidad TCP/HTTPS usando la validación TLS estándar del sistema. */
public final class HttpChecker {
    private HttpChecker() {}

    public static void check(SiteEntry s, int timeoutMs) {
        long t0 = System.nanoTime();
        s.lastReach = System.currentTimeMillis();
        try (Socket so = new Socket()) {
            so.connect(new InetSocketAddress(s.host, s.port), timeoutMs);
        } catch (IOException e) {
            s.reach = "DOWN";
            s.httpCode = 0;
            s.httpMs = 0;
            return;
        }
        s.reach = "UP";
        s.httpCode = 0;
        HttpsURLConnection con = null;
        try {
            String hostPart = s.host.indexOf(':') >= 0 ? "[" + s.host + "]" : s.host;
            URL url = new URL("https://" + hostPart + ":" + s.port + "/");
            con = (HttpsURLConnection) url.openConnection();
            con.setConnectTimeout(timeoutMs);
            con.setReadTimeout(timeoutMs);
            con.setInstanceFollowRedirects(false);
            con.setRequestMethod("HEAD");
            con.setRequestProperty("User-Agent", "CertWatch/1.0");
            int code = con.getResponseCode();
            if (code == 405 || code == 501) {
                con.disconnect();
                con = (HttpsURLConnection) url.openConnection();
                con.setConnectTimeout(timeoutMs);
                con.setReadTimeout(timeoutMs);
                con.setInstanceFollowRedirects(false);
                con.setRequestProperty("User-Agent", "CertWatch/1.0");
                code = con.getResponseCode();
            }
            s.httpCode = code;
        } catch (Exception ignored) {
            // TCP respondió, pero no hubo respuesta HTTP válida: se deja httpCode = 0
        } finally {
            if (con != null) con.disconnect();
        }
        s.httpMs = (int) ((System.nanoTime() - t0) / 1_000_000L);
    }

}
