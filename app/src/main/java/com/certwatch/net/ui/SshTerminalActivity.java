
package com.certwatch.net.ui;

import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.jcraft.jsch.ChannelShell;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.UserInfo;
import com.jcraft.jsch.UIKeyboardInteractive;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class SshTerminalActivity extends AppCompatActivity {

    private EditText hostField;
    private EditText portField;
    private EditText userField;
    private EditText passwordField;

    private TextView statusText;

    private Button connectButton;
    private Button disconnectButton;

    private LinearLayout formPanel;
    private SshTerminalView terminalView;

    private volatile Session session;
    private volatile Session pendingSession;

    private volatile ChannelShell shellChannel;
    private volatile ChannelShell pendingChannel;

    private volatile OutputStream shellOutput;

    private volatile boolean connecting = false;
    private volatile boolean activityDestroyed = false;

    private volatile int connectionToken = 0;

    private final ExecutorService executor =
            Executors.newCachedThreadPool();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        createInterface();
    }

    private void createInterface() {

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(12), dp(12), dp(12));

        formPanel = new LinearLayout(this);
        formPanel.setOrientation(LinearLayout.VERTICAL);

        TextView title = new TextView(this);
        title.setText("Consola SSH interactiva");
        title.setTextSize(22);
        title.setTextColor(0xFF1565C0);
        title.setPadding(0, 0, 0, dp(8));
        formPanel.addView(title);

        TextView description = new TextView(this);
        description.setText(
                "Conecta con tu servidor y utiliza su terminal Linux directamente."
        );
        description.setTextSize(14);
        formPanel.addView(description);

        hostField = createField(
                formPanel,
                "Servidor o dirección IP",
                "",
                InputType.TYPE_CLASS_TEXT |
                        InputType.TYPE_TEXT_VARIATION_URI
        );

        portField = createField(
                formPanel,
                "Puerto SSH",
                "22",
                InputType.TYPE_CLASS_NUMBER
        );

        userField = createField(
                formPanel,
                "Usuario",
                "",
                InputType.TYPE_CLASS_TEXT
        );

        passwordField = createField(
                formPanel,
                "Contraseña",
                "",
                InputType.TYPE_CLASS_TEXT |
                        InputType.TYPE_TEXT_VARIATION_PASSWORD
        );

        connectButton = createButton(
                formPanel,
                "Conectar por SSH"
        );
        connectButton.setOnClickListener(v -> connect());

        root.addView(
                formPanel,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        statusText = new TextView(this);
        statusText.setText("Estado: desconectado");
        statusText.setTextSize(13);
        statusText.setPadding(0, dp(8), 0, dp(8));
        root.addView(statusText);

        terminalView = new SshTerminalView(this);
        terminalView.setVisibility(View.GONE);

        terminalView.setOnTerminalInputListener(
                this::sendTerminalInput
        );

        terminalView.setOnTerminalSizeChangedListener(
                this::updateTerminalSize
        );

        root.addView(
                terminalView,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        0,
                        1
                )
        );

        disconnectButton = createButton(
                root,
                "Desconectar SSH"
        );

        disconnectButton.setVisibility(View.GONE);
        disconnectButton.setOnClickListener(v -> disconnect());

        setContentView(root);
    }

    private EditText createField(
            LinearLayout parent,
            String hint,
            String value,
            int inputType
    ) {

        EditText field = new EditText(this);
        field.setHint(hint);
        field.setText(value);
        field.setSingleLine(true);
        field.setInputType(inputType);
        field.setTextSize(15);

        parent.addView(
                field,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        return field;
    }

    private Button createButton(
            LinearLayout parent,
            String text
    ) {

        Button button = new Button(this);
        button.setText(text);

        parent.addView(
                button,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        return button;
    }

    private void connect() {

        if (connecting ||
                (session != null && session.isConnected())) {
            return;
        }

        final String host = hostField.getText()
                .toString().trim();

        final String portValue = portField.getText()
                .toString().trim();

        final String username = userField.getText()
                .toString().trim();

        final String password = passwordField.getText()
                .toString();

        if (host.isEmpty()) {
            hostField.setError("Introduce el servidor");
            return;
        }

        if (host.contains(" ") || host.contains("@")) {
            hostField.setError(
                    "Introduce solamente el servidor o IP"
            );
            return;
        }

        if (username.isEmpty()) {
            userField.setError("Introduce el usuario");
            return;
        }

        if (password.isEmpty()) {
            passwordField.setError("Introduce la contraseña");
            return;
        }

        final int port;

        try {
            port = Integer.parseInt(portValue);

            if (port < 1 || port > 65535) {
                throw new NumberFormatException();
            }

        } catch (NumberFormatException e) {
            portField.setError("Puerto inválido");
            return;
        }

        connecting = true;
        final int token = ++connectionToken;

        setConnectingState(true);
        statusText.setText("Estado: conectando...");
        terminalView.setVisibility(View.GONE);

        try {

            executor.execute(() -> {

                Session newSession = null;
                ChannelShell newChannel = null;

                try {

                    JSch jsch = new JSch();

                    // No utilizar identidades o claves privadas.
                    // Esta conexión utilizará los métodos de contraseña.
                    jsch.removeAllIdentity();

                    File knownHosts = new File(
                            getFilesDir(),
                            "ssh_known_hosts"
                    );

                    if (!knownHosts.exists()) {
                        knownHosts.createNewFile();
                    }

                    jsch.setKnownHosts(
                            knownHosts.getAbsolutePath()
                    );

                    newSession = jsch.getSession(
                            username,
                            host,
                            port
                    );

                    pendingSession = newSession;

                    newSession.setPassword(password);

                    newSession.setUserInfo(
                            new SshUserInfo(password)
                    );

                    Properties config = new Properties();

                    // Mantener la verificación de identidad del servidor.
                    config.put(
                            "StrictHostKeyChecking",
                            "ask"
                    );

                    // Permitir contraseña tradicional y
                    // autenticación interactiva por contraseña.
                    config.put(
                            "PreferredAuthentications",
                            "password,keyboard-interactive"
                    );

                    // No intentar autenticación por clave pública.
                    config.put(
                            "PubkeyAuthentication",
                            "no"
                    );

                    newSession.setConfig(config);

                    newSession.setServerAliveInterval(15000);
                    newSession.setServerAliveCountMax(3);

                    newSession.connect(15000);

                    if (activityDestroyed ||
                            token != connectionToken) {
                        newSession.disconnect();
                        return;
                    }

                    // Abrir terminal interactiva real.
                    newChannel = (ChannelShell)
                            newSession.openChannel("shell");

                    pendingChannel = newChannel;

                    newChannel.setPty(true);
                    newChannel.setPtyType("xterm-256color");

                    int columns = Math.max(
                            terminalView.getTerminalColumns(),
                            80
                    );

                    int rows = Math.max(
                            terminalView.getTerminalRows(),
                            24
                    );

                    newChannel.setPtySize(
                            columns,
                            rows,
                            0,
                            0
                    );

                    InputStream input =
                            newChannel.getInputStream();

                    OutputStream output =
                            newChannel.getOutputStream();

                    newChannel.connect(15000);

                    if (activityDestroyed ||
                            token != connectionToken) {

                        newChannel.disconnect();
                        newSession.disconnect();
                        return;
                    }

                    session = newSession;
                    shellChannel = newChannel;
                    shellOutput = output;

                    pendingSession = null;
                    pendingChannel = null;

                    runOnUiThread(() -> {

                        if (activityDestroyed ||
                                token != connectionToken) {
                            return;
                        }

                        connecting = false;

                        formPanel.setVisibility(View.GONE);
                        terminalView.setVisibility(View.VISIBLE);
                        disconnectButton.setVisibility(View.VISIBLE);

                        statusText.setText(
                                "SSH conectado: " + host
                        );

                        terminalView.requestFocus();

                        InputMethodManager imm =
                                (InputMethodManager)
                                        getSystemService(
                                                Context.INPUT_METHOD_SERVICE
                                        );

                        if (imm != null) {
                            imm.showSoftInput(
                                    terminalView,
                                    InputMethodManager.SHOW_IMPLICIT
                            );
                        }
                    });

                    startTerminalReader(
                            input,
                            newChannel,
                            token
                    );

                } catch (Exception e) {

                    if (newChannel != null) {
                        newChannel.disconnect();
                    }

                    if (newSession != null) {
                        newSession.disconnect();
                    }

                    pendingChannel = null;
                    pendingSession = null;

                    final String error = safeMessage(e);

                    if (!activityDestroyed &&
                            token == connectionToken) {

                        runOnUiThread(() -> {

                            if (activityDestroyed ||
                                    token != connectionToken) {
                                return;
                            }

                            connecting = false;
                            setConnectingState(false);

                            statusText.setText(
                                    "Estado: error de conexión"
                            );

                            terminalView.setVisibility(View.GONE);

                            appendStatus(
                                    "ERROR SSH: " + error
                            );
                        });
                    }
                }
            });

        } catch (Exception e) {

            connecting = false;
            setConnectingState(false);

            statusText.setText("Estado: error");

            appendStatus(
                    "No se pudo iniciar la conexión: "
                            + safeMessage(e)
            );
        }
    }

    private void startTerminalReader(
            InputStream input,
            ChannelShell channel,
            int token
    ) {

        executor.execute(() -> {

            byte[] buffer = new byte[4096];

            try {

                int count;

                while (!activityDestroyed &&
                        token == connectionToken &&
                        channel.isConnected()) {

                    count = input.read(buffer);

                    if (count == -1) {
                        break;
                    }

                    if (count > 0) {

                        String received = new String(
                                buffer,
                                0,
                                count,
                                StandardCharsets.UTF_8
                        );

                        terminalView.write(received);
                    }
                }

            } catch (Exception ignored) {
                // La desconexión puede interrumpir la lectura.
            }

            if (!activityDestroyed &&
                    token == connectionToken) {

                runOnUiThread(() ->
                        handleRemoteDisconnect(token)
                );
            }
        });
    }

    private void sendTerminalInput(String text) {

        if (text == null || text.isEmpty()) {
            return;
        }

        final OutputStream output = shellOutput;

        if (output == null) {
            return;
        }

        final int token = connectionToken;

        try {

            executor.execute(() -> {

                try {

                    if (token != connectionToken ||
                            output != shellOutput) {
                        return;
                    }

                    synchronized (output) {

                        output.write(
                                text.getBytes(
                                        StandardCharsets.UTF_8
                                )
                        );

                        output.flush();
                    }

                } catch (Exception e) {

                    if (!activityDestroyed &&
                            token == connectionToken) {

                        runOnUiThread(() ->
                                appendStatus(
                                        "Error enviando datos: "
                                                + safeMessage(e)
                                )
                        );
                    }
                }
            });

        } catch (Exception e) {

            appendStatus(
                    "No se pudo enviar la entrada a SSH."
            );
        }
    }

    private void updateTerminalSize(
            int columns,
            int rows
    ) {

        final ChannelShell channel = shellChannel;

        if (channel == null ||
                !channel.isConnected()) {
            return;
        }

        final int safeColumns = Math.max(1, columns);
        final int safeRows = Math.max(1, rows);

        try {

            executor.execute(() -> {

                if (channel == shellChannel &&
                        channel.isConnected()) {

                    channel.setPtySize(
                            safeColumns,
                            safeRows,
                            0,
                            0
                    );
                }
            });

        } catch (Exception ignored) {
        }
    }

    private void handleRemoteDisconnect(int token) {

        if (activityDestroyed ||
                token != connectionToken) {
            return;
        }

        connectionToken++;

        ChannelShell channel = shellChannel;
        Session current = session;

        shellChannel = null;
        shellOutput = null;
        session = null;

        if (channel != null) {
            channel.disconnect();
        }

        if (current != null) {
            current.disconnect();
        }

        connecting = false;

        terminalView.setVisibility(View.GONE);
        formPanel.setVisibility(View.VISIBLE);
        disconnectButton.setVisibility(View.GONE);

        setConnectingState(false);

        statusText.setText("Estado: conexión cerrada");

        appendStatus(
                "La conexión SSH se ha cerrado."
        );
    }

    private void disconnect() {

        connectionToken++;
        connecting = false;

        ChannelShell currentChannel = shellChannel;
        shellChannel = null;

        ChannelShell waitingChannel = pendingChannel;
        pendingChannel = null;

        OutputStream currentOutput = shellOutput;
        shellOutput = null;

        Session currentSession = session;
        session = null;

        Session waitingSession = pendingSession;
        pendingSession = null;

        if (currentOutput != null) {
            try {
                currentOutput.close();
            } catch (Exception ignored) {
            }
        }

        if (currentChannel != null) {
            currentChannel.disconnect();
        }

        if (waitingChannel != null) {
            waitingChannel.disconnect();
        }

        if (currentSession != null) {
            currentSession.disconnect();
        }

        if (waitingSession != null) {
            waitingSession.disconnect();
        }

        passwordField.setText("");

        terminalView.setVisibility(View.GONE);
        formPanel.setVisibility(View.VISIBLE);
        disconnectButton.setVisibility(View.GONE);

        setConnectingState(false);

        statusText.setText("Estado: desconectado");
    }

    private void setConnectingState(boolean value) {

        connectButton.setEnabled(!value);

        hostField.setEnabled(!value);
        portField.setEnabled(!value);
        userField.setEnabled(!value);
        passwordField.setEnabled(!value);

        if (value) {
            statusText.setText("Estado: conectando...");
        }
    }

    private void appendStatus(String message) {

        if (statusText == null ||
                activityDestroyed) {
            return;
        }

        statusText.setText(message);
    }

    private String safeMessage(Exception e) {

        String message = e.getMessage();

        if (message == null ||
                message.trim().isEmpty()) {
            return e.getClass().getSimpleName();
        }

        return message;
    }

    private int dp(int value) {

        return Math.round(
                value * getResources()
                        .getDisplayMetrics().density
        );
    }

    private class SshUserInfo
            implements UserInfo, UIKeyboardInteractive {

        private final String password;

        SshUserInfo(String password) {
            this.password = password;
        }

        @Override
        public String getPassword() {
            return password;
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
        public String getPassphrase() {
            return null;
        }

        @Override
        public String[] promptKeyboardInteractive(
                String destination,
                String name,
                String instruction,
                String[] prompts,
                boolean[] echo
        ) {

            if (prompts == null ||
                    prompts.length != 1) {
                return null;
            }

            String prompt = prompts[0].toLowerCase();

            // Solo responder automáticamente a una solicitud
            // identificada como contraseña.
            if (prompt.contains("password") ||
                    prompt.contains("contraseña")) {

                return new String[]{password};
            }

            // No enviar la contraseña a solicitudes de OTP,
            // códigos de verificación u otros desafíos.
            return null;
        }

        @Override
        public boolean promptYesNo(String message) {

            final CountDownLatch latch =
                    new CountDownLatch(1);

            final boolean[] accepted = {false};

            runOnUiThread(() -> {

                if (activityDestroyed ||
                        isFinishing() ||
                        isDestroyed()) {
                    latch.countDown();
                    return;
                }

                new AlertDialog.Builder(
                        SshTerminalActivity.this
                )
                        .setTitle(
                                "Verificación del servidor SSH"
                        )
                        .setMessage(
                                message
                                        + "\n\nCompara esta huella "
                                        + "con la proporcionada por "
                                        + "el administrador del servidor."
                                        + "\n\n¿Aceptas esta identidad?"
                        )
                        .setCancelable(false)
                        .setNegativeButton(
                                "Rechazar",
                                (dialog, which) -> {
                                    accepted[0] = false;
                                    latch.countDown();
                                }
                        )
                        .setPositiveButton(
                                "Aceptar huella",
                                (dialog, which) -> {
                                    accepted[0] = true;
                                    latch.countDown();
                                }
                        )
                        .setOnCancelListener(dialog ->
                                latch.countDown()
                        )
                        .show();
            });

            try {

                if (!latch.await(90, TimeUnit.SECONDS)) {
                    return false;
                }

                return accepted[0];

            } catch (InterruptedException e) {

                Thread.currentThread().interrupt();
                return false;
            }
        }

        @Override
        public void showMessage(String message) {

            runOnUiThread(() -> {

                if (!activityDestroyed) {
                    appendStatus(message);
                }
            });
        }
    }

    @Override
    protected void onDestroy() {

        activityDestroyed = true;
        connectionToken++;

        ChannelShell channel = shellChannel;
        shellChannel = null;

        ChannelShell waitingChannel = pendingChannel;
        pendingChannel = null;

        Session current = session;
        session = null;

        Session waiting = pendingSession;
        pendingSession = null;

        shellOutput = null;

        if (channel != null) {
            channel.disconnect();
        }

        if (waitingChannel != null) {
            waitingChannel.disconnect();
        }

        if (current != null) {
            current.disconnect();
        }

        if (waiting != null) {
            waiting.disconnect();
        }

        executor.shutdownNow();

        super.onDestroy();
    }
}
