package com.certwatch.net.core;

import com.certwatch.net.Fmt;
import com.certwatch.net.data.SiteEntry;

import java.io.IOException;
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
 * Lee el certificado SSL/TLS de host:puerto (con SNI), calcula los días restantes y valida la cadena
 * contra los certificados raíz del sistema y el nombre de host.
 */
public final class SslChecker {
    private SslChecker() {}

    private static final long DAY = 86_400_000L;

    public static void check(SiteEntry s, int timeoutMs, int warnDays, int critDays) {
        final X509Certificate[][] captured = new X509Certificate[1][];
        final String[] authType = new String[1];
        Socket raw = null;
        SSLSocket ssl = null;
        s.lastCheck = System.currentTimeMillis();
        try {
            X509TrustManager capture = new X509TrustManager() {
                @Override public void checkClientTrusted(X509Certificate[] c, String a) {}
                @Override public void checkServerTrusted(X509Certificate[] c, String a) {
                    captured[0] = c;
                    authType[0] = a;
                }
                @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            };
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, new TrustManager[]{capture}, new SecureRandom());

            raw = new Socket();
            raw.connect(new InetSocketAddress(s.host, s.port), timeoutMs);
            raw.setSoTimeout(timeoutMs);
            ssl = (SSLSocket) ctx.getSocketFactory().createSocket(raw, s.host, s.port, true);
            try {
                SSLParameters p = ssl.getSSLParameters();
                p.setServerNames(Collections.<SNIServerName>singletonList(new SNIHostName(s.host)));
                ssl.setSSLParameters(p);
            } catch (Exception ignored) {
                // host es una IP: sin SNI
            }
            ssl.startHandshake();
            SSLSession sess = ssl.getSession();

            X509Certificate[] chain = captured[0];
            if (chain == null || chain.length == 0) {
                Certificate[] pc = sess.getPeerCertificates();
                List<X509Certificate> l = new ArrayList<>();
                for (Certificate c : pc) if (c instanceof X509Certificate) l.add((X509Certificate) c);
                chain = l.toArray(new X509Certificate[0]);
            }
            if (chain.length == 0) throw new SSLException("El servidor no envió certificado");

            X509Certificate leaf = chain[0];
            long now = System.currentTimeMillis();
            s.hasCert = true;
            s.notBefore = leaf.getNotBefore().getTime();
            s.notAfter = leaf.getNotAfter().getTime();
            s.daysLeft = (int) Math.floorDiv(s.notAfter - now, DAY);
            s.subject = shortName(leaf.getSubjectX500Principal(), false);
            s.issuer = shortName(leaf.getIssuerX500Principal(), true);
            s.protocol = sess.getProtocol();
            s.error = "";

            // ----- Validación de confianza y de nombre de host -----
            List<String> problems = new ArrayList<>();
            try {
                TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
                tmf.init((KeyStore) null);
                String at = authType[0] != null ? authType[0] : "RSA";
                for (TrustManager tm : tmf.getTrustManagers()) {
                    if (tm instanceof X509TrustManager) {
                        ((X509TrustManager) tm).checkServerTrusted(chain, at);
                        break;
                    }
                }
            } catch (CertificateException e) {
                problems.add("Cadena de confianza no válida: " + msg(e));
            } catch (Exception e) {
                problems.add("No se pudo validar la cadena: " + msg(e));
            }
            try {
                if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(s.host, sess)) {
                    problems.add("El certificado no corresponde al nombre " + s.host);
                }
            } catch (Exception ignored) {
            }

