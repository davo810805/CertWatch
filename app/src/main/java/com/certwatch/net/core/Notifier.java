package com.certwatch.net.core;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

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

    public static void createChannels(Context c) {
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            NotificationChannel alert = new NotificationChannel(CH_ALERT, "Alertas de certificados SSL",
                    NotificationManager.IMPORTANCE_HIGH);
            alert.setDescription("Avisos cuando un certificado está por vencer, venció o es inválido");
            NotificationChannel mon = new NotificationChannel(CH_MON, "Monitoreo en segundo plano",
                    NotificationManager.IMPORTANCE_LOW);
            mon.setDescription("Notificación permanente mientras el monitoreo está activo");
            nm.createNotificationChannel(alert);
            nm.createNotificationChannel(mon);
        }
    }

    private static PendingIntent openApp(Context c) {
        Intent i = new Intent(c, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    public static Notification foreground(Context c, String text) {
        return new NotificationCompat.Builder(c, CH_MON)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle("CertWatch")
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openApp(c))
                .build();
    }

    public static void updateForeground(Context c, String text) {
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            nm.notify(ID_FOREGROUND, foreground(c, text));
        } catch (Exception ignored) {
        }
    }

    @SuppressLint("MissingPermission")
    public static void alert(Context c, SiteEntry s) {
        String title;
        String text;
        switch (s.status) {
            case SiteEntry.EXPIRED:
                title = "Certificado VENCIDO";
                text = s.title() + " venció el " + Fmt.day(s.notAfter);
                break;
            case SiteEntry.CRITICAL:
                title = "Certificado crítico";
                text = s.title() + " vence en " + s.daysLeft + " día(s) (" + Fmt.day(s.notAfter) + ")";
                break;
            case SiteEntry.WARNING:
                title = "Certificado por vencer";
                text = s.title() + " vence en " + s.daysLeft + " días (" + Fmt.day(s.notAfter) + ")";
                break;
            case SiteEntry.INVALID:
                title = "Certificado inválido";
                text = s.title() + ": " + s.error;
                break;
            default:
                title = "No se pudo verificar el SSL";
                text = s.title() + ": " + s.error;
                break;
        }
        try {
            NotificationManagerCompat nmc = NotificationManagerCompat.from(c);
            if (!nmc.areNotificationsEnabled()) return;
            Notification n = new NotificationCompat.Builder(c, CH_ALERT)
                    .setSmallIcon(R.drawable.ic_notif)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setAutoCancel(true)
                    .setContentIntent(openApp(c))
                    .build();
            nmc.notify(Math.abs(s.id.hashCode()), n);
        } catch (SecurityException ignored) {
        }
    }
}
