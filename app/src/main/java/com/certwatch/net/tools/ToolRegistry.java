
package com.certwatch.net.tools;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class ToolRegistry {

    private static final List<NetTool> ALL;

    static {
        List<NetTool> tools = new ArrayList<>();

        // Herramientas principales.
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

        // Consola SSH directa.
        //tools.add(new SshTool());

        tools.add(new NmapTool());
        tools.add(new ConvertTool());
        tools.add(new WhoisTool());
        tools.add(new EmailRelayTool());
        tools.add(new MacVendorTool());

        // Diagnóstico avanzado de red.
        tools.add(new NetworkDiagnosticsTool());

        // Herramientas de cálculos de radioenlaces.
        tools.add(new FreeSpaceLossTool());
        tools.add(new FresnelZoneTool());
        tools.add(new PowerBudgetTool());
        tools.add(new SystemPerformanceTool());

        // Detección y diagnóstico de conectividad.
        tools.add(new NetworkDetectionTool());
        tools.add(new PortForwardingTool());
        tools.add(new NetworkStabilityTool());
        tools.add(new MtuTestTool());
        tools.add(new IpConnectivityTool());

        // Análisis de protocolos y servicios.
        tools.add(new HttpAnalyzerTool());
        tools.add(new DnsComparatorTool());

        // Validación de identificadores únicos.
        Set<String> ids = new HashSet<>();

        for (NetTool tool : tools) {

            if (tool == null) {
                throw new IllegalStateException(
                        "La lista de herramientas contiene un elemento nulo."
                );
            }

            String id = tool.id();

            if (id == null || id.trim().isEmpty()) {
                throw new IllegalStateException(
                        "Existe una herramienta sin identificador válido."
                );
            }

            String normalized = id.trim().toLowerCase(Locale.ROOT);

            if (!ids.add(normalized)) {
                throw new IllegalStateException(
                        "Identificador de herramienta duplicado: " + id
                );
            }
        }

        ALL = Collections.unmodifiableList(tools);
    }

    private ToolRegistry() {
    }

    public static List<NetTool> all() {
        return ALL;
    }

    public static NetTool byId(String id) {

        if (id == null || id.trim().isEmpty()) {
            return null;
        }

        String normalized = id.trim().toLowerCase(Locale.ROOT);

        for (NetTool tool : ALL) {

            if (tool.id().trim().toLowerCase(Locale.ROOT)
                    .equals(normalized)) {
                return tool;
            }
        }

        return null;
    }
}
