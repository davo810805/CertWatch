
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
 * Servicio independiente para el monitoreo periódico SSL.
 *
 * Utiliza AlarmManager para programar las comprobaciones
 * y un único hilo de trabajo para ejecutarlas.
 */
public class MonitorService extends Service {

    public static final String ACTION_START =
            "com.certwatch.net.START";

    public static final String ACTION_PAUSE =
            "com.certwatch.net.PAUSE";

    public static final String ACTION_STOP =
            "com.certwatch.net.STOP";

    public static final String ACTION_APPLY =
            "com.certwatch.net.APPLY";

    public static final String ACTION_TICK =
            "com.certwatch.net.TICK";

    public static final String ACTION_UPDATED =
            "com.certwatch.net.UPDATED";

    private ExecutorService worker;

    private volatile Future<?> cycleTask;

    private final AtomicBoolean cycleRunning =
            new AtomicBoolean(false);

    private volatile boolean destroyed = false;

    // -------------------------------------------------
    // API ESTÁTICA
    // -------------------------------------------------

    public static void start(Context c) {

        if (c == null) {
            return;
        }

        Intent intent = new Intent(c, MonitorService.class)
                .setAction(ACTION_START);

        ContextCompat.startForegroundService(c, intent);
    }

    public static void send(Context c, String action) {

        if (c == null || action == null) {
            return;
        }

        c.startService(
                new Intent(c, MonitorService.class)
                        .setAction(action)
        );
    }

    public static void notifyUi(Context c) {

        if (c == null) {
            return;
        }

        try {

            c.sendBroadcast(
                    new Intent(ACTION_UPDATED)
                            .setPackage(c.getPackageName())
            );

        } catch (RuntimeException ignored) {
            // No afectar el servicio por un error visual.
        }
    }

    // -------------------------------------------------
    // CICLO DE VIDA
    // -------------------------------------------------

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

        cancelCycle();

        if (worker != null) {
            worker.shutdownNow();
        }

        /*
         * IMPORTANTE:
         *
         * Si Android destruye inesperadamente el servicio
         * mientras el monitor sigue RUNNING, no cancelamos
         * la alarma que permitirá iniciar el siguiente ciclo.
         *
         * Al detener o pausar sí se cancela.
         */

