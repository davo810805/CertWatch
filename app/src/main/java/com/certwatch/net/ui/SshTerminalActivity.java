
package com.certwatch.net.ui;

import android.app.AlertDialog;
import android.graphics.Color;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;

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

    private EditText terminal;
    private ScrollView scrollView;

    private volatile Session session;
    private volatile ChannelShell channel;
    private volatile OutputStream outputStream;

    private volatile boolean connected;
    private volatile boolean connecting;
    private volatile boolean destroyed;

    private boolean updatingScreen;
    private int changeStart;
    private int changeBefore;
    private int changeCount;

    private final StringBuilder pendingCommand = new StringBuilder();

    private final ExecutorService executor =
            Executors.newSingleThreadExecutor();

    private Thread readerThread;

    private static final int GREEN = Color.rgb(80, 220, 120);
    private static final int BLACK = Color.rgb(8, 10, 12);

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        createConsole();
        showLastConnection();
    }

    private void createConsole() {

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BLACK);
        root.setPadding(dp(8), dp(8), dp(8), dp(8));

        setContentView(root);

        scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);

        root.addView(
                scrollView,
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        0,
                        1
                )
        );

        terminal = new EditText(this);
        terminal.setBackgroundColor(Color.TRANSPARENT);
        terminal.setTextColor(GREEN);
        terminal.setHintTextColor(Color.GRAY);
        terminal.setTextSize(14);
        terminal.setGravity(Gravity.TOP | Gravity.START);
        terminal.setTypeface(
                android.graphics.Typeface.MONOSPACE
        );
        terminal.setPadding(dp(4), dp(4), dp(4), dp(12));
        terminal.setSingleLine(false);
        terminal.setHorizontallyScrolling(false);
        terminal.setTextIsSelectable(false);
        terminal.setInputType(
                android.text.InputType.TYPE_CLASS_TEXT
                        | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                        | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        );
        terminal.setImeOptions(
                EditorInfo.IME_FLAG_NO_EXTRACT_UI
                        | EditorInfo.IME_FLAG_NO_ENTER_ACTION
        );

        scrollView.addView(terminal);

        terminal.addTextChangedListener(new TextWatcher() {

            @Override
            public void beforeTextChanged(
                    CharSequence s,
                    int start,
                    int count,
                    int after
            ) {
                if (updatingScreen) {
                    return;
                }

                changeStart = start;
                changeBefore = count;
                changeCount = after;
            }

            @Override
            public void onTextChanged(
                    CharSequence s,
                    int start,
                    int before,
                    int count
            ) {
            }

            @Override
            public void afterTextChanged(Editable editable) {

                if (updatingScreen || destroyed) {
                    return;
                }

                if (changeCount > 0) {

                    int start = Math.min(
                            changeStart,
                            editable.length()
                    );

                    int end = Math.min(
                            start + changeCount,
                            editable.length()
                    );

                    String inserted =
                            editable.subSequence(start, end).toString();

                    restoreScreen();

                    if (connected) {
                        sendRemote(
                                inserted.replace("\n", "\r")
                        );
                    } else {
                        processLocalInput(inserted);
                    }

                } else if (changeBefore > 0) {

                    restoreScreen();

                    if (connected) {
                        sendRemote(repeat("\u007f", changeBefore));
                    } else {
                        deletePendingCharacters(changeBefore);
                    }
                }
            }
        });

        terminal.setOnKeyListener((view, keyCode, event) -> {

            if (event.getAction() != KeyEvent.ACTION_DOWN) {
                return false;
            }

            String sequence = null;

            switch (keyCode) {

                case KeyEvent.KEYCODE_DPAD_UP:
                    sequence = "\u001b[A";
                    break;

                case KeyEvent.KEYCODE_DPAD_DOWN:
                    sequence = "\u001b[B";
                    break;

                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    sequence = "\u001b[C";
                    break;

                case KeyEvent.KEYCODE_DPAD_LEFT:
                    sequence = "\u001b[D";
                    break;

                case KeyEvent.KEYCODE_TAB:
                    sequence = "\t";
                    break;

                case KeyEvent.KEYCODE_ESCAPE:
                    sequence = "\u001b";
                    break;

                case KeyEvent.KEYCODE_MOVE_HOME:
                    sequence = "\u001b[H";
                    break;

                case KeyEvent.KEYCODE_MOVE_END:
                    sequence = "\u001b[F";
                    break;

                case KeyEvent.KEYCODE_FORWARD_DEL:
                    sequence = "\u001b[3~";
                    break;

                case KeyEvent.KEYCODE_C:
                    if (event.isCtrlPressed()) {
                        sequence = "\u0003";
                    }
                    break;

                case KeyEvent.KEYCODE_D:
                    if (event.isCtrlPressed()) {
                        sequence = "\u0004";
                    }
                    break;

                case KeyEvent.KEYCODE_Z:
                    if (event.isCtrlPressed()) {
                        sequence = "\u001a";
                    }
                    break;
            }

            if (sequence != null) {

                if (connected) {
                    sendRemote(sequence);
                }

                return true;
            }

            return false;
        });

        terminal.requestFocus();

        writeLine("CERTWATCH SSH");
        writeLine("Consola directa");
        writeLine("----------------------------------------");
        writeLine("Conecta con:");
        writeLine("ssh usuario@servidor -p 22");
        writeLine("");
    }

    private void showLastConnection() {

        android.content.SharedPreferences prefs =
                getSharedPreferences(PREFS, MODE_PRIVATE);

        String host = prefs.getString("host", "");
        String user = prefs.getString("user", "");
        int port = prefs.getInt("port", 22);

        if (!host.isEmpty() && !user.isEmpty()) {
            writeLine("Último servidor: "
                    + user + "@" + host + " -p " + port);
        }

        terminal.requestFocus();
    }

    private void processLocalInput(String input) {

        if (connecting) {
            return;
        }

        for (int i = 0; i < input.length(); i++) {

            char character = input.charAt(i);

            if (character == '\n' || character == '\r') {

                String command = pendingCommand.toString().trim();
                pendingCommand.setLength(0);

                if (!command.isEmpty()) {
                    processLocalCommand(command);
                }

            } else if (character >= 32 || character == '\t') {

                pendingCommand.append(character);
            }
        }
    }

    private void processLocalCommand(String command) {

        if (command.equalsIgnoreCase("clear")) {
            clearConsole();
            return;
        }

        if (command.equalsIgnoreCase("help")) {
            writeLine("Conexión SSH:");
            writeLine("ssh usuario@servidor -p 22");
            writeLine("");
            return;
        }

        if (command.equalsIgnoreCase("exit")) {
            finish();
            return;
        }

        if (command.startsWith("ssh ")) {
            parseConnectionCommand(command);
            return;
        }

        writeLine("No conectado. Escribe:");
        writeLine("ssh usuario@servidor -p 22");
    }

    private void parseConnectionCommand(String command) {

        String[] parts = command.trim().split("\\s+");

        String userHost = null;
        int port = 22;

        try {

            for (int i = 1; i < parts.length; i++) {

                if ("-p".equals(parts[i])) {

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
                writeLine("Formato: ssh usuario@servidor -p 22");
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
            writeLine("Error: " + errorMessage(e));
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
                .setTitle("Contraseña SSH")
                .setMessage(username + "@" + host)
                .setView(passwordInput)
                .setCancelable(false)
                .setPositiveButton("Conectar", (dialog, which) -> {

                    String password =
                            passwordInput.getText().toString();

                    if (password.isEmpty()) {
                        connecting = false;
                        writeLine("Contraseña vacía.");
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

                // Autenticación mediante contraseña.
                // No se añade ni se carga ninguna identidad SSH.
                config.put("PreferredAuthentications", "password");

                // Acepta la huella del servidor sin mostrar confirmación.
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
                newChannel.setPtyType("xterm", 100, 30, 0, 0);

                InputStream input = newChannel.getInputStream();
                OutputStream stream = newChannel.getOutputStream();

                newChannel.connect(10000);

                session = newSession;
                channel = newChannel;
                outputStream = stream;

                connected = true;
                connecting = false;

                runOnUiThread(() -> {
                    writeLine("");
                    writeLine("Conexión SSH establecida.");
                    writeLine("----------------------------------------");
                    terminal.requestFocus();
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
                            writeLine("\nSesión SSH finalizada.")
                    );
                }
            }

        }, "CertWatch-SSH-Reader");

        readerThread.start();
    }

    private void sendRemote(String data) {

        if (!connected || data == null || data.isEmpty()) {
            return;
        }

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
                            data.getBytes(StandardCharsets.UTF_8)
                    );

                    stream.flush();
                }

            } catch (Exception e) {

                if (!destroyed) {
                    runOnUiThread(() ->
                            writeLine("\nError SSH: " + errorMessage(e))
                    );
                }
            }
        });
    }

    private void deletePendingCharacters(int count) {

        int remove = Math.min(count, pendingCommand.length());

        if (remove > 0) {
            pendingCommand.delete(
                    pendingCommand.length() - remove,
                    pendingCommand.length()
            );
        }
    }

    private void restoreScreen() {

        updatingScreen = true;

        terminal.setText(terminal.getText().toString());
        terminal.setSelection(terminal.length());

        updatingScreen = false;
    }

    private void writeLine(String text) {
        write(text + "\n");
    }

    private void write(String text) {

        if (destroyed || terminal == null) {
            return;
        }

        updatingScreen = true;

        terminal.append(text);
        terminal.setSelection(terminal.length());

        updatingScreen = false;

        scrollView.post(() ->
                scrollView.fullScroll(ScrollView.FOCUS_DOWN)
        );
    }

    private void clearConsole() {

        updatingScreen = true;
        terminal.setText("");
        updatingScreen = false;
    }

    private String repeat(String value, int count) {

        StringBuilder result = new StringBuilder();

        for (int i = 0; i < count; i++) {
            result.append(value);
        }

        return result.toString();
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

    @Override
    public void onBackPressed() {
        disconnect();
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {

        destroyed = true;
        disconnect();

        executor.shutdownNow();

        super.onDestroy();
    }
}
