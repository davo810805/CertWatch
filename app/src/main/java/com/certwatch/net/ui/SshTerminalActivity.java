
package com.certwatch.net.ui;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

public class SshTerminalActivity extends AppCompatActivity {

    private static final String TERMUX_PACKAGE = "com.termux";
    private static final String TERMUX_SERVICE =
            "com.termux.app.RunCommandService";
    private static final String TERMUX_ACTION =
            "com.termux.RUN_COMMAND";

    private static final String TERMUX_SSH_PATH =
            "/data/data/com.termux/files/usr/bin/ssh";

    private static final String TERMUX_HOME =
            "/data/data/com.termux/files/home";

    private EditText serverField;
    private EditText portField;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        String userHost =
                getIntent().getStringExtra("ssh_user_host");

        int port = getIntent().getIntExtra("ssh_port", 22);

        if (userHost != null && !userHost.trim().isEmpty()) {
            launchTermux(userHost.trim(), port);
        } else {
            showConnectionDialog();
        }
    }

    private void showConnectionDialog() {

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);

        int padding = dp(20);
        layout.setPadding(padding, dp(8), padding, 0);

        TextView description = new TextView(this);
        description.setText(
                "Introduce el usuario y servidor. " +
                "Termux solicitará la contraseña."
        );

        layout.addView(description);

        serverField = new EditText(this);
        serverField.setSingleLine(true);
        serverField.setHint("usuario@servidor");
        serverField.setInputType(
                InputType.TYPE_CLASS_TEXT |
                InputType.TYPE_TEXT_VARIATION_URI
        );

        LinearLayout.LayoutParams fieldParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        fieldParams.topMargin = dp(12);

        layout.addView(serverField, fieldParams);

        portField = new EditText(this);
        portField.setSingleLine(true);
        portField.setHint("Puerto");
        portField.setText("22");
        portField.setInputType(InputType.TYPE_CLASS_NUMBER);

        layout.addView(portField, fieldParams);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Conectar por SSH con Termux")
                .setView(layout)
                .setNegativeButton(
                        "Cancelar",
                        (d, which) -> finish()
                )
                .setPositiveButton("Conectar", null)
                .create();

        dialog.setOnShowListener(ignored ->
                dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                        .setOnClickListener(v -> {

                            String userHost =
                                    serverField.getText()
                                            .toString().trim();

                            String portText =
                                    portField.getText()
                                            .toString().trim();

                            if (!isValidUserHost(userHost)) {
                                serverField.setError(
                                        "Usa usuario@servidor"
                                );
                                return;
                            }

                            int port;

                            try {
                                port = Integer.parseInt(portText);

                                if (port < 1 || port > 65535) {
                                    throw new NumberFormatException();
                                }

                            } catch (NumberFormatException e) {
                                portField.setError(
                                        "Puerto inválido (1-65535)"
                                );
                                return;
                            }

                            dialog.dismiss();
                            launchTermux(userHost, port);
                        })
        );

        dialog.show();
    }

    private boolean isValidUserHost(String value) {

        if (value.isEmpty()
                || value.contains(" ")
                || !value.contains("@")) {
            return false;
        }

        int separator = value.indexOf('@');

        return separator > 0
                && separator < value.length() - 1
                && value.indexOf('@', separator + 1) == -1;
    }

    private void launchTermux(String userHost, int port) {

        Intent command = new Intent(TERMUX_ACTION);

        command.setComponent(
                new ComponentName(
                        TERMUX_PACKAGE,
                        TERMUX_SERVICE
                )
        );

        command.putExtra(
                "com.termux.RUN_COMMAND_PATH",
                TERMUX_SSH_PATH
        );

        command.putExtra(
                "com.termux.RUN_COMMAND_ARGUMENTS",
                new String[]{
                        "-p",
                        String.valueOf(port),
                        userHost
                }
        );

        command.putExtra(
                "com.termux.RUN_COMMAND_WORKDIR",
                TERMUX_HOME
        );

        command.putExtra(
                "com.termux.RUN_COMMAND_BACKGROUND",
                false
        );

        command.putExtra(
                "com.termux.RUN_COMMAND_SESSION_ACTION",
                "0"
        );

        try {

            startService(command);
            finish();

        } catch (SecurityException e) {

            showSetupError(
                    "Android no ha concedido a CertWatch " +
                    "el permiso para ejecutar comandos en Termux. " +
                    "Concede el permiso correspondiente."
            );

        } catch (Exception e) {

            if (!isTermuxInstalled()) {

                showSetupError(
                        "No se encuentra Termux. " +
                        "Instálalo y vuelve a intentarlo."
                );

            } else {

                showSetupError(
                        "No se pudo abrir Termux. Comprueba que " +
                        "allow-external-apps esté activado " +
                        "en termux.properties. Detalle: "
                        + safeMessage(e)
                );
            }
        }
    }

    private boolean isTermuxInstalled() {

        try {
            getPackageManager().getPackageInfo(
                    TERMUX_PACKAGE,
                    PackageManager.GET_ACTIVITIES
            );

            return true;

        } catch (Exception ignored) {
            return false;
        }
    }

    private void showSetupError(String message) {

        new AlertDialog.Builder(this)
                .setTitle("No se pudo iniciar Termux")
                .setMessage(message)
                .setPositiveButton(
                        "Aceptar",
                        (dialog, which) -> finish()
                )
                .setOnCancelListener(dialog -> finish())
                .show();
    }

    private String safeMessage(Exception e) {

        String message = e.getMessage();

        return message == null || message.trim().isEmpty()
                ? e.getClass().getSimpleName()
                : message;
    }

    private int dp(int value) {

        return Math.round(
                value * getResources()
                        .getDisplayMetrics().density
        );
    }
}
