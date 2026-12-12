package com.kamui.control;

import android.app.Application;

/** Starts the error report as soon as the app process starts (screens, widget, routines). */
public final class App extends Application {
    @Override public void onCreate() {
        super.onCreate();
        Crash.install(this);
    }
}
