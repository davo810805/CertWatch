package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;
import com.certwatch.net.core.TlsSocket;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.net.ssl.SSLSocket;

/** Cliente telnet / TCP crudo: prueba si un puerto responde, muestra el banner y envía un texto. */
public class TelnetTool extends NetTool {
    @Override public String id() { return "telnet"; }
    @Override public String title() { return "Telnet"; }
    @Override public String shortDesc() { return "Cliente TCP / banner"; }
    @Override public int iconRes() { return R.drawable.ic_terminal; }

    @Override public String help() {
        return "Abre una conexión TCP, muestra lo que responde el servidor y opcionalmente envía un texto "
                + "(use \\r\\n para saltos de línea; si no los incluye se añade uno). Ejemplo web: GET / HTTP/1.0\\r\\n\\r\\n. "
                + "Con «TLS» sirve para probar puertos cifrados (443, 465, 993…).";
    }

    @Override public List<Field> fields() {
        List<Field> f = new ArrayList<>();
        f.add(Field.text("host", "Host o IP", ""));
        f.add(Field.number("port", "Puerto", "23"));
        f.add(Field.spinner("tls", "Cifrado", "Ninguno", "TLS (validación segura)", "TLS (diagnóstico sin validar certificado)"));
        f.add(Field.text("send", "Texto a enviar (opcional)", ""));
        f.add(Field.number("wait", "Segundos de escucha (1-30)", "4"));
        return f;
    }

    @Override
    public void run(Context ctx, Map<String, String> in, Output out) throws Exception {
        String host = NetUtil.hostOf(get(in, "host"));
        if (host.isEmpty()) throw new IllegalArgumentException("Ingrese un host o IP");
        int port = getInt(in, "port", 23, 1, 65535);
        int wait = getInt(in, "wait", 4, 1, 30);
        String tlsMode = get(in, "tls");
        boolean tls = tlsMode.startsWith("TLS");
        boolean diagnosticTls = tlsMode.contains("diagnóstico");
        String send = get(in, "send");

        out.println("Conectando a " + host + ":" + port + (tls ? " (TLS)" : "") + " …");
        Socket raw = new Socket();
        long t0 = System.nanoTime();
        raw.connect(new InetSocketAddress(host, port), 8000);
        Socket s = raw;
        if (tls) {
            SSLSocket ss = TlsSocket.create(raw, host, port, diagnosticTls);
            ss.startHandshake();
            out.println("TLS establecido: " + ss.getSession().getProtocol() + " · " + ss.getSession().getCipherSuite());
            if (diagnosticTls) out.println("ADVERTENCIA: diagnóstico sin validar certificado ni identidad del servidor.");
            s = ss;
        }
        out.println("Conectado en " + (System.nanoTime() - t0) / 1_000_000L + " ms. (Escuchando " + wait + " s)\n");
        s.setSoTimeout(300);
        try {
            InputStream is = s.getInputStream();
            OutputStream os = s.getOutputStream();
            long end = System.currentTimeMillis() + (send.isEmpty() ? wait : Math.min(2, wait)) * 1000L;
            read(is, os, end, out);
            if (!send.isEmpty() && !out.isCancelled()) {
                String payload = send.replace("\\r", "\r").replace("\\n", "\n").replace("\\t", "\t");
                if (!send.contains("\\n")) payload += "\r\n";
                out.println("\n→ Enviado: " + send);
                os.write(payload.getBytes(StandardCharsets.UTF_8));
                os.flush();
                out.println("← Respuesta:");
                read(is, os, System.currentTimeMillis() + wait * 1000L, out);
            }
        } finally {
            try { s.close(); } catch (Exception ignored) {}
        }
        out.println("\n[Conexión cerrada]");
    }

    /** Lee datos procesando la negociación telnet (IAC): responde WONT/DONT a todas las opciones. */
    private void read(InputStream is, OutputStream os, long end, Output out) throws Exception {
        byte[] buf = new byte[4096];
        StringBuilder sb = new StringBuilder();
        int total = 0;
        while (System.currentTimeMillis() < end && !out.isCancelled() && total < 65536) {
            int n;
            try {
                n = is.read(buf);
            } catch (SocketTimeoutException e) {
                continue;
            }
            if (n < 0) { out.println("(el servidor cerró la conexión)"); break; }
            total += n;
            for (int i = 0; i < n; i++) {
                int b = buf[i] & 255;
                if (b == 255 && i + 1 < n) {
                    int cmd = buf[++i] & 255;
                    if (cmd >= 251 && cmd <= 254 && i + 1 < n) {
                        int opt = buf[++i] & 255;
                        int reply = (cmd == 253) ? 252 : (cmd == 251 ? 254 : -1);
                        if (reply > 0) { os.write(new byte[]{(byte) 255, (byte) reply, (byte) opt}); os.flush(); }
                    } else if (cmd == 250) {
                        while (i + 1 < n && !((buf[i] & 255) == 255 && (buf[i + 1] & 255) == 240)) i++;
                        i++;
                    } else if (cmd == 255) {
                        sb.append('\u00FF');
                    }
                } else if (b == '\r' || b == '\n' || b == '\t' || (b >= 32 && b < 127)) {
                    sb.append((char) b);
                } else if (b >= 128) {
                    sb.append((char) b);
                }
            }
            if (sb.length() > 0) { out.print(sb.toString()); sb.setLength(0); }
        }
    }
}
