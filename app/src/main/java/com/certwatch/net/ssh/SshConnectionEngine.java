
package com.certwatch.net.ssh;

import com.hierynomus.sshj.SSHClient;
import com.hierynomus.sshj.connection.channel.direct.Session;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.atomic.AtomicBoolean;

public class SshConnectionEngine {

    private SSHClient sshClient;
    private Session session;
    private Session.Shell shell;

    private InputStream inputStream;
    private OutputStream outputStream;

    private final AtomicBoolean connected = new AtomicBoolean(false);

    public synchronized void connect(
            String host,
            int port,
            String username,
            String password,
            File knownHostsFile
    ) throws IOException {

        disconnect();

        if (host == null || host.trim().isEmpty()) {
            throw new IOException("Debes indicar el servidor SSH.");
        }

        if (username == null || username.trim().isEmpty()) {
            throw new IOException("Debes indicar el usuario SSH.");
        }

        if (knownHostsFile == null) {
            throw new IOException("No se indicó el archivo de servidores conocidos.");
        }

        File parent = knownHostsFile.getParentFile();

        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("No se pudo crear la carpeta de SSH.");
        }

        if (!knownHostsFile.exists() && !knownHostsFile.createNewFile()) {
            throw new IOException("No se pudo crear el archivo known_hosts.");
        }

        SSHClient client = new SSHClient();

        try {
            client.loadKnownHosts(knownHostsFile);

            client.connect(host.trim(), port);

            if (password == null || password.isEmpty()) {
                throw new IOException("La contraseña está vacía.");
            }

            client.authPassword(username.trim(), password);

            Session newSession = client.startSession();

            newSession.allocatePTY(
                    "xterm-256color",
                    80,
                    24,
                    0,
                    0,
                    new com.hierynomus.sshj.connection.channel.direct.PTYMode[0]
            );

            Session.Shell newShell = newSession.startShell();

            sshClient = client;
            session = newSession;
            shell = newShell;

            inputStream = newShell.getInputStream();
            outputStream = newShell.getOutputStream();

            connected.set(true);

        } catch (Exception e) {
            try {
                client.disconnect();
            } catch (Exception ignored) {
            }

            if (e instanceof IOException) {
                throw (IOException) e;
            }

            throw new IOException("Error al establecer la conexión SSH: "
                    + e.getMessage(), e);
        }
    }

    public boolean isConnected() {
        return connected.get()
                && sshClient != null
                && sshClient.isConnected()
                && sshClient.isAuthenticated();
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
            throw new IOException("No existe una sesión SSH activa.");
        }

        shell.changeWindowDimensions(
                Math.max(columns, 1),
                Math.max(rows, 1),
                0,
                0
        );
    }

    public synchronized void disconnect() {

        connected.set(false);

        try {
            if (shell != null) {
                shell.close();
            }
        } catch (Exception ignored) {
        }

        try {
            if (session != null) {
                session.close();
            }
        } catch (Exception ignored) {
        }

        try {
            if (sshClient != null) {
                sshClient.disconnect();
            }
        } catch (Exception ignored) {
        }

        shell = null;
        session = null;
        sshClient = null;
        inputStream = null;
        outputStream = null;
    }
}
