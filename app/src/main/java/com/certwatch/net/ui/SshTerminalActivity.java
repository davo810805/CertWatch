
package com.certwatch.net.ui;

import android.content.Context;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.widget.EditText;

import androidx.appcompat.app.AppCompatActivity;

import com.jcraft.jsch.ChannelShell;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.Session;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

public class SshTerminalActivity extends AppCompatActivity {

    private EditText terminal;

    private final StringBuilder screen = new StringBuilder();
    private final StringBuilder currentInput = new StringBuilder();

    private volatile Session session;
    private volatile ChannelShell channel;
    private volatile InputStream sshInput;
    private volatile OutputStream sshOutput;

    private volatile boolean connected = false;
    private volatile boolean awaitingPassword = false;
    private boolean rendering = false;

    private String username;
    private String host;
    private int port = 22;

    private Thread readerThread;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
        );

        createTerminal();

        screen.append("CertWatch SSH Terminal\n");
        screen.append("Escribe: ssh usuario@servidor -p 22\n\n");

        renderTerminal();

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

    private void createTerminal() {

        terminal = new EditText(this);

        terminal.setTextColor(Color.rgb(80, 255, 100));
        terminal.setHintTextColor(Color.GRAY);
        terminal.setBackgroundColor(Color.BLACK);

        terminal.setTextSize(14);
        terminal.setTypeface(Typeface.MONOSPACE);

        terminal.setGravity(Gravity.TOP | Gravity.START);
        terminal.setPadding(18, 18, 18, 18);

        terminal.setSingleLine(false);
        terminal.setHorizontallyScrolling(false);

        terminal.setInputType(
                InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                        | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        );

        terminal.setFocusable(true);
        terminal.setFocusableInTouchMode(true);

        setContentView(terminal);

        terminal.addTextChangedListener(new TextWatcher() {

            @Override
            public void beforeTextChanged(
                    CharSequence s,
                    int start,
                    int count,
                    int after
            ) {
            }

            @Override
            public void onTextChanged(
                    CharSequence s,
                    int start,
                    int before,
                    int count
            ) {
                if (rendering) {
                    return;
                }

                int position = Math.min(screen.length(), s.length());

                String typed = s.subSequence(position, s.length()).toString();

                if (typed.length() > currentInput.length()) {

                    String added = typed.substring(currentInput.length());

                    for (int i = 0; i < added.length(); i++) {
                        processCharacter(added.charAt(i));
                    }

                } else if (typed.length() < currentInput.length()) {

                    int removed = currentInput.length() - typed.length();

                    while (removed-- > 0 && currentInput.length() > 0) {
                        currentInput.deleteCharAt(
                                currentInput.length() - 1
                        );

                        if (connected) {
                            sendRemote("\u007f");
                        }
                    }
                }

                renderTerminal();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
    }

    private void processCharacter(char c) {

        if (c == '\n' || c == '\r') {
            executeCurrentLine();
            return;
        }

        if (c == '\b' || c == 127) {

            if (currentInput.length() > 0) {
                currentInput.deleteCharAt(
                        currentInput.length() - 1
                );
            }

            if (connected) {
                sendRemote("\u007f");
            }

            return;
        }

        if (Character.isISOControl(c)) {
            return;
        }

        currentInput.append(c);

        if (connected) {
            sendRemote(String.valueOf(c));
        }
    }

    private void executeCurrentLine() {

        String line = currentInput.toString();
        currentInput.setLength(0);

        if (awaitingPassword) {

            screen.append("\n");
            screen.append("Conectando...\n");

            awaitingPassword = false;

            String password = line;

            connectInBackground(password);

            renderTerminal();
            return;
        }

        if (connected) {
            sendRemote("\r");
            renderTerminal();
            return;
        }

        screen.append(line);
        screen.append("\n");

        processLocalCommand(line.trim());

        renderTerminal();
    }

    private void processLocalCommand(String command) {

        if (command.isEmpty()) {
            return;
        }

        if (command.equalsIgnoreCase("clear")) {
            screen.setLength(0);
            return;
        }

        if (command.equalsIgnoreCase("exit")) {
            disconnect();
            screen.append("Terminal cerrada.\n");
            return;
        }

        if (command.equalsIgnoreCase("help")) {
            screen.append("Comandos disponibles:\n");
            screen.append("ssh usuario@servidor -p 22\n");
            screen.append("clear\n");
            screen.append("exit\n");
            return;
        }

        if (command.startsWith("ssh ")) {
            parseSshCommand(command.substring(4).trim());
            return;
        }

        screen.append("Comando local no reconocido.\n");
        screen.append("Utiliza: ssh usuario@servidor -p 22\n");
    }

    private void parseSshCommand(String arguments) {

        String[] parts = arguments.split("\\s+");

        if (parts.length == 0 || !parts[0].contains("@")) {
            screen.append("Uso: ssh usuario@servidor -p 22\n");
            return;
        }

        String[] userHost = parts[0].split("@", 2);

        if (userHost.length != 2
                || userHost[0].isEmpty()
                || userHost[1].isEmpty()) {

            screen.append("Usuario o servidor incorrecto.\n");
            return;
        }

        username = userHost[0];
        host = userHost[1];
        port = 22;

        for (int i = 1; i < parts.length - 1; i++) {

            if (parts[i].equals("-p")) {

                try {
                    port = Integer.parseInt(parts[i + 1]);

                    if (port < 1 || port > 65535) {
                        throw new NumberFormatException();
                    }

                } catch (NumberFormatException e) {
                    screen.append("Puerto incorrecto.\n");
                    return;
                }
            }
        }

        screen.append(username)
                .append("@")
                .append(host)
                .append("'s password: ");

        awaitingPassword = true;
        renderTerminal();
    }

    private void connectInBackground(String password) {

        new Thread(() -> {

            try {

                JSch jsch = new JSch();

                Session newSession =
                        jsch.getSession(username, host, port);

                Properties config = new Properties();

                // Solo autenticación mediante contraseña.
                // No se incluye publickey en los métodos permitidos.
                config.put(
                        "PreferredAuthentications",
                        "keyboard-interactive,password"
                );

                config.put(
                        "StrictHostKeyChecking",
                        "no"
                );

                newSession.setConfig(config);

                // JSch utiliza esta contraseña también para
                // keyboard-interactive cuando el servidor
                // solicita una contraseña.
                newSession.setPassword(password);

                newSession.connect(15000);

                ChannelShell newChannel =
                        (ChannelShell) newSession.openChannel("shell");

                newChannel.setPty(true);
                newChannel.setPtyType("xterm");

                InputStream input = newChannel.getInputStream();
                OutputStream output = newChannel.getOutputStream();

                newChannel.connect(10000);

                session = newSession;
                channel = newChannel;
                sshInput = input;
                sshOutput = output;

                connected = true;

                runOnUiThread(() -> {
                    screen.append("Conectado correctamente.\n");
                    renderTerminal();
                });

                startReader();

            } catch (Exception e) {

                connected = false;

                runOnUiThread(() -> {
                    screen.append("Error SSH: ");
                    screen.append(
                            e.getMessage() == null
                                    ? "Error de conexión"
                                    : e.getMessage()
                    );
                    screen.append("\n");

                    screen.append(
                            "Comprueba usuario, contraseña y configuración SSH.\n"
                    );

                    renderTerminal();
                });

                disconnect();
            }

        }).start();
    }

    private void startReader() {

        readerThread = new Thread(() -> {

            byte[] buffer = new byte[4096];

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

                    runOnUiThread(() -> {

                        screen.append(received);
                        renderTerminal();

                    });
                }

            } catch (Exception e) {

                if (connected) {
                    runOnUiThread(() -> {
                        screen.append("\nConexión SSH interrumpida.\n");
                        renderTerminal();
                    });
                }

            } finally {
                connected = false;
            }

        });

        readerThread.start();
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

            runOnUiThread(() -> {
                screen.append("\nError enviando datos SSH.\n");
                renderTerminal();
            });
        }
    }

    private void renderTerminal() {

        if (terminal == null) {
            return;
        }

        rendering = true;

        StringBuilder content = new StringBuilder(screen);

        // La contraseña nunca se muestra.
        if (!awaitingPassword) {
            content.append(currentInput);
        }

        terminal.setText(content.toString());

        terminal.setSelection(terminal.length());

        rendering = false;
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
    }

    @Override
    protected void onDestroy() {
        disconnect();
        super.onDestroy();
    }
}
