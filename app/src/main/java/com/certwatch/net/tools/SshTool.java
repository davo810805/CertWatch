
package com.certwatch.net.tools;

import com.certwatch.net.R;
import android.content.Context;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Herramienta Consola SSH de CertWatch.
 *
 * La conexión SSH utiliza una Activity independiente.
 * Esta clase permite registrar la herramienta en ToolRegistry.
 *
 * Compatible con Java 8 y Android API 24+.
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
        return "Conexión SSH directa a servidores";
    }

    @Override
    public String help() {
        return "Consola SSH\n\n"
                + "Conéctate directamente a servidores remotos "
                + "mediante el protocolo SSH.\n\n"
                + "Permite autenticación mediante contraseña, "
                + "verificación de la identidad del servidor "
                + "y ejecución de comandos remotos individuales.\n\n"
                + "La conexión se realiza directamente desde "
                + "CertWatch, sin depender de Termux.\n\n"
                + "Acepta únicamente huellas digitales de "
                + "servidores cuya identidad hayas verificado.";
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
        if (out != null) {
            out.println(
                    "Abre la herramienta Consola SSH para iniciar "
                            + "una conexión independiente."
            );
        }
    }
}
