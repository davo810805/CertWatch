
package com.certwatch.net.ui;

import android.os.Bundle;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.jcraft.jsch.ChannelExec;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.UserInfo;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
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
    private EditText commandField;

    private TextView statusText;
    private TextView outputText;

    private Button connectButton;
    private Button disconnectButton;
    private Button executeButton;

    private volatile Session session;
    private volatile Session pendingSession;

    private volatile boolean connecting = false;
    private volatile boolean activityDestroyed = false;

    private final ExecutorService executor =
            Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        createInterface();
    }

    private void createInterface() {

        ScrollView scroll = new ScrollView(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(16), dp(16), dp(20));

        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("Consola SSH");
        title.setTextSize(23);
        title.setTextColor(0xFF1565C0);
        title.setPadding(0, 0, 0, dp(12));
        root.addView(title);

        TextView description = new TextView(this);
        description.setText(
                "Conexión SSH directa a servidores remotos."
        );
        description.setTextSize(14);
        root.addView(description);

        hostField = createField(
                root,
                "Servidor o dirección IP",
                "",
                InputType.TYPE_CLASS_TEXT |
                        InputType.TYPE_TEXT_VARIATION_URI
        );

        portField = createField(
                root,
                "Puerto SSH",
                "22",
                InputType.TYPE_CLASS_NUMBER
        );

        userField = createField(
                root,
                "Usuario",
                "",
                InputType.TYPE_CLASS_TEXT
        );

        passwordField = createField(
                root,
                "Contraseña",
                "",
                InputType.TYPE_CLASS_TEXT |
                        InputType.TYPE_TEXT_VARIATION_PASSWORD
        );

        statusText = new TextView(this);
        statusText.setText("Estado: desconectado");
        statusText.setTextSize(14);
        statusText.setPadding(0, dp(12), 0, dp(12));
        root.addView(statusText);

        connectButton = createButton(
                root,
                "Conectar por SSH"
        );
        connectButton.setOnClickListener(v -> connect());

        disconnectButton = createButton(
                root,
                "Desconectar"
        );
        disconnectButton.setEnabled(false);
        disconnectButton.setOnClickListener(v -> disconnect());

        TextView commandTitle = new TextView(this);
        commandTitle.setText("Comandos remotos");
        commandTitle.setTextSize(18);
        commandTitle.setPadding(0, dp(20), 0, dp(8));
        root.addView(commandTitle);

        commandField = createField(
                root,
                "Escribe un comando Linux",
                "uname -a",
                InputType.TYPE_CLASS_TEXT |
                        InputType.TYPE_TEXT_FLAG_MULTI_LINE
        );

        executeButton = createButton(
                root,
                "Ejecutar comando"
        );
        executeButton.setEnabled(false);
        executeButton.setOnClickListener(v -> executeCommand());

        TextView outputTitle = new TextView(this);
        outputTitle.setText("Salida de la consola");
        outputTitle.setTextSize(18);
        outputTitle.setPadding(0, dp(20), 0, dp(8));
        root.addView(outputTitle);

        outputText = new TextView(this);
        outputText.setText("Esperando conexión...");
        outputText.setTextSize(13);
        outputText.setTextColor(0xFF00D084);
        outputText.setTextIsSelectable(true);
        outputText.setPadding(dp(12), dp(12), dp(12), dp(12));
        outputText.setBackgroundColor(0xFF18212B);

        root.addView(outputText, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(220)
        ));

        setContentView(scroll);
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
        field.setSingleLine(false);
        field.setInputType(inputType);
        field.setTextSize(15);

        parent.addView(field, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        return field;
    }

    private Button createButton(
            LinearLayout parent,
            String text
    ) {

        Button button = new Button(this);
        button.setText(text);

        parent.addView(button, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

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
        setConnectingState(true);

        appendOutput("Iniciando conexión SSH...\n");

        try {
            executor.execute(() -> {

                Session newSession = null;

                try {

                    JSch jsch = new JSch();

                    File knownHosts = new File(
                            getFilesDir(),
                            "ssh_known_hosts"
                    );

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

                    // Verificar siempre la identidad del servidor.
                    config.put(
                            "StrictHostKeyChecking",
                            "ask"
                    );

                    config.put(
                            "PreferredAuthentications",
                            "password"
                    );

                    newSession.setConfig(config);

                    newSession.setServerAliveInterval(15000);
                    newSession.setServerAliveCountMax(3);

                    newSession.connect(15000);

                    if (activityDestroyed) {
                        newSession.disconnect();
                        return;
                    }

                    session = newSession;
                    pendingSession = null;

                    runOnUiThread(() -> {

                        if (activityDestroyed) {
                            return;
                        }

                        connecting = false;
                        setConnectingState(false);

                        connectButton.setEnabled(false);
                        disconnectButton.setEnabled(true);
                        executeButton.setEnabled(true);

                        statusText.setText(
                                "Estado: conectado a " + host
                        );

                        appendOutput(
                                "Conexión SSH establecida correctamente.\n"
                        );
                    });

                } catch (Exception e) {

                    if (newSession != null) {
                        newSession.disconnect();
                    }

                    pendingSession = null;
                    connecting = false;

                    final String error = safeMessage(e);

                    if (!activityDestroyed) {
                        runOnUiThread(() -> {

                            if (activityDestroyed) {
                                return;
                            }

                            setConnectingState(false);

                            statusText.setText(
                                    "Estado: error de conexión"
                            );

                            appendOutput(
                                    "ERROR SSH: " + error + "\n"
                            );
                        });
                    }
                }
            });

        } catch (Exception e) {

            connecting = false;
            setConnectingState(false);

            appendOutput(
                    "No se pudo iniciar la conexión: "
                            + safeMessage(e) + "\n"
            );
        }
    }

    private void executeCommand() {

        final Session currentSession = session;

        if (currentSession == null ||
                !currentSession.isConnected()) {

            appendOutput(
                    "No existe una conexión SSH activa.\n"
            );
            return;
        }

        final String command = commandField.getText()
                .toString().trim();

        if (command.isEmpty()) {
            commandField.setError("Introduce un comando");
            return;
        }

        executeButton.setEnabled(false);

        appendOutput("\n$ " + command + "\n");

        try {
            executor.execute(() -> {

                ChannelExec channel = null;

                try {

                    channel = (ChannelExec)
                            currentSession.openChannel("exec");

                    channel.setCommand(command);
                    channel.setInputStream(null);

                    InputStream stdout = channel.getInputStream();
                    InputStream stderr = channel.getErrStream();

                    channel.connect(10000);

                    ByteArrayOutputStream out =
                            new ByteArrayOutputStream();

                    ByteArrayOutputStream err =
                            new ByteArrayOutputStream();

                    byte[] buffer = new byte[4096];

                    long start = System.currentTimeMillis();

                    while (true) {

                        while (stdout.available() > 0) {
                            int count = stdout.read(buffer);

                            if (count > 0) {
                                out.write(buffer, 0, count);
                            }
                        }

                        while (stderr.available() > 0) {
                            int count = stderr.read(buffer);

                            if (count > 0) {
                                err.write(buffer, 0, count);
                            }
                        }

                        if (channel.isClosed()
                                && stdout.available() == 0
                                && stderr.available() == 0) {
                            break;
                        }

                        if (activityDestroyed ||
                                currentSession != session) {
                            throw new Exception(
                                    "La conexión fue interrumpida."
                            );
                        }

                        if (System.currentTimeMillis() - start > 60000) {
                            throw new Exception(
                                    "Tiempo máximo de ejecución superado."
                            );
                        }

                        Thread.sleep(100);
                    }

                    int exitStatus = channel.getExitStatus();

                    String result = out.toString(
                            StandardCharsets.UTF_8.name()
                    );

                    String errors = err.toString(
                            StandardCharsets.UTF_8.name()
                    );

                    final String finalResult = result;
                    final String finalErrors = errors;
                    final int finalExitStatus = exitStatus;

                    runOnUiThread(() -> {

                        if (activityDestroyed) {
                            return;
                        }

                        if (!finalResult.isEmpty()) {
                            appendOutput(finalResult);
                        }

                        if (!finalErrors.isEmpty()) {
                            appendOutput(
                                    "\nERRORES:\n" + finalErrors
                            );
                        }

                        appendOutput(
                                "\nCódigo de salida: "
                                        + finalExitStatus + "\n"
                        );
                    });

                } catch (Exception e) {

                    final String error = safeMessage(e);

                    runOnUiThread(() -> {

                        if (!activityDestroyed) {
                            appendOutput(
                                    "ERROR AL EJECUTAR: "
                                            + error + "\n"
                            );
                        }
                    });

                } finally {

                    if (channel != null) {
                        channel.disconnect();
                    }

                    runOnUiThread(() -> {

                        if (!activityDestroyed
                                && session != null
                                && session.isConnected()) {
                            executeButton.setEnabled(true);
                        }
                    });
                }
            });

        } catch (Exception e) {

            executeButton.setEnabled(true);

            appendOutput(
                    "No se pudo iniciar el comando: "
                            + safeMessage(e) + "\n"
            );
        }
    }

    private void disconnect() {

        Session current = session;
        session = null;

        if (current != null) {
            current.disconnect();
        }

        Session pending = pendingSession;
        pendingSession = null;

        if (pending != null) {
            pending.disconnect();
        }

        passwordField.setText("");

        connecting = false;

        statusText.setText("Estado: desconectado");

        connectButton.setEnabled(true);
        disconnectButton.setEnabled(false);
        executeButton.setEnabled(false);

        hostField.setEnabled(true);
        portField.setEnabled(true);
        userField.setEnabled(true);
        passwordField.setEnabled(true);

        appendOutput("\nConexión SSH cerrada.\n");
    }

    private void setConnectingState(boolean value) {

        connectButton.setEnabled(!value);

        hostField.setEnabled(!value);
        portField.setEnabled(!value);
        userField.setEnabled(!value);
        passwordField.setEnabled(!value);

        statusText.setText(
                value
                        ? "Estado: conectando..."
                        : "Estado: desconectado"
        );
    }

    private void appendOutput(String message) {

        if (outputText == null || activityDestroyed) {
            return;
        }

        outputText.append(message);
    }

    private String safeMessage(Exception e) {

        String message = e.getMessage();

        if (message == null || message.trim().isEmpty()) {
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

    private class SshUserInfo implements UserInfo {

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
                        .setTitle("Verificación del servidor SSH")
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
                    appendOutput(message + "\n");
                }
            });
        }
    }

    @Override
    protected void onDestroy() {

        activityDestroyed = true;

        Session current = session;
        session = null;

        if (current != null) {
            current.disconnect();
        }

        Session pending = pendingSession;
        pendingSession = null;

        if (pending != null) {
            pending.disconnect();
        }

        executor.shutdownNow();

        super.onDestroy();
    }
}
