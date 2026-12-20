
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
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Servicio en primer plano que ejecuta el monitoreo periódico.
 * Usa AlarmManager para programar las verificaciones.
 */
public class MonitorService extends Service {

    public static final String ACTION_START = "com.certwatch.net.START";
    public static final String ACTION_PAUSE = "com.certwatch.net.PAUSE";
    public static final String ACTION_STOP = "com.certwatch.net.STOP";
    public static final String ACTION_APPLY = "com.certwatch.net.APPLY";
    public static final String ACTION_TICK = "com.certwatch.net.TICK";
    public static final String ACTION_UPDATED = "com.certwatch.net.UPDATED";

    private ExecutorService worker;
    private volatile Future<?> cycleTask;

    private final AtomicBoolean cycleRunning =
            new AtomicBoolean(false);

    private volatile boolean destroyed = false;

    // ---------- API estática usada por la interfaz ----------

    public static void start(Context c) {
        if (c == null) return;

        Intent i = new Intent(c, MonitorService.class)
                .setAction(ACTION_START);

        ContextCompat.startForegroundService(c, i);
    }

    public static void send(Context c, String action) {
        if (c == null || action == null) return;

        c.startService(
                new Intent(c, MonitorService.class).setAction(action)
        );
    }

    public static void notifyUi(Context c) {
        if (c == null) return;

        try {
            c.sendBroadcast(
                    new Intent(ACTION_UPDATED)
                            .setPackage(c.getPackageName())
            );
        } catch (RuntimeException ignored) {
            // La actualización visual no debe afectar al servicio.
        }
    }

    // ---------- Ciclo de vida ----------

