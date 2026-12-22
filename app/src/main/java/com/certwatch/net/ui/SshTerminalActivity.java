
package com.certwatch.net.ui;

import android.app.AlertDialog;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.jcraft.jsch.ChannelShell;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.UserInfo;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class SshTerminalActivity extends AppCompatActivity {

    private EditText etHost;
    private EditText etPort;
    private EditText etUsername;
    private EditText etPassword;

    private SshTerminalView terminalView;

    private Button btnConnect;
    private Button btnDisconnect;

    private LinearLayout connectionPanel;
    private LinearLayout terminalPanel;

    private volatile Session session;
    private volatile ChannelShell channel;
    private volatile OutputStream outputStream;

    private volatile boolean connected = false;
    private volatile boolean connecting = false;
    private volatile boolean reading = false;
    private volatile boolean activityDestroyed = false;

    private Thread readerThread;

    private final ExecutorService inputExecutor =
            Executors.newSingleThreadExecutor();

    private static final int BLUE = Color.rgb(11, 95, 165);
    private static final int BACKGROUND = Color.rgb(18, 22, 28);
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

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);

        terminalPanel.addView(
                toolbar,
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(52)
                )
        );

        TextView status = new TextView(this);
        status.setText("Terminal SSH");
        status.setTextColor(WHITE);
        status.setTextSize(15);

        toolbar.addView(
                status,
                new LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        1
                )
        );

        btnDisconnect = createButton("Desconectar", Color.DKGRAY);

        LinearLayout.LayoutParams disconnectParams =
                new LinearLayout.LayoutParams(
                        dp(140),
                        dp(44)
                );

        toolbar.addView(btnDisconnect, disconnectParams);

        btnDisconnect.setOnClickListener(v -> disconnect());

        terminalView = new SshTerminalView(this);

        LinearLayout.LayoutParams terminalParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        0,
                        1
                );

        terminalPanel.addView(terminalView, terminalParams);

        terminalView.setOnTerminalInputListener(
                this::sendTerminalInput
        );

        terminalView.setOnTerminalSizeChangedListener(
                (columns, rows) ->
                        updateRemoteTerminalSize(columns, rows)
        );

        terminalPanel.setVisibility(View.GONE);
    }

    private void updateRemoteTerminalSize(int columns, int rows) {

        ChannelShell current = channel;

        if (!connected
                || current == null
                || !current.isConnected()
                || columns < 1
                || rows < 1) {
            return;
        }

        try {
            current.setPtySize(columns, rows, 0, 0);
        } catch (Exception ignored) {
        }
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

        return button;
    }

    private void connect() {

        if (connecting || connected || activityDestroyed) {
            return;
        }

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

        connecting = true;
        btnConnect.setEnabled(false);

        terminalView.clear();
        terminalView.write("Conectando con " + host + "...\r\n");

        new Thread(() -> {

            Session newSession = null;
            ChannelShell newChannel = null;

            try {

                JSch jsch = new JSch();

                newSession = jsch.getSession(
                        username,
                        host,
                        port
                );

                Properties config = new Properties();

                config.put("StrictHostKeyChecking", "ask");
                config.put("PubkeyAuthentication", "no");
                config.put("PreferredAuthentications", "password");
                config.put("MaxAuthTries", "1");

                newSession.setConfig(config);
                newSession.setPassword(password);
                newSession.setUserInfo(new SshUserInfo(password));

                newSession.connect(15000);

                if (activityDestroyed) {
                    newSession.disconnect();
                    return;
                }

                newChannel = (ChannelShell)
                        newSession.openChannel("shell");

                newChannel.setPty(true);

                newChannel.setPtyType(
                        "xterm-256color",
                        80,
                        24,
                        0,
                        0
                );

                InputStream in = newChannel.getInputStream();
                OutputStream out = newChannel.getOutputStream();

                newChannel.connect(10000);

                if (activityDestroyed) {
                    newChannel.disconnect();
                    newSession.disconnect();
                    return;
                }

                session = newSession;
                channel = newChannel;
                outputStream = out;

                connected = true;
                connecting = false;
                reading = true;

                runOnUiThread(() -> {

                    if (activityDestroyed || isFinishing()) {
                        closeConnection();
                        return;
                    }

                    connectionPanel.setVisibility(View.GONE);
                    terminalPanel.setVisibility(View.VISIBLE);

                    terminalView.requestFocus();

                    terminalView.post(() -> {

                        if (!connected || activityDestroyed) {
                            return;
                        }

                        updateRemoteTerminalSize(
                                terminalView.getTerminalColumns(),
                                terminalView.getTerminalRows()
                        );

                        terminalView.write(
                                "\r\nConexión SSH establecida.\r\n"
                        );
                    });
                });

                startReader(in);

            } catch (Exception e) {

                if (newChannel != null) {
                    try {
                        newChannel.disconnect();
                    } catch (Exception ignored) {
                    }
                }

                if (newSession != null) {
                    try {
                        newSession.disconnect();
                    } catch (Exception ignored) {
                    }
                }

                closeConnection();

                if (!activityDestroyed) {
                    runOnUiThread(() -> {

                        if (!isFinishing() && !isDestroyed()) {

                            btnConnect.setEnabled(true);

                            terminalView.write(
                                    "\r\nError SSH: "
                                            + errorMessage(e)
                                            + "\r\n"
                            );

                            showMessage(
                                    "No se pudo establecer la conexión SSH:\n\n"
                                            + errorMessage(e)
                            );
                        }
                    });
                }
            }

        }, "CertWatch-SSH-Connect").start();
    }

    private void startReader(InputStream input) {

        readerThread = new Thread(() -> {

            char[] buffer = new char[4096];

            try (Reader reader = new InputStreamReader(
                    input,
                    StandardCharsets.UTF_8
            )) {

                int count;

                while (reading && (count = reader.read(buffer)) != -1) {

                    final String output =
                            new String(buffer, 0, count);

                    if (!activityDestroyed) {
                        runOnUiThread(() -> {
                            if (connected && !activityDestroyed) {
                                terminalView.write(output);
                            }
                        });
                    }
                }

            } catch (Exception e) {

                if (reading && !activityDestroyed) {
                    runOnUiThread(() -> {
                        if (!activityDestroyed) {
                            terminalView.write(
                                    "\r\nConexión interrumpida: "
                                            + errorMessage(e)
                                            + "\r\n"
                            );
                        }
                    });
                }

            } finally {

                /*
                 * IMPORTANTE:
                 * Si el servidor termina la sesión, no debemos llamar
                 * a disconnect(), porque ese método oculta la terminal
                 * y devuelve al usuario al formulario de login.
                 *
                 * Cerramos la conexión, pero mantenemos visible
                 * la pantalla de terminal.
                 */

                if (reading && !activityDestroyed) {
                    runOnUiThread(() -> {

                        if (reading
                                && connected
                                && !activityDestroyed
                                && !isFinishing()) {

                            closeConnection();

                            terminalView.write(
                                    "\r\nLa sesión SSH ha terminado.\r\n"
                                            + "La terminal permanece abierta. "
                                            + "Pulsa Desconectar para volver al login.\r\n"
                            );
                        }
                    });
                }
            }

        }, "CertWatch-SSH-Reader");

        readerThread.start();
    }

    private void sendTerminalInput(String text) {

        if (!connected
                || text == null
                || text.isEmpty()
                || activityDestroyed) {
            return;
        }

        try {
            inputExecutor.execute(() -> {

                OutputStream out = outputStream;

                if (!connected || out == null || activityDestroyed) {
                    return;
                }

                try {

                    synchronized (out) {

                        if (!connected || activityDestroyed) {
                            return;
                        }

                        out.write(
                                text.getBytes(StandardCharsets.UTF_8)
                        );

                        out.flush();
                    }

                } catch (Exception e) {

                    if (connected && !activityDestroyed) {
                        runOnUiThread(() -> {
                            if (connected && !activityDestroyed) {
                                terminalView.write(
                                        "\r\nError enviando datos: "
                                                + errorMessage(e)
                                                + "\r\n"
                                );
                            }
                        });
                    }
                }
            });

        } catch (Exception ignored) {
        }
    }

    private void disconnect() {

        closeConnection();

        if (activityDestroyed || isFinishing()) {
            return;
        }

        connectionPanel.setVisibility(View.VISIBLE);
        terminalPanel.setVisibility(View.GONE);

        btnConnect.setEnabled(true);
    }

    private void closeConnection() {

        reading = false;
        connected = false;
        connecting = false;

        ChannelShell currentChannel = channel;
        Session currentSession = session;

        channel = null;
        session = null;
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

    private String errorMessage(Exception e) {

        String message = e.getMessage();

        if (message == null || message.trim().isEmpty()) {
            return e.getClass().getSimpleName();
        }

        return message;
    }

    private void showMessage(String message) {

        if (activityDestroyed || isFinishing() || isDestroyed()) {
            return;
        }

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

        activityDestroyed = true;
        connecting = false;

        closeConnection();

        inputExecutor.shutdownNow();

        super.onDestroy();
    }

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

                if (activityDestroyed || isFinishing() || isDestroyed()) {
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

            runOnUiThread(() -> {
                if (!activityDestroyed
                        && !isFinishing()
                        && !isDestroyed()) {
                    SshTerminalActivity.this.showMessage(message);
                }
            });
        }
    }
}
