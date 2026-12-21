package com.localdlna.server;

import android.app.Application;

public class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Prefs.applyTheme(Prefs.get(this).theme());
    }
}
