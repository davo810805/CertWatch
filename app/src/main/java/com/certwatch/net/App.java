package com.certwatch.net;

import android.app.Application;

import androidx.appcompat.app.AppCompatDelegate;

import com.certwatch.net.core.Notifier;

public class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        AppCompatDelegate.setDefaultNightMode(Prefs.nightMode(this));
        Notifier.createChannels(this);
    }
}
