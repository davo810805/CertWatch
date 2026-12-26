package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.ProxySettings;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Cliente HTTP mínimo para consultar APIs públicas (GeoIP). */
final class Http {
    private Http() {}

    /** Realiza la petición utilizando el proxy configurado en Redes. */
    static String get(Context context, String url, int timeoutMs) throws IOException {
        URL target = new URL(url);
        Proxy proxy = ProxySettings.getProxy(
                context,
                ProxySettings.PROFILE_NETWORK,
                target.getProtocol(),
                target.getHost()
        );

        HttpURLConnection c = (HttpURLConnection) target.openConnection(proxy);
        try {
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setRequestProperty("User-Agent", "CertWatch/1.0 (Android)");
            c.setRequestProperty("Accept", "application/json");
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in == null) throw new IOException("HTTP " + code);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0 && bo.size() < 512 * 1024) bo.write(buf, 0, n);
            in.close();
            String body = new String(bo.toByteArray(), StandardCharsets.UTF_8);
            if (code >= 400) throw new IOException("HTTP " + code + ": " + body.substring(0, Math.min(120, body.length())));
            return body;
        } finally {
            c.disconnect();
        }
    }
}
