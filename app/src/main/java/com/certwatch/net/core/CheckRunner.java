package com.certwatch.net.core;

import android.content.Context;

import com.certwatch.net.Fmt;
import com.certwatch.net.Prefs;
import com.certwatch.net.data.EventItem;
import com.certwatch.net.data.SiteEntry;
import com.certwatch.net.data.SiteStore;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/** Ejecuta las verificaciones (en paralelo), guarda resultados, registra eventos y lanza alertas. */
public final class CheckRunner {
    private static final long RENOTIFY_MS = 24L * 60 * 60 * 1000;

    private CheckRunner() {}

    public interface Progress {
        void onProgress(int done, int total);
    }

    /** Verifica todos los sitios activos. Devuelve cuántos sitios se procesaron. */
    public static int runAll(Context ctx, boolean http, boolean ssl, boolean notify, Progress p) {
        List<SiteEntry> all = SiteStore.load(ctx);
        List<SiteEntry> targets = new ArrayList<>();
        for (SiteEntry s : all) if (s.enabled) targets.add(s);
        return run(ctx, targets, http, ssl, notify, p);
    }

    public static int runOne(Context ctx, String id, boolean http, boolean ssl) {
        SiteEntry s = SiteStore.find(ctx, id);
        if (s == null) return 0;
        List<SiteEntry> l = new ArrayList<>();
        l.add(s);
        return run(ctx, l, http, ssl, false, null);
    }

    private static int run(final Context ctx, List<SiteEntry> targets, final boolean http, final boolean ssl,
                           final boolean notify, final Progress p) {
        final int total = targets.size();
        if (total == 0) return 0;
        final Context app = ctx.getApplicationContext();
        final int timeoutMs = Math.max(2, Prefs.timeoutSec(app)) * 1000;
        final int warn = Prefs.warnDays(app);
        final int crit = Prefs.critDays(app);
        final AtomicInteger done = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(4, total));
        List<Future<?>> futures = new ArrayList<>();
        for (final SiteEntry s : targets) {
            futures.add(pool.submit(new Runnable() {
                @Override public void run() {
                    try {
                        String prevStatus = s.status;
                        String prevReach = s.reach;
                        if (http) HttpChecker.check(s, timeoutMs);
                        if (ssl) SslChecker.check(s, timeoutMs, warn, crit);
                        if (ssl && notify) maybeNotify(app, s, prevStatus);
                        SiteStore.applyResult(app, s);
                        logChanges(app, s, prevStatus, prevReach, ssl, http);
                    } catch (Throwable ignored) {
                    } finally {
                        int d = done.incrementAndGet();
                        if (p != null) p.onProgress(d, total);
                    }
                }
            }));
        }
        for (Future<?> f : futures) {
            try { f.get(); } catch (Exception ignored) {}
        }
        pool.shutdown();
        return total;
    }

    private static boolean isAlert(String st) {
        return SiteEntry.WARNING.equals(st) || SiteEntry.CRITICAL.equals(st) || SiteEntry.EXPIRED.equals(st)
                || SiteEntry.INVALID.equals(st) || SiteEntry.ERROR.equals(st);
    }

    private static void maybeNotify(Context c, SiteEntry s, String prevStatus) {
        if (!isAlert(s.status)) return;
        long now = System.currentTimeMillis();
        boolean changed = !s.status.equals(prevStatus);
        if (changed || now - s.lastNotify >= RENOTIFY_MS) {
            Notifier.alert(c, s);
            s.lastNotify = now;
        }
    }

    private static void logChanges(Context c, SiteEntry s, String prevStatus, String prevReach,
                                   boolean ssl, boolean http) {
        if (ssl && !s.status.equals(prevStatus)) {
            String level;
            String msg;
            switch (s.status) {
                case SiteEntry.OK:
                    level = EventItem.OK;
                    msg = "Certificado válido · vence en " + s.daysLeft + " días (" + Fmt.day(s.notAfter) + ")";
                    break;
                case SiteEntry.WARNING:
                    level = EventItem.WARN;
                    msg = "Por vencer · quedan " + s.daysLeft + " días (" + Fmt.day(s.notAfter) + ")";
                    break;
                case SiteEntry.CRITICAL:
                    level = EventItem.CRIT;
                    msg = "¡Crítico! quedan " + s.daysLeft + " día(s) (" + Fmt.day(s.notAfter) + ")";
                    break;
                case SiteEntry.EXPIRED:
                    level = EventItem.CRIT;
                    msg = "Certificado VENCIDO hace " + Math.abs(s.daysLeft) + " día(s)";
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
        if (http && !s.reach.equals(prevReach) && !prevReach.isEmpty()) {
            if ("DOWN".equals(s.reach)) {
                SiteStore.addEvent(c, EventItem.CRIT, s.displayUrl(), "El sitio dejó de responder");
            } else {
                SiteStore.addEvent(c, EventItem.OK, s.displayUrl(), "El sitio volvió a responder (HTTP " + s.httpCode + ")");
            }
        }
    }
}
