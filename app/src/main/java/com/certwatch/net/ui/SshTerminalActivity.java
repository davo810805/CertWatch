
package com.certwatch.net.ui;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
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

import com.jcraft.jsch.ChannelShell;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.UserInfo;
import com.jcraft.jsch.UIKeyboardInteractive;

import java.io.ByteArrayOutputStream;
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

    private static final int REQUEST_PRIVATE_KEY = 4102;

    private EditText hostField;
    private EditText portField;
    private EditText userField;
    private EditText passwordField;
    private EditText keyPassphraseField;

    private TextView statusText;
    private TextView keyStatusText;

    private Button connectButton;
    private Button disconnectButton;
    private Button keyButton;

    private LinearLayout formPanel;
    private LinearLayout terminalPanel;
    private LinearLayout root;

    private SshTerminalView terminalView;

    private Uri privateKeyUri;
    private String privateKeyName = "";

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

    // Un solo hilo para conservar el orden de las teclas enviadas.
    private final ExecutorService writerExecutor =
            Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        );

        createInterface();
    }

    private void createInterface() {

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF101010);

        root.setPadding(dp(8), dp(8), dp(8), dp(4));

        // Barra superior.
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(8), dp(5), dp(8), dp(5));
        toolbar.setBackgroundColor(0xFF263238);

        TextView toolbarTitle = new TextView(this);
        toolbarTitle.setText("CERTWATCH  |  SSH");
        toolbarTitle.setTextColor(0xFFFFFFFF);
        toolbarTitle.setTextSize(16);
        toolbarTitle.setTypeface(
                android.graphics.Typeface.DEFAULT_BOLD
        );

        toolbar.addView(
                toolbarTitle,
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1
                )
        );

        disconnectButton = new Button(this);
        disconnectButton.setText("Salir");
        disconnectButton.setVisibility(View.GONE);
        disconnectButton.setOnClickListener(v -> disconnect());

        toolbar.addView(
                disconnectButton,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        root.addView(
                toolbar,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        // Formulario de conexión.
        formPanel = new LinearLayout(this);
        formPanel.setOrientation(LinearLayout.VERTICAL);
        formPanel.setPadding(dp(8), dp(10), dp(8), dp(8));

        TextView title = new TextView(this);
        title.setText("Conexión SSH");
        title.setTextSize(22);
        title.setTextColor(0xFF64B5F6);
        formPanel.addView(title);

        TextView description = new TextView(this);
        description.setText(
                "Conecta con un servidor autorizado mediante contraseña o llave privada."
        );
        description.setTextColor(0xFFCCCCCC);
        description.setTextSize(14);
        description.setPadding(0, dp(5), 0, dp(8));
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
                "Contraseña del servidor (opcional si usas llave)",
                "",
                InputType.TYPE_CLASS_TEXT |
                        InputType.TYPE_TEXT_VARIATION_PASSWORD
        );

        TextView keyTitle = new TextView(this);
        keyTitle.setText("Autenticación mediante llave privada");
        keyTitle.setTextColor(0xFFFFFFFF);
        keyTitle.setTextSize(15);
        keyTitle.setPadding(0, dp(8), 0, dp(3));
        formPanel.addView(keyTitle);

        keyButton = new Button(this);
        keyButton.setText("Seleccionar llave privada");
        keyButton.setOnClickListener(v -> selectPrivateKey());

        formPanel.addView(keyButton);

        keyStatusText = new TextView(this);
        keyStatusText.setText("No hay llave seleccionada");
        keyStatusText.setTextColor(0xFFBDBDBD);
        keyStatusText.setTextSize(12);
        formPanel.addView(keyStatusText);

        keyPassphraseField = createField(
                formPanel,
                "Frase de contraseña de la llave (si tiene)",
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

        // Estado de conexión.
        statusText = new TextView(this);
        statusText.setText("Desconectado");
        statusText.setTextColor(0xFFBDBDBD);
        statusText.setTextSize(12);
        statusText.setPadding(dp(8), dp(5), dp(8), dp(5));

        root.addView(
                statusText,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        // Panel de terminal.
        terminalPanel = new LinearLayout(this);
        terminalPanel.setOrientation(LinearLayout.VERTICAL);
        terminalPanel.setBackgroundColor(0xFF000000);
        terminalPanel.setVisibility(View.GONE);

        terminalView = new SshTerminalView(this);
        terminalView.setVisibility(View.VISIBLE);

        terminalView.setOnTerminalInputListener(
                this::sendTerminalInput
        );

        terminalView.setOnTerminalSizeChangedListener(
                this::updateTerminalSize
        );

        terminalPanel.addView(
                terminalView,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        0,
                        1
                )
        );

        root.addView(
                terminalPanel,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        0,
                        1
                )
        );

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
        field.setTextSize(14);
        field.setTextColor(0xFFFFFFFF);
        field.setHintTextColor(0xFF999999);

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

    private void selectPrivateKey() {

        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("*/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);

        intent.addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION |
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        );

        try {
            startActivityForResult(
                    intent,
                    REQUEST_PRIVATE_KEY
            );
        } catch (Exception e) {
            appendStatus("No se pudo abrir el selector de llaves.");
        }
    }

    @Override
    protected void onActivityResult(
            int requestCode,
            int resultCode,
            Intent data
    ) {

        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode != REQUEST_PRIVATE_KEY ||
                resultCode != RESULT_OK ||
                data == null ||
                data.getData() == null) {
            return;
        }

        privateKeyUri = data.getData();

        try {
            getContentResolver().takePersistableUriPermission(
                    privateKeyUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
            );
        } catch (Exception ignored) {
            // Algunos proveedores no permiten permisos persistentes.
        }

        String path = privateKeyUri.getLastPathSegment();

        privateKeyName = path == null
                ? "Llave seleccionada"
                : path;

        keyStatusText.setText(
                "Llave seleccionada: " + privateKeyName
        );
        keyStatusText.setTextColor(0xFF81C784);
    }

    private byte[] readPrivateKey() throws Exception {

        if (privateKeyUri == null) {
            return null;
        }

        try (InputStream input =
                     getContentResolver().openInputStream(privateKeyUri);
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {

            if (input == null) {
                throw new Exception("No se pudo leer la llave privada.");
            }

            byte[] buffer = new byte[4096];
            int count;

            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);

                if (output.size() > 1024 * 1024) {
                    throw new Exception(
                            "El archivo de llave supera el tamaño permitido."
                    );
                }
            }

            return output.toByteArray();
        }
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

        final String keyPassphrase = keyPassphraseField.getText()
                .toString();

        if (host.isEmpty()) {
            hostField.setError("Introduce el servidor");
            return;
        }

        if (host.contains(" ") || host.contains("@")) {
            hostField.setError("Introduce solamente servidor o IP");
            return;
        }

        if (username.isEmpty()) {
            userField.setError("Introduce el usuario");
            return;
        }

        if (password.isEmpty() && privateKeyUri == null) {
            passwordField.setError(
                    "Introduce una contraseña o selecciona una llave"
            );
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
        statusText.setText("Conectando con " + host + "...");

        try {

            executor.execute(() -> {

                Session newSession = null;
                ChannelShell newChannel = null;

                try {

                    JSch jsch = new JSch();

                    // No cargar identidades externas automáticamente.
                    // Solo se añade la llave que el usuario seleccionó.
                    jsch.removeAllIdentity();

                    if (privateKeyUri != null) {

                        byte[] privateKey = readPrivateKey();

                        byte[] passphrase = keyPassphrase.isEmpty()
                                ? null
                                : keyPassphrase.getBytes(
                                        StandardCharsets.UTF_8
                                );

                        jsch.addIdentity(
                                "certwatch-selected-key",
                                privateKey,
                                null,
                                passphrase
                        );
                    }

                    File knownHosts = new File(
                            getFilesDir(),
                            "ssh_known_hosts"
                    );

                    if (!knownHosts.exists() &&
                            !knownHosts.createNewFile()) {
                        throw new Exception(
                                "No se pudo crear el archivo de huellas SSH."
                        );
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

                    if (!password.isEmpty()) {
                        newSession.setPassword(password);
                    }

                    newSession.setUserInfo(
                            new SshUserInfo(password)
                    );

                    Properties config = new Properties();

                    // Nunca desactivar la comprobación de identidad.
                    config.put(
                            "StrictHostKeyChecking",
                            "ask"
                    );

                    String methods = privateKeyUri != null
                            ? "publickey,password,keyboard-interactive"
                            : "password,keyboard-interactive";

                    config.put(
                            "PreferredAuthentications",
                            methods
                    );

                    // No se deshabilita la autenticación por llave.
                    config.put(
                            "PubkeyAuthentication",
                            "yes"
                    );

                    newSession.setConfig(config);

                    newSession.setServerAliveInterval(15000);
                    newSession.setServerAliveCountMax(3);

                    newSession.connect(20000);

                    if (activityDestroyed ||
                            token != connectionToken) {
                        newSession.disconnect();
                        return;
                    }

                    newChannel = (ChannelShell)
                            newSession.openChannel("shell");

                    pendingChannel = newChannel;

                    newChannel.setPty(true);
                    newChannel.setPtyType("xterm-256color");

                    int columns = Math.max(
                            terminalView.getTerminalColumns(),
                            20
                    );

                    int rows = Math.max(
                            terminalView.getTerminalRows(),
                            5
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
                        terminalPanel.setVisibility(View.VISIBLE);
                        disconnectButton.setVisibility(View.VISIBLE);

                        statusText.setText(
                                "Conectado: " + host + ":" + port
                        );
                        statusText.setTextColor(0xFF81C784);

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

                    String error = safeMessage(e);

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
                                    "Error de conexión SSH"
                            );
                            statusText.setTextColor(0xFFFF8A80);

                            appendStatus("ERROR: " + error);
                        });
                    }
                }
            });

        } catch (Exception e) {

            connecting = false;
            setConnectingState(false);

            appendStatus(
                    "No se pudo iniciar SSH: " + safeMessage(e)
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
                // La lectura puede terminar al desconectarse.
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
        final int token = connectionToken;

        if (output == null) {
            return;
        }

        try {

            writerExecutor.execute(() -> {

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
            appendStatus("No se pudo enviar la entrada SSH.");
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

        terminalPanel.setVisibility(View.GONE);
        formPanel.setVisibility(View.VISIBLE);
        disconnectButton.setVisibility(View.GONE);

        setConnectingState(false);

        statusText.setText("Conexión SSH cerrada");
        statusText.setTextColor(0xFFFFCC80);

        appendStatus("El servidor cerró la conexión.");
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
        keyPassphraseField.setText("");

        terminalPanel.setVisibility(View.GONE);
        formPanel.setVisibility(View.VISIBLE);
        disconnectButton.setVisibility(View.GONE);

        setConnectingState(false);

        statusText.setText("Desconectado");
        statusText.setTextColor(0xFFBDBDBD);
    }

    private void setConnectingState(boolean value) {

        connectButton.setEnabled(!value);
        keyButton.setEnabled(!value);

        hostField.setEnabled(!value);
        portField.setEnabled(!value);
        userField.setEnabled(!value);
        passwordField.setEnabled(!value);
        keyPassphraseField.setEnabled(!value);

        if (value) {
            statusText.setText("Conectando...");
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
            return password != null && !password.isEmpty();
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
                    prompts.length != 1 ||
                    password == null ||
                    password.isEmpty()) {
                return null;
            }

            String prompt = prompts[0].toLowerCase();

            if (prompt.contains("password") ||
                    prompt.contains("contraseña")) {

                return new String[]{password};
            }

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
                        .setTitle("Identidad del servidor SSH")
                        .setMessage(
                                message
                                        + "\n\nCompara la huella "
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
        writerExecutor.shutdownNow();

        super.onDestroy();
    }
}
