
package com.certwatch.net.core;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.certwatch.net.Fmt;
import com.certwatch.net.Prefs;
import com.certwatch.net.data.EventItem;
import com.certwatch.net.data.SiteEntry;
import com.certwatch.net.data.SiteStore;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Ejecuta verificaciones en paralelo, guarda resultados y registra eventos. */
public final class CheckRunner {

    private static final long RENOTIFY_MS = 24L * 60 * 60 * 1000;

    private static final Handler MAIN_HANDLER =
            new Handler(Looper.getMainLooper());

    private CheckRunner() {
    }

    public interface Progress {
        void onProgress(int done, int total);
    }

    /** Verifica todos los sitios activos. */
    public static int runAll(
            Context ctx,
            boolean http,
            boolean ssl,
            boolean notify,
            Progress p
    ) {

        if (ctx == null) return 0;

        List<SiteEntry> all = SiteStore.load(ctx);
        List<SiteEntry> targets = new ArrayList<>();

        if (all != null) {
            for (SiteEntry s : all) {
                if (s != null && s.enabled) {
                    targets.add(s);
                }
            }
        }

        return run(ctx, targets, http, ssl, notify, p);
    }

    public static int runOne(
            Context ctx,
            String id,
            boolean http,
            boolean ssl
    ) {

        if (ctx == null || id == null || id.trim().isEmpty()) {
            return 0;
        }

        SiteEntry s = SiteStore.find(ctx, id);

        if (s == null) return 0;

        List<SiteEntry> targets = new ArrayList<>();
        targets.add(s);

        return run(ctx, targets, http, ssl, false, null);
    }

    private static int run(
            final Context ctx,
            List<SiteEntry> targets,
            final boolean http,
            final boolean ssl,
            final boolean notify,
            final Progress p
    ) {

        if (ctx == null || targets == null || targets.isEmpty()) {
            return 0;
        }

        if (Thread.currentThread().isInterrupted()) {
            return 0;
        }

        final Context app = ctx.getApplicationContext();

        if (app == null) return 0;

        final int total = targets.size();

        long timeout = Math.max(
                2L,
                (long) Prefs.timeoutSec(app)
        ) * 1000L;

        final int timeoutMs = (int) Math.min(
                Integer.MAX_VALUE,
                timeout
        );

        final int warn = Prefs.warnDays(app);
        final int crit = Prefs.critDays(app);

        final AtomicInteger done = new AtomicInteger();

        ExecutorService pool =
                Executors.newFixedThreadPool(Math.min(4, total));

        List<Future<?>> futures = new ArrayList<>();

        boolean interrupted = false;

        try {

            for (final SiteEntry s : targets) {

                if (Thread.currentThread().isInterrupted()) {
                    interrupted = true;
                    break;
                }

                if (s == null) {
                    int d = done.incrementAndGet();
                    reportProgress(p, d, total);
                    continue;
                }

                Future<?> future = pool.submit(() -> {

                    try {

                        if (Thread.currentThread().isInterrupted()) {
                            return;
                        }

                        String prevStatus = s.status;
                        String prevReach = s.reach;

                        // Guardar la identidad del certificado anterior.
                        String prevFingerprint = s.certFingerprint;
                        String prevSerial = s.certSerial;

                        if (http) {
                            HttpChecker.check(app, s, timeoutMs);
                        }

                        if (Thread.currentThread().isInterrupted()) {
                            return;
                        }

                        if (ssl) {
                            SslChecker.check(app, s, timeoutMs, warn, crit);
                        }

                        if (Thread.currentThread().isInterrupted()) {
                            return;
                        }

                        // Guarda los resultados de la comprobación.
                        SiteStore.applyResult(app, s);

                        if (Thread.currentThread().isInterrupted()) {
                            return;
                        }

                        // Registra los cambios de estado y de certificado.
                        logChanges(
                                app,
                                s,
                                prevStatus,
                                prevReach,
                                prevFingerprint,
                                prevSerial,
                                ssl,
                                http
                        );

                        if (ssl && notify
                                && !Thread.currentThread().isInterrupted()) {

                            boolean notificationSent =
                                    maybeNotify(app, s, prevStatus);

                            if (notificationSent) {
                                SiteStore.applyResult(app, s);
                            }
                        }

                    } catch (Exception e) {

                        if (Thread.currentThread().isInterrupted()) {
                            Thread.currentThread().interrupt();
                        }

                    } finally {

                        int d = done.incrementAndGet();
                        reportProgress(p, d, total);
                    }
                });

                futures.add(future);
            }

            for (Future<?> future : futures) {

                if (Thread.currentThread().isInterrupted()) {
                    interrupted = true;
                    break;
                }

                try {

                    future.get();

                } catch (InterruptedException e) {

                    interrupted = true;
                    break;

                } catch (ExecutionException | CancellationException ignored) {
                    // Un fallo individual no detiene las demás verificaciones.
                }
            }

        } catch (RuntimeException e) {

            // Evitar que un error al crear o enviar tareas cierre la aplicación.

        } finally {

            if (interrupted || Thread.currentThread().isInterrupted()) {

                cancelAll(futures);
                pool.shutdownNow();

            } else {

                pool.shutdown();

            }

            try {

                if (!pool.awaitTermination(2, TimeUnit.SECONDS)) {
                    pool.shutdownNow();
                }

            } catch (InterruptedException e) {

                cancelAll(futures);
                pool.shutdownNow();
                interrupted = true;
            }

            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }

        return done.get();
    }

