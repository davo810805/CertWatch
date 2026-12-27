
package com.certwatch.net.ssh;

import android.util.Base64;

import net.schmizz.sshj.SSHClient;
import net.schmizz.sshj.common.Buffer;
import net.schmizz.sshj.common.KeyType;
import net.schmizz.sshj.connection.channel.direct.PTYMode;
import net.schmizz.sshj.connection.channel.direct.Session;
import net.schmizz.sshj.transport.verification.OpenSSHKnownHosts;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public class SshConnectionEngine {

    public interface HostKeyConfirmation {
        boolean confirm(
                String host,
                int port,
                String fingerprint
        );
    }

    private SSHClient sshClient;
    private Session session;
    private Session.Shell shell;

    private InputStream inputStream;
    private OutputStream outputStream;

    private final AtomicBoolean connected =
            new AtomicBoolean(false);

    public synchronized void connect(
            String host,
            int port,
            String username,
            String password,
            File knownHostsFile,
            HostKeyConfirmation confirmation
    ) throws IOException {

        disconnect();

        if (host == null || host.trim().isEmpty())
            throw new IOException("Servidor no indicado.");

        if (port < 1 || port > 65535)
            throw new IOException("Puerto inválido.");

        if (username == null || username.trim().isEmpty())
            throw new IOException("Usuario no indicado.");

        if (password == null || password.isEmpty())
            throw new IOException("Contraseña no indicada.");

        if (knownHostsFile == null)
            throw new IOException("Archivo known_hosts no indicado.");

        if (!knownHostsFile.exists()
                && !knownHostsFile.createNewFile()) {
            throw new IOException(
                    "No se pudo crear known_hosts."
            );
        }

        if (confirmation == null)
            throw new IOException(
                    "No existe confirmación de identidad."
            );

        SSHClient client = new SSHClient();

        try {

            final OpenSSHKnownHosts knownHosts =
                    new OpenSSHKnownHosts(knownHostsFile);

            OpenSSHKnownHosts verifier =
                    new OpenSSHKnownHosts(knownHostsFile) {

                @Override
                protected boolean hostKeyUnverifiableAction(
                        String hostname,
                        PublicKey key
                ) {

                    try {

                        String fingerprint =
                                sha256Fingerprint(key);

                        // Primera conexión: requiere confirmación.
                        if (!confirmation.confirm(
                                hostname,
                                port,
                                fingerprint
                        )) {
                            return false;
                        }

                        String hostEntry = port == 22
                                ? hostname.toLowerCase()
                                : "[" + hostname.toLowerCase()
                                    + "]:" + port;

                        OpenSSHKnownHosts.HostEntry entry =
                                new OpenSSHKnownHosts.HostEntry(
                                        null,
                                        hostEntry,
                                        KeyType.fromKey(key),
                                        key,
                                        "CertWatch"
                                );

                        synchronized (knownHostsFile) {

                            knownHosts.write(entry);
                            entries().add(entry);
                        }

                        return true;

                    } catch (Exception e) {
                        return false;
                    }
                }

                @Override
                protected boolean hostKeyChangedAction(
                        String hostname,
                        PublicKey key
                ) {
                    // Nunca aceptar automáticamente una
                    // identidad que haya cambiado.
                    return false;
                }
            };

            client.addHostKeyVerifier(verifier);

            client.connect(host.trim(), port);

            // Autenticación después de verificar el servidor.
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
                    "Error SSH: " + safeMessage(e),
                    e
            );
        }
    }

    private String sha256Fingerprint(PublicKey key)
            throws Exception {

        byte[] publicKeyData =
                new Buffer.PlainBuffer()
                        .putPublicKey(key)
                        .getCompactData();

        byte[] digest =
                MessageDigest.getInstance("SHA-256")
                        .digest(publicKeyData);

        return "SHA256:" +
                Base64.encodeToString(
                        digest,
                        Base64.NO_WRAP
                ).replace("=", "");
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

        if (!isConnected() || shell == null)
            return;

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
        if (resource == null)
            return;

        try {
            resource.close();
        } catch (Exception ignored) {
        }
    }

    private String safeMessage(Exception e) {
        String message = e.getMessage();

        return message == null || message.trim().isEmpty()
                ? e.getClass().getSimpleName()
                : message;
    }
}
