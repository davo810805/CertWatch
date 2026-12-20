
package com.certwatch.net.core;

import com.certwatch.net.Fmt;
import com.certwatch.net.data.SiteEntry;

import java.io.IOException;
import java.net.IDN;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SNIServerName;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import javax.security.auth.x500.X500Principal;

/**
 * Lee el certificado SSL/TLS de host:puerto, calcula los días restantes
 * y valida la cadena contra los certificados raíz del sistema y el nombre
 * del servidor.
 */
public final class SslChecker {

    private static final long DAY = 86_400_000L;

    private SslChecker() {}

    public static void check(
            SiteEntry s,
            int timeoutMs,
            int warnDays,
            int critDays
    ) {

        if (s == null) return;

        if (Thread.currentThread().isInterrupted()) return;

        if (s.host == null || s.host.trim().isEmpty()
                || s.port < 1 || s.port > 65535) {
            fail(s, "Dominio o puerto no válido");
            return;
        }

        final String host = s.host.trim();
        final int timeout = Math.max(1000, timeoutMs);

        final X509Certificate[][] captured = new X509Certificate[1][];
        final String[] authType = new String[1];

        Socket raw = null;
        SSLSocket ssl = null;

        s.lastCheck = System.currentTimeMillis();

        try {

            // Capturar la cadena presentada por el servidor.
            // La confianza se valida posteriormente con los certificados
            // raíz del sistema Android.
            X509TrustManager capture = new X509TrustManager() {

                @Override
                public void checkClientTrusted(
                        X509Certificate[] chain,
                        String auth
                ) {
                    // No se utiliza autenticación de cliente.
                }

                @Override
                public void checkServerTrusted(
                        X509Certificate[] chain,
                        String auth
                ) {
                    if (chain != null) {
                        captured[0] = chain.clone();
                    }
                    authType[0] = auth;
                }

                @Override
                public X509Certificate[] getAcceptedIssuers() {
                    return new X509Certificate[0];
                }
            };

            SSLContext context = SSLContext.getInstance("TLS");
            context.init(
                    null,
                    new TrustManager[]{capture},
                    new SecureRandom()
            );

            // Conexión TCP.
            raw = new Socket();
            raw.connect(
                    new InetSocketAddress(host, s.port),
                    timeout
            );
            raw.setSoTimeout(timeout);

            if (Thread.currentThread().isInterrupted()) return;

            // Crear socket TLS sobre la conexión TCP.
            ssl = (SSLSocket) context.getSocketFactory()
                    .createSocket(raw, host, s.port, true);

            // Configurar SNI solamente para nombres DNS.
            if (!isIpAddress(host)) {
                try {
                    String sniHost = IDN.toASCII(host);

                    SSLParameters parameters = ssl.getSSLParameters();

                    List<SNIServerName> names =
                            Collections.<SNIServerName>singletonList(
                                    new SNIHostName(sniHost)
                            );

                    parameters.setServerNames(names);
                    ssl.setSSLParameters(parameters);

                } catch (IllegalArgumentException e) {
                    fail(s, "Nombre de servidor SNI no válido: " + msg(e));
                    return;
                }
            }

            // Iniciar negociación TLS.
            ssl.startHandshake();

            if (Thread.currentThread().isInterrupted()) return;

            SSLSession session = ssl.getSession();

            X509Certificate[] chain = captured[0];

            if (chain == null || chain.length == 0) {

                Certificate[] peerCertificates =
                        session.getPeerCertificates();

                List<X509Certificate> certificates = new ArrayList<>();

                for (Certificate certificate : peerCertificates) {
                    if (certificate instanceof X509Certificate) {
                        certificates.add((X509Certificate) certificate);
                    }
                }

                chain = certificates.toArray(new X509Certificate[0]);
            }

            if (chain.length == 0) {
                throw new SSLException(
                        "El servidor no envió un certificado válido"
                );
            }

            X509Certificate leaf = chain[0];

            long now = System.currentTimeMillis();

            s.hasCert = true;
            s.notBefore = leaf.getNotBefore().getTime();
            s.notAfter = leaf.getNotAfter().getTime();
            s.daysLeft = (int) Math.floorDiv(s.notAfter - now, DAY);
            s.subject = shortName(
                    leaf.getSubjectX500Principal(),
                    false
            );
            s.issuer = shortName(
                    leaf.getIssuerX500Principal(),
                    true
            );
            s.protocol = session.getProtocol();
            s.error = "";

            // Validaciones de confianza y nombre del servidor.
            List<String> problems = new ArrayList<>();

            validateTrust(chain, authType[0], problems);
            validateHostname(host, session, problems);

            // Determinar estado del certificado.
            if (now > s.notAfter) {

                s.status = SiteEntry.EXPIRED;
                s.error = "Venció el " + Fmt.day(s.notAfter);

            } else if (now < s.notBefore) {

                s.status = SiteEntry.INVALID;
                s.error = "Aún no es válido (desde "
                        + Fmt.day(s.notBefore) + ")";

            } else if (!problems.isEmpty()) {

                s.status = SiteEntry.INVALID;
                s.error = join(problems);

            } else if (s.daysLeft <= critDays) {

                s.status = SiteEntry.CRITICAL;

            } else if (s.daysLeft <= warnDays) {

                s.status = SiteEntry.WARNING;

            } else {

                s.status = SiteEntry.OK;
            }

            s.details = buildDetails(
                    s,
                    chain,
                    session,
                    problems
            );

        } catch (SocketTimeoutException e) {

            if (!Thread.currentThread().isInterrupted()) {
                fail(s, "Tiempo de espera agotado ("
                        + (timeout / 1000) + " s)");
            }

        } catch (UnknownHostException e) {

            if (!Thread.currentThread().isInterrupted()) {
                fail(s, "No se pudo resolver el dominio " + host);
            }

        } catch (SSLException e) {

            if (!Thread.currentThread().isInterrupted()) {
                fail(s, "Error TLS: " + msg(e));
            }

        } catch (IOException e) {

            if (!Thread.currentThread().isInterrupted()) {
                fail(s, isPermissionError(e)
                        ? "Permiso denegado al establecer la conexión: " + msg(e)
                        : "No se pudo conectar: " + msg(e));
            }

        } catch (SecurityException e) {

            if (!Thread.currentThread().isInterrupted()) {
                fail(s, "Restricción de seguridad: " + msg(e));
            }

        } catch (Exception e) {

            if (!Thread.currentThread().isInterrupted()) {
                fail(s, "Error: " + msg(e));
            }

        } finally {

            try {
                if (ssl != null) ssl.close();
            } catch (Exception ignored) {
            }

            try {
                if (raw != null) raw.close();
            } catch (Exception ignored) {
            }
        }
    }

