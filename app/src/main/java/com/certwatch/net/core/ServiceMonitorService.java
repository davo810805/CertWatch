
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
import androidx.core.app.NotificationManagerCompat;

import com.certwatch.net.MainActivity;
import com.certwatch.net.R;
import com.certwatch.net.data.EventItem;
import com.certwatch.net.data.ServiceEntry;
import com.certwatch.net.data.ServiceStore;
import com.certwatch.net.data.SiteStore;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Monitoreo periódico independiente del monitoreo SSL.
 *
 * Incluye:
 * - Comprobaciones TCP, UDP, HTTP y HTTPS.
 * - Registro de códigos de respuesta HTTP.
 * - Estadísticas de disponibilidad.
 * - Registro de caídas y recuperaciones.
 * - Control de periodos de supervisión.
 * - Recuperación estadística después de reiniciar.
 * - Eventos en el historial de CertWatch.
 * - Alertas cuando un servicio cae o se recupera.
 * - Actualizaciones atómicas para evitar conflictos
 *   con las comprobaciones manuales.
 * - Protección frente a escrituras después de pausar
 *   o detener el monitoreo.
 */
public class ServiceMonitorService extends Service {

    public static final String ACTION_START =
            "com.certwatch.net.services.START";

    public static final String ACTION_PAUSE =
            "com.certwatch.net.services.PAUSE";

    public static final String ACTION_STOP =
            "com.certwatch.net.services.STOP";

    public static final String ACTION_UPDATED =
            "com.certwatch.net.services.UPDATED";

    public static final String ACTION_INTERVAL_CHANGED =
            "com.certwatch.net.services.INTERVAL_CHANGED";

    private static final String CHANNEL = "service_monitor";
    private static final String ALERT_CHANNEL = "service_monitor_alerts";

    private static final int NOTIFICATION_ID = 7312;

    private final Handler handler =
            new Handler(Looper.getMainLooper());

    private final ExecutorService executor =
            Executors.newSingleThreadExecutor();

    private final Object stateLock = new Object();

    private volatile boolean running;
    private volatile long generation = 0L;

    private boolean checking;

    private final Runnable cycle = new Runnable() {
        @Override
        public void run() {

            if (!running || checking) {
                return;
            }

            checking = true;

            final long currentGeneration = generation;

            try {

                executor.execute(() ->
                        performChecks(currentGeneration));

            } catch (RejectedExecutionException ex) {

                checking = false;
            }
        }
    };

