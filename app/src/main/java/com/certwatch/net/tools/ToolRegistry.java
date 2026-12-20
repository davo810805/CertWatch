
package com.certwatch.net.tools;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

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

        ALL = Collections.unmodifiableList(tools);
    }

    private ToolRegistry() {
        // Evita instanciar esta clase.
    }

    /**
     * Devuelve todas las herramientas en su orden original.
     *
     * La lista no permite modificaciones externas.
     */
    public static List<NetTool> all() {
        return ALL;
    }

    /**
     * Busca una herramienta mediante su identificador.
     *
     * Devuelve null si no existe.
     */
    public static NetTool byId(String id) {

        if (id == null || id.trim().isEmpty()) {
            return null;
        }

        for (NetTool tool : ALL) {

            if (tool != null && id.equals(tool.id())) {
                return tool;
            }
        }

        return null;
    }
}