        if (!Prefs.STATE_RUNNING.equals(Prefs.state(this))) {
            cancelAlarm();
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

    private void removeForeground() {

        try {
            stopForeground(true);
        } catch (RuntimeException ignored) {
        }
    }

    // -------------------------------------------------
    // RECEPCIÓN DE ACCIONES
    // -------------------------------------------------

    @Override
    public int onStartCommand(
            Intent intent,
            int flags,
            int startId
    ) {

        String action = intent == null
                ? null
                : intent.getAction();

        String state = Prefs.state(this);

        // ---------------------------------------------
        // DETENER
        // ---------------------------------------------

        if (ACTION_STOP.equals(action)) {

            Prefs.setState(this, Prefs.STATE_STOPPED);
            Prefs.setNextRun(this, 0);

            cancelAlarm();
            cancelCycle();

            SiteStore.addEvent(
                    this,
                    EventItem.INFO,
                    "Monitor",
                    "Monitoreo detenido"
            );

            removeForeground();

            notifyUi(this);

            stopSelf();

            return START_NOT_STICKY;
        }

        // ---------------------------------------------
        // PAUSAR
        // ---------------------------------------------

        if (ACTION_PAUSE.equals(action)) {

            Prefs.setState(this, Prefs.STATE_PAUSED);
            Prefs.setNextRun(this, 0);

            cancelAlarm();
            cancelCycle();

            SiteStore.addEvent(
                    this,
                    EventItem.INFO,
                    "Monitor",
                    "Monitoreo en pausa"
            );

            removeForeground();

            notifyUi(this);

            stopSelf();

            return START_NOT_STICKY;
        }

        // ---------------------------------------------
        // INICIAR
        // ---------------------------------------------

        if (ACTION_START.equals(action)) {

            goForeground(
                    "Monitoreando certificados SSL…"
            );

            boolean wasRunning =
                    Prefs.STATE_RUNNING.equals(state);

            Prefs.setState(this, Prefs.STATE_RUNNING);

            if (!wasRunning) {

                SiteStore.addEvent(
                        this,
                        EventItem.INFO,
                        "Monitor",
                        "Monitoreo iniciado (cada "
                                + describeInterval(
                                Prefs.intervalMin(this)
                        )
                                + ")"
                );
            }

            /*
             * Programamos una alarma antes de iniciar
             * el trabajo. Así, si Android destruye el
             * servicio durante la comprobación, queda
             * prevista otra ejecución.
             */

            scheduleNext();

            runCycleAsync();

            return START_STICKY;
        }

        // ---------------------------------------------
        // APLICAR CAMBIOS DE CONFIGURACIÓN
        // ---------------------------------------------

        if (ACTION_APPLY.equals(action)) {

            if (Prefs.STATE_RUNNING.equals(state)) {

                goForeground(
                        "Monitoreando certificados SSL…"
                );

                scheduleNext();

                return START_STICKY;
            }

            cancelAlarm();

            if (Prefs.STATE_PAUSED.equals(state)) {
                removeForeground();
            } else {
                Prefs.setNextRun(this, 0);
                removeForeground();
            }

            stopSelf();

            return START_NOT_STICKY;
        }

        // ---------------------------------------------
        // TICK O RESTAURACIÓN DEL SERVICIO
        // ---------------------------------------------

        if (Prefs.STATE_RUNNING.equals(state)) {

            goForeground(
                    "Monitoreando certificados SSL…"
            );

            if (ACTION_TICK.equals(action)) {

                /*
                 * Programar primero el siguiente ciclo.
                 */

                scheduleNext();

                runCycleAsync();

            } else {

                /*
                 * Reinicio del servicio o acción desconocida.
                 */

                scheduleNext();
            }

            return START_STICKY;
        }

        // ---------------------------------------------
        // ESTADO PAUSADO
        // ---------------------------------------------

        if (Prefs.STATE_PAUSED.equals(state)) {

            cancelAlarm();

            Prefs.setNextRun(this, 0);

            removeForeground();

            stopSelf();

            return START_NOT_STICKY;
        }

        // ---------------------------------------------
        // ESTADO DETENIDO
        // ---------------------------------------------

        cancelAlarm();

        Prefs.setNextRun(this, 0);

        removeForeground();

        stopSelf();

        return START_NOT_STICKY;
    }

    // -------------------------------------------------
    // EJECUCIÓN DEL MONITOREO
    // -------------------------------------------------

    private void runCycleAsync() {

        if (destroyed
                || worker == null
                || worker.isShutdown()) {
            return;
        }

        /*
         * Evitar ciclos simultáneos.
         */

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

                        int checked = CheckRunner.runAll(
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

                            for (SiteEntry site : sites) {

                                if (Thread.currentThread().isInterrupted()
                                        || destroyed) {
                                    return null;
                                }

                                if (site != null
                                        && site.enabled
                                        && !SiteEntry.OK.equals(site.status)
                                        && !SiteEntry.UNKNOWN.equals(site.status)) {

                                    alerts++;
                                }
                            }
                        }

                        SiteStore.addEvent(
                                MonitorService.this,
                                EventItem.INFO,
                                "Monitor",
                                "Ciclo completado: "
                                        + checked
                                        + " sitio(s), "
                                        + alerts
                                        + " con alerta"
                        );

                    } catch (Exception ignored) {

                        // Un error no debe derribar el servicio.

                    } finally {

                        /*
                         * Solo la tarea vigente puede
                         * modificar el estado del ciclo.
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

                                    boolean scheduled = scheduleNext();

                                    long next = Prefs.nextRun(
                                            MonitorService.this
                                    );

                                    String nextText = scheduled
                                            && next > 0
                                            ? Fmt.time(next)
                                            : "no disponible";

                                    Notifier.updateForeground(
                                            MonitorService.this,
                                            "Última verificación "
                                                    + Fmt.time(
                                                    System.currentTimeMillis()
                                            )
                                                    + " · próxima "
                                                    + nextText
                                    );

                                } catch (RuntimeException ignored) {
                                    // No derribar el servicio.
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

    // -------------------------------------------------
    // CANCELACIÓN
    // -------------------------------------------------

    private void cancelCycle() {

        Future<?> task = cycleTask;

        /*
         * Invalidar la tarea anterior antes de cancelarla.
         */

        cycleTask = null;

        if (task != null) {
            task.cancel(true);
        }

        cycleRunning.set(false);
    }

    // -------------------------------------------------
    // ALARMAS
    // -------------------------------------------------

    private PendingIntent tickIntent() {

        Intent intent = new Intent(
                this,
                MonitorService.class
        ).setAction(ACTION_TICK);

        return PendingIntent.getService(
                this,
                100,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE
        );
    }

    /**
     * Programa la siguiente ejecución.
     *
     * Devuelve true si la alarma pudo programarse.
     */
    private boolean scheduleNext() {

        if (!Prefs.STATE_RUNNING.equals(Prefs.state(this))) {

            Prefs.setNextRun(this, 0);

            return false;
        }

        long interval = Math.max(
                1,
                Prefs.intervalMin(this)
        );

        long at = System.currentTimeMillis()
                + interval * 60_000L;

        AlarmManager manager = (AlarmManager)
                getSystemService(Context.ALARM_SERVICE);

        if (manager == null) {

            Prefs.setNextRun(this, 0);

            return false;
        }

        try {

            manager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    at,
                    tickIntent()
            );

            Prefs.setNextRun(this, at);

            return true;

        } catch (RuntimeException e) {

            Prefs.setNextRun(this, 0);

            SiteStore.addEvent(
                    this,
                    EventItem.WARNING,
                    "Monitor",
                    "No se pudo programar la próxima verificación"
            );

            return false;
        }
    }

    private void cancelAlarm() {

        try {

            AlarmManager manager = (AlarmManager)
                    getSystemService(Context.ALARM_SERVICE);

            if (manager != null) {
                manager.cancel(tickIntent());
            }

        } catch (RuntimeException ignored) {
        }
    }

    // -------------------------------------------------
    // UTILIDADES
    // -------------------------------------------------

    public static String describeInterval(int min) {

        if (min < 60) {

            return min
                    + (min == 1 ? " minuto" : " minutos");
        }

        if (min % 60 == 0) {

            int hours = min / 60;

            return hours
                    + (hours == 1 ? " hora" : " horas");
        }

        return min + " minutos";
    }
}
