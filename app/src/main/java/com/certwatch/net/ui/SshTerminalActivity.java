
package com.certwatch.net.ui;

import android.content.Context;
import android.os.Bundle;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;

import androidx.appcompat.app.AppCompatActivity;

import com.jcraft.jsch.ChannelShell;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.UserInfo;
import com.jcraft.jsch.UIKeyboardInteractive;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

public class SshTerminalActivity extends AppCompatActivity {

    private SshTerminalView terminal;

    private final StringBuilder localInput = new StringBuilder();

    private volatile Session session;
    private volatile ChannelShell channel;
    private volatile InputStream sshInput;
    private volatile OutputStream sshOutput;

    private volatile boolean connected = false;
    private volatile boolean awaitingPassword = false;

    private String username;
    private String host;
    private int port = 22;

    private int terminalColumns = 80;
    private int terminalRows = 24;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
        );

        terminal = new SshTerminalView(this);
        setContentView(terminal);

        terminal.setOnTerminalInputListener(this::processInput);

        terminal.setOnTerminalSizeChangedListener((columns, rows) -> {
            terminalColumns = columns;
            terminalRows = rows;

            ChannelShell current = channel;

            if (connected && current != null && current.isConnected()) {
                try {
                    current.setPtySize(
                            columns,
                            rows,
                            columns * 8,
                            rows * 16
                    );
                } catch (Exception ignored) {
                }
            }
        });

        terminal.write("CertWatch SSH Terminal\r\n");
        terminal.write("----------------------\r\n");
        terminal.write("Escribe: ssh usuario@servidor -p 22\r\n\r\n");

        terminal.post(() -> {
            terminal.requestFocus();

            InputMethodManager imm =
                    (InputMethodManager) getSystemService(
                            Context.INPUT_METHOD_SERVICE
                    );

            if (imm != null) {
                imm.showSoftInput(
                        terminal,
                        InputMethodManager.SHOW_IMPLICIT
                );
            }
        });
    }

    private void processInput(String data) {

        if (data == null || data.isEmpty()) {
            return;
        }

        if (connected) {
            sendRemote(data);
            return;
        }

        for (int i = 0; i < data.length(); i++) {

            char c = data.charAt(i);

            if (awaitingPassword) {
                processPasswordCharacter(c);
            } else {
                processLocalCharacter(c);
            }
        }
    }

    private void processLocalCharacter(char c) {

        if (c == '\r' || c == '\n') {
            terminal.write("\r\n");
            executeLocalCommand();
            return;
        }

        if (c == '\b' || c == 127) {

            if (localInput.length() > 0) {
                localInput.deleteCharAt(localInput.length() - 1);
                terminal.write("\b \b");
            }

            return;
        }

        if (Character.isISOControl(c)) {
            return;
        }

        localInput.append(c);
        terminal.write(String.valueOf(c));
    }

    private void processPasswordCharacter(char c) {

        if (c == '\r' || c == '\n') {

            String password = localInput.toString();
            localInput.setLength(0);

            awaitingPassword = false;

            terminal.write("\r\nConectando...\r\n");

            connectInBackground(password);
            return;
        }

        if (c == '\b' || c == 127) {

            if (localInput.length() > 0) {
                localInput.deleteCharAt(localInput.length() - 1);
            }

            return;
        }

        if (!Character.isISOControl(c)) {
            localInput.append(c);
        }
    }

    private void executeLocalCommand() {

        String command = localInput.toString().trim();
        localInput.setLength(0);

        if (command.isEmpty()) {
            return;
        }

        if (command.equalsIgnoreCase("clear")) {
            terminal.clear();
            return;
        }

        if (command.equalsIgnoreCase("exit")) {
            disconnect();
            terminal.write("Sesión cerrada.\r\n");
            return;
        }

        if (command.equalsIgnoreCase("help")) {
            terminal.write("Comandos disponibles:\r\n");
            terminal.write("ssh usuario@servidor -p 22\r\n");
            terminal.write("clear\r\n");
            terminal.write("exit\r\n");
            return;
        }

        if (command.startsWith("ssh ")) {
            parseSshCommand(command.substring(4).trim());
            return;
        }

        terminal.write("Comando no reconocido.\r\n");
        terminal.write("Escribe help para ver los comandos.\r\n");
    }

    private void parseSshCommand(String arguments) {

        String[] parts = arguments.split("\\s+");

        if (parts.length == 0 || !parts[0].contains("@")) {
            terminal.write("Uso: ssh usuario@servidor -p 22\r\n");
            return;
        }

        String[] userHost = parts[0].split("@", 2);

        if (userHost.length != 2
                || userHost[0].isEmpty()
                || userHost[1].isEmpty()) {

            terminal.write("Usuario o servidor incorrecto.\r\n");
            return;
        }

        username = userHost[0];
        host = userHost[1];
        port = 22;

        for (int i = 1; i < parts.length; i++) {

            if (parts[i].equals("-p")) {

                if (i + 1 >= parts.length) {
                    terminal.write("Falta indicar el puerto.\r\n");
                    return;
                }

                try {
                    port = Integer.parseInt(parts[++i]);

                    if (port < 1 || port > 65535) {
                        throw new NumberFormatException();
                    }

                } catch (NumberFormatException e) {
                    terminal.write("Puerto incorrecto.\r\n");
                    return;
                }
            }
        }

        terminal.write(username + "@" + host + "'s password: ");
        awaitingPassword = true;
    }

    private void connectInBackground(String password) {

        new Thread(() -> {

            Session newSession = null;
            ChannelShell newChannel = null;

            try {

                JSch jsch = new JSch();

                // No se cargan identidades ni archivos de autenticación.
                newSession = jsch.getSession(username, host, port);

                Properties config = new Properties();

                // Únicamente contraseña y autenticación interactiva.
                config.put(
                        "PreferredAuthentications",
                        "keyboard-interactive,password"
                );

                // No se comprueba ni almacena la identidad del servidor.
                config.put(
                        "StrictHostKeyChecking",
                        "no"
                );

                newSession.setConfig(config);
                newSession.setPassword(password);
                newSession.setUserInfo(new PasswordUserInfo(password));

                newSession.connect(15000);

                newChannel = (ChannelShell)
                        newSession.openChannel("shell");

                newChannel.setPty(true);
                newChannel.setPtyType("xterm-256color");

                newChannel.setPtySize(
                        terminalColumns,
                        terminalRows,
                        terminalColumns * 8,
                        terminalRows * 16
                );

                InputStream input = newChannel.getInputStream();
                OutputStream output = newChannel.getOutputStream();

                newChannel.connect(10000);

                session = newSession;
                channel = newChannel;
                sshInput = input;
                sshOutput = output;

                connected = true;

                runOnUiThread(() ->
                        terminal.write("\r\nConectado correctamente.\r\n")
                );

                startReader();

            } catch (Exception e) {

                connected = false;

                if (newChannel != null) {
                    newChannel.disconnect();
                }

                if (newSession != null) {
                    newSession.disconnect();
                }

                session = null;
                channel = null;
                sshInput = null;
                sshOutput = null;

                runOnUiThread(() -> {
                    terminal.write("\r\nError SSH: ");
                    terminal.write(
                            e.getMessage() == null
                                    ? "Error de conexión"
                                    : e.getMessage()
                    );
                    terminal.write("\r\n");
                });

            } finally {
                password = null;
            }

        }).start();
    }

    private static class PasswordUserInfo
            implements UserInfo, UIKeyboardInteractive {

        private final String password;

        PasswordUserInfo(String password) {
            this.password = password;
        }

        @Override
        public String getPassword() {
            return password;
        }

        @Override
        public String getPassphrase() {
            return null;
        }

        @Override
        public boolean promptPassword(String message) {
            return true;
        }

        @Override
        public boolean promptPassphrase(String message) {
            return false;
        }

        @Override
        public boolean promptYesNo(String message) {
            return false;
        }

        @Override
        public void showMessage(String message) {
        }

        @Override
        public String[] promptKeyboardInteractive(
                String destination,
                String name,
                String instruction,
                String[] prompts,
                boolean[] echo
        ) {

            if (prompts == null || prompts.length == 0) {
                return null;
            }

            String[] answers = new String[prompts.length];

            for (int i = 0; i < prompts.length; i++) {

                String prompt = prompts[i].toLowerCase();

                if (prompt.contains("password")
                        || prompt.contains("contraseña")) {

                    answers[i] = password;

                } else {
                    return null;
                }
            }

            return answers;
        }
    }

    private void startReader() {

        Thread reader = new Thread(() -> {

            byte[] buffer = new byte[8192];

            try {

                int count;

                while (connected
                        && sshInput != null
                        && (count = sshInput.read(buffer)) != -1) {

                    String received = new String(
                            buffer,
                            0,
                            count,
                            StandardCharsets.UTF_8
                    );

                    runOnUiThread(() -> terminal.write(received));
                }

            } catch (Exception e) {

                if (connected) {
                    runOnUiThread(() ->
                            terminal.write(
                                    "\r\nConexión SSH interrumpida.\r\n"
                            )
                    );
                }

            } finally {
                connected = false;
            }
        });

        reader.setDaemon(true);
        reader.start();
    }

    private void sendRemote(String data) {

        if (!connected || sshOutput == null) {
            return;
        }

        try {

            synchronized (this) {
                sshOutput.write(
                        data.getBytes(StandardCharsets.UTF_8)
                );
                sshOutput.flush();
            }

        } catch (Exception e) {

            runOnUiThread(() ->
                    terminal.write("\r\nError enviando datos SSH.\r\n")
            );
        }
    }

    private void disconnect() {

        connected = false;
        awaitingPassword = false;

        try {
            if (channel != null) {
                channel.disconnect();
            }
        } catch (Exception ignored) {
        }

        try {
            if (session != null) {
                session.disconnect();
            }
        } catch (Exception ignored) {
        }

        channel = null;
        session = null;
        sshInput = null;
        sshOutput = null;

        localInput.setLength(0);
    }

    @Override
    protected void onDestroy() {
        disconnect();
        super.onDestroy();
    }
}