    /** Valida la cadena utilizando los certificados de confianza del sistema. */
    private static void validateTrust(
            X509Certificate[] chain,
            String authType,
            List<String> problems
    ) {

        try {

            TrustManagerFactory factory =
                    TrustManagerFactory.getInstance(
                            TrustManagerFactory.getDefaultAlgorithm()
                    );

            factory.init((KeyStore) null);

            X509TrustManager systemManager = null;

            for (TrustManager manager : factory.getTrustManagers()) {
                if (manager instanceof X509TrustManager) {
                    systemManager = (X509TrustManager) manager;
                    break;
                }
            }

            if (systemManager == null) {
                problems.add(
                        "No se encontró un validador de certificados del sistema"
                );
                return;
            }

            String type = authType;

            if (type == null || type.trim().isEmpty()) {
                type = chain[0].getPublicKey().getAlgorithm();
            }

            systemManager.checkServerTrusted(chain, type);

        } catch (CertificateException e) {

            problems.add(
                    "Cadena de confianza no válida: " + msg(e)
            );

        } catch (Exception e) {

            problems.add(
                    "No se pudo validar la cadena: " + msg(e)
            );
        }
    }

    /** Comprueba que el certificado corresponda al nombre del servidor. */
    private static void validateHostname(
            String host,
            SSLSession session,
            List<String> problems
    ) {

        try {

            if (!HttpsURLConnection.getDefaultHostnameVerifier()
                    .verify(host, session)) {

                problems.add(
                        "El certificado no corresponde al nombre " + host
                );
            }

        } catch (Exception e) {

            problems.add(
                    "No se pudo validar el nombre del servidor: " + msg(e)
            );
        }
    }

