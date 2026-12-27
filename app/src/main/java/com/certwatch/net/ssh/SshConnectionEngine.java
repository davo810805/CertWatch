
package com.certwatch.net.ssh;

import net.schmizz.sshj.SSHClient;
import net.schmizz.sshj.connection.channel.direct.PTYMode;
import net.schmizz.sshj.connection.channel.direct.Session;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicBoolean;

public class SshConnectionEngine {

    private SSHClient sshClient;
    private Session session;
    private Session.Shell shell;

    private InputStream inputStream;
    private OutputStream outputStream;

    private final AtomicBoolean connected =
            new AtomicBoolean(false);

    /**
     * Conecta únicamente si la huella SHA-256 coincide
     * exactamente con la huella confiable proporcionada.
     */
    public synchronized void connect(
            String host,
            int port,
            String username,
            String password,
            String expectedFingerprint
    ) throws IOException {

        disconnect();

        if (host == null || host.trim().isEmpty()) {
            throw new IOException("Debes indicar el servidor.");
        }

        if (port < 1 || port > 65535) {
            throw new IOException("Puerto SSH inválido.");
        }

        if (username == null || username.trim().isEmpty()) {
            throw new IOException("Debes indicar el usuario.");
        }

        if (password == null || password.isEmpty()) {
            throw new IOException("Debes indicar la contraseña.");
        }

        if (expectedFingerprint == null) {
            throw new IOException(
                    "Falta verificar la huella digital del servidor."
            );
        }

        final String fingerprint =
                expectedFingerprint.trim();

        // Aceptamos exclusivamente huellas SHA-256.
        if (!fingerprint.matches(
                "^SHA256:[A-Za-z0-9+/]{43}=?$")) {

            throw new IOException(
                    "Formato de huella inválido. "
                    + "Se requiere una huella SHA256."
            );
        }

        SSHClient client = new SSHClient();

        try {

            // Verificación estricta: no se aceptan servidores
            // cuya clave no coincida con esta huella.
            client.addHostKeyVerifier(fingerprint);

            client.connect(host.trim(), port);

            // La autenticación ocurre después de verificar
            // la identidad del servidor.
            client.authPassword(username.trim(), password);

            Session newSession = client.startSession();

            newSession.allocatePTY(
                    "xterm-256color",
                    80,
                    24,
                    0,
                    0,
                    Collections.<PTYMode, Integer>emptyMap()
            );

            Session.Shell newShell =
                    newSession.startShell();

            sshClient = client;
            session = newSession;
            shell = newShell;

            inputStream = newShell.getInputStream();
            outputStream = newShell.getOutputStream();

            connected.set(true);

        } catch (Exception e) {

            connected.set(false);

            try {
                client.disconnect();
            } catch (Exception ignored) {
            }

            if (e instanceof IOException) {
                throw (IOException) e;
            }

            throw new IOException(
                    "No se pudo establecer la conexión SSH: "
                    + safeMessage(e),
                    e
            );
        }
    }

    public boolean isConnected() {

        return connected.get()
                && sshClient != null
                && sshClient.isConnected();
    }

    public InputStream getInputStream() {
        return inputStream;
    }

    public OutputStream getOutputStream() {
        return outputStream;
    }

    public synchronized void resizeTerminal(
            int columns,
            int rows
    ) throws IOException {

        if (!isConnected() || shell == null) {
            return;
        }

        shell.changeWindowDimensions(
                Math.max(1, columns),
                Math.max(1, rows),
                0,
                0
        );
    }

    public synchronized void disconnect() {

        connected.set(false);

        if (shell != null) {
            try {
                shell.close();
            } catch (Exception ignored) {
            }
        }

        if (session != null) {
            try {
                session.close();
            } catch (Exception ignored) {
            }
        }

        if (sshClient != null) {
            try {
                sshClient.disconnect();
            } catch (Exception ignored) {
            }
        }

        closeQuietly(inputStream);
        closeQuietly(outputStream);

        shell = null;
        session = null;
        sshClient = null;

        inputStream = null;
        outputStream = null;
    }

    private void closeQuietly(AutoCloseable resource) {

        if (resource == null) {
            return;
        }

        try {
            resource.close();
        } catch (Exception ignored) {
        }
    }

    private String safeMessage(Exception e) {

        String message = e.getMessage();

        if (message == null || message.trim().isEmpty()) {
            return e.getClass().getSimpleName();
        }

        return message;
    }
}
