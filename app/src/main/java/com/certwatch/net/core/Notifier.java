
package com.certwatch.net.core;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import com.certwatch.net.Fmt;
import com.certwatch.net.MainActivity;
import com.certwatch.net.R;
import com.certwatch.net.data.SiteEntry;

public final class Notifier {

    public static final String CH_ALERT = "ssl_alerts";
    public static final String CH_MON = "monitor";

    public static final int ID_FOREGROUND = 1;

    private Notifier() {}

    // ---------------------------------------------
    // CANALES
    // ---------------------------------------------

    public static void createChannels(Context context) {

        if (context == null || Build.VERSION.SDK_INT < 26) {
            return;
        }

        NotificationManager manager =
                (NotificationManager) context.getSystemService(
                        Context.NOTIFICATION_SERVICE
                );

        if (manager == null) {
            return;
        }

        NotificationChannel alert = new NotificationChannel(
                CH_ALERT,
                "Alertas de certificados SSL",
                NotificationManager.IMPORTANCE_HIGH
        );

        alert.setDescription(
                "Avisos de certificados, vencimientos y seguridad TLS"
        );

        NotificationChannel monitor = new NotificationChannel(
                CH_MON,
                "Monitoreo en segundo plano",
                NotificationManager.IMPORTANCE_LOW
        );

        monitor.setDescription(
                "Notificación permanente mientras el monitoreo está activo"
        );

        manager.createNotificationChannel(alert);
        manager.createNotificationChannel(monitor);
    }

    // ---------------------------------------------
    // APERTURA DE LA APLICACIÓN
    // ---------------------------------------------

    private static PendingIntent openApp(Context context) {

        Intent intent = new Intent(
                context,
                MainActivity.class
        );

        intent.setFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP
        );

