package com.certwatch.net.reports;

import android.content.Context;

import com.certwatch.net.data.ServiceEntry;
import com.certwatch.net.data.ServiceStore;
import com.certwatch.net.data.SiteEntry;
import com.certwatch.net.data.SiteStore;
import com.certwatch.net.tools.DnsblHistoryStore;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Construye el contenido de los informes a partir de los datos locales de CertWatch. */
public final class ReportData {

    public static final String CERTIFICATES = "CERTIFICATES";
    public static final String DNSBL = "DNSBL";
    public static final String SERVICES = "SERVICES";

    private ReportData() { }

    public static String title(String type) {
        if (CERTIFICATES.equals(type)) return "Informe de certificados SSL";
        if (DNSBL.equals(type)) return "Informe de listas negras DNSBL";
        return "Informe de servicios supervisados";
    }

    public static String fileBase(String type) {
        if (CERTIFICATES.equals(type)) return "CertWatch_Certificados_SSL";
        if (DNSBL.equals(type)) return "CertWatch_Listas_Negras";
        return "CertWatch_Servicios_Supervisados";
    }

    public static String build(Context context, String type) {
        StringBuilder out = new StringBuilder();
        out.append("CERTWATCH\n");
        out.append(title(type).toUpperCase(Locale.ROOT)).append('\n');
        out.append("Fecha de generación: ").append(dateTime(System.currentTimeMillis())).append('\n');
        out.append("Aplicación: CertWatch\n");
        out.append("============================================================\n\n");

        if (CERTIFICATES.equals(type)) {
            appendCertificates(context, out);
        } else if (DNSBL.equals(type)) {
            appendDnsbl(context, out);
        } else {
            appendServices(context, out);
        }

        out.append("\n============================================================\n");
        out.append("Documento generado localmente por CertWatch.\n");
        out.append("Los resultados reflejan los datos disponibles al momento de generar el informe.\n");
        return out.toString();
    }

    private static void appendCertificates(Context context, StringBuilder out) {
        List<SiteEntry> sites = SiteStore.load(context);
        int valid = 0, warning = 0, critical = 0, expired = 0, other = 0;
        for (SiteEntry site : sites) {
            if (SiteEntry.OK.equals(site.status)) valid++;
            else if (SiteEntry.WARNING.equals(site.status)) warning++;
            else if (SiteEntry.CRITICAL.equals(site.status)) critical++;
            else if (SiteEntry.EXPIRED.equals(site.status)) expired++;
            else other++;
        }
        out.append("RESUMEN EJECUTIVO\n");
        out.append("Sitios configurados: ").append(sites.size()).append('\n');
        out.append("Válidos: ").append(valid).append(" | Por vencer: ").append(warning)
                .append(" | Críticos: ").append(critical).append('\n');
        out.append("Vencidos: ").append(expired).append(" | Otros/sin verificar: ").append(other).append("\n\n");

        if (sites.isEmpty()) {
            out.append("No hay sitios configurados para supervisión SSL.\n");
            return;
        }
        out.append("DETALLE DE CERTIFICADOS\n");
        out.append("------------------------------------------------------------\n");
        for (int i = 0; i < sites.size(); i++) {
            SiteEntry s = sites.get(i);
            out.append(i + 1).append(". ").append(s.title()).append('\n');
            out.append("   Estado: ").append(statusLabel(s.status)).append(" | Días restantes: ")
                    .append(s.hasCert ? String.valueOf(s.daysLeft) : "No disponible").append('\n');
            out.append("   Emisor: ").append(emptyAsDash(s.issuer)).append('\n');
            out.append("   Sujeto: ").append(emptyAsDash(s.subject)).append('\n');
            out.append("   Protocolo TLS: ").append(emptyAsDash(s.protocol)).append('\n');
            out.append("   Válido desde: ").append(dateOrDash(s.notBefore)).append('\n');
            out.append("   Válido hasta: ").append(dateOrDash(s.notAfter)).append('\n');
            out.append("   Última comprobación: ").append(dateOrDash(s.lastCheck)).append('\n');
            out.append("   Huella: ").append(emptyAsDash(s.certFingerprint)).append('\n');
            if (!isEmpty(s.error)) out.append("   Error: ").append(s.error).append('\n');
            if (!isEmpty(s.tlsWarning)) out.append("   Advertencia TLS: ").append(s.tlsWarning).append('\n');
            out.append('\n');
        }
    }

    private static void appendDnsbl(Context context, StringBuilder out) {
        List<DnsblHistoryStore.HistoryEntry> entries = DnsblHistoryStore.load(context);
        int listed = 0, clear = 0, inconclusive = 0;
        for (DnsblHistoryStore.HistoryEntry e : entries) {
            listed += e.listed;
            clear += e.notListed;
            inconclusive += e.inconclusive;
        }
        out.append("RESUMEN EJECUTIVO\n");
        out.append("Comprobaciones guardadas: ").append(entries.size()).append('\n');
        out.append("Respuestas listadas acumuladas: ").append(listed).append('\n');
        out.append("No listadas: ").append(clear).append(" | No concluyentes: ").append(inconclusive).append("\n\n");
        if (entries.isEmpty()) {
            out.append("No existe historial DNSBL. Realiza una comprobación desde la herramienta de listas negras para generar datos.\n");
            return;
        }
        out.append("HISTORIAL DE COMPROBACIONES DNSBL\n");
        out.append("------------------------------------------------------------\n");
        for (int i = 0; i < entries.size(); i++) {
            DnsblHistoryStore.HistoryEntry e = entries.get(i);
            out.append(i + 1).append(". Objetivo: ").append(emptyAsDash(e.target)).append('\n');
            out.append("   Fecha: ").append(dateTime(e.timestamp)).append('\n');
            out.append("   Resolver: ").append(emptyAsDash(e.resolver)).append('\n');
            out.append("   Reputación: ").append(e.getScoreText()).append('\n');
            out.append("   Listadas: ").append(e.listed).append(" | No listadas: ").append(e.notListed)
                    .append(" | No concluyentes: ").append(e.inconclusive).append('\n');
            if (!isEmpty(e.report)) {
                out.append("   Resultado detallado:\n");
                String[] lines = e.report.split("\\r?\\n");
                int limit = Math.min(lines.length, 18);
                for (int j = 0; j < limit; j++) out.append("      ").append(lines[j]).append('\n');
                if (lines.length > limit) out.append("      ... (detalle ampliado disponible en el historial DNSBL de la aplicación)\n");
            }
            out.append('\n');
        }
    }

