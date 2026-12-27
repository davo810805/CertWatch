package com.certwatch.net.core;

import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import com.certwatch.net.MainActivity;
import com.certwatch.net.R;
import com.certwatch.net.data.EventItem;
import com.certwatch.net.data.ServiceEntry;
import com.certwatch.net.data.ServiceStore;
import com.certwatch.net.data.SiteEntry;
import com.certwatch.net.data.SiteStore;

import java.util.ArrayList;
import java.util.List;

/**
 * Centro común de alertas de CertWatch.
 * El modo automático controla las notificaciones emitidas por los monitores
 * SSL y de servicios ya existentes. La evaluación manual revisa los últimos
 * estados guardados y registra un resumen en el historial.
 */
public final class AlertManager {

    private static final String PREFS = "certwatch_alert_center";
    private static final String KEY_AUTOMATIC = "automatic_alerts_enabled";
    private static final int ID_MANUAL_SUMMARY = 9898;

    private AlertManager() { }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(
                PREFS, Context.MODE_PRIVATE);
    }

    /** Las alertas automáticas están activadas de forma predeterminada. */
    public static boolean isAutomaticEnabled(Context context) {
        return context != null && prefs(context).getBoolean(KEY_AUTOMATIC, true);
    }

    public static void setAutomaticEnabled(Context context, boolean enabled) {
        if (context != null) {
            prefs(context).edit().putBoolean(KEY_AUTOMATIC, enabled).apply();
        }
    }

    /**
     * Revisa el último estado conocido de certificados y servicios.
     * No ejecuta escaneos de red: para eso se utilizan los monitores existentes.
     * @return cantidad de incidencias encontradas.
     */
    public static int evaluateNow(Context context) {
        if (context == null) return 0;

        Context app = context.getApplicationContext();
        List<String> findings = new ArrayList<>();

        for (SiteEntry site : SiteStore.load(app)) {
            if (site == null || !site.enabled || site.lastCheck <= 0L) continue;

            String title = site.title();
            if (SiteEntry.EXPIRED.equals(site.status)) {
                findings.add("Certificado vencido: " + title);
            } else if (SiteEntry.CRITICAL.equals(site.status)) {
                findings.add("Certificado crítico (" + site.daysLeft + " días): " + title);
            } else if (SiteEntry.WARNING.equals(site.status)) {
                findings.add("Certificado próximo a vencer (" + site.daysLeft + " días): " + title);
            } else if (SiteEntry.INVALID.equals(site.status)) {
                findings.add("Certificado inválido: " + title);
            } else if (SiteEntry.ERROR.equals(site.status)) {
                findings.add("Error en la última verificación SSL: " + title);
            }

            if (site.tlsWeak) {
                findings.add("Configuración TLS débil: " + title);
            }
        }

        for (ServiceEntry service : ServiceStore.load(app)) {
            if (service == null || service.lastCheck <= 0L) continue;
            if (service.status == ServiceEntry.DOWN) {
                findings.add("Servicio no disponible: " + service.name + " ("
                        + service.host + ":" + service.port + ")");
            }
        }

        if (findings.isEmpty()) {
            SiteStore.addEvent(app, EventItem.OK, "Centro de alertas",
                    "Evaluación manual completada: no se encontraron incidencias "
                            + "en los últimos estados registrados.");
            showManualSummary(app, 0);
        } else {
            for (String finding : findings) {
                SiteStore.addEvent(app, EventItem.WARN, "Centro de alertas", finding);
            }
            showManualSummary(app, findings.size());
        }

        Intent update = new Intent(MonitorService.ACTION_UPDATED)
                .setPackage(app.getPackageName());
        app.sendBroadcast(update);
        app.sendBroadcast(new Intent(ServiceMonitorService.ACTION_UPDATED)
                .setPackage(app.getPackageName()));

        return findings.size();
    }

    private static void showManualSummary(Context context, int count) {
        try {
            Notifier.createChannels(context);
            Intent open = new Intent(context, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pending = PendingIntent.getActivity(
                    context, ID_MANUAL_SUMMARY, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            String title = count == 0
                    ? "Evaluación completada"
                    : "CertWatch encontró " + count + " incidencia(s)";
            String message = count == 0
                    ? "No se detectaron incidencias en los últimos estados registrados."
                    : "Abre el Centro de alertas para consultar los detalles.";

            NotificationCompat.Builder builder = new NotificationCompat.Builder(
                    context, Notifier.CH_ALERT)
                    .setSmallIcon(R.drawable.ic_notif)
                    .setContentTitle(title)
                    .setContentText(message)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(message))
                    .setContentIntent(pending)
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_HIGH);

            NotificationManagerCompat.from(context).notify(ID_MANUAL_SUMMARY, builder.build());
        } catch (SecurityException ignored) {
            // Android 13+: el usuario puede no haber concedido notificaciones.
        } catch (RuntimeException ignored) {
            // Una notificación no debe interrumpir la evaluación.
        }
    }
}
