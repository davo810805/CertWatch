package com.certwatch.net.core;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Ejecutor compartido para trabajos de red fuera del hilo principal. */
public final class Bg {
    public static final ExecutorService IO = Executors.newCachedThreadPool();
    public static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Bg() {}
}
