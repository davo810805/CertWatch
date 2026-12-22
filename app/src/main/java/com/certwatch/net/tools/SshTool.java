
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
        return "Conexión remota segura a servidores";
    }

    @Override
    public String help() {
        return "Consola SSH\n\n"
                + "Conéctate de forma segura a servidores remotos "
                + "mediante el protocolo SSH.\n\n"
                + "Permite iniciar sesiones de terminal, ejecutar "
                + "comandos y recibir resultados en tiempo real.\n\n"
                + "La autenticación podrá realizarse mediante "
                + "contraseña o clave privada.\n\n"
                + "Verifica siempre la identidad del servidor "
                + "antes de aceptar su clave de identificación.";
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
                    "La consola SSH debe abrirse desde su pantalla independiente."
            );
        }
    }
}