    private static void appendServices(Context context, StringBuilder out) {
        List<ServiceEntry> services = ServiceStore.load(context);
        int up = 0, down = 0, unknown = 0;
        for (ServiceEntry s : services) {
            if (s.status == ServiceEntry.UP) up++;
            else if (s.status == ServiceEntry.DOWN) down++;
            else unknown++;
        }
        out.append("RESUMEN EJECUTIVO\n");
        out.append("Servicios configurados: ").append(services.size()).append('\n');
        out.append("Disponibles: ").append(up).append(" | Caídos: ").append(down)
                .append(" | Sin confirmar: ").append(unknown).append('\n');
        out.append("Estado del monitor: ").append(ServiceStore.state(context)).append('\n');
        out.append("Intervalo de supervisión: ").append(ServiceStore.intervalSeconds(context)).append(" segundos\n\n");
        if (services.isEmpty()) {
            out.append("No hay servicios configurados para supervisión.\n");
            return;
        }
        out.append("DETALLE DE SERVICIOS\n");
        out.append("------------------------------------------------------------\n");
        long now = System.currentTimeMillis();
        for (int i = 0; i < services.size(); i++) {
            ServiceEntry s = services.get(i);
            long uptime = Math.max(0L, s.totalUptimeMs);
            long downtime = Math.max(0L, s.totalDowntimeMs);
            if (s.isMonitoringPeriodActive() && s.stateSince > 0L && now >= s.stateSince) {
                long active = now - s.stateSince;
                if (s.availabilityStatus == ServiceEntry.UP) uptime += active;
                else if (s.availabilityStatus == ServiceEntry.DOWN) downtime += active;
            }
            long total = uptime + downtime;
            String availability = total > 0L
                    ? String.format(Locale.US, "%.2f%%", (uptime * 100.0d) / total)
                    : "Sin datos suficientes";
            out.append(i + 1).append(". ").append(emptyAsDash(s.name)).append('\n');
            out.append("   Destino: ").append(s.host).append(':').append(s.port)
                    .append(" ( ").append(s.protocol).append(" )\n");
            out.append("   Estado actual: ").append(serviceStatus(s.status)).append('\n');
            out.append("   Disponibilidad estimada: ").append(availability).append('\n');
            out.append("   Tiempo activo: ").append(duration(uptime)).append(" | Tiempo caído: ").append(duration(downtime)).append('\n');
            out.append("   Comprobaciones: ").append(s.checks).append(" | Fallos: ").append(s.failures).append('\n');
            out.append("   Caídas: ").append(s.outages).append(" | Recuperaciones: ").append(s.recoveries).append('\n');
            out.append("   Última comprobación: ").append(dateOrDash(s.lastCheck)).append('\n');
            out.append("   Respuesta: ").append(s.responseMs >= 0 ? s.responseMs + " ms" : "No disponible");
            if (s.httpCode > 0) out.append(" | HTTP: ").append(s.httpCode);
            out.append("\n\n");
        }
    }

    private static String statusLabel(String status) {
        if (SiteEntry.OK.equals(status)) return "Válido";
        if (SiteEntry.WARNING.equals(status)) return "Por vencer";
        if (SiteEntry.CRITICAL.equals(status)) return "Crítico";
        if (SiteEntry.EXPIRED.equals(status)) return "Vencido";
        if (SiteEntry.INVALID.equals(status)) return "Inválido";
        if (SiteEntry.ERROR.equals(status)) return "Error";
        return "Sin verificar";
    }

    private static String serviceStatus(int status) {
        if (status == ServiceEntry.UP) return "DISPONIBLE";
        if (status == ServiceEntry.DOWN) return "CAÍDO";
        if (status == ServiceEntry.INCONCLUSIVE) return "NO CONCLUYENTE";
        return "SIN VERIFICAR";
    }

    private static String dateOrDash(long value) {
        return value > 0L ? dateTime(value) : "No disponible";
    }

    private static String dateTime(long value) {
        return new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(new Date(value));
    }

    private static String duration(long millis) {
        long seconds = Math.max(0L, millis / 1000L);
        long days = seconds / 86400L;
        long hours = (seconds % 86400L) / 3600L;
        long minutes = (seconds % 3600L) / 60L;
        return days + "d " + hours + "h " + minutes + "m";
    }

    private static String emptyAsDash(String value) {
        return isEmpty(value) ? "No disponible" : value.trim();
    }

    private static boolean isEmpty(String value) {
        return value == null || value.trim().isEmpty();
    }
}
