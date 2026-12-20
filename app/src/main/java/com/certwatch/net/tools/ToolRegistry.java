package com.certwatch.net.tools;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Lista ordenada de todas las herramientas de red disponibles. */
public final class ToolRegistry {
    private static final List<NetTool> ALL = new ArrayList<>();

    static {
        ALL.add(new IpCalcTool());
        ALL.add(new IpGeoTool());
        ALL.add(new WifiTool());
        ALL.add(new SpeedTool());
        ALL.add(new DnsTool());
        ALL.add(new PortScanTool());
        ALL.add(new LanScanTool());
        ALL.add(new PingTool());
        ALL.add(new TracerouteTool());
        ALL.add(new TelnetTool());
        ALL.add(new NmapTool());
        ALL.add(new ConvertTool());
        ALL.add(new WhoisTool());
    }

    private ToolRegistry() {}

    public static List<NetTool> all() {
        return Collections.unmodifiableList(ALL);
    }

    public static NetTool byId(String id) {
        if (id == null) return null;
        for (NetTool t : ALL) if (t.id().equals(id)) return t;
        return null;
    }
}
