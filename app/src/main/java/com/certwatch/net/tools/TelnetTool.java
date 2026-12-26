
package com.certwatch.net.tools;

import android.content.Context;

import com.certwatch.net.R;
import com.certwatch.net.ProxySettings;
import com.certwatch.net.core.TlsSocket;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.net.ssl.SSLSocket;

/**
 * Cliente Telnet / TCP.
 *
 * Permite comprobar conexiones, recibir banners y enviar texto.
 * Incluye soporte TLS y negociación básica del protocolo Telnet.
 * Compatible con conexiones directas y proxy SOCKS.
 */
public class TelnetTool extends NetTool {

    private static final int CONNECT_TIMEOUT = 8000;
    private static final int READ_TIMEOUT = 300;
    private static final int MAX_RECEIVED = 65536;
    private static final int MAX_SEND_BYTES = 16384;

    @Override
    public String id() {
        return "telnet";
    }

    @Override
    public String title() {
        return "Telnet";
    }

    @Override
    public String shortDesc() {
        return "Cliente TCP / banner";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_terminal;
    }

    @Override
    public String help() {
        return "Abre una conexión TCP, muestra lo que responde el servidor y "
                + "opcionalmente envía un texto (use \\r\\n para saltos de línea; "
                + "si no los incluye se añade uno). Ejemplo web: "
                + "GET / HTTP/1.0\\r\\n\\r\\n. Con TLS sirve para probar "
                + "puertos cifrados (443, 465, 993…).";
    }

    @Override
    public List<Field> fields() {

        List<Field> fields = new ArrayList<>();

        fields.add(Field.text("host", "Host o IP", ""));
        fields.add(Field.number("port", "Puerto", "23"));

        fields.add(
                Field.spinner(
                        "tls",
                        "Cifrado",
                        "Ninguno",
                        "TLS (validación segura)",
                        "TLS (diagnóstico sin validar certificado)"
                )
        );

        fields.add(
                Field.text(
                        "send",
                        "Texto a enviar (opcional)",
                        ""
                )
        );

        fields.add(
                Field.number(
                        "wait",
                        "Segundos de escucha (1-30)",
                        "4"
                )
        );

        return fields;
    }

    @Override
    public void run(
            Context ctx,
            Map<String, String> in,
            Output out
    ) throws Exception {

        if (out == null) {
            throw new IllegalArgumentException(
                    "Canal de salida no disponible."
            );
        }

        String host = NetUtil.hostOf(get(in, "host"));

        if (host == null || host.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Ingrese un host o IP."
            );
        }

        host = host.trim();

        int port = getInt(in, "port", 23, 1, 65535);
        int wait = getInt(in, "wait", 4, 1, 30);

        String tlsMode = get(in, "tls");

        if (tlsMode == null) {
            tlsMode = "Ninguno";
        }

        boolean tls = tlsMode
                .toUpperCase(Locale.ROOT)
                .startsWith("TLS");

        boolean diagnosticTls = tlsMode
                .toLowerCase(Locale.ROOT)
                .contains("diagnóstico");

        String send = get(in, "send");

        if (send == null) {
            send = "";
        }

        if (isCancelled(out)) {
            return;
        }

        String payload = send
                .replace("\\r", "\r")
                .replace("\\n", "\n")
                .replace("\\t", "\t");

        if (!send.isEmpty() && !send.contains("\\n")) {
            payload += "\r\n";
        }

        byte[] sendBytes = payload.getBytes(
                StandardCharsets.UTF_8
        );

        if (sendBytes.length > MAX_SEND_BYTES) {
            throw new IllegalArgumentException(
                    "El texto a enviar supera el límite de 16 KB."
            );
        }

        out.println(
                "Conectando a "
                        + host
                        + ":" + port
                        + (tls ? " (TLS)" : "")
                        + " …"
        );

        // Obtener el proxy configurado para Redes.
        Proxy proxy = ProxySettings.getProxy(
                ctx,
                ProxySettings.PROFILE_NETWORK,
                "tcp",
                host
        );

        if (proxy == null) {
            proxy = Proxy.NO_PROXY;
        }

        Socket raw;

        boolean usingSocks = false;

        if (proxy.type() == Proxy.Type.DIRECT) {

            raw = new Socket();

            out.println("Conexión directa: sin proxy.");

        } else if (proxy.type() == Proxy.Type.SOCKS) {

            raw = new Socket(proxy);

            usingSocks = true;

            out.println(
                    "Proxy SOCKS activo: "
                            + proxy.address()
            );

        } else {

            throw new IllegalArgumentException(
                    "El proxy HTTP no admite conexiones Telnet TCP "
                            + "directas. Seleccione SOCKS o Sin proxy."
            );
        }

        Socket socket = raw;

        long start = System.nanoTime();