    /** Identifica direcciones IPv4 e IPv6 para evitar enviar SNI con una IP. */
    private static boolean isIpAddress(String host) {

        if (host == null || host.isEmpty()) return false;

        String value = host;

        if (value.startsWith("[") && value.endsWith("]")) {
            value = value.substring(1, value.length() - 1);
        }

        // Una dirección IPv6 contiene dos puntos.
        if (value.indexOf(':') >= 0) return true;

        // Comprobar formato IPv4 sin realizar resolución DNS.
        if (!value.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) {
            return false;
        }

        String[] parts = value.split("\\.");

        for (String part : parts) {
            try {
                int number = Integer.parseInt(part);
                if (number < 0 || number > 255) return false;
            } catch (NumberFormatException e) {
                return false;
            }
        }

        return true;
    }

    private static boolean isPermissionError(IOException e) {

        Throwable current = e;

        while (current != null) {

            String message = String.valueOf(current.getMessage())
                    .toLowerCase(Locale.ROOT);

            if (message.contains("eacces")
                    || message.contains("permission denied")
                    || message.contains("operation not permitted")) {
                return true;
            }

            current = current.getCause();
        }

        return false;
    }

    private static void fail(SiteEntry s, String message) {

        s.status = SiteEntry.ERROR;
        s.error = message;

        s.details = "Sitio: " + s.displayUrl()
                + "\nÚltimo intento: " + Fmt.dateTimeSec(s.lastCheck)
                + "\nError: " + message
                + (s.hasCert
                ? "\n\n(Se conservan los datos del último certificado leído con éxito.)"
                : "");
    }

    private static String msg(Throwable e) {

        String message = e.getMessage();

        if (message == null || message.isEmpty()) {
            message = e.getClass().getSimpleName();
        }

        return message.length() > 220
                ? message.substring(0, 220) + "…"
                : message;
    }

    private static String join(List<String> list) {

        StringBuilder sb = new StringBuilder();

        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append("; ");
            sb.append(list.get(i));
        }

