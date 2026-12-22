
package com.certwatch.net.ui;

import android.app.AlertDialog;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.jcraft.jsch.ChannelShell;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.Session;

import java.io.InputStream;
import java.io.OutputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class SshTerminalActivity extends AppCompatActivity {

    private static final String PREFS = "ssh_terminal_prefs";

    private LinearLayout root;
    private TextView output;
    private EditText commandInput;
    private ScrollView scrollView;
    private Button sendButton;
    private Button disconnectButton;

    private volatile Session session;
    private volatile ChannelShell channel;
    private volatile OutputStream outputStream;

    private volatile boolean connected = false;
    private volatile boolean connecting = false;
    private volatile boolean destroyed = false;

    private final ExecutorService executor =
            Executors.newSingleThreadExecutor();

    private Thread readerThread;

    private static final int GREEN = Color.rgb(80, 220, 120);
    private static final int WHITE = Color.WHITE;
    private static final int BLACK = Color.rgb(10, 12, 14);

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        createConsole();
        showLastConnection();
    }

    private void createConsole() {

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BLACK);
        root.setPadding(dp(10), dp(10), dp(10), dp(10));

        setContentView(root);

        TextView title = new TextView(this);
        title.setText("CERTWATCH SSH CONSOLE");
        title.setTextColor(GREEN);
        title.setTextSize(19);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(8), 0, dp(12));
        root.addView(title);

        scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);

        LinearLayout.LayoutParams scrollParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        0,
                        1
                );

        root.addView(scrollView, scrollParams);

        output = new TextView(this);
        output.setTextColor(GREEN);
        output.setTextSize(14);
        output.setTextIsSelectable(true);
        output.setGravity(Gravity.TOP);
        output.setPadding(dp(5), dp(5), dp(5), dp(12));
        output.setTypeface(android.graphics.Typeface.MONOSPACE);

        scrollView.addView(output);

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);

        root.addView(inputRow);

        commandInput = new EditText(this);
        commandInput.setSingleLine(true);
        commandInput.setTextColor(WHITE);
        commandInput.setHintTextColor(Color.GRAY);
        commandInput.setHint("Escribe un comando...");
        commandInput.setTextSize(14);
        commandInput.setInputType(
                android.text.InputType.TYPE_CLASS_TEXT
                        | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        );
        commandInput.setImeOptions(EditorInfo.IME_ACTION_SEND);
        commandInput.setTypeface(android.graphics.Typeface.MONOSPACE);

        LinearLayout.LayoutParams editParams =
                new LinearLayout.LayoutParams(
                        0,
                        dp(52),
                        1
                );

        inputRow.addView(commandInput, editParams);

        sendButton = new Button(this);
        sendButton.setText("Enviar");
        inputRow.addView(sendButton);

        disconnectButton = new Button(this);
        disconnectButton.setText("Salir");
        disconnectButton.setBackgroundTintList(
                android.content.res.ColorStateList.valueOf(
                        Color.rgb(150, 45, 45)
                )
        );
        disconnectButton.setTextColor(WHITE);

        root.addView(disconnectButton);

        sendButton.setOnClickListener(v -> sendCommand());

        commandInput.setOnEditorActionListener(
                (view, actionId, event) -> {

                    if (actionId == EditorInfo.IME_ACTION_SEND
                            || (event != null
                            && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                            && event.getAction() == KeyEvent.ACTION_DOWN)) {

                        sendCommand();
                        return true;
                    }

                    return false;
                }
        );

        disconnectButton.setOnClickListener(v -> {
            disconnect();
            finish();
        });

        writeLine("CertWatch - Consola SSH");
        writeLine("Conexión por contraseña.");
        writeLine("");
        writeLine("Ejemplo de conexión:");
        writeLine("ssh usuario@192.168.1.100 -p 22");
        writeLine("");
        writeLine("Escribe help para ver los comandos.");
        writeLine("----------------------------------------");
    }

    private void showLastConnection() {

        android.content.SharedPreferences prefs =
                getSharedPreferences(PREFS, MODE_PRIVATE);

        String host = prefs.getString("host", "");
        String user = prefs.getString("user", "");
        int port = prefs.getInt("port", 22);

        if (!host.isEmpty() && !user.isEmpty()) {
            writeLine("Último servidor: " + user + "@" + host
                    + " -p " + port);
        }

        commandInput.requestFocus();
    }

    private void sendCommand() {

        String command = commandInput.getText().toString().trim();

        if (command.isEmpty()) {
            return;
        }

        commandInput.setText("");

        if (connecting) {
            writeLine("Espera: conexión en proceso.");
            return;
        }

        if (!connected) {

            if (command.equalsIgnoreCase("help")) {
                writeLine("Comandos disponibles:");
                writeLine("ssh usuario@servidor -p 22");
                writeLine("ssh -p 22 usuario@servidor");
                writeLine("clear");
                writeLine("exit");
                return;
            }

            if (command.equalsIgnoreCase("clear")) {
                output.setText("");
                return;
            }

            if (command.equalsIgnoreCase("exit")) {
                finish();
                return;
            }

            if (command.startsWith("ssh ")) {
                parseConnectionCommand(command);
            } else {
                writeLine("No conectado. Utiliza:");
                writeLine("ssh usuario@servidor -p 22");
            }

            return;
        }

        if (command.equalsIgnoreCase("exit")) {
            disconnect();
            writeLine("Conexión cerrada.");
            return;
        }

        if (command.equalsIgnoreCase("clear")) {
            output.setText("");
            return;
        }

        writeLine("$ " + command);
        sendRemote(command + "\r");
    }

    private void parseConnectionCommand(String command) {

        String[] parts = command.trim().split("\\s+");

        String userHost = null;
        int port = 22;

        try {

            for (int i = 1; i < parts.length; i++) {

                if (parts[i].equals("-p")) {

                    if (i + 1 >= parts.length) {
                        writeLine("Falta el puerto.");
                        return;
                    }

                    port = Integer.parseInt(parts[++i]);

                } else if (parts[i].contains("@")) {

                    userHost = parts[i];
                }
            }

            if (userHost == null) {
                writeLine("Formato incorrecto.");
                writeLine("Ejemplo: ssh usuario@servidor -p 22");
                return;
            }

            if (port < 1 || port > 65535) {
                writeLine("Puerto no válido.");
                return;
            }

            int separator = userHost.indexOf('@');

            String username = userHost.substring(0, separator);
            String host = userHost.substring(separator + 1);

            if (username.isEmpty() || host.isEmpty()) {
                writeLine("Usuario o servidor no válido.");
                return;
            }

            connect(host, username, port);

        } catch (Exception e) {
            writeLine("Error en el comando SSH: " + e.getMessage());
        }
    }

    private void connect(
            String host,
            String username,
            int port
    ) {

        if (connecting || connected || destroyed) {
            return;
        }

        connecting = true;

        writeLine("Conectando con " + host + "...");

        getSharedPreferences(PREFS, MODE_PRIVATE)
                .edit()
                .putString("host", host)
                .putString("user", username)
                .putInt("port", port)
                .apply();

        requestPassword(host, username, port);
    }

    private void requestPassword(
            String host,
            String username,
            int port
    ) {

        EditText passwordInput = new EditText(this);
        passwordInput.setSingleLine(true);
        passwordInput.setHint("Contraseña SSH");
        passwordInput.setInputType(
                android.text.InputType.TYPE_CLASS_TEXT
                        | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        );

        new AlertDialog.Builder(this)
                .setTitle("Autenticación SSH")
                .setMessage("Usuario: " + username
                        + "\nServidor: " + host)
                .setView(passwordInput)
                .setCancelable(false)
                .setPositiveButton("Conectar", (dialog, which) -> {

                    String password =
                            passwordInput.getText().toString();

                    if (password.isEmpty()) {
                        connecting = false;
                        writeLine("La contraseña está vacía.");
                        return;
                    }

                    connectInBackground(
                            host,
                            username,
                            port,
                            password
                    );
                })
                .setNegativeButton("Cancelar", (dialog, which) -> {
                    connecting = false;
                    writeLine("Conexión cancelada.");
                })
                .show();
    }

    private void connectInBackground(
            String host,
            String username,
            int port,
            String password
    ) {

        executor.execute(() -> {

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

                // Solo autenticación mediante contraseña.
                // No se registra ni se carga ninguna llave SSH.
                config.put("PreferredAuthentications", "password");

                // No se solicita autenticación mediante llave pública.
                config.put("PubkeyAuthentication", "no");

                config.put("MaxAuthTries", "1");

                // Configuración de comprobación de la huella del servidor.
                config.put("StrictHostKeyChecking", "no");

                newSession.setConfig(config);
                newSession.setPassword(password);

                newSession.connect(15000);

                if (destroyed) {
                    newSession.disconnect();
                    return;
                }

                newChannel = (ChannelShell)
                        newSession.openChannel("shell");

                newChannel.setPty(true);
                newChannel.setPtyType("xterm", 80, 24, 0, 0);

                InputStream input =
                        newChannel.getInputStream();

                OutputStream stream =
                        newChannel.getOutputStream();

                newChannel.connect(10000);

                session = newSession;
                channel = newChannel;
                outputStream = stream;

                connected = true;
                connecting = false;

                runOnUiThread(() -> {
                    writeLine("Conexión SSH establecida.");
                    writeLine("Escribe tus comandos.");
                    writeLine("----------------------------------------");
                    commandInput.requestFocus();
                });

                startReader(input);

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

                connecting = false;
                connected = false;

                if (!destroyed) {
                    runOnUiThread(() ->
                            writeLine("Error SSH: " + errorMessage(e))
                    );
                }
            }
        });
    }

    private void startReader(InputStream input) {

        readerThread = new Thread(() -> {

            char[] buffer = new char[2048];

            try (Reader reader = new InputStreamReader(
                    input,
                    StandardCharsets.UTF_8
            )) {

                int count;

                while (connected
                        && !destroyed
                        && (count = reader.read(buffer)) != -1) {

                    String received =
                            new String(buffer, 0, count);

                    runOnUiThread(() -> {
                        if (!destroyed) {
                            write(received);
                        }
                    });
                }

            } catch (Exception e) {

                if (!destroyed && connected) {
                    runOnUiThread(() ->
                            writeLine("Error de lectura: "
                                    + errorMessage(e))
                    );
                }

            } finally {

                if (!destroyed && connected) {

                    connected = false;
                    connecting = false;
                    outputStream = null;

                    ChannelShell oldChannel = channel;
                    Session oldSession = session;

                    channel = null;
                    session = null;

                    if (oldChannel != null) {
                        oldChannel.disconnect();
                    }

                    if (oldSession != null) {
                        oldSession.disconnect();
                    }

                    runOnUiThread(() ->
                            writeLine("Sesión SSH finalizada.")
                    );
                }
            }

        }, "CertWatch-SSH-Reader");

        readerThread.start();
    }

    private void sendRemote(String command) {

        executor.execute(() -> {

            OutputStream stream = outputStream;

            if (!connected || stream == null || destroyed) {
                return;
            }

            try {

                synchronized (stream) {

                    if (!connected || destroyed) {
                        return;
                    }

                    stream.write(
                            command.getBytes(StandardCharsets.UTF_8)
                    );

                    stream.flush();
                }

            } catch (Exception e) {

                if (!destroyed) {
                    runOnUiThread(() ->
                            writeLine("Error enviando comando: "
                                    + errorMessage(e))
                    );
                }
            }
        });
    }

    private void disconnect() {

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

    private void writeLine(String text) {
        write(text + "\n");
    }

    private void write(String text) {

        if (destroyed || output == null) {
            return;
        }

        output.append(text);

        scrollView.post(() ->
                scrollView.fullScroll(ScrollView.FOCUS_DOWN)
        );
    }

    private String errorMessage(Exception e) {

        String message = e.getMessage();

        if (message == null || message.trim().isEmpty()) {
            return e.getClass().getSimpleName();
        }

        return message;
    }

    private int dp(int value) {

        return (int) (
                value * getResources()
                        .getDisplayMetrics().density + 0.5f
        );
    }

    @Override
    protected void onDestroy() {

        destroyed = true;
        disconnect();

        executor.shutdownNow();

        super.onDestroy();
    }
}
