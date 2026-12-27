
package com.certwatch.net.ui;

import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.certwatch.net.ssh.SshCommandParser;
import com.certwatch.net.ssh.SshConnectionEngine;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class SshTerminalActivity extends AppCompatActivity {

    private SshTerminalView terminalView;
    private TextView statusText;
    private Button disconnectButton;

    private final SshConnectionEngine ssh =
            new SshConnectionEngine();

    private final ExecutorService executor =
            Executors.newCachedThreadPool();

    private final ExecutorService writerExecutor =
            Executors.newSingleThreadExecutor();

    private final StringBuilder commandBuffer =
            new StringBuilder();

    private volatile boolean connected = false;
    private volatile boolean connecting = false;
    private volatile boolean destroyed = false;

    private volatile int connectionToken = 0;

    private volatile OutputStream remoteOutput;

    private boolean ignoreNextLf = false;

    private static final String PROMPT = "certwatch$ ";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        );

        createInterface();

        terminalView.write(
                "CERTWATCH SSH TERMINAL\n"
                + "Consola preparada.\n"
                + "Escribe ssh usuario@servidor para conectar.\n"
                + "Ejemplo: ssh admin@192.168.1.100\n\n"
        );

        showPrompt();
    }

    private void createInterface() {

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF000000);

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(8), dp(3), dp(8), dp(3));
        toolbar.setBackgroundColor(0xFF263238);

        TextView title = new TextView(this);
        title.setText("CERTWATCH | SSH TERMINAL");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(15);
        title.setTypeface(
                android.graphics.Typeface.DEFAULT_BOLD
        );

        toolbar.addView(
                title,
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1
                )
        );

        disconnectButton = new Button(this);
        disconnectButton.setText("Desconectar");
        disconnectButton.setVisibility(View.GONE);
        disconnectButton.setOnClickListener(v -> disconnect());

        toolbar.addView(disconnectButton);

        root.addView(
                toolbar,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        statusText = new TextView(this);
        statusText.setText("Terminal local");
        statusText.setTextColor(0xFFBDBDBD);
        statusText.setTextSize(11);
        statusText.setPadding(dp(8), dp(3), dp(8), dp(3));

        root.addView(
                statusText,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        terminalView = new SshTerminalView(this);
        terminalView.setFocusable(true);
        terminalView.setFocusableInTouchMode(true);

        terminalView.setOnTerminalInputListener(
                this::handleTerminalInput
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

        setContentView(root);
    }

    private void showPrompt() {
        if (!destroyed && !connected && !connecting) {
            terminalView.write(PROMPT);
            commandBuffer.setLength(0);
        }
    }

    private void handleTerminalInput(String text) {

        if (text == null || text.isEmpty() || destroyed) {
            return;
        }

        if (connected) {
            sendRemoteInput(text);
            return;
        }

        if (connecting) {
            return;
        }

        for (int i = 0; i < text.length(); i++) {

            char c = text.charAt(i);

            if (ignoreNextLf) {
                ignoreNextLf = false;

                if (c == '\n') {
                    continue;
                }
            }

            if (c == '\r') {
                ignoreNextLf = true;
                executeLocalCommand();
                continue;
            }

            if (c == '\n') {
                executeLocalCommand();
                continue;
            }

            if (c == '\u007F' || c == '\b') {

                if (commandBuffer.length() > 0) {

                    commandBuffer.deleteCharAt(
                            commandBuffer.length() - 1
                    );

                    terminalView.write("\b \b");
                }

                continue;
            }

            if (c == '\u0003') {
                commandBuffer.setLength(0);
                terminalView.write("^C\n");
                showPrompt();
                continue;
            }

            if (c == '\u001B') {
                // Las secuencias de cursor no son necesarias
                // para editar comandos locales.
                continue;
            }

            if (c >= 32 && c != 127) {

                commandBuffer.append(c);
                terminalView.write(String.valueOf(c));
            }
        }
    }

    private void executeLocalCommand() {

        String command = commandBuffer.toString().trim();

        terminalView.write("\n");

        commandBuffer.setLength(0);

        if (command.isEmpty()) {
            showPrompt();
            return;
        }

        if ("clear".equals(command)) {
            terminalView.clear();
            showPrompt();
            return;
        }

        if ("exit".equals(command)) {
            finish();
            return;
        }

        SshCommandParser.ConnectionCommand parsed =
                SshCommandParser.parse(command);

        if (parsed == null) {

            terminalView.write(
                    "Comando no reconocido.\n"
                    + "Formato: ssh usuario@servidor\n"
                    + "También puedes usar: ssh -p 2222 usuario@servidor\n"
            );

            showPrompt();
            return;
        }

        requestPassword(parsed);
    }

    private void requestPassword(
            SshCommandParser.ConnectionCommand command
    ) {

        EditText passwordInput = new EditText(this);

        passwordInput.setHint("Contraseña SSH");
        passwordInput.setSingleLine(true);
        passwordInput.setInputType(
                InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_VARIATION_PASSWORD
        );

        new AlertDialog.Builder(this)
                .setTitle("Autenticación SSH")
                .setMessage(
                        "Servidor: " + command.host
                                + "\nPuerto: " + command.port
                                + "\nUsuario: " + command.username
                )
                .setView(passwordInput)
                .setCancelable(false)
                .setNegativeButton("Cancelar", (dialog, which) -> {
                    terminalView.write(
                            "Conexión cancelada.\n"
                    );
                    showPrompt();
                })
                .setPositiveButton("Conectar", (dialog, which) -> {

                    String password =
                            passwordInput.getText().toString();

                    if (password.isEmpty()) {
                        terminalView.write(
                                "Debes introducir la contraseña.\n"
                        );
                        showPrompt();
                        return;
                    }

                    startConnection(command, password);
                })
                .show();

        passwordInput.requestFocus();

        passwordInput.postDelayed(() -> {

            InputMethodManager imm =
                    (InputMethodManager)
                            getSystemService(
                                    Context.INPUT_METHOD_SERVICE
                            );

            if (imm != null) {
                imm.showSoftInput(
                        passwordInput,
                        InputMethodManager.SHOW_IMPLICIT
                );
            }

        }, 250);
    }

    private void startConnection(
            SshCommandParser.ConnectionCommand command,
            String password
    ) {

        if (connecting || connected) {
            return;
        }

        connecting = true;

        final int token = ++connectionToken;

        statusText.setText(
                "Conectando a " + command.host + "..."
        );

        terminalView.write(
                "Conectando a "
                        + command.host
                        + ":"
                        + command.port
                        + "...\n"
        );

        File knownHosts = new File(
                getFilesDir(),
                "ssh_known_hosts"
        );

        executor.execute(() -> {

            try {

                ssh.connect(
                        command.host,
                        command.port,
                        command.username,
                        password,
                        knownHosts,
                        (host, port, fingerprint) ->
                                confirmHostKey(
                                        host,
                                        port,
                                        fingerprint
                                )
                );

                if (destroyed || token != connectionToken) {
                    ssh.disconnect();
                    return;
                }

                connected = true;
                connecting = false;

                remoteOutput = ssh.getOutputStream();

                runOnUiThread(() -> {

                    if (destroyed ||
                            token != connectionToken) {
                        return;
                    }

                    statusText.setText(
                            "Conectado: "
                                    + command.host
                    );

                    statusText.setTextColor(0xFF81C784);

                    disconnectButton.setVisibility(
                            View.VISIBLE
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

                startReader(token);

            } catch (Exception e) {

                ssh.disconnect();

                connected = false;
                connecting = false;
                remoteOutput = null;

                if (!destroyed &&
                        token == connectionToken) {

                    runOnUiThread(() -> {

                        if (destroyed) {
                            return;
                        }

                        statusText.setText(
                                "Error de conexión"
                        );

                        statusText.setTextColor(0xFFFF8A80);

                        terminalView.write(
                                "ERROR: "
                                        + safeMessage(e)
                                        + "\n"
                        );

                        showPrompt();
                    });
                }
            }
        });
    }

    private boolean confirmHostKey(
            String host,
            int port,
            String fingerprint
    ) {

        CountDownLatch latch = new CountDownLatch(1);

        final boolean[] accepted = {false};

        runOnUiThread(() -> {

            if (destroyed ||
                    isFinishing() ||
                    isDestroyed()) {

                latch.countDown();
                return;
            }

            new AlertDialog.Builder(this)
                    .setTitle("Servidor SSH desconocido")
                    .setMessage(
                            "Servidor: " + host
                                    + "\nPuerto: " + port
                                    + "\n\nHuella SHA-256:\n"
                                    + fingerprint
                                    + "\n\nComprueba esta huella "
                                    + "con el administrador del servidor "
                                    + "antes de registrarla."
                                    + "\n\nSi no puedes verificarla, "
                                    + "rechaza la conexión."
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
                            "Registrar huella",
                            (dialog, which) -> {
                                accepted[0] = true;
                                latch.countDown();
                            }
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

    private void startReader(int token) {

        executor.execute(() -> {

            InputStream input = ssh.getInputStream();

            byte[] buffer = new byte[4096];

            try {

                int count;

                while (!destroyed &&
                        token == connectionToken &&
                        connected &&
                        input != null) {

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
                // La lectura termina al cerrar la sesión.
            }

            if (!destroyed &&
                    token == connectionToken) {

                runOnUiThread(() ->
                        handleRemoteDisconnect(token)
                );
            }
        });
    }

    private void sendRemoteInput(String text) {

        final OutputStream output = remoteOutput;
        final int token = connectionToken;

        if (output == null) {
            return;
        }

        try {

            writerExecutor.execute(() -> {

                try {

                    if (destroyed ||
                            token != connectionToken ||
                            output != remoteOutput) {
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

                    if (!destroyed &&
                            token == connectionToken) {

                        runOnUiThread(() ->
                                terminalView.write(
                                        "\nError de escritura SSH.\n"
                                )
                        );
                    }
                }
            });

        } catch (Exception ignored) {
        }
    }

    private void updateTerminalSize(
            int columns,
            int rows
    ) {

        if (!connected) {
            return;
        }

        executor.execute(() -> {

            try {

                if (connected) {
                    ssh.resizeTerminal(columns, rows);
                }

            } catch (Exception ignored) {
            }
        });
    }

    private void handleRemoteDisconnect(int token) {

        if (destroyed ||
                token != connectionToken) {
            return;
        }

        connectionToken++;

        connected = false;
        connecting = false;

        remoteOutput = null;

        ssh.disconnect();

        disconnectButton.setVisibility(View.GONE);

        statusText.setText("Sesión SSH cerrada");
        statusText.setTextColor(0xFFFFCC80);

        terminalView.write(
                "\nConexión SSH cerrada.\n"
        );

        showPrompt();
    }

    private void disconnect() {

        connectionToken++;

        connected = false;
        connecting = false;

        remoteOutput = null;

        ssh.disconnect();

        disconnectButton.setVisibility(View.GONE);

        statusText.setText("Terminal local");
        statusText.setTextColor(0xFFBDBDBD);

        terminalView.write(
                "\nSesión desconectada.\n"
        );

        showPrompt();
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

    @Override
    protected void onDestroy() {

        destroyed = true;

        connectionToken++;

        connected = false;
        connecting = false;

        remoteOutput = null;

        ssh.disconnect();

        executor.shutdownNow();
        writerExecutor.shutdownNow();

        super.onDestroy();
    }
}
