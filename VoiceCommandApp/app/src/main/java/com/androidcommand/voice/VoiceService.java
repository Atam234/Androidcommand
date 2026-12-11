package com.androidcommand.voice;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Foreground service that keeps the microphone listener running (also while the
 * screen is off), and carries out the four voice commands. Restarted by the
 * system if killed, and again after a reboot by the accessibility service.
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
    private VideoRecorder video;
    private boolean cameraTypeOn;

    static boolean start(Context context, boolean reload) {
        Intent i = new Intent(context, VoiceService.class);
        if (reload) i.setAction(ACTION_RELOAD);
        try {
            context.startForegroundService(i);
            return true;
        } catch (Exception e) {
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
        video = new VideoRecorder();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!Prefs.enabled(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            startForegroundWithTypes(listeningNotification("Nakikinig sa voice command"));
        } catch (Exception e) {
            Log.w(TAG, "startForeground failed", e);
            if (engine == null) {
                showTapToStart(this);
                stopSelf();
                return START_NOT_STICKY;
            }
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
        if (video != null && video.isRecording()) video.stop();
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
    public void onCommand(int command) {
        switch (command) {
            case VoiceEngine.CMD_ON:
                wakeAndUnlock();
                break;
            case VoiceEngine.CMD_RECORD:
                toggleAudioRecording();
                break;
            case VoiceEngine.CMD_VIDEO:
                toggleVideoRecording();
                break;
            case VoiceEngine.CMD_OFF:
            default:
                lockScreen();
                break;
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
        if (!CommandAccessibilityService.startActivityFromService(i)) {
            try {
                startActivity(i);
            } catch (Exception e) {
                Log.w(TAG, "Could not open unlock screen", e);
            }
        }
    }

    private void toggleAudioRecording() {
        if (engine == null) return;
        if (engine.isRecordingAudio()) {
            engine.stopAudioRecording();
            Feedback.recordStop(this);
            onStatus("Tapos ang audio record");
        } else {
            File f = newFile(Environment.DIRECTORY_MUSIC, "REC_", ".wav");
            if (engine.startAudioRecording(f)) {
                Feedback.recordStart(this);
                onStatus("Nagre-record ng audio… (ulitin ang command para itigil)");
            } else {
                Feedback.error(this);
                onStatus("Hindi makapag-record ng audio");
            }
        }
    }

    private void toggleVideoRecording() {
        if (video == null) return;
        if (video.isRecording()) {
            File f = video.stop();
            setCameraType(false);
            Feedback.videoStop(this);
            onStatus(f != null ? "Tapos ang video: " + f.getName()
                    : "Humto ang video (masyadong maikli)");
            return;
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            Feedback.error(this);
            onStatus("Payagan muna ang Camera ng Basher sa app");
            return;
        }
        setCameraType(true);
        video.start(this, new VideoRecorder.Result() {
            @Override
            public void started(File file) {
                Feedback.videoStart(VoiceService.this);
                onStatus("Nagvi-video sa back camera… (ulitin ang command para itigil)");
            }

            @Override
            public void failed(String message) {
                setCameraType(false);
                Feedback.error(VoiceService.this);
                onStatus("Hindi makapag-video: " + message);
            }
        });
    }

    private File newFile(String type, String prefix, String ext) {
        File dir = getExternalFilesDir(type);
        if (dir == null) dir = getFilesDir();
        File sub = new File(dir, "Basher");
        //noinspection ResultOfMethodCallIgnored
        sub.mkdirs();
        String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        return new File(sub, prefix + ts + ext);
    }

    /** Adds/removes the camera foreground-service type so the camera can open while locked. */
    private void setCameraType(boolean on) {
        if (cameraTypeOn == on) return;
        cameraTypeOn = on;
        try {
            startForegroundWithTypes(listeningNotification(lastStatus));
        } catch (Exception e) {
            Log.w(TAG, "setCameraType failed", e);
        }
    }

    private void startForegroundWithTypes(Notification n) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            int types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
            if (cameraTypeOn && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                types |= ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
            }
            startForeground(NOTIFICATION_ID, n, types);
        } else {
            startForeground(NOTIFICATION_ID, n);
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
