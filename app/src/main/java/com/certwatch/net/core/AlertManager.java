
package com.certwatch.net.core;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Centro común de alertas de CertWatch.
 *
 * Permite realizar evaluaciones manuales reales en segundo plano,
 * sin iniciar ni detener los monitores automáticos.
 */
public final class AlertManager {

    private static final String PREFS = "certwatch_alert_center";
    private static final String KEY_AUTOMATIC = "automatic_alerts_enabled";
    private static final int ID_MANUAL_SUMMARY = 9898;
    private static final int SERVICE_TIMEOUT_MS = 5000;

    private static final ExecutorService EXECUTOR =
            Executors.newSingleThreadExecutor();

    private static final Handler MAIN_HANDLER =
            new Handler(Looper.getMainLooper());

    private AlertManager() { }

    public interface EvaluationCallback {
        void onComplete(int findings, int checkedSites, int checkedServices);
        void onError(String message);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(
                PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isAutomaticEnabled(Context context) {
        return context != null && prefs(context).getBoolean(KEY_AUTOMATIC, true);
    }

    public static void setAutomaticEnabled(Context context, boolean enabled) {
        if (context != null) {
            prefs(context).edit().putBoolean(KEY_AUTOMATIC, enabled).apply();
        }
    }

    /**
     * Evaluación manual real y asíncrona.
     *
     * Comprueba sitios web y certificados SSL mediante CheckRunner.
     * Comprueba servicios de red mediante ServiceProbe.
     *
     * No inicia ni detiene los monitores automáticos.
     */
    public static void evaluateNowAsync(
            Context context,
            EvaluationCallback callback
    ) {
        if (context == null) {
            if (callback != null) {
                callback.onError("No se pudo acceder al contexto de la aplicación.");
            }
            return;
        }

        Context app = context.getApplicationContext();

        EXECUTOR.execute(() -> {
            try {
                performManualEvaluation(app, callback);
            } catch (Exception e) {
                String message = e.getMessage();
                if (message == null || message.trim().isEmpty()) {
                    message = "Error durante la evaluación manual.";
                }

                final String error = message;

                MAIN_HANDLER.post(() -> {
                    if (callback != null) {
                        callback.onError(error);
                    }
                });
            }
        });
    }

    private static void performManualEvaluation(
            Context app,
            EvaluationCallback callback
    ) {

        int checkedSites = 0;
        int checkedServices = 0;

        /*
         * 1. Escaneo real de sitios web y certificados SSL.
         *
         * notify=false evita que CheckRunner genere notificaciones
         * independientes durante esta evaluación manual.
         */
        checkedSites = CheckRunner.runAll(
                app,
                true,
                true,
                false,
                null
        );

        /*
         * 2. Comprobación real de servicios de red.
         */
        List<ServiceEntry> services = ServiceStore.load(app);

        for (ServiceEntry snapshot : services) {

            if (snapshot == null || !snapshot.isValid()) {
                continue;
            }

            int previousStatus = snapshot.status;

            ServiceProbe.Result result =
                    ServiceProbe.check(snapshot, SERVICE_TIMEOUT_MS);

            if (result == null) {
                continue;
            }

            long checkedAt = System.currentTimeMillis();

            boolean saved = ServiceStore.updateManualResult(
                    app,
                    snapshot.id,
                    snapshot.host,
                    snapshot.port,
                    snapshot.protocol,
                    result.status,
                    result.elapsed,
                    checkedAt,
                    result.httpCode
            );

            if (!saved) {
                continue;
            }

            checkedServices++;

            /*
             * Registrar únicamente cambios de estado.
             * No se modifica el periodo ni las estadísticas
             * de disponibilidad del monitoreo automático.
             */
            if (result.status == ServiceEntry.DOWN
                    && previousStatus != ServiceEntry.DOWN) {

                SiteStore.addEvent(
                        app,
                        EventItem.WARN,
                        "Centro de alertas",
                        "Servicio no disponible: " + snapshot.name
                                + " (" + snapshot.host + ":"
                                + snapshot.port + ")"
                );

            } else if (result.status == ServiceEntry.UP
                    && previousStatus == ServiceEntry.DOWN) {

                SiteStore.addEvent(
                        app,
                        EventItem.OK,
                        "Centro de alertas",
                        "Servicio recuperado: " + snapshot.name
                                + " (" + snapshot.host + ":"
                                + snapshot.port + ")"
                );
            }
        }

        /*
         * 3. Consultar los estados actualizados.
         */
        List<String> findings = collectFindings(app);

        /*
         * 4. Registrar el resultado de la evaluación.
         *
         * CheckRunner registra sus propios cambios SSL.
         * Aquí se registra un único resumen para evitar repetir
         * eventos de incidencias en cada evaluación.
         */
        String summary;

        if (findings.isEmpty()) {
            summary = "Evaluación manual completada. "
                    + "No se encontraron incidencias en los estados comprobados.";
            SiteStore.addEvent(
                    app,
                    EventItem.OK,
                    "Centro de alertas",
                    summary
            );
        } else {
            summary = "Evaluación manual completada. "
                    + findings.size() + " incidencia(s) detectada(s).\n"
                    + buildFindingsDetail(findings);

            SiteStore.addEvent(
                    app,
                    EventItem.WARN,
                    "Centro de alertas",
                    summary
            );
        }

        /*
         * 5. Notificación resumen.
         *
         * El historial se registra independientemente del interruptor.
         * Las notificaciones manuales respetan la preferencia automática.
         */
        if (isAutomaticEnabled(app)) {
            showManualSummary(app, findings.size());
        }

        /*
         * 6. Actualizar las pantallas que muestran los resultados.
         */
        sendUpdates(app);

        final int totalFindings = findings.size();
        final int totalSites = checkedSites;
        final int totalServices = checkedServices;

        MAIN_HANDLER.post(() -> {
            if (callback != null) {
                callback.onComplete(
                        totalFindings,
                        totalSites,
                        totalServices
                );
            }
        });
    }

    /**
     * Recopila las incidencias de los estados actualizados.
     */
    private static List<String> collectFindings(Context app) {

        List<String> findings = new ArrayList<>();

        for (SiteEntry site : SiteStore.load(app)) {

            if (site == null || !site.enabled || site.lastCheck <= 0L) {
                continue;
            }

            String title = site.title();

            if (SiteEntry.EXPIRED.equals(site.status)) {

                findings.add("Certificado vencido: " + title);

            } else if (SiteEntry.CRITICAL.equals(site.status)) {

                findings.add("Certificado crítico ("
                        + site.daysLeft + " días): " + title);

            } else if (SiteEntry.WARNING.equals(site.status)) {

                findings.add("Certificado próximo a vencer ("
                        + site.daysLeft + " días): " + title);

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

            if (service == null || service.lastCheck <= 0L) {
                continue;
            }

            if (service.status == ServiceEntry.DOWN) {

                findings.add("Servicio no disponible: "
                        + service.name + " ("
                        + service.host + ":"
                        + service.port + ")");
            }
        }

        return findings;
    }

    private static String buildFindingsDetail(List<String> findings) {

        StringBuilder detail = new StringBuilder();

        int limit = Math.min(findings.size(), 10);

        for (int i = 0; i < limit; i++) {
            detail.append("• ")
                    .append(findings.get(i));

            if (i < limit - 1) {
                detail.append("\n");
            }
        }

        if (findings.size() > limit) {
            detail.append("\nY ")
                    .append(findings.size() - limit)
                    .append(" incidencia(s) más.");
        }

        return detail.toString();
    }

    private static void sendUpdates(Context app) {

        app.sendBroadcast(
                new Intent(MonitorService.ACTION_UPDATED)
                        .setPackage(app.getPackageName())
        );

        app.sendBroadcast(
                new Intent(ServiceMonitorService.ACTION_UPDATED)
                        .setPackage(app.getPackageName())
        );
    }

    private static void showManualSummary(Context context, int count) {

        try {
            Notifier.createChannels(context);

            Intent open = new Intent(context, MainActivity.class)
                    .addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK
                                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    );

            PendingIntent pending = PendingIntent.getActivity(
                    context,
                    ID_MANUAL_SUMMARY,
                    open,
                    PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE
            );

            String title = count == 0
                    ? "Evaluación completada"
                    : "CertWatch encontró " + count + " incidencia(s)";

            String message = count == 0
                    ? "No se detectaron incidencias en las comprobaciones."
                    : "Abre el Centro de alertas para consultar los detalles.";

            NotificationCompat.Builder builder =
                    new NotificationCompat.Builder(context, Notifier.CH_ALERT)
                            .setSmallIcon(R.drawable.ic_notif)
                            .setContentTitle(title)
                            .setContentText(message)
                            .setStyle(
                                    new NotificationCompat.BigTextStyle()
                                            .bigText(message)
                            )
                            .setContentIntent(pending)
                            .setAutoCancel(true)
                            .setPriority(NotificationCompat.PRIORITY_HIGH);

            NotificationManagerCompat.from(context)
                    .notify(ID_MANUAL_SUMMARY, builder.build());

        } catch (SecurityException ignored) {
            // El usuario puede no haber concedido permiso de notificaciones.
        } catch (RuntimeException ignored) {
            // Una notificación no debe interrumpir la evaluación.
        }
    }

    /**
     * Método de compatibilidad con versiones anteriores.
     * Solo consulta estados guardados; la evaluación real se ejecuta
     * mediante evaluateNowAsync().
     */
    @Deprecated
    public static int evaluateNow(Context context) {

        if (context == null) {
            return 0;
        }

        return collectFindings(context.getApplicationContext()).size();
    }
}