    /**
     * Envía una acción al servicio.
     */
    public static void send(Context context, String action) {

        if (context == null || action == null) {
            return;
        }

        Intent intent = new Intent(
                context,
                ServiceMonitorService.class
        );

        intent.setAction(action);

        if (ACTION_START.equals(action)
                && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {

            context.startForegroundService(intent);

        } else {

            context.startService(intent);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannels();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {

        String action = intent == null
                ? ACTION_START
                : intent.getAction();

        if (ACTION_PAUSE.equals(action)) {

            stopMonitoring("PAUSED");

        } else if (ACTION_STOP.equals(action)) {

            stopMonitoring("STOPPED");

        } else if (ACTION_INTERVAL_CHANGED.equals(action)) {

            if (running) {

                handler.removeCallbacks(cycle);

                if (!checking) {
                    handler.post(cycle);
                }

            } else {

                stopSelf();
            }

        } else {

            boolean alreadyRunning;

            synchronized (stateLock) {

                alreadyRunning = running;

                if (!alreadyRunning) {
                    generation++;
                    running = true;
                }
            }

            startForeground(
                    NOTIFICATION_ID,
                    buildNotification()
            );

            if (!alreadyRunning) {
                recoverMonitoringPeriods();
            }

            ServiceStore.setState(this, "RUNNING");

            handler.removeCallbacks(cycle);
            handler.post(cycle);
        }

        return START_NOT_STICKY;
    }

    /**
     * Recupera los periodos que quedaron activos
     * después de un cierre inesperado.
     *
     * ServiceStore realiza la operación atómicamente,
     * utilizando los registros más recientes.
     */
    private void recoverMonitoringPeriods() {

        synchronized (stateLock) {

            if (!running) {
                return;
            }

            ServiceStore.recoverMonitoringPeriods(
                    getApplicationContext()
            );
        }
    }

    /**
     * Cierra los periodos activos de supervisión.
     *
     * La operación no utiliza copias antiguas.
     */
    private void closeMonitoringPeriods() {

        synchronized (stateLock) {

            ServiceStore.closeMonitoringPeriods(
                    getApplicationContext(),
                    System.currentTimeMillis()
            );
        }
    }

    /**
     * Pausa o detiene el monitoreo automático.
     */
    private void stopMonitoring(String newState) {

        synchronized (stateLock) {

            running = false;
            generation++;

            /*
             * El cierre se realiza mientras se mantiene
             * stateLock, impidiendo que una comprobación
             * automática pendiente escriba después.
             */
            closeMonitoringPeriods();
        }

        handler.removeCallbacks(cycle);

        ServiceStore.setState(this, newState);

        stopForegroundCompat();

        sendUpdateBroadcast();

        stopSelf();
    }

    /**
     * Comprueba si el ciclo pertenece a la ejecución actual.
     */
    private boolean isCurrentGeneration(long token) {
        return running && token == generation;
    }

    /**
     * Ejecuta las comprobaciones fuera del hilo principal.
     */
    private void performChecks(long token) {

        try {

            List<ServiceEntry> entries =
                    ServiceStore.load(getApplicationContext());

            if (entries == null) {
                entries = Collections.emptyList();
            }

            for (ServiceEntry snapshot : entries) {

                if (!isCurrentGeneration(token)) {
                    break;
                }

                if (snapshot == null
                        || snapshot.id == null
                        || !snapshot.isValid()) {
                    continue;
                }

                try {

                    /*
                     * La comprobación de red se ejecuta
                     * fuera del bloqueo del almacenamiento
                     * y fuera de stateLock.
                     */
                    ServiceProbe.Result result =
                            ServiceProbe.check(snapshot, 5000);

                    if (result == null) {
                        continue;
                    }

                    long checkedAt = System.currentTimeMillis();

                    /*
                     * Protege el momento de escritura:
                     *
                     * Si el usuario pausa o detiene el monitor,
                     * stopMonitoring debe esperar a que termine
                     * esta sección.
                     *
                     * Si la pausa ocurre primero, el resultado
                     * automático no se guarda.
                     */
                    synchronized (stateLock) {

                        if (!isCurrentGeneration(token)) {
                            break;
                        }

                        ServiceStore.AutomaticUpdate update =
                                ServiceStore.updateAutomaticResult(
                                        getApplicationContext(),
                                        snapshot.id,
                                        snapshot.host,
                                        snapshot.port,
                                        snapshot.protocol,
                                        result.status,
                                        result.elapsed,
                                        checkedAt,
                                        result.httpCode
                                );

                        /*
                         * Un resultado rechazado no produce
                         * eventos ni notificaciones.
                         */
                        if (update == null) {
                            continue;
                        }

                        ServiceEntry entry = update.entry;

                        /*
                         * Los eventos y alertas corresponden
                         * únicamente a resultados guardados
                         * durante la ejecución vigente.
                         */
                        registerTransition(
                                entry,
                                update.previousStatus,
                                result
                        );

                        registerAlert(
                                entry,
                                update.previousAvailabilityStatus,
                                result.status
                        );
                    }

                } catch (Exception serviceError) {
                    /*
                     * Un servicio con problemas no impide
                     * comprobar los demás.
                     */
                }
            }

        } catch (Exception ignored) {
            // El monitor continúa en el siguiente ciclo.
        }

        handler.post(() -> finishCycle(token));
    }

    /**
     * Registra cambios de estado en el historial compartido.
     */
    private void registerTransition(
            ServiceEntry entry,
            int previousStatus,
            ServiceProbe.Result result
    ) {

        if (previousStatus == result.status) {
            return;
        }

        if (result.status == ServiceEntry.INCONCLUSIVE
                && previousStatus == ServiceEntry.UNKNOWN) {
            return;
        }

        String level;

        if (result.status == ServiceEntry.DOWN) {

            level = EventItem.CRIT;

        } else if (result.status == ServiceEntry.UP) {

            level = EventItem.OK;

        } else {

            level = EventItem.WARN;
        }

        String message;

        if (previousStatus == ServiceEntry.UNKNOWN) {

            message = "Estado inicial: "
                    + statusLabel(result.status);

        } else {

            message = "Cambio de estado: "
                    + statusLabel(previousStatus)
                    + " → "
                    + statusLabel(result.status);
        }

        message += " · " + endpointLabel(entry)
                + " " + entry.protocol
                + " · " + result.detail;

        if (entry.isWebProtocol() && entry.httpCode > 0) {
            message += " · HTTP " + entry.httpCode;
        }

        SiteStore.addEvent(
                getApplicationContext(),
                level,
                "Servicio: " + entry.name,
                message
        );
    }

    /**
     * Genera alertas cuando cambia la disponibilidad.
     */
    private void registerAlert(
            ServiceEntry entry,
            int previousAvailability,
            int newStatus
    ) {

        if (newStatus == ServiceEntry.DOWN
                && previousAvailability != ServiceEntry.DOWN) {

            showServiceAlert(entry, false);

        } else if (newStatus == ServiceEntry.UP
                && previousAvailability == ServiceEntry.DOWN) {

            showServiceAlert(entry, true);
        }
    }

    /**
     * Notificación de caída o recuperación.
     */
    private void showServiceAlert(
            ServiceEntry entry,
            boolean recovered
    ) {

        if (!AlertManager.isAutomaticEnabled(this)) {
            return;
        }

        String title;
        String message;

        if (recovered) {

            title = "Servicio recuperado";

            message = entry.name
                    + " vuelve a responder en "
                    + endpointLabel(entry);

        } else {

            title = "Servicio no disponible";

            message = entry.name
                    + " no responde en "
                    + endpointLabel(entry);
        }

        Intent open = new Intent(this, MainActivity.class);

        PendingIntent pendingIntent =
                PendingIntent.getActivity(
                        this,
                        entry.id.hashCode(),
                        open,
                        PendingIntent.FLAG_UPDATE_CURRENT
                                | PendingIntent.FLAG_IMMUTABLE
                );

        Notification notification =
                new NotificationCompat.Builder(this, ALERT_CHANNEL)
                        .setSmallIcon(R.drawable.ic_dashboard)
                        .setContentTitle("CertWatch · " + title)
                        .setContentText(message)
                        .setStyle(
                                new NotificationCompat.BigTextStyle()
                                        .bigText(message)
                        )
                        .setContentIntent(pendingIntent)
                        .setAutoCancel(true)
                        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                        .build();

        int notificationId =
                7400 + (entry.id.hashCode() & 0x0FFFFFFF);

        try {

            NotificationManagerCompat
                    .from(this)
                    .notify(notificationId, notification);

        } catch (SecurityException ignored) {
            // Puede faltar el permiso de notificaciones.
        }
    }

    private String endpointLabel(ServiceEntry entry) {
        return ServiceEntry.ICMP.equals(entry.protocol)
                ? entry.host
                : entry.host + ":" + entry.port;
    }

    /**
     * Convierte los estados internos en textos.
     */
    private String statusLabel(int status) {

        if (status == ServiceEntry.UP) {
            return "ARRIBA";
        }

        if (status == ServiceEntry.DOWN) {
            return "CAÍDO";
        }

        if (status == ServiceEntry.INCONCLUSIVE) {
            return "INCONCLUSO";
        }

        return "DESCONOCIDO";
    }

    /**
     * Finaliza el ciclo y programa el siguiente.
     */
    private void finishCycle(long token) {

        checking = false;

        if (!running) {
            return;
        }

        if (token != generation) {

            handler.removeCallbacks(cycle);
            handler.post(cycle);

            return;
        }

        sendUpdateBroadcast();

        handler.postDelayed(
                cycle,
                ServiceStore.intervalSeconds(this) * 1000L
        );
    }

    /**
     * Actualiza las pantallas que muestran estados y eventos.
     */
    private void sendUpdateBroadcast() {

        Intent serviceUpdate = new Intent(ACTION_UPDATED);
        serviceUpdate.setPackage(getPackageName());
        sendBroadcast(serviceUpdate);

        Intent generalUpdate =
                new Intent(MonitorService.ACTION_UPDATED);

        generalUpdate.setPackage(getPackageName());
        sendBroadcast(generalUpdate);
    }

    /**
     * Crea los canales de notificaciones.
     */
    private void createChannels() {

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {

            NotificationManager manager =
                    getSystemService(NotificationManager.class);

            if (manager == null) {
                return;
            }

            NotificationChannel channel =
                    new NotificationChannel(
                            CHANNEL,
                            "Monitoreo de servicios",
                            NotificationManager.IMPORTANCE_LOW
                    );

            NotificationChannel alertChannel =
                    new NotificationChannel(
                            ALERT_CHANNEL,
                            "Alertas de servicios",
                            NotificationManager.IMPORTANCE_DEFAULT
                    );

            manager.createNotificationChannel(channel);
            manager.createNotificationChannel(alertChannel);
        }
    }

    /**
     * Construye la notificación permanente del monitor.
     */
    private Notification buildNotification() {

        Intent open = new Intent(this, MainActivity.class);

        PendingIntent pendingIntent =
                PendingIntent.getActivity(
                        this,
                        NOTIFICATION_ID,
                        open,
                        PendingIntent.FLAG_UPDATE_CURRENT
                                | PendingIntent.FLAG_IMMUTABLE
                );

        return new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_dashboard)
                .setContentTitle("CertWatch · Servicios")
                .setContentText("Monitoreo automático en ejecución")
                .setContentIntent(pendingIntent)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build();
    }

    /**
     * Compatibilidad con distintas versiones de Android.
     */
    private void stopForegroundCompat() {

        if (Build.VERSION.SDK_INT >= 24) {

            stopForeground(STOP_FOREGROUND_REMOVE);

        } else {

            stopForeground(true);
        }
    }

    @Override
    public void onDestroy() {

        boolean wasRunning;

        synchronized (stateLock) {

            wasRunning = running;

            running = false;
            generation++;

            if (wasRunning) {
                closeMonitoringPeriods();
            }
        }

        handler.removeCallbacks(cycle);

        checking = false;

        executor.shutdownNow();

        if (wasRunning) {

            ServiceStore.setState(this, "PAUSED");

            sendUpdateBroadcast();
        }

        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
