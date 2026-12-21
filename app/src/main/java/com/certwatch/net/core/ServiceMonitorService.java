package com.certwatch.net.core;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import androidx.core.app.NotificationCompat;
import com.certwatch.net.MainActivity;
import com.certwatch.net.R;
import com.certwatch.net.data.ServiceEntry;
import com.certwatch.net.data.EventItem;
import com.certwatch.net.data.SiteStore;
import com.certwatch.net.core.MonitorService;
import com.certwatch.net.data.ServiceStore;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Monitoreo periódico de servicios. Independiente del MonitorService SSL. */
public class ServiceMonitorService extends Service {
    public static final String ACTION_START = "com.certwatch.net.services.START";
    public static final String ACTION_PAUSE = "com.certwatch.net.services.PAUSE";
    public static final String ACTION_STOP = "com.certwatch.net.services.STOP";
    public static final String ACTION_UPDATED = "com.certwatch.net.services.UPDATED";
    private static final String CHANNEL = "service_monitor";
    private static final int NOTIFICATION_ID = 7312;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private volatile boolean running;
    private boolean checking;

    private final Runnable cycle = new Runnable() {
        @Override public void run() {
            if (!running || checking) return;
            checking = true;
            executor.execute(() -> {
                List<ServiceEntry> entries = ServiceStore.load(getApplicationContext());
                for (ServiceEntry e : entries) {
                    if (!running) break;
                    ServiceProbe.Result result = ServiceProbe.check(e, 5000);
                    int previousStatus = e.status;
                    e.status = result.status;
                    e.responseMs = result.elapsed;
                    e.lastCheck = System.currentTimeMillis();
                    e.checks++;
                    if (result.status == ServiceEntry.DOWN) e.failures++;
                    if (previousStatus != result.status && previousStatus != ServiceEntry.UNKNOWN) {
                        String level = result.status == ServiceEntry.DOWN ? EventItem.CRIT
                                : result.status == ServiceEntry.UP ? EventItem.OK : EventItem.WARN;
                        SiteStore.addEvent(getApplicationContext(), level, "Servicio: " + e.name,
                                e.host + ":" + e.port + " TCP/UDP " + e.protocol + " · " + result.detail);
                    } else if (previousStatus == ServiceEntry.UNKNOWN && result.status != ServiceEntry.INCONCLUSIVE) {
                        String level = result.status == ServiceEntry.DOWN ? EventItem.CRIT : EventItem.OK;
                        SiteStore.addEvent(getApplicationContext(), level, "Servicio: " + e.name,
                                "Estado inicial: " + (result.status == ServiceEntry.UP ? "ARRIBA" : "CAÍDO")
                                        + " · " + e.host + ":" + e.port + " " + e.protocol);
                    }
                }
                ServiceStore.save(getApplicationContext(), entries);
                handler.post(() -> {
                    checking = false;
                    sendBroadcast(new Intent(ACTION_UPDATED));
                    sendBroadcast(new Intent(MonitorService.ACTION_UPDATED));
                    if (running) handler.postDelayed(cycle, ServiceStore.intervalSeconds(ServiceMonitorService.this) * 1000L);
                });
            });
        }
    };

    public static void send(Context context, String action) {
        Intent i = new Intent(context, ServiceMonitorService.class).setAction(action);
        if (ACTION_START.equals(action) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            context.startForegroundService(i);
        else context.startService(i);
    }

    @Override public void onCreate() { super.onCreate(); createChannel(); }
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_PAUSE.equals(action)) {
            running = false; handler.removeCallbacks(cycle); ServiceStore.setState(this, "PAUSED");
            stopForegroundCompat(); stopSelf(); sendBroadcast(new Intent(ACTION_UPDATED));
        } else if (ACTION_STOP.equals(action)) {
            running = false; handler.removeCallbacks(cycle); ServiceStore.setState(this, "STOPPED");
            stopForegroundCompat(); stopSelf(); sendBroadcast(new Intent(ACTION_UPDATED));
        } else {
            running = true; ServiceStore.setState(this, "RUNNING");
            startForeground(NOTIFICATION_ID, buildNotification());
            handler.removeCallbacks(cycle); handler.post(cycle);
        }
        return START_NOT_STICKY;
    }
    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel c = new NotificationChannel(CHANNEL, "Monitoreo de servicios", NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(c);
        }
    }
    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 7312, open,
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
        return new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_dashboard).setContentTitle("CertWatch · Servicios")
                .setContentText("Monitoreo automático en ejecución")
                .setContentIntent(pi).setOngoing(true).setPriority(NotificationCompat.PRIORITY_LOW).build();
    }
    private void stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true);
    }
    @Override public void onDestroy() {
        running = false; handler.removeCallbacks(cycle); executor.shutdownNow(); super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
