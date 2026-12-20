
package com.certwatch.net.core;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Ejecutor compartido para trabajos de red fuera del hilo principal.
 *
 * Limita la cantidad de hilos simultáneos y mantiene un Handler
 * para ejecutar actualizaciones en el hilo principal.
 */
public final class Bg {

    private static final int MAX_WORKERS = 4;

    private static final AtomicInteger THREAD_NUMBER =
            new AtomicInteger(1);

    private static final ThreadFactory THREAD_FACTORY = runnable -> {

        Thread thread = new Thread(
                runnable,
                "CertWatch-IO-" + THREAD_NUMBER.getAndIncrement()
        );

        thread.setPriority(Thread.NORM_PRIORITY);

        return thread;
    };

    /**
     * Ejecutor compartido con un máximo de cuatro hilos.
     *
     * Las tareas adicionales esperan en la cola hasta que
     * quede disponible un trabajador.
     */
    public static final ExecutorService IO =
            Executors.newFixedThreadPool(
                    MAX_WORKERS,
                    THREAD_FACTORY
            );

    /**
     * Handler para ejecutar operaciones en el hilo principal.
     */
    public static final Handler MAIN =
            new Handler(Looper.getMainLooper());

    private Bg() {
        // Evita instanciar esta clase.
    }
}
