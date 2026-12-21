
package com.certwatch.net.tools;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Lista ordenada de todas las herramientas de red disponibles.
 */
public final class ToolRegistry {

    private static final List<NetTool> ALL;

    static {

        List<NetTool> tools = new ArrayList<>();

        tools.add(new IpCalcTool());
        tools.add(new IpGeoTool());
        tools.add(new WifiTool());
        tools.add(new SpeedTool());
        tools.add(new DnsTool());
        tools.add(new PortScanTool());
        tools.add(new LanScanTool());
        tools.add(new PingTool());
        tools.add(new TracerouteTool());
        tools.add(new TelnetTool());
        tools.add(new NmapTool());
        tools.add(new ConvertTool());
        tools.add(new WhoisTool());

        // Nueva herramienta de diagnóstico de correo.
        tools.add(new EmailRelayTool());

        // Comprobar identificadores y evitar duplicados.
        Set<String> ids = new HashSet<>();

        for (NetTool tool : tools) {

            if (tool == null) {
                throw new IllegalStateException(
                        "El registro contiene una herramienta nula."
                );
            }

            String id = tool.id();

            if (id == null || id.trim().isEmpty()) {
                throw new IllegalStateException(
                        "Una herramienta tiene un identificador vacío."
                );
            }

            id = id.trim().toLowerCase(Locale.ROOT);

            if (!ids.add(id)) {
                throw new IllegalStateException(
                        "Identificador de herramienta duplicado: " + id
                );
            }
        }

        ALL = Collections.unmodifiableList(tools);
    }

    private ToolRegistry() {
        // Evita instanciar esta clase.
    }

    /**
     * Devuelve todas las herramientas en su orden original.
     */
    public static List<NetTool> all() {
        return ALL;
    }

    /**
     * Busca una herramienta mediante su identificador.
     * Devuelve null si no existe.
     */
    public static NetTool byId(String id) {

        if (id == null || id.trim().isEmpty()) {
            return null;
        }

        String searchId =
                id.trim().toLowerCase(Locale.ROOT);

        for (NetTool tool : ALL) {

            if (tool.id().trim().toLowerCase(Locale.ROOT)
                    .equals(searchId)) {

                return tool;
            }
        }

        return null;
    }
}