            if (now > s.notAfter) {
                s.status = SiteEntry.EXPIRED;
                s.error = "Venció el " + Fmt.day(s.notAfter);
            } else if (now < s.notBefore) {
                s.status = SiteEntry.INVALID;
                s.error = "Aún no es válido (desde " + Fmt.day(s.notBefore) + ")";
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
            s.details = buildDetails(s, chain, sess, problems);
        } catch (SocketTimeoutException e) {
            fail(s, "Tiempo de espera agotado (" + (timeoutMs / 1000) + " s)");
        } catch (UnknownHostException e) {
            fail(s, "No se pudo resolver el dominio " + s.host);
        } catch (SSLException e) {
            fail(s, "Error TLS: " + msg(e));
        } catch (IOException e) {
            fail(s, "No se pudo conectar: " + msg(e));
        } catch (Exception e) {
            fail(s, "Error: " + msg(e));
        } finally {
            try { if (ssl != null) ssl.close(); } catch (Exception ignored) {}
            try { if (raw != null) raw.close(); } catch (Exception ignored) {}
        }
    }

    private static void fail(SiteEntry s, String message) {
        s.status = SiteEntry.ERROR;
        s.error = message;
        s.details = "Sitio: " + s.displayUrl() + "\nÚltimo intento: " + Fmt.dateTimeSec(s.lastCheck)
                + "\nError: " + message
                + (s.hasCert ? "\n\n(Se conservan los datos del último certificado leído con éxito.)" : "");
    }

    private static String msg(Throwable e) {
        String m = e.getMessage();
        if (m == null || m.isEmpty()) m = e.getClass().getSimpleName();
        return m.length() > 220 ? m.substring(0, 220) + "…" : m;
    }

    private static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < l.size(); i++) {
            if (i > 0) sb.append("; ");
            sb.append(l.get(i));
        }
        return sb.toString();
    }

    private static String buildDetails(SiteEntry s, X509Certificate[] chain, SSLSession sess, List<String> problems) {
        StringBuilder b = new StringBuilder();
        b.append("Sitio: ").append(s.displayUrl()).append('\n');
        b.append("Verificado: ").append(Fmt.dateTimeSec(s.lastCheck)).append('\n');
        b.append("Protocolo: ").append(sess.getProtocol()).append("  Cifrado: ").append(sess.getCipherSuite()).append('\n');
        b.append("Estado: ").append(s.status);
        if (s.hasCert) b.append("  (").append(s.daysLeft).append(" días restantes)");
        b.append('\n');
        for (String p : problems) b.append("⚠ ").append(p).append('\n');
        for (int i = 0; i < chain.length; i++) {
            X509Certificate c = chain[i];
            b.append("\n━━ Certificado ").append(i + 1).append(i == 0 ? " (servidor)" : i == chain.length - 1 ? " (raíz/final)" : " (intermedio)").append(" ━━\n");
            b.append("Sujeto: ").append(c.getSubjectX500Principal().getName(X500Principal.RFC2253)).append('\n');
            b.append("Emisor: ").append(c.getIssuerX500Principal().getName(X500Principal.RFC2253)).append('\n');
            b.append("Serie: ").append(c.getSerialNumber().toString(16).toUpperCase(Locale.ROOT)).append('\n');
            b.append("Válido desde: ").append(Fmt.dateTimeSec(c.getNotBefore().getTime())).append('\n');
            b.append("Válido hasta: ").append(Fmt.dateTimeSec(c.getNotAfter().getTime())).append('\n');
            b.append("Versión: v").append(c.getVersion()).append("  Firma: ").append(c.getSigAlgName()).append('\n');
            b.append("Clave pública: ").append(keyInfo(c.getPublicKey())).append('\n');
            try {
                Collection<List<?>> sans = c.getSubjectAlternativeNames();
                if (sans != null && !sans.isEmpty()) {
                    b.append("Nombres alternativos (SAN):\n");
                    int n = 0;
                    for (List<?> e : sans) {
                        if (e.size() < 2) continue;
                        if (n++ >= 40) { b.append("  … (más)\n"); break; }
                        b.append("  ").append(sanType(e.get(0))).append(": ").append(e.get(1)).append('\n');
                    }
                }
            } catch (Exception ignored) {
            }
            try {
                b.append("SHA-256: ").append(fingerprint(c, "SHA-256")).append('\n');
                b.append("SHA-1: ").append(fingerprint(c, "SHA-1")).append('\n');
            } catch (Exception ignored) {
            }
        }
        return b.toString();
    }

    private static String sanType(Object t) {
        int i = (t instanceof Integer) ? (Integer) t : -1;
        switch (i) {
            case 1: return "email";
            case 2: return "DNS";
            case 6: return "URI";
            case 7: return "IP";
            default: return "tipo " + i;
        }
    }

    private static String keyInfo(PublicKey k) {
        if (k instanceof RSAPublicKey) return "RSA " + ((RSAPublicKey) k).getModulus().bitLength() + " bits";
        if (k instanceof ECPublicKey) {
            return "EC " + ((ECPublicKey) k).getParams().getCurve().getField().getFieldSize() + " bits";
        }
        return k.getAlgorithm();
    }

    private static String fingerprint(X509Certificate c, String alg) throws Exception {
        byte[] d = MessageDigest.getInstance(alg).digest(c.getEncoded());
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < d.length; i++) {
            if (i > 0) sb.append(':');
            sb.append(String.format(Locale.ROOT, "%02X", d[i]));
        }
        return sb.toString();
    }

    /** Devuelve CN (y opcionalmente O) de un nombre X.500, p. ej. "R3 (Let's Encrypt)". */
    public static String shortName(X500Principal p, boolean withOrg) {
        String cn = null, o = null;
        for (String part : splitDn(p.getName(X500Principal.RFC2253))) {
            String up = part.toUpperCase(Locale.ROOT);
            if (up.startsWith("CN=") && cn == null) cn = unescape(part.substring(3));
            else if (up.startsWith("O=") && o == null) o = unescape(part.substring(2));
        }
        if (cn != null && !cn.isEmpty()) {
            return (withOrg && o != null && !o.isEmpty() && !o.equals(cn)) ? cn + " (" + o + ")" : cn;
        }
        if (o != null && !o.isEmpty()) return o;
        return p.getName();
    }

    private static List<String> splitDn(String dn) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean esc = false, quoted = false;
        for (int i = 0; i < dn.length(); i++) {
            char ch = dn.charAt(i);
            if (esc) { cur.append('\\').append(ch); esc = false; continue; }
            if (ch == '\\') { esc = true; continue; }
            if (ch == '"') { quoted = !quoted; cur.append(ch); continue; }
            if (ch == ',' && !quoted) { out.add(cur.toString().trim()); cur.setLength(0); continue; }
            cur.append(ch);
        }
        if (cur.length() > 0) out.add(cur.toString().trim());
        return out;
    }

    private static String unescape(String v) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < v.length(); i++) {
            char ch = v.charAt(i);
            if (ch == '\\' && i + 1 < v.length()) { sb.append(v.charAt(++i)); }
            else if (ch != '"') sb.append(ch);
        }
        return sb.toString();
    }
}
