
package com.certwatch.net.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.jcraft.jsch.Channel;
import com.jcraft.jsch.ChannelShell;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.UserInfo;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class SshTerminalActivity extends AppCompatActivity {

    private EditText etHost;
    private EditText etPort;
    private EditText etUsername;
    private EditText etPassword;
    private EditText etCommand;

    private TextView tvTerminal;
    private ScrollView terminalScroll;

    private Button btnConnect;
    private Button btnDisconnect;
    private Button btnSend;

    private LinearLayout connectionPanel;
    private LinearLayout terminalPanel;

    private volatile Session session;
    private volatile ChannelShell channel;
    private volatile InputStream inputStream;
    private volatile OutputStream outputStream;

    private volatile boolean connected = false;
    private volatile boolean reading = false;

    private Thread readerThread;

    private static final int BLUE = Color.rgb(11, 95, 165);
    private static final int BACKGROUND = Color.rgb(18, 22, 28);
    private static final int GREEN = Color.rgb(90, 220, 130);
    private static final int WHITE = Color.WHITE;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        createInterface();
    }

    private void createInterface() {

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BACKGROUND);
        root.setPadding(dp(16), dp(12), dp(16), dp(12));

        setContentView(root);

        TextView title = new TextView(this);
        title.setText("Consola SSH");
        title.setTextColor(WHITE);
        title.setTextSize(22);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setPadding(0, dp(8), 0, dp(16));

        root.addView(title);

        createConnectionPanel(root);
        createTerminalPanel(root);
    }

    private void createConnectionPanel(LinearLayout root) {

        connectionPanel = new LinearLayout(this);
        connectionPanel.setOrientation(LinearLayout.VERTICAL);

        root.addView(connectionPanel);

        etHost = createInput(
                connectionPanel,
                "Servidor o dirección IP",
                InputType.TYPE_CLASS_TEXT
        );

        etPort = createInput(
                connectionPanel,
                "Puerto SSH",
                InputType.TYPE_CLASS_NUMBER
        );
        etPort.setText("22");

        etUsername = createInput(
                connectionPanel,
                "Usuario",
                InputType.TYPE_CLASS_TEXT
        );

        etPassword = createInput(
                connectionPanel,
                "Contraseña",
                InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_VARIATION_PASSWORD
        );

        btnConnect = createButton("Conectar", BLUE);
        connectionPanel.addView(btnConnect);

        btnConnect.setOnClickListener(v -> connect());

        btnDisconnect = createButton("Desconectar", Color.DKGRAY);
        connectionPanel.addView(btnDisconnect);

        btnDisconnect.setVisibility(View.GONE);
        btnDisconnect.setOnClickListener(v -> disconnect());
    }

    private void createTerminalPanel(LinearLayout root) {

        terminalPanel = new LinearLayout(this);
        terminalPanel.setOrientation(LinearLayout.VERTICAL);

        LinearLayout.LayoutParams panelParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        0,
                        1
                );

        panelParams.topMargin = dp(12);

        root.addView(terminalPanel, panelParams);

        terminalScroll = new ScrollView(this);
        terminalScroll.setFillViewport(true);
        terminalScroll.setBackgroundColor(Color.BLACK);

        LinearLayout.LayoutParams scrollParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        0,
                        1
                );

        terminalPanel.addView(terminalScroll, scrollParams);

        tvTerminal = new TextView(this);
        tvTerminal.setTextColor(GREEN);
        tvTerminal.setTextSize(13);
        tvTerminal.setPadding(dp(10), dp(10), dp(10), dp(10));
        tvTerminal.setTextIsSelectable(true);
        tvTerminal.setTypeface(
                android.graphics.Typeface.MONOSPACE
        );

        terminalScroll.addView(tvTerminal);

        LinearLayout commandRow = new LinearLayout(this);
        commandRow.setOrientation(LinearLayout.HORIZONTAL);
        commandRow.setGravity(Gravity.CENTER_VERTICAL);

        terminalPanel.addView(commandRow);

        etCommand = new EditText(this);
        etCommand.setSingleLine(true);
        etCommand.setTextColor(WHITE);
        etCommand.setHintTextColor(Color.LTGRAY);
        etCommand.setHint("Escribe un comando...");
        etCommand.setTextSize(14);
        etCommand.setInputType(
                InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        );

        LinearLayout.LayoutParams inputParams =
                new LinearLayout.LayoutParams(0, dp(52), 1);

        commandRow.addView(etCommand, inputParams);

        btnSend = createButton("Enviar", BLUE);

        LinearLayout.LayoutParams sendParams =
                new LinearLayout.LayoutParams(
                        dp(90),
                        dp(48)
                );

        commandRow.addView(btnSend, sendParams);

        btnSend.setOnClickListener(v -> sendCommand());

        terminalPanel.setVisibility(View.GONE);
    }

    private EditText createInput(
            LinearLayout parent,
            String hint,
            int inputType
    ) {

        EditText input = new EditText(this);

        input.setSingleLine(true);
        input.setTextColor(WHITE);
        input.setHintTextColor(Color.LTGRAY);
        input.setHint(hint);
        input.setTextSize(15);
        input.setInputType(inputType);

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(52)
                );

        params.bottomMargin = dp(8);

        parent.addView(input, params);

        return input;
    }

    private Button createButton(String text, int color) {

        Button button = new Button(this);
        button.setText(text);
        button.setTextColor(WHITE);
        button.setBackgroundTintList(
                android.content.res.ColorStateList.valueOf(color)
        );

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(48)
                );

        params.bottomMargin = dp(8);

        button.setLayoutParams(params);

        return button;
    }

    private void connect() {

        final String host = etHost.getText().toString().trim();
        final String username = etUsername.getText().toString().trim();
        final String password = etPassword.getText().toString();

        final int port;

        try {
            port = Integer.parseInt(
                    etPort.getText().toString().trim()
            );
        } catch (Exception e) {
            showMessage("Introduce un puerto SSH válido.");
            return;
        }

        if (host.isEmpty() || username.isEmpty() || password.isEmpty()) {
            showMessage("Completa el servidor, usuario y contraseña.");
            return;
        }

        if (port < 1 || port > 65535) {
            showMessage("El puerto debe estar entre 1 y 65535.");
            return;
        }

        btnConnect.setEnabled(false);
        appendTerminal("Conectando con " + host + "...\n");

        new Thread(() -> {

            try {

                JSch jsch = new JSch();

                Session newSession = jsch.getSession(
                        username,
                        host,
                        port
                );

                newSession.setPassword(password);

                Properties config = new Properties();
                config.put("StrictHostKeyChecking", "ask");
                config.put("PreferredAuthentications", "password,keyboard-interactive");

                newSession.setConfig(config);

                newSession.setUserInfo(
                        new SshUserInfo(password)
                );

                newSession.connect(15000);

                Channel newChannel = newSession.openChannel("shell");

                ChannelShell shell = (ChannelShell) newChannel;

                shell.setPty(true);
                shell.setPtyType("xterm-256color", 120, 40, 0, 0);

                InputStream in = shell.getInputStream();
                OutputStream out = shell.getOutputStream();

                shell.connect(10000);

                session = newSession;
                channel = shell;
                inputStream = in;
                outputStream = out;

                connected = true;
                reading = true;

                runOnUiThread(() -> {

                    connectionPanel.setVisibility(View.GONE);
                    terminalPanel.setVisibility(View.VISIBLE);
                    btnDisconnect.setVisibility(View.VISIBLE);

                    appendTerminal(
                            "\nConexión SSH establecida.\n"
                    );
                });

                startReader();

            } catch (Exception e) {

                closeConnection();

                runOnUiThread(() -> {
                    btnConnect.setEnabled(true);
                    appendTerminal(
                            "\nError SSH: " + e.getMessage() + "\n"
                    );
                });
            }

        }, "CertWatch-SSH-Connect").start();
    }

    private void startReader() {

        readerThread = new Thread(() -> {

            byte[] buffer = new byte[4096];

            try {

                int count;

                while (reading
                        && inputStream != null
                        && (count = inputStream.read(buffer)) != -1) {

                    final String output = new String(
                            buffer,
                            0,
                            count,
                            StandardCharsets.UTF_8
                    );

                    runOnUiThread(() -> appendTerminal(output));
                }

            } catch (Exception e) {

                if (reading) {
                    runOnUiThread(() ->
                            appendTerminal(
                                    "\nConexión interrumpida: "
                                            + e.getMessage() + "\n"
                            )
                    );
                }

            } finally {

                if (reading) {
                    runOnUiThread(() -> {
                        appendTerminal("\nSesión SSH finalizada.\n");
                        disconnect();
                    });
                }
            }

        }, "CertWatch-SSH-Reader");

        readerThread.start();
    }

    private void sendCommand() {

        if (!connected || outputStream == null) {
            return;
        }

        String command = etCommand.getText().toString();

        if (command.trim().isEmpty()) {
            return;
        }

        try {

            outputStream.write(
                    (command + "\n").getBytes(StandardCharsets.UTF_8)
            );

            outputStream.flush();

            etCommand.setText("");

        } catch (Exception e) {

            appendTerminal(
                    "\nError enviando comando: "
                            + e.getMessage() + "\n"
            );
        }
    }

    private void appendTerminal(String text) {

        if (tvTerminal == null) {
            return;
        }

        tvTerminal.append(text);

        terminalScroll.post(() ->
                terminalScroll.fullScroll(View.FOCUS_DOWN)
        );
    }

    private void disconnect() {

        reading = false;
        connected = false;

        closeConnection();

        connectionPanel.setVisibility(View.VISIBLE);
        terminalPanel.setVisibility(View.GONE);

        btnDisconnect.setVisibility(View.GONE);
        btnConnect.setEnabled(true);

        appendTerminal("\nDesconectado.\n");
    }

    private void closeConnection() {

        reading = false;
        connected = false;

        ChannelShell currentChannel = channel;
        Session currentSession = session;

        channel = null;
        session = null;

        inputStream = null;
        outputStream = null;

        if (currentChannel != null) {
            try {
                currentChannel.disconnect();
            } catch (Exception ignored) {
            }
        }

        if (currentSession != null) {
            try {
                currentSession.disconnect();
            } catch (Exception ignored) {
            }
        }
    }

    private void showMessage(String message) {

        new AlertDialog.Builder(this)
                .setMessage(message)
                .setPositiveButton("Aceptar", null)
                .show();
    }

    private int dp(int value) {
        return (int) (
                value * getResources()
                        .getDisplayMetrics().density + 0.5f
        );
    }

    @Override
    protected void onDestroy() {
        closeConnection();
        super.onDestroy();
    }

    /**
     * Gestiona la confirmación de la clave del servidor SSH.
     * La conexión no continúa si el usuario rechaza la clave.
     */
    private class SshUserInfo implements UserInfo {

        private final String password;

        SshUserInfo(String password) {
            this.password = password;
        }

        @Override
        public String getPassphrase() {
            return null;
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
        public boolean promptYesNo(String message) {

            CountDownLatch latch = new CountDownLatch(1);
            AtomicBoolean accepted = new AtomicBoolean(false);

            runOnUiThread(() -> {

                if (isFinishing() || isDestroyed()) {
                    latch.countDown();
                    return;
                }

                new AlertDialog.Builder(SshTerminalActivity.this)
                        .setTitle("Verificación del servidor SSH")
                        .setMessage(message)
                        .setPositiveButton("Aceptar", (dialog, which) ->
                                accepted.set(true)
                        )
                        .setNegativeButton("Rechazar", null)
                        .setOnDismissListener(dialog ->
                                latch.countDown()
                        )
                        .show();
            });

            try {
                if (!latch.await(60, TimeUnit.SECONDS)) {
                    return false;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }

            return accepted.get();
        }

        @Override
        public void showMessage(String message) {
            runOnUiThread(() ->
                    SshTerminalActivity.this.showMessage(message)
            );
        }
    }
}