        return PendingIntent.getActivity(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE
        );
    }

    // ---------------------------------------------
    // NOTIFICACIÓN PERMANENTE
    // ---------------------------------------------

    public static Notification foreground(
            Context context,
            String text
    ) {

        createChannels(context);

        String message = text == null
                ? "Monitoreo activo"
                : text;

        return new NotificationCompat.Builder(
                context,
                CH_MON
        )
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle("CertWatch")
                .setContentText(message)
                .setStyle(
                        new NotificationCompat.BigTextStyle()
                                .bigText(message)
                )
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(
                        NotificationCompat.CATEGORY_SERVICE
                )
                .setContentIntent(openApp(context))
                .build();
    }

    // ---------------------------------------------
    // ACTUALIZACIÓN DEL MONITOREO
    // ---------------------------------------------

    public static void updateForeground(
            Context context,
            String text
    ) {

        if (context == null) {
            return;
        }

        try {

            createChannels(context);

            NotificationManager manager =
                    (NotificationManager) context.getSystemService(
                            Context.NOTIFICATION_SERVICE
                    );

            if (manager == null) {
                return;
            }

            manager.notify(
                    ID_FOREGROUND,
                    foreground(context, text)
            );

        } catch (SecurityException ignored) {
            // El sistema puede impedir publicar la notificación.
        } catch (RuntimeException ignored) {
            // Evitar que un error de notificación afecte al monitor.
        }
    }

    // ---------------------------------------------
    // ALERTAS SSL HABITUALES
    // ---------------------------------------------

    public static void alert(
            Context context,
            SiteEntry site
    ) {

        if (context == null || site == null
                || !AlertManager.isAutomaticEnabled(context)) {
            return;
        }

        String siteTitle = getSiteTitle(site);

        String title;
        String text;

        switch (site.status) {

            case SiteEntry.EXPIRED:

                title = "Certificado VENCIDO";

                text = siteTitle
                        + " venció el "
                        + Fmt.day(site.notAfter);

                break;

            case SiteEntry.CRITICAL:

                title = "Certificado crítico";

                text = siteTitle
                        + " vence en "
                        + site.daysLeft
                        + " día(s) ("
                        + Fmt.day(site.notAfter)
                        + ")";

                break;

            case SiteEntry.WARNING:

                title = "Certificado por vencer";

                text = siteTitle
                        + " vence en "
                        + site.daysLeft
                        + " días ("
                        + Fmt.day(site.notAfter)
                        + ")";

                break;

            case SiteEntry.INVALID:

                title = "Certificado inválido";

                text = siteTitle
                        + ": "
                        + safeError(site.error);

                break;

            default:

                title = "No se pudo verificar el SSL";

                text = siteTitle
                        + ": "
                        + safeError(site.error);

                break;
        }

        postAlert(
                context,
                site,
                title,
                text,
                0
        );
    }

    // ---------------------------------------------
    // ALERTAS DE SEGURIDAD TLS
    // ---------------------------------------------

    public static void alertTls(
            Context context,
            SiteEntry site
    ) {

        if (context == null
                || site == null
                || !AlertManager.isAutomaticEnabled(context)
                || !site.hasCert
                || !site.tlsWeak) {
            return;
        }

        String siteTitle = getSiteTitle(site);

        StringBuilder message = new StringBuilder();

        message.append(siteTitle)
                .append(": se detectó una configuración TLS débil.");

        if (site.protocol != null
                && !site.protocol.trim().isEmpty()) {

            message.append("\nProtocolo: ")
                    .append(site.protocol);
        }

        if (site.cipherSuite != null
                && !site.cipherSuite.trim().isEmpty()) {

            message.append("\nCifrado: ")
                    .append(site.cipherSuite);
        }

        if (site.tlsWarning != null
                && !site.tlsWarning.trim().isEmpty()) {

            message.append("\nAdvertencia: ")
                    .append(site.tlsWarning);
        }

        postAlert(
                context,
                site,
                "Advertencia de seguridad TLS",
                message.toString(),
                1
        );
    }

    // ---------------------------------------------
    // ALERTAS DE HITOS DE VENCIMIENTO
    // ---------------------------------------------

    public static boolean alertMilestone(
            Context context,
            SiteEntry site,
            int days
    ) {

        if (context == null || site == null
                || !AlertManager.isAutomaticEnabled(context)) {
            return false;
        }

        if (days != 15 && days != 3 && days != 1) {
            return false;
        }

        if (!site.hasCert || site.notAfter <= 0) {
            return false;
        }

        String siteTitle = getSiteTitle(site);

        String title;

        if (days == 1) {
            title = "El certificado vence mañana";
        } else {
            title = "Aviso de vencimiento";
        }

        String text = siteTitle
                + " vence en "
                + days
                + " día(s). Fecha: "
                + Fmt.day(site.notAfter);

        return postAlert(
                context,
                site,
                title,
                text,
                2 + days
        );
    }

    // ---------------------------------------------
    // PUBLICACIÓN DE NOTIFICACIONES
    // ---------------------------------------------

    private static boolean postAlert(
            Context context,
            SiteEntry site,
            String title,
            String text,
            int notificationType
    ) {

        if (context == null || site == null) {
            return false;
        }

        try {

            createChannels(context);

            NotificationManagerCompat manager =
                    NotificationManagerCompat.from(context);

            if (!manager.areNotificationsEnabled()) {
                return false;
            }

            Notification notification =
                    new NotificationCompat.Builder(
                            context,
                            CH_ALERT
                    )
                            .setSmallIcon(R.drawable.ic_notif)
                            .setContentTitle(title)
                            .setContentText(text)
                            .setStyle(
                                    new NotificationCompat.BigTextStyle()
                                            .bigText(text)
                            )
                            .setPriority(
                                    NotificationCompat.PRIORITY_HIGH
                            )
                            .setAutoCancel(true)
                            .setContentIntent(openApp(context))
                            .build();

            int notificationId = getNotificationId(
                    site,
                    notificationType
            );

            manager.notify(
                    notificationId,
                    notification
            );

            return true;

        } catch (SecurityException ignored) {
            // El usuario puede haber revocado el permiso.
            return false;

        } catch (RuntimeException ignored) {
            // No derribar el monitoreo por un error de notificación.
            return false;
        }
    }

    // ---------------------------------------------
    // IDENTIFICADORES DE NOTIFICACIÓN
    // ---------------------------------------------

    private static int getNotificationId(
            SiteEntry site,
            int notificationType
    ) {

        String siteId = site.id == null
                ? "unknown"
                : site.id;

        String key = siteId + "_notification_" + notificationType;

        int id = key.hashCode() & 0x7fffffff;

        if (id <= ID_FOREGROUND) {
            id += ID_FOREGROUND + 1;
        }

        return id;
    }

    // ---------------------------------------------
    // UTILIDADES
    // ---------------------------------------------

    private static String getSiteTitle(SiteEntry site) {

        String title = site.title();

        if (title == null || title.trim().isEmpty()) {
            return "Sitio sin nombre";
        }

        return title;
    }

    private static String safeError(String error) {

        return error == null || error.trim().isEmpty()
                ? "No hay información adicional"
                : error;
    }
}
