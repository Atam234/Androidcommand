package com.androidcommand.voice;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Starts listening again after the phone restarts or the app is updated. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Prefs.enabled(context) || CommandAccessibilityService.isRunning()) return;
        // The accessibility service also starts it when Android re-enables it after boot;
        // starting twice is harmless.
        VoiceService.start(context, false);
    }
}