        return sb.toString();
    }

    private static String buildDetails(
            SiteEntry s,
            X509Certificate[] chain,
            SSLSession session,
            List<String> problems
    ) {

        StringBuilder b = new StringBuilder();

        b.append("Sitio: ").append(s.displayUrl()).append('\n');
        b.append("Verificado: ")
                .append(Fmt.dateTimeSec(s.lastCheck)).append('\n');

        b.append("Protocolo: ").append(session.getProtocol())
                .append("  Cifrado: ").append(session.getCipherSuite())
                .append('\n');

        b.append("Estado: ").append(s.status);

        if (s.hasCert) {
            b.append("  (").append(s.daysLeft)
                    .append(" días restantes)");
        }

        b.append('\n');

        for (String problem : problems) {
            b.append("⚠ ").append(problem).append('\n');
        }

        for (int i = 0; i < chain.length; i++) {

            X509Certificate certificate = chain[i];

            b.append("\n━━ Certificado ")
                    .append(i + 1)
                    .append(i == 0
                            ? " (servidor)"
                            : i == chain.length - 1
                            ? " (raíz/final)"
                            : " (intermedio)")
                    .append(" ━━\n");

            b.append("Sujeto: ")
                    .append(certificate.getSubjectX500Principal()
                            .getName(X500Principal.RFC2253))
                    .append('\n');

            b.append("Emisor: ")
                    .append(certificate.getIssuerX500Principal()
                            .getName(X500Principal.RFC2253))
                    .append('\n');

            b.append("Serie: ")
                    .append(certificate.getSerialNumber()
                            .toString(16).toUpperCase(Locale.ROOT))
                    .append('\n');

            b.append("Válido desde: ")
                    .append(Fmt.dateTimeSec(
                            certificate.getNotBefore().getTime()))
                    .append('\n');

            b.append("Válido hasta: ")
                    .append(Fmt.dateTimeSec(
                            certificate.getNotAfter().getTime()))
                    .append('\n');

            b.append("Versión: v")
                    .append(certificate.getVersion())
                    .append("  Firma: ")
                    .append(certificate.getSigAlgName())
                    .append('\n');

            b.append("Clave pública: ")
                    .append(keyInfo(certificate.getPublicKey()))
                    .append('\n');

            try {

                Collection<List<?>> sans =
                        certificate.getSubjectAlternativeNames();

                if (sans != null && !sans.isEmpty()) {

                    b.append("Nombres alternativos (SAN):\n");

                    int count = 0;

                    for (List<?> entry : sans) {

                        if (entry == null || entry.size() < 2) continue;

                        if (count++ >= 40) {
                            b.append("  … (más)\n");
                            break;
                        }

                        b.append("  ")
                                .append(sanType(entry.get(0)))
                                .append(": ")
                                .append(entry.get(1))
                                .append('\n');
                    }
                }

            } catch (Exception ignored) {
            }

            try {
                b.append("SHA-256: ")
                        .append(fingerprint(certificate, "SHA-256"))
                        .append('\n');

                b.append("SHA-1: ")
                        .append(fingerprint(certificate, "SHA-1"))
                        .append('\n');

            } catch (Exception ignored) {
            }
        }

        return b.toString();
    }

    private static String sanType(Object type) {

        int value = (type instanceof Integer)
                ? (Integer) type
                : -1;

        switch (value) {
            case 1:
                return "email";
            case 2:
                return "DNS";
            case 6:
                return "URI";
            case 7:
                return "IP";
            default:
                return "tipo " + value;
        }
    }

    private static String keyInfo(PublicKey key) {

        if (key instanceof RSAPublicKey) {
            return "RSA "
                    + ((RSAPublicKey) key).getModulus().bitLength()
                    + " bits";
        }

        if (key instanceof ECPublicKey) {
            return "EC "
                    + ((ECPublicKey) key).getParams()
                    .getCurve().getField().getFieldSize()
                    + " bits";
        }

        return key.getAlgorithm();
    }

    private static String fingerprint(
            X509Certificate certificate,
            String algorithm
    ) throws Exception {

        byte[] digest = MessageDigest.getInstance(algorithm)
                .digest(certificate.getEncoded());

        StringBuilder sb = new StringBuilder();

        for (int i = 0; i < digest.length; i++) {

            if (i > 0) sb.append(':');

            sb.append(String.format(
                    Locale.ROOT,
                    "%02X",
                    digest[i] & 0xFF
            ));
        }

        return sb.toString();
    }

    /** Devuelve CN y opcionalmente O de un nombre X.500. */
    public static String shortName(
            X500Principal principal,
            boolean withOrg
    ) {

        if (principal == null) return "";

        String cn = null;
        String org = null;

        for (String part : splitDn(
                principal.getName(X500Principal.RFC2253))) {

            String upper = part.toUpperCase(Locale.ROOT);

            if (upper.startsWith("CN=") && cn == null) {
                cn = unescape(part.substring(3));

            } else if (upper.startsWith("O=") && org == null) {
                org = unescape(part.substring(2));
            }
        }

        if (cn != null && !cn.isEmpty()) {

            if (withOrg && org != null
                    && !org.isEmpty() && !org.equals(cn)) {
                return cn + " (" + org + ")";
            }

            return cn;
        }

        if (org != null && !org.isEmpty()) {
            return org;
        }

        return principal.getName();
    }

    private static List<String> splitDn(String dn) {

        List<String> output = new ArrayList<>();
        StringBuilder current = new StringBuilder();

        boolean escaped = false;
        boolean quoted = false;

        for (int i = 0; i < dn.length(); i++) {

            char ch = dn.charAt(i);

            if (escaped) {
                current.append('\\').append(ch);
                escaped = false;
                continue;
            }

            if (ch == '\\') {
                escaped = true;
                continue;
            }

            if (ch == '"') {
                quoted = !quoted;
                current.append(ch);
                continue;
            }

            if (ch == ',' && !quoted) {
                output.add(current.toString().trim());
                current.setLength(0);
                continue;
            }

            current.append(ch);
        }

        if (escaped) current.append('\\');

        if (current.length() > 0) {
            output.add(current.toString().trim());
        }

        return output;
    }

    private static String unescape(String value) {

        StringBuilder sb = new StringBuilder();

        for (int i = 0; i < value.length(); i++) {

            char ch = value.charAt(i);

            if (ch == '\\' && i + 1 < value.length()) {
                sb.append(value.charAt(++i));

            } else if (ch != '"') {
                sb.append(ch);
            }
        }

        return sb.toString();
    }
}
