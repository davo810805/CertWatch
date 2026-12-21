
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
                "Avisos cuando un certificado está por vencer, venció o es inválido"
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
    // ALERTAS SSL
    // ---------------------------------------------

    public static void alert(
            Context context,
            SiteEntry site
    ) {

        if (context == null || site == null) {
            return;
        }

        String siteTitle = site.title();

        if (siteTitle == null || siteTitle.trim().isEmpty()) {
            siteTitle = "Sitio sin nombre";
        }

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

        try {

            createChannels(context);

            NotificationManagerCompat manager =
                    NotificationManagerCompat.from(context);

            /*
             * Comprobar que las notificaciones estén habilitadas.
             */

            if (!manager.areNotificationsEnabled()) {
                return;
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

            /*
             * Generar un identificador seguro.
             */

            int notificationId;

            if (site.id == null || site.id.trim().isEmpty()) {

                notificationId = ID_FOREGROUND + 1;

            } else {

                notificationId =
                        site.id.hashCode() & 0x7fffffff;

                if (notificationId <= ID_FOREGROUND) {
                    notificationId = ID_FOREGROUND + 1;
                }
            }

            manager.notify(
                    notificationId,
                    notification
            );

        } catch (SecurityException ignored) {
            // El usuario puede haber revocado el permiso.
        } catch (RuntimeException ignored) {
            // No derribar el monitoreo por un error de notificación.
        }
    }

    // ---------------------------------------------
    // UTILIDADES
    // ---------------------------------------------

    private static String safeError(String error) {

        return error == null || error.trim().isEmpty()
                ? "No hay información adicional"
                : error;
    }
}
