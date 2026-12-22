
package com.certwatch.net.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;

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

    private EditText terminal;

    private final StringBuilder output = new StringBuilder();
    private final StringBuilder input = new StringBuilder();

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

    private String savedPassword = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
        );

        createTerminal();

        output.append("CertWatch SSH Terminal\n");
        output.append("----------------------\n");
        output.append("Escribe: ssh usuario@servidor -p 22\n\n");

        render();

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

        terminal.setBackgroundColor(Color.BLACK);
        terminal.setTextColor(Color.rgb(80, 255, 100));
        terminal.setHintTextColor(Color.GRAY);
        terminal.setTextSize(14);
        terminal.setTypeface(Typeface.MONOSPACE);
        terminal.setGravity(Gravity.TOP | Gravity.START);
        terminal.setPadding(18, 18, 18, 18);

        terminal.setInputType(
                InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                        | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        );

        terminal.setSingleLine(false);
        terminal.setFocusable(true);
        terminal.setFocusableInTouchMode(true);

        setContentView(terminal);

        terminal.addTextChangedListener(new TextWatcher() {

            @Override
            public void beforeTextChanged(
                    CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(
                    CharSequence s, int start, int before, int count) {

                if (rendering) {
                    return;
                }

                int position = Math.min(output.length(), s.length());

                String typed = s.subSequence(
                        position, s.length()
                ).toString();

                input.setLength(0);

                for (int i = 0; i < typed.length(); i++) {

                    char c = typed.charAt(i);

                    if (c == '\n' || c == '\r') {
                        executeLine();
                        continue;
                    }

                    if (c == '\b' || c == 127) {
                        if (input.length() > 0) {
                            input.deleteCharAt(input.length() - 1);
                        }
                        continue;
                    }

                    if (!Character.isISOControl(c)) {
                        input.append(c);
                    }
                }

                render();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
    }

    private void executeLine() {

        String line = input.toString();
        input.setLength(0);

        if (awaitingPassword) {

            savedPassword = line;

            output.append("\nConectando...\n");

            awaitingPassword = false;

            render();

            connectInBackground(savedPassword);
            return;
        }

        if (connected) {

            sendRemote(line + "\r");

            render();
            return;
        }

        output.append(line);
        output.append("\n");

        processLocalCommand(line.trim());

        render();
    }

    private void processLocalCommand(String command) {

        if (command.isEmpty()) {
            return;
        }

        if (command.equalsIgnoreCase("clear")) {
            output.setLength(0);
            return;
        }

        if (command.equalsIgnoreCase("exit")) {
            disconnect();
            output.append("Sesión cerrada.\n");
            return;
        }

        if (command.equalsIgnoreCase("help")) {
            output.append("Comandos locales:\n");
            output.append("ssh usuario@servidor -p 22\n");
            output.append("clear\n");
            output.append("exit\n");
            return;
        }

        if (command.startsWith("ssh ")) {
            parseSshCommand(command.substring(4).trim());
            return;
        }

        output.append("Comando no reconocido.\n");
        output.append("Utiliza: ssh usuario@servidor -p 22\n");
    }

    private void parseSshCommand(String arguments) {

        String[] parts = arguments.split("\\s+");

        if (parts.length == 0 || !parts[0].contains("@")) {
            output.append("Uso: ssh usuario@servidor -p 22\n");
            return;
        }

        String[] userHost = parts[0].split("@", 2);

        if (userHost.length != 2
                || userHost[0].isEmpty()
                || userHost[1].isEmpty()) {

            output.append("Usuario o servidor incorrecto.\n");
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
                    output.append("Puerto incorrecto.\n");
                    return;
                }
            }
        }

        output.append(username)
                .append("@")
                .append(host)
                .append("'s password: ");

        awaitingPassword = true;

        render();
    }

    private void connectInBackground(String password) {

        new Thread(() -> {

            Session newSession = null;
            ChannelShell newChannel = null;

            try {

                JSch jsch = new JSch();

                // No se carga ninguna identidad ni llave privada.
                newSession = jsch.getSession(username, host, port);

                Properties config = new Properties();

                // Excluye publickey de los métodos seleccionados.
                config.put(
                        "PreferredAuthentications",
                        "keyboard-interactive,password"
                );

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
                newChannel.setPtyType("xterm");

                InputStream in = newChannel.getInputStream();
                OutputStream out = newChannel.getOutputStream();

                newChannel.connect(10000);

                session = newSession;
                channel = newChannel;
                sshInput = in;
                sshOutput = out;

                connected = true;

                runOnUiThread(() -> {
                    output.append("Conectado correctamente.\n");
                    render();
                });

                startReader();

            } catch (Exception e) {

                if (newChannel != null) {
                    newChannel.disconnect();
                }

                if (newSession != null) {
                    newSession.disconnect();
                }

                connected = false;

                runOnUiThread(() -> {
                    output.append("Error SSH: ");
                    output.append(
                            e.getMessage() == null
                                    ? "Error de conexión"
                                    : e.getMessage()
                    );
                    output.append("\n");
                    render();
                });
            }

        }).start();
    }

    private class PasswordUserInfo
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
            // No se abre ninguna ventana.
        }

        @Override
        public String[] promptKeyboardInteractive(
                String destination,
                String name,
                String instruction,
                String[] prompts,
                boolean[] echo) {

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
                        output.append(received);
                        render();
                    });
                }

            } catch (Exception e) {

                if (connected) {
                    runOnUiThread(() -> {
                        output.append("\nConexión interrumpida.\n");
                        render();
                    });
                }

            } finally {
                connected = false;
            }
        });

        reader.setDaemon(true);
        reader.start();
    }

    private void sendRemote(String command) {

        if (!connected || sshOutput == null) {
            return;
        }

        try {
            synchronized (this) {
                sshOutput.write(
                        command.getBytes(StandardCharsets.UTF_8)
                );
                sshOutput.flush();
            }

        } catch (Exception e) {

            runOnUiThread(() -> {
                output.append("\nError enviando comando SSH.\n");
                render();
            });
        }
    }

    private void render() {

        if (terminal == null) {
            return;
        }

        rendering = true;

        StringBuilder text = new StringBuilder(output);

        // La contraseña nunca se dibuja en pantalla.
        if (!awaitingPassword) {
            text.append(input);
        }

        terminal.setText(text.toString());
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
        savedPassword = "";
    }

    @Override
    protected void onDestroy() {
        disconnect();
        super.onDestroy();
    }
}