        try {

            if (isCancelled(out)) {
                return;
            }

            // SOCKS permite resolver el host desde el proxy.
            InetSocketAddress destination = usingSocks
                    ? InetSocketAddress.createUnresolved(host, port)
                    : new InetSocketAddress(host, port);

            raw.connect(
                    destination,
                    CONNECT_TIMEOUT
            );

            if (isCancelled(out)) {
                return;
            }

            if (tls) {

                SSLSocket ssl = TlsSocket.create(
                        raw,
                        host,
                        port,
                        diagnosticTls
                );

                socket = ssl;

                ssl.setSoTimeout(READ_TIMEOUT);

                ssl.startHandshake();

                if (isCancelled(out)) {
                    return;
                }

                out.println(
                        "TLS establecido: "
                                + ssl.getSession().getProtocol()
                                + " · "
                                + ssl.getSession().getCipherSuite()
                );

                if (diagnosticTls) {

                    out.println(
                            "ADVERTENCIA: diagnóstico sin validar "
                                    + "certificado ni identidad del servidor."
                    );
                }
            }

            socket.setSoTimeout(READ_TIMEOUT);

            long elapsed =
                    (System.nanoTime() - start) / 1_000_000L;

            out.println(
                    "Conectado en "
                            + elapsed
                            + " ms. (Escuchando "
                            + wait
                            + " s)\n"
            );

            if (isCancelled(out)) {
                return;
            }

            InputStream input = socket.getInputStream();
            OutputStream output = socket.getOutputStream();

            TelnetParser parser = new TelnetParser(
                    output,
                    out
            );

            int initialWait = send.isEmpty()
                    ? wait
                    : Math.min(2, wait);

            long end = System.currentTimeMillis()
                    + initialWait * 1000L;

            read(input, end, out, parser);

            if (!send.isEmpty() && !isCancelled(out)) {

                out.println("\n→ Enviado: " + send);

                output.write(sendBytes);
                output.flush();

                if (!isCancelled(out)) {

                    out.println("← Respuesta:");

                    read(
                            input,
                            System.currentTimeMillis()
                                    + wait * 1000L,
                            out,
                            parser
                    );
                }
            }

        } finally {

            // Cerrar siempre el socket TLS o TCP.
            try {
                socket.close();
            } catch (Exception ignored) {
            }

            // Cerrar también el socket original si se creó TLS.
            if (socket != raw) {
                try {
                    raw.close();
                } catch (Exception ignored) {
                }
            }
        }

        if (!isCancelled(out)) {

            out.println("\n[Conexión cerrada]");

        } else {

            out.println("\n[Conexión cancelada]");
        }
    }

    /**
     * Comprueba cancelación e interrupción.
     */
    private static boolean isCancelled(Output out) {

        return out == null
                || out.isCancelled()
                || Thread.currentThread().isInterrupted();
    }

    /**
     * Lee datos hasta alcanzar el tiempo establecido,
     * recibir el límite máximo o cancelar la operación.
     */
    private void read(
            InputStream input,
            long end,
            Output out,
            TelnetParser parser
    ) throws Exception {

        byte[] buffer = new byte[2048];

        int total = 0;

        while (System.currentTimeMillis() < end
                && !isCancelled(out)
                && total < MAX_RECEIVED) {

            int available = Math.min(
                    buffer.length,
                    MAX_RECEIVED - total
            );

            int length;

            try {

                length = input.read(
                        buffer,
                        0,
                        available
                );

            } catch (SocketTimeoutException e) {

                continue;
            }

            if (isCancelled(out)) {
                break;
            }

            if (length < 0) {

                out.println(
                        "\n(el servidor cerró la conexión)"
                );

                break;
            }

            if (length == 0) {
                continue;
            }

            total += length;

            parser.process(buffer, length);
        }

        parser.flush();

        if (total >= MAX_RECEIVED) {

            out.println(
                    "\n(Límite de recepción alcanzado: 64 KB)"
            );
        }
    }

    /**
     * Procesador de comandos Telnet IAC.
     */
    private static class TelnetParser {

        private static final int DATA = 0;
        private static final int IAC = 1;
        private static final int NEGOTIATION = 2;
        private static final int SUBNEGOTIATION = 3;
        private static final int SUBNEGOTIATION_IAC = 4;

        private int state = DATA;
        private int command;

        private final OutputStream output;
        private final Output result;

        private final ByteArrayOutputStream text =
                new ByteArrayOutputStream();

        TelnetParser(
                OutputStream output,
                Output result
        ) {
            this.output = output;
            this.result = result;
        }

        void process(
                byte[] buffer,
                int length
        ) throws Exception {

            for (int i = 0; i < length; i++) {

                int value = buffer[i] & 0xFF;

                switch (state) {

                    case DATA:

                        if (value == 255) {

                            state = IAC;

                        } else if (value == '\r'
                                || value == '\n'
                                || value == '\t'
                                || value >= 32) {

                            text.write(value);
                        }

                        break;

                    case IAC:

                        if (value == 255) {

                            text.write(255);
                            state = DATA;

                        } else if (value >= 251 && value <= 254) {

                            command = value;
                            state = NEGOTIATION;

                        } else if (value == 250) {

                            state = SUBNEGOTIATION;

                        } else {

                            state = DATA;
                        }

                        break;

                    case NEGOTIATION:

                        respond(command, value);
                        state = DATA;

                        break;

                    case SUBNEGOTIATION:

                        if (value == 255) {
                            state = SUBNEGOTIATION_IAC;
                        }

                        break;

                    case SUBNEGOTIATION_IAC:

                        if (value == 240) {

                            state = DATA;

                        } else if (value != 255) {

                            state = SUBNEGOTIATION;
                        }

                        break;

                    default:

                        state = DATA;

                        break;
                }
            }

            flush();
        }

        /**
         * Rechaza las opciones Telnet solicitadas por el servidor.
         *
         * DO   -> WONT
         * WILL -> DONT
         */
        private void respond(
                int command,
                int option
        ) throws Exception {

            int reply = -1;

            if (command == 253) {

                reply = 252;

            } else if (command == 251) {

                reply = 254;
            }

            if (reply >= 0) {

                output.write(
                        new byte[]{
                                (byte) 255,
                                (byte) reply,
                                (byte) option
                        }
                );

                output.flush();
            }
        }

        void flush() {

            if (text.size() > 0) {

                String decoded = new String(
                        text.toByteArray(),
                        StandardCharsets.UTF_8
                );

                result.print(decoded);

                text.reset();
            }
        }
    }
}
