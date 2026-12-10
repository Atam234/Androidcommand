package com.androidcommand.voice;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

/**
 * Once enabled in Settings > Accessibility, Android keeps this service running
 * and starts it again by itself after every restart of the phone. It is used to
 * lock the screen and to (re)start the voice listener.
 */
public class CommandAccessibilityService extends AccessibilityService {

    private static final String TAG = "CommandA11y";
    private static volatile CommandAccessibilityService instance;

    static boolean isRunning() {
        return instance != null;
    }

    static boolean lockScreen() {
        CommandAccessibilityService s = instance;
        return s != null && s.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
    }

    static boolean startActivityFromService(Intent intent) {
        CommandAccessibilityService s = instance;
        if (s == null) return false;
        try {
            s.startActivity(intent);
            return true;
        } catch (Exception e) {
            Log.w(TAG, "startActivity failed", e);
            return false;
        }
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        if (Prefs.enabled(this)) VoiceService.start(this, false);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Not used.
    }

    @Override
    public void onInterrupt() {
        // Not used.
    }

    @Override
    public boolean onUnbind(Intent intent) {
        instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }
}