    @Override
    public void onCreate() {
        super.onCreate();

        destroyed = false;
        worker = Executors.newSingleThreadExecutor();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {

        destroyed = true;

        cancelAlarm();
        cancelCycle();

        if (worker != null) {
            worker.shutdownNow();
        }

        super.onDestroy();
    }

    private void goForeground(String text) {
        ServiceCompat.startForeground(
                this,
                Notifier.ID_FOREGROUND,
                Notifier.foreground(this, text),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        );
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {

        String action = intent == null ? null : intent.getAction();
        String state = Prefs.state(this);

        if (ACTION_STOP.equals(action)) {

            cancelAlarm();
            cancelCycle();

            Prefs.setState(this, Prefs.STATE_STOPPED);
            Prefs.setNextRun(this, 0);

            SiteStore.addEvent(
                    this,
                    EventItem.INFO,
                    "Monitor",
                    "Monitoreo detenido"
            );

            stopForeground(true);
            stopSelf();
            notifyUi(this);

            return START_NOT_STICKY;
        }

        if (ACTION_PAUSE.equals(action)) {

            goForeground("Monitoreo en pausa");

            cancelAlarm();
            cancelCycle();

            Prefs.setState(this, Prefs.STATE_PAUSED);
            Prefs.setNextRun(this, 0);

            SiteStore.addEvent(
                    this,
                    EventItem.INFO,
                    "Monitor",
                    "Monitoreo en pausa"
            );

            notifyUi(this);

            return START_STICKY;
        }

        if (ACTION_START.equals(action)) {

            goForeground("Monitoreando certificados SSL…");

            Prefs.setState(this, Prefs.STATE_RUNNING);

            SiteStore.addEvent(
                    this,
                    EventItem.INFO,
                    "Monitor",
                    "Monitoreo iniciado (cada "
                            + describeInterval(Prefs.intervalMin(this))
                            + ")"
            );

            runCycleAsync();

            return START_STICKY;
        }

        if (ACTION_APPLY.equals(action)) {

            if (Prefs.STATE_RUNNING.equals(state)) {
                goForeground("Monitoreando certificados SSL…");
                scheduleNext();
                return START_STICKY;
            }

            if (!Prefs.STATE_PAUSED.equals(state)) {
                stopSelf();
            }

            return START_NOT_STICKY;
        }

        // ACTION_TICK o reinicio del sistema.
        if (Prefs.STATE_RUNNING.equals(state)) {

            goForeground("Monitoreando certificados SSL…");

            if (ACTION_TICK.equals(action)) {
                runCycleAsync();
            } else {
                scheduleNext();
            }

            return START_STICKY;
        }

        if (Prefs.STATE_PAUSED.equals(state)) {
            goForeground("Monitoreo en pausa");
            return START_STICKY;
        }

        stopSelf();
        return START_NOT_STICKY;
    }

    // ---------- Ejecución del monitoreo ----------

    private void runCycleAsync() {

        if (destroyed || worker == null || worker.isShutdown()) {
            return;
        }

        // Evitar ciclos simultáneos o duplicados.
        if (!cycleRunning.compareAndSet(false, true)) {
            return;
        }

        final FutureTask<?>[] taskHolder =
                new FutureTask<?>[1];

        FutureTask<Void> task = new FutureTask<Void>(
                (Callable<Void>) () -> {

                    try {

                        if (destroyed
                                || !Prefs.STATE_RUNNING.equals(
                                Prefs.state(MonitorService.this))) {
                            return null;
                        }

                        if (Thread.currentThread().isInterrupted()) {
                            return null;
                        }

                        int n = CheckRunner.runAll(
                                MonitorService.this,
                                true,
                                true,
                                true,
                                null
                        );

                        if (Thread.currentThread().isInterrupted()
                                || destroyed) {
                            return null;
                        }

                        Prefs.setLastRun(
                                MonitorService.this,
                                System.currentTimeMillis()
                        );

                        int alerts = 0;

                        List<SiteEntry> sites =
                                SiteStore.load(MonitorService.this);

                        if (sites != null) {

                            for (SiteEntry s : sites) {

                                if (Thread.currentThread().isInterrupted()
                                        || destroyed) {
                                    return null;
                                }

                                if (s != null
                                        && s.enabled
                                        && !SiteEntry.OK.equals(s.status)
                                        && !SiteEntry.UNKNOWN.equals(s.status)) {
                                    alerts++;
                                }
                            }
                        }

                        SiteStore.addEvent(
                                MonitorService.this,
                                EventItem.INFO,
                                "Monitor",
                                "Ciclo completado: " + n
                                        + " sitio(s), " + alerts
                                        + " con alerta"
                        );

                    } catch (Exception e) {

                        // Un error del ciclo no debe derribar el servicio.

                    } finally {

                        /*
                         * Solo la tarea actual puede modificar
                         * el estado de ejecución del ciclo.
                         */
                        boolean currentTask =
                                cycleTask == taskHolder[0];

                        if (currentTask) {

                            cycleTask = null;
                            cycleRunning.set(false);

                            if (!destroyed
                                    && !Thread.currentThread().isInterrupted()
                                    && Prefs.STATE_RUNNING.equals(
                                    Prefs.state(MonitorService.this))) {

                                try {

                                    scheduleNext();

                                    Notifier.updateForeground(
                                            MonitorService.this,
                                            "Última verificación "
                                                    + Fmt.time(System.currentTimeMillis())
                                                    + " · próxima "
                                                    + Fmt.time(Prefs.nextRun(
                                                    MonitorService.this))
                                    );

                                } catch (RuntimeException ignored) {
                                    // Error al programar la siguiente alarma.
                                }
                            }
                        }

                        if (!destroyed) {
                            notifyUi(MonitorService.this);
                        }
                    }

                    return null;
                }
        );

        taskHolder[0] = task;
        cycleTask = task;

        try {

            worker.execute(task);

        } catch (RejectedExecutionException e) {

            if (cycleTask == task) {
                cycleTask = null;
                cycleRunning.set(false);
            }
        }
    }

    private void cancelCycle() {

        Future<?> task = cycleTask;

        if (task != null) {

            // Invalidar primero la referencia de la tarea anterior.
            cycleTask = null;

            task.cancel(true);

            cycleRunning.set(false);
        }
    }

    // ---------- Alarmas ----------

    private PendingIntent tickIntent() {

        Intent i = new Intent(this, MonitorService.class)
                .setAction(ACTION_TICK);

        return PendingIntent.getService(
                this,
                100,
                i,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE
        );
    }

    private void scheduleNext() {

        long interval = Math.max(1, Prefs.intervalMin(this));

        long at = System.currentTimeMillis()
                + interval * 60_000L;

        Prefs.setNextRun(this, at);

        AlarmManager am = (AlarmManager)
                getSystemService(Context.ALARM_SERVICE);

        if (am != null) {
            am.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    at,
                    tickIntent()
            );
        }
    }

    private void cancelAlarm() {

        AlarmManager am = (AlarmManager)
                getSystemService(Context.ALARM_SERVICE);

        if (am != null) {
            am.cancel(tickIntent());
        }
    }

    public static String describeInterval(int min) {

        if (min < 60) {
            return min + (min == 1 ? " minuto" : " minutos");
        }

        if (min % 60 == 0) {
            int h = min / 60;
            return h + (h == 1 ? " hora" : " horas");
        }

        return min + " minutos";
    }
}
