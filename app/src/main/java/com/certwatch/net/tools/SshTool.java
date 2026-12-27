
package com.certwatch.net.tools;

import android.content.Context;
import android.content.Intent;

import com.certwatch.net.R;
import com.certwatch.net.ui.SshTerminalActivity;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Herramienta Consola SSH de CertWatch.
 *
 * Abre una terminal SSH interactiva independiente.
 */
public class SshTool extends NetTool {

    public static final String ID = "ssh";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String title() {
        return "Consola SSH";
    }

    @Override
    public String shortDesc() {
        return "Terminal SSH interactiva para servidores remotos";
    }

    @Override
    public String help() {
        return "Consola SSH interactiva\n\n"
                + "Conéctate a servidores remotos mediante SSH.\n\n"
                + "Características:\n"
                + "- Terminal Linux interactiva.\n"
                + "- Autenticación mediante contraseña.\n"
                + "- Compatibilidad con llaves privadas SSH.\n"
                + "- Verificación de la identidad del servidor.\n"
                + "- Entrada directa de comandos.\n"
                + "- Soporte para terminal xterm-256color.\n\n"
                + "La conexión se realiza directamente desde "
                + "CertWatch, sin depender de Termux.\n\n"
                + "Conéctate únicamente a servidores propios "
                + "o para los que tengas autorización.";
    }

    @Override
    public int iconRes() {
        return R.drawable.ic_ssh;
    }

    @Override
    public List<Field> fields() {
        return Collections.emptyList();
    }

    @Override
    public void run(
            Context ctx,
            Map<String, String> in,
            Output out
    ) {

        try {

            Intent intent = new Intent(
                    ctx,
                    SshTerminalActivity.class
            );

            intent.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK
            );

            ctx.startActivity(intent);

        } catch (Exception e) {

            if (out != null) {
                out.println(
                        "No se pudo abrir la consola SSH: "
                                + e.getMessage()
                );
            }
        }
    }
}
