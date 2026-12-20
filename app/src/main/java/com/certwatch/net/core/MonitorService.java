package com.certwatch.net.core;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;

import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;

import com.certwatch.net.Fmt;
import com.certwatch.net.Prefs;
import com.certwatch.net.data.EventItem;
import com.certwatch.net.data.SiteEntry;
import com.certwatch.net.data.SiteStore;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Servicio en primer plano que ejecuta el monitoreo periódico. Usa AlarmManager (setAndAllowWhileIdle)
 * para despertar al dispositivo en cada intervalo, aun con la pantalla apagada.
 */
public class MonitorService extends Service {
    public static final String ACTION_START = "com.certwatch.net.START";
    public static final String ACTION_PAUSE = "com.certwatch.net.PAUSE";
    public static final String ACTION_STOP = "com.certwatch.net.STOP";
    public static final String ACTION_APPLY = "com.certwatch.net.APPLY";
    public static final String ACTION_TICK = "com.certwatch.net.TICK";
    public static final String ACTION_UPDATED = "com.certwatch.net.UPDATED";

    private ExecutorService worker;

    // ---------- API estática usada por la interfaz ----------
    public static void start(Context c) {
        Intent i = new Intent(c, MonitorService.class).setAction(ACTION_START);
        ContextCompat.startForegroundService(c, i);
    }

    public static void send(Context c, String action) {
        c.startService(new Intent(c, MonitorService.class).setAction(action));
    }

    public static void notifyUi(Context c) {
        c.sendBroadcast(new Intent(ACTION_UPDATED).setPackage(c.getPackageName()));
    }

    // ---------- Ciclo de vida ----------
    @Override
    public void onCreate() {
        super.onCreate();
        worker = Executors.newSingleThreadExecutor();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    private void goForeground(String text) {
        ServiceCompat.startForeground(this, Notifier.ID_FOREGROUND, Notifier.foreground(this, text),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        String state = Prefs.state(this);

        if (ACTION_STOP.equals(action)) {
            cancelAlarm();
            Prefs.setState(this, Prefs.STATE_STOPPED);
            Prefs.setNextRun(this, 0);
            SiteStore.addEvent(this, EventItem.INFO, "Monitor", "Monitoreo detenido");
            stopForeground(true);
            stopSelf();
            notifyUi(this);
            return START_NOT_STICKY;
        }

        if (ACTION_PAUSE.equals(action)) {
            goForeground("Monitoreo en pausa");
            cancelAlarm();
            Prefs.setState(this, Prefs.STATE_PAUSED);
            Prefs.setNextRun(this, 0);
            SiteStore.addEvent(this, EventItem.INFO, "Monitor", "Monitoreo en pausa");
            notifyUi(this);
            return START_STICKY;
        }

        if (ACTION_START.equals(action)) {
            goForeground("Monitoreando certificados SSL…");
            Prefs.setState(this, Prefs.STATE_RUNNING);
            SiteStore.addEvent(this, EventItem.INFO, "Monitor", "Monitoreo iniciado (cada "
                    + describeInterval(Prefs.intervalMin(this)) + ")");
            runCycleAsync();
            return START_STICKY;
        }

        if (ACTION_APPLY.equals(action)) {
            if (Prefs.STATE_RUNNING.equals(state)) {
                goForeground("Monitoreando certificados SSL…");
                scheduleNext();
                return START_STICKY;
            }
            if (!Prefs.STATE_PAUSED.equals(state)) stopSelf();
            return START_NOT_STICKY;
        }

        // ACTION_TICK o reinicio del sistema (intent == null)
        if (Prefs.STATE_RUNNING.equals(state)) {
            goForeground("Monitoreando certificados SSL…");
            if (ACTION_TICK.equals(action)) runCycleAsync(); else scheduleNext();
            return START_STICKY;
        }
        if (Prefs.STATE_PAUSED.equals(state)) {
            goForeground("Monitoreo en pausa");
            return START_STICKY;
        }
        stopSelf();
        return START_NOT_STICKY;
    }

    private void runCycleAsync() {
        worker.execute(new Runnable() {
            @Override public void run() {
                try {
                    if (!Prefs.STATE_RUNNING.equals(Prefs.state(MonitorService.this))) return;
                    int n = CheckRunner.runAll(MonitorService.this, true, true, true, null);
                    Prefs.setLastRun(MonitorService.this, System.currentTimeMillis());
                    int alerts = 0;
                    List<SiteEntry> l = SiteStore.load(MonitorService.this);
                    for (SiteEntry s : l) {
                        if (s.enabled && !SiteEntry.OK.equals(s.status) && !SiteEntry.UNKNOWN.equals(s.status)) alerts++;
                    }
                    SiteStore.addEvent(MonitorService.this, EventItem.INFO, "Monitor",
                            "Ciclo completado: " + n + " sitio(s), " + alerts + " con alerta");
                } catch (Throwable ignored) {
                } finally {
                    if (Prefs.STATE_RUNNING.equals(Prefs.state(MonitorService.this))) {
                        scheduleNext();
                        Notifier.updateForeground(MonitorService.this, "Última verificación "
                                + Fmt.time(System.currentTimeMillis()) + " · próxima "
                                + Fmt.time(Prefs.nextRun(MonitorService.this)));
                    }
                    notifyUi(MonitorService.this);
                }
            }
        });
    }

    private PendingIntent tickIntent() {
        Intent i = new Intent(this, MonitorService.class).setAction(ACTION_TICK);
        return PendingIntent.getService(this, 100, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private void scheduleNext() {
        long at = System.currentTimeMillis() + Prefs.intervalMin(this) * 60_000L;
        Prefs.setNextRun(this, at);
        AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, tickIntent());
    }

    private void cancelAlarm() {
        AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
        am.cancel(tickIntent());
    }

    public static String describeInterval(int min) {
        if (min < 60) return min + (min == 1 ? " minuto" : " minutos");
        if (min % 60 == 0) {
            int h = min / 60;
            return h + (h == 1 ? " hora" : " horas");
        }
        return min + " minutos";
    }
}