    private static void cancelAll(List<Future<?>> futures) {

        for (Future<?> future : futures) {
            if (future != null && !future.isDone()) {
                future.cancel(true);
            }
        }
    }

    /**
     * Envía siempre las actualizaciones de progreso al hilo principal.
     */
    private static void reportProgress(
            final Progress p,
            final int done,
            final int total
    ) {

        if (p == null) return;

        MAIN_HANDLER.post(() -> {
            try {
                p.onProgress(done, total);
            } catch (RuntimeException ignored) {
                // Un error visual no debe detener las verificaciones.
            }
        });
    }

    private static boolean isAlert(String status) {

        return SiteEntry.WARNING.equals(status)
                || SiteEntry.CRITICAL.equals(status)
                || SiteEntry.EXPIRED.equals(status)
                || SiteEntry.INVALID.equals(status)
                || SiteEntry.ERROR.equals(status);
    }

    /**
     * Envía una notificación si el estado es de alerta.
     *
     * Devuelve true cuando se envía y actualiza lastNotify.
     */
    private static boolean maybeNotify(
            Context c,
            SiteEntry s,
            String prevStatus
    ) {

        if (s == null || !isAlert(s.status)) {
            return false;
        }

        long now = System.currentTimeMillis();

        boolean changed = !same(s.status, prevStatus);

        if (changed || now - s.lastNotify >= RENOTIFY_MS) {

            Notifier.alert(c, s);
            s.lastNotify = now;

            return true;
        }

        return false;
    }

    private static void logChanges(
            Context c,
            SiteEntry s,
            String prevStatus,
            String prevReach,
            String prevFingerprint,
            String prevSerial,
            boolean ssl,
            boolean http
    ) {

        if (s == null) return;

        String status = s.status == null ? "" : s.status;
        String reach = s.reach == null ? "" : s.reach;

        /*
         * Detectar sustitución, renovación o modificación del certificado.
         *
         * La primera lectura establece la huella de referencia.
         * Solo se registra un cambio cuando ya existía una huella anterior
         * y la nueva comprobación obtuvo un certificado correctamente.
         */
        if (ssl
                && s.hasCert
                && prevFingerprint != null
                && !prevFingerprint.trim().isEmpty()
                && s.certFingerprint != null
                && !s.certFingerprint.trim().isEmpty()
                && !same(s.certFingerprint, prevFingerprint)) {

            StringBuilder message = new StringBuilder();

            message.append("¡Cambio de certificado detectado!");

            message.append("\nHuella SHA-256 anterior: ")
                    .append(shortFingerprint(prevFingerprint));

            message.append("\nHuella SHA-256 nueva: ")
                    .append(shortFingerprint(s.certFingerprint));

            if (prevSerial != null && !prevSerial.trim().isEmpty()) {
                message.append("\nSerie anterior: ")
                        .append(prevSerial);
            }

            if (s.certSerial != null && !s.certSerial.trim().isEmpty()) {
                message.append("\nSerie nueva: ")
                        .append(s.certSerial);
            }

            SiteStore.addEvent(
                    c,
                    EventItem.WARN,
                    s.displayUrl(),
                    message.toString()
            );
        }

        if (ssl && !same(status, prevStatus)) {

            String level;
            String msg;

            switch (status) {

                case SiteEntry.OK:
                    level = EventItem.OK;
                    msg = "Certificado válido · vence en "
                            + s.daysLeft + " días ("
                            + Fmt.day(s.notAfter) + ")";
                    break;

                case SiteEntry.WARNING:
                    level = EventItem.WARN;
                    msg = "Por vencer · quedan "
                            + s.daysLeft + " días ("
                            + Fmt.day(s.notAfter) + ")";
                    break;

                case SiteEntry.CRITICAL:
                    level = EventItem.CRIT;
                    msg = "¡Crítico! quedan "
                            + s.daysLeft + " día(s) ("
                            + Fmt.day(s.notAfter) + ")";
                    break;

                case SiteEntry.EXPIRED:
                    level = EventItem.CRIT;
                    msg = "Certificado VENCIDO hace "
                            + Math.abs((long) s.daysLeft) + " día(s)";
                    break;

                case SiteEntry.INVALID:
                    level = EventItem.CRIT;
                    msg = "Certificado inválido: " + s.error;
                    break;

                default:
                    level = EventItem.CRIT;
                    msg = "No se pudo verificar: " + s.error;
                    break;
            }

            SiteStore.addEvent(
                    c,
                    level,
                    s.displayUrl(),
                    msg
            );
        }

        if (http && !same(reach, prevReach)
                && prevReach != null && !prevReach.isEmpty()) {

            if ("DOWN".equals(reach)) {

                SiteStore.addEvent(
                        c,
                        EventItem.CRIT,
                        s.displayUrl(),
                        "El sitio dejó de responder"
                );

            } else {

                SiteStore.addEvent(
                        c,
                        EventItem.OK,
                        s.displayUrl(),
                        "El sitio volvió a responder (HTTP "
                                + s.httpCode + ")"
                );
            }
        }
    }

    /**
     * Acorta una huella SHA-256 para facilitar su lectura en Eventos.
     */
    private static String shortFingerprint(String fingerprint) {

        if (fingerprint == null) return "";

        String value = fingerprint.trim();

        if (value.length() <= 23) {
            return value;
        }

        return value.substring(0, 23) + "...";
    }

    private static boolean same(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }
}
