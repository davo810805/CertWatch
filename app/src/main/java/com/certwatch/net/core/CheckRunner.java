
package com.certwatch.net.core;

import android.content.Context;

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
import java.util.concurrent.atomic.AtomicInteger;

/** Ejecuta las verificaciones en paralelo, guarda resultados, registra eventos y lanza alertas. */
public final class CheckRunner {

    private static final long RENOTIFY_MS = 24L * 60 * 60 * 1000;

    private CheckRunner() {}

    public interface Progress {
        void onProgress(int done, int total);
    }

    /** Verifica todos los sitios activos. Devuelve cuántos sitios se procesaron. */
    public static int runAll(Context ctx, boolean http, boolean ssl,
                             boolean notify, Progress p) {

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

    public static int runOne(Context ctx, String id,
                             boolean http, boolean ssl) {

        SiteEntry s = SiteStore.find(ctx, id);

        if (s == null) return 0;

        List<SiteEntry> targets = new ArrayList<>();
        targets.add(s);

        return run(ctx, targets, http, ssl, false, null);
    }

    private static int run(final Context ctx,
                           List<SiteEntry> targets,
                           final boolean http,
                           final boolean ssl,
                           final boolean notify,
                           final Progress p) {

        if (ctx == null || targets == null || targets.isEmpty()) {
            return 0;
        }

        final Context app = ctx.getApplicationContext();
        if (app == null) return 0;

        final int total = targets.size();

        long timeout = Math.max(2L, (long) Prefs.timeoutSec(app)) * 1000L;
        final int timeoutMs = (int) Math.min(Integer.MAX_VALUE, timeout);

        final int warn = Prefs.warnDays(app);
        final int crit = Prefs.critDays(app);

        final AtomicInteger done = new AtomicInteger();

        ExecutorService pool =
                Executors.newFixedThreadPool(Math.min(4, total));

        List<Future<?>> futures = new ArrayList<>();

        try {
            for (final SiteEntry s : targets) {

                if (Thread.currentThread().isInterrupted()) {
                    break;
                }

                if (s == null) {
                    int d = done.incrementAndGet();
                    reportProgress(p, d, total);
                    continue;
                }

                futures.add(pool.submit(() -> {

                    try {
                        String prevStatus = s.status;
                        String prevReach = s.reach;

                        if (http) {
                            HttpChecker.check(s, timeoutMs);
                        }

                        if (ssl) {
                            SslChecker.check(s, timeoutMs, warn, crit);
                        }

                        SiteStore.applyResult(app, s);

                        logChanges(
                                app,
                                s,
                                prevStatus,
                                prevReach,
                                ssl,
                                http
                        );

                        if (ssl && notify) {
                            maybeNotify(app, s, prevStatus);
                        }

                    } catch (Exception ignored) {
                        // Un fallo en un sitio no debe detener los demás.
                    } finally {
                        int d = done.incrementAndGet();
                        reportProgress(p, d, total);
                    }
                }));
            }

            for (Future<?> future : futures) {
                try {
                    future.get();

                } catch (InterruptedException e) {
                    // Cancelar las verificaciones pendientes.
                    cancelAll(futures);
                    Thread.currentThread().interrupt();
                    break;

                } catch (ExecutionException | CancellationException ignored) {
                    // La tarea terminó con error o fue cancelada.
                }
            }

        } finally {
            if (Thread.currentThread().isInterrupted()) {
                cancelAll(futures);
                pool.shutdownNow();
            } else {
                pool.shutdown();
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

    private static void reportProgress(Progress p, int done, int total) {
        if (p == null) return;

        try {
            p.onProgress(done, total);
        } catch (RuntimeException ignored) {
            // Un error en la actualización del progreso no detiene el trabajo.
        }
    }

    private static boolean isAlert(String status) {
        return SiteEntry.WARNING.equals(status)
                || SiteEntry.CRITICAL.equals(status)
                || SiteEntry.EXPIRED.equals(status)
                || SiteEntry.INVALID.equals(status)
                || SiteEntry.ERROR.equals(status);
    }

    private static void maybeNotify(Context c,
                                    SiteEntry s,
                                    String prevStatus) {

        if (s == null || !isAlert(s.status)) return;

        long now = System.currentTimeMillis();
        boolean changed = !same(s.status, prevStatus);

        if (changed || now - s.lastNotify >= RENOTIFY_MS) {
            Notifier.alert(c, s);
            s.lastNotify = now;
        }
    }

    private static void logChanges(Context c,
                                   SiteEntry s,
                                   String prevStatus,
                                   String prevReach,
                                   boolean ssl,
                                   boolean http) {

        if (s == null) return;

        String status = s.status == null ? "" : s.status;
        String reach = s.reach == null ? "" : s.reach;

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

            SiteStore.addEvent(c, level, s.displayUrl(), msg);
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

    private static boolean same(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }
}
