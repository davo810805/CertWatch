
package com.certwatch.net.core;

import com.certwatch.net.Fmt;
import com.certwatch.net.data.SiteEntry;

import java.io.IOException;
import java.net.IDN;
import java.net.InetAddress;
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
 *
 * Permite inspeccionar certificados no confiables para diagnóstico.
 * La confianza y la identidad del servidor se validan por separado.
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

            /*
             * TrustManager de diagnóstico.
             *
             * Captura el certificado presentado sin rechazarlo por falta
             * de confianza. La validación real se realiza posteriormente
             * con el TrustManager del sistema Android.
             */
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

            // Configurar SNI únicamente para nombres DNS.
            if (!isIpAddress(host)) {

                try {

                    String sniHost = IDN.toASCII(
                            host,
                            IDN.USE_STD3_ASCII_RULES
                    );

                    if (sniHost.endsWith(".")) {
                        sniHost = sniHost.substring(
                                0,
                                sniHost.length() - 1
                        );
                    }

                    SSLParameters parameters = ssl.getSSLParameters();

                    List<SNIServerName> names =
                            Collections.<SNIServerName>singletonList(
                                    new SNIHostName(sniHost)
                            );

                    parameters.setServerNames(names);
                    ssl.setSSLParameters(parameters);

                } catch (IllegalArgumentException e) {

                    fail(
                            s,
                            "Nombre de servidor SNI no válido: " + msg(e)
                    );

                    return;
                }
            }

            if (Thread.currentThread().isInterrupted()) return;

            // Iniciar negociación TLS.
            ssl.startHandshake();

            if (Thread.currentThread().isInterrupted()) return;

            SSLSession session = ssl.getSession();

            X509Certificate[] chain = captured[0];

            // Obtener los certificados de la sesión si el TrustManager
            // no proporcionó la cadena.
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

            // Validaciones independientes.
            List<String> problems = new ArrayList<>();

            validateTrust(chain, authType[0], problems);
            validateHostname(host, leaf, problems);

            if (Thread.currentThread().isInterrupted()) return;

            long now = System.currentTimeMillis();

            long notBefore = leaf.getNotBefore().getTime();
            long notAfter = leaf.getNotAfter().getTime();

            int daysLeft = (int) Math.floorDiv(
                    notAfter - now,
                    DAY
            );

            String subject = shortName(
                    leaf.getSubjectX500Principal(),
                    false
            );

            String issuer = shortName(
                    leaf.getIssuerX500Principal(),
                    true
            );

            String status;
            String error = "";

            // Determinar el estado del certificado.
            if (now > notAfter) {

                status = SiteEntry.EXPIRED;
                error = "Venció el " + Fmt.day(notAfter);

            } else if (now < notBefore) {

                status = SiteEntry.INVALID;

                error = "Aún no es válido (desde "
                        + Fmt.day(notBefore) + ")";

            } else if (!problems.isEmpty()) {

                status = SiteEntry.INVALID;
                error = join(problems);

            } else if (daysLeft <= critDays) {

                status = SiteEntry.CRITICAL;

            } else if (daysLeft <= warnDays) {

                status = SiteEntry.WARNING;

            } else {

                status = SiteEntry.OK;
            }

            if (Thread.currentThread().isInterrupted()) return;

            // Actualizar SiteEntry únicamente después de completar
            // la lectura y las validaciones.
            s.hasCert = true;
            s.notBefore = notBefore;
            s.notAfter = notAfter;
            s.daysLeft = daysLeft;
            s.subject = subject;
            s.issuer = issuer;
            s.protocol = session.getProtocol();
            s.status = status;
            s.error = error;

            s.details = buildDetails(
                    s,
                    chain,
                    session,
                    problems
            );

        } catch (SocketTimeoutException e) {

            if (!Thread.currentThread().isInterrupted()) {
                fail(
                        s,
                        "Tiempo de espera agotado ("
                                + (timeout / 1000) + " s)"
                );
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

                fail(
                        s,
                        isPermissionError(e)
                                ? "Permiso denegado al establecer la conexión: "
                                    + msg(e)
                                : "No se pudo conectar: " + msg(e)
                );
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

    /**
     * Valida la cadena utilizando los certificados de confianza
     * del sistema Android.
     */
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

    /**
     * Comprueba la identidad del servidor utilizando los SAN
     * del certificado. No depende de la verificación de una
     * sesión SSLSocket mediante HttpsURLConnection.
     */
    private static void validateHostname(
            String host,
            X509Certificate certificate,
            List<String> problems
    ) {

        try {

            Collection<List<?>> sans =
                    certificate.getSubjectAlternativeNames();

            if (sans == null || sans.isEmpty()) {

                problems.add(
                        "El certificado no contiene nombres alternativos SAN"
                );

                return;
            }

            boolean ipAddress = isIpAddress(host);
            boolean foundRelevantSan = false;
            boolean matched = false;

            for (List<?> entry : sans) {

                if (entry == null || entry.size() < 2) continue;

                Object typeObject = entry.get(0);

                if (!(typeObject instanceof Integer)) continue;

                int type = (Integer) typeObject;
                Object value = entry.get(1);

                if (ipAddress && type == 7) {

                    foundRelevantSan = true;

                    if (value instanceof String
                            && ipMatches(host, (String) value)) {
                        matched = true;
                        break;
                    }

                    if (value instanceof byte[]
                            && ipMatches(host, (byte[]) value)) {
                        matched = true;
                        break;
                    }

                } else if (!ipAddress && type == 2
                        && value instanceof String) {

                    foundRelevantSan = true;

                    if (dnsMatches(host, (String) value)) {
                        matched = true;
                        break;
                    }
                }
            }

            if (!matched) {

                problems.add(
                        foundRelevantSan
                                ? "El certificado no corresponde al nombre "
                                    + host
                                : ipAddress
                                    ? "El certificado no contiene un SAN de tipo IP"
                                    : "El certificado no contiene un SAN DNS"
                );
            }

        } catch (Exception e) {

            problems.add(
                    "No se pudo validar el nombre del servidor: " + msg(e)
            );
        }
    }

    /** Compara un nombre DNS con un SAN DNS, admitiendo comodín de un nivel. */
    private static boolean dnsMatches(
            String host,
            String certificateName
    ) {

        if (host == null || certificateName == null) return false;

        try {

            String normalizedHost = IDN.toASCII(
                    host.trim(),
                    IDN.USE_STD3_ASCII_RULES
            ).toLowerCase(Locale.ROOT);

            String normalizedCert = certificateName.trim()
                    .toLowerCase(Locale.ROOT);

            if (normalizedHost.endsWith(".")) {
                normalizedHost = normalizedHost.substring(
                        0,
                        normalizedHost.length() - 1
                );
            }

            if (normalizedCert.endsWith(".")) {
                normalizedCert = normalizedCert.substring(
                        0,
                        normalizedCert.length() - 1
                );
            }

            if (!normalizedCert.startsWith("*.")) {
                return normalizedHost.equals(normalizedCert);
            }

            String suffix = normalizedCert.substring(2);

            if (suffix.isEmpty()
                    || suffix.indexOf('*') >= 0) {
                return false;
            }

            int dot = normalizedHost.indexOf('.');

            if (dot <= 0) return false;

            String hostSuffix = normalizedHost.substring(dot + 1);

            return hostSuffix.equals(suffix)
                    && normalizedHost.substring(0, dot)
                    .indexOf('.') < 0;

        } catch (IllegalArgumentException e) {

            return false;
        }
    }

    /** Compara direcciones IP representadas como texto. */
    private static boolean ipMatches(
            String host,
            String certificateIp
    ) {

        try {

            byte[] hostBytes = parseIp(host);
            byte[] certBytes = parseIp(certificateIp);

            return hostBytes != null
                    && certBytes != null
                    && java.util.Arrays.equals(hostBytes, certBytes);

        } catch (Exception e) {

            return false;
        }
    }

    /** Compara una dirección IP con el valor binario de un SAN IP. */
    private static boolean ipMatches(
            String host,
            byte[] certificateIp
    ) {

        try {

            byte[] hostBytes = parseIp(host);

            return hostBytes != null
                    && java.util.Arrays.equals(
                            hostBytes,
                            certificateIp
                    );

        } catch (Exception e) {

            return false;
        }
    }

    /**
     * Convierte una IP literal a bytes.
     * No realiza resolución DNS para nombres de dominio.
     */
    private static byte[] parseIp(String value) {

        if (value == null || value.trim().isEmpty()) return null;

        String host = value.trim();

        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }

        if (!isIpAddress(host)) return null;

        // El identificador de zona IPv6 no forma parte de la identidad
        // de la dirección incluida en el certificado.
        int zone = host.indexOf('%');

        if (zone >= 0) {
            host = host.substring(0, zone);
        }

        return InetAddress.getByName(host).getAddress();
    }

    /** Identifica direcciones IPv4 e IPv6 sin consultar DNS. */
    private static boolean isIpAddress(String host) {

        if (host == null || host.isEmpty()) return false;

        String value = host;

        if (value.startsWith("[") && value.endsWith("]")) {
            value = value.substring(1, value.length() - 1);
        }

        if (value.indexOf(':') >= 0) {
            return true;
        }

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
                            ? " (último enviado)"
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
