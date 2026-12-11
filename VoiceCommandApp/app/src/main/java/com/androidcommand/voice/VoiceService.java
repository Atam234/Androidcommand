package com.androidcommand.voice;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

/**
 * Foreground service that keeps the microphone listener running, also while
 * the screen is off. Restarted by the system if it is killed (START_STICKY),
 * and started again after a reboot by the accessibility service and BootReceiver.
 */
public class VoiceService extends Service implements VoiceEngine.Callback {

    static final String ACTION_RELOAD = "com.androidcommand.voice.RELOAD";
    private static final String TAG = "VoiceService";
    private static final String CHANNEL = "listening";
    private static final String CHANNEL_ALERT = "alerts";
    private static final int NOTIFICATION_ID = 1;
    private static final int ALERT_ID = 2;

    static volatile String lastStatus = "Hindi pa nagsisimula";

    private VoiceEngine engine;

    /** Starts the service. Returns false if Android did not allow it right now. */
    static boolean start(Context context, boolean reload) {
        Intent i = new Intent(context, VoiceService.class);
        if (reload) i.setAction(ACTION_RELOAD);
        try {
            context.startForegroundService(i);
            return true;
        } catch (Exception e) {
            // Android 12+ may refuse to start a microphone service from the background.
            Log.w(TAG, "Could not start service", e);
            showTapToStart(context);
            return false;
        }
    }

    static void stop(Context context) {
        context.stopService(new Intent(context, VoiceService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannels(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!Prefs.enabled(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            Notification n = listeningNotification("Nakikinig sa voice command");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(NOTIFICATION_ID, n);
            }
        } catch (Exception e) {
            // Missing mic permission, or not allowed from the background right now.
            Log.w(TAG, "startForeground failed", e);
            if (engine == null) {
                showTapToStart(this);
                stopSelf();
                return START_NOT_STICKY;
            }
            // Already listening from an earlier start: keep going.
        }
        getSystemService(NotificationManager.class).cancel(ALERT_ID);

        boolean reload = intent != null && ACTION_RELOAD.equals(intent.getAction());
        if (engine == null) {
            engine = new VoiceEngine(this, this);
            engine.start();
        } else if (reload) {
            engine.start();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (engine != null) engine.stop();
        engine = null;
        lastStatus = "Naka-hinto";
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ---- VoiceEngine.Callback ----

    @Override
    public void onCommand(boolean turnOn) {
        if (turnOn) {
            wakeAndUnlock();
        } else {
            lockScreen();
        }
    }

    @Override
    public void onStatus(String status) {
        lastStatus = status;
        getSystemService(NotificationManager.class)
                .notify(NOTIFICATION_ID, listeningNotification(status));
    }

    // ---- Actions ----

    private void lockScreen() {
        // Sound first, so it is heard even as the screen goes dark.
        Feedback.off(this);
        if (!CommandAccessibilityService.lockScreen() && !AdminReceiver.lockNow(this)) {
            Feedback.error(this);
            onStatus("I-on ang Accessibility o Device Admin ng Basher para gumana ang OFF");
        }
    }

    private void wakeAndUnlock() {
        Feedback.on(this);
        PowerManager pm = getSystemService(PowerManager.class);
        @SuppressWarnings("deprecation")
        PowerManager.WakeLock wl = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                        | PowerManager.ACQUIRE_CAUSES_WAKEUP
                        | PowerManager.ON_AFTER_RELEASE,
                "voicecommand:wake");
        wl.acquire(5000);

        Intent i = new Intent(this, UnlockActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        // The accessibility service is allowed to open screens from the background.
        if (!CommandAccessibilityService.startActivityFromService(i)) {
            try {
                startActivity(i);
            } catch (Exception e) {
                Log.w(TAG, "Could not open unlock screen", e);
            }
        }
    }

    // ---- Notifications ----

    private Notification listeningNotification(String text) {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .build();
    }

    static void createChannels(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel listening = new NotificationChannel(
                CHANNEL, "Nakikinig", NotificationManager.IMPORTANCE_LOW);
        listening.setShowBadge(false);
        nm.createNotificationChannel(listening);
        nm.createNotificationChannel(new NotificationChannel(
                CHANNEL_ALERT, "Paalala", NotificationManager.IMPORTANCE_HIGH));
    }

    /** Shown when Android blocked the automatic start. One tap starts it again. */
    static void showTapToStart(Context c) {
        createChannels(c);
        PendingIntent open = PendingIntent.getActivity(c, 1,
                new Intent(c, MainActivity.class).putExtra(MainActivity.EXTRA_AUTOSTART, true),
                PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(c, CHANNEL_ALERT)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle(c.getString(R.string.app_name))
                .setContentText("Pindutin para simulan ulit ang pakikinig")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build();
        c.getSystemService(NotificationManager.class).notify(ALERT_ID, n);
    }
}
