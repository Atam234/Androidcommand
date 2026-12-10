package com.androidcommand.voice;

import android.content.Context;
import android.content.res.AssetManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import edu.cmu.pocketsphinx.Hypothesis;
import edu.cmu.pocketsphinx.RecognitionListener;
import edu.cmu.pocketsphinx.SpeechRecognizer;
import edu.cmu.pocketsphinx.SpeechRecognizerSetup;

/**
 * Offline keyword spotting with Pocketsphinx. Listens all the time for the
 * "off" and "on" phrases and reports which one it heard.
 */
final class VoiceEngine implements RecognitionListener {

    interface Callback {
        void onCommand(boolean turnOn);
        void onStatus(String status);
    }

    private static final String TAG = "VoiceEngine";
    private static final String SEARCH = "commands";
    private static final String MODEL_VERSION = "1";
    private static final long COOLDOWN_MS = 2000;
    private static final long RETRY_MS = 5000;

    private final Context context;
    private final Callback callback;
    private final Handler main = new Handler(Looper.getMainLooper());

    private SpeechRecognizer recognizer;
    private String offPhrase;
    private String onPhrase;
    private long lastCommandAt;
    private volatile boolean running;

    VoiceEngine(Context context, Callback callback) {
        this.context = context.getApplicationContext();
        this.callback = callback;
    }

    /** Starts listening. Safe to call again: it restarts with the current settings. */
    void start() {
        stop();
        running = true;
        offPhrase = Prefs.offPhrase(context);
        onPhrase = Prefs.onPhrase(context);
        final int sensitivity = Prefs.sensitivity(context);
        callback.onStatus("Hinahanda ang voice model…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File dir = syncModels(context);
                    final SpeechRecognizer r = buildRecognizer(dir, sensitivity);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!running) {
                                r.shutdown();
                                return;
                            }
                            recognizer = r;
                            recognizer.addListener(VoiceEngine.this);
                            listen();
                        }
                    });
                } catch (final Exception e) {
                    Log.e(TAG, "Setup failed", e);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onStatus("Error: " + e.getMessage());
                            retryLater();
                        }
                    });
                }
            }
        }, "voice-setup").start();
    }

    void stop() {
        running = false;
        main.removeCallbacksAndMessages(null);
        if (recognizer != null) {
            recognizer.removeListener(this);
            recognizer.cancel();
            recognizer.shutdown();
            recognizer = null;
        }
    }

    private void listen() {
        if (recognizer == null || !running) return;
        recognizer.cancel();
        recognizer.startListening(SEARCH);
        callback.onStatus("Nakikinig: \"" + offPhrase + "\" / \"" + onPhrase + "\"");
    }

    private void retryLater() {
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!running) return;
                if (recognizer == null) start(); else listen();
            }
        }, RETRY_MS);
    }

    private SpeechRecognizer buildRecognizer(File dir, int sensitivity) throws IOException {
        SpeechRecognizer r = SpeechRecognizerSetup.defaultSetup()
                .setAcousticModel(new File(dir, "en-us-ptm"))
                .setDictionary(new File(dir, "cmudict-en-us.dict"))
                .getRecognizer();

        // Higher sensitivity -> smaller threshold -> easier to trigger.
        // Short phrases need a lower threshold to be heard at all.
        File keywords = new File(dir, "keywords.list");
        Writer w = new OutputStreamWriter(new FileOutputStream(keywords), "UTF-8");
        try {
            w.write(offPhrase + " /" + threshold(offPhrase, sensitivity) + "/\n");
            w.write(onPhrase + " /" + threshold(onPhrase, sensitivity) + "/\n");
        } finally {
            w.close();
        }
        r.addKeywordSearch(SEARCH, keywords);
        return r;
    }

    private static String threshold(String phrase, int sensitivity) {
        int syllableBonus = Math.max(0, 3 - phrase.split(" ").length) * 5; // shorter = more sensitive
        int exponent = 5 + 3 * sensitivity + syllableBonus;              // 1 -> 1e-8, 10 -> 1e-35
        return String.format(Locale.US, "1e-%d", exponent);
    }

    // ---- RecognitionListener ----

    @Override
    public void onPartialResult(Hypothesis hypothesis) {
        if (hypothesis == null) return;
        String text = Prefs.normalize(hypothesis.getHypstr());
        boolean isOff = text.equals(offPhrase) || text.endsWith(offPhrase);
        boolean isOn = text.equals(onPhrase) || text.endsWith(onPhrase);
        if (!isOff && !isOn) return;

        // Reset the search so the same words are not reported twice.
        listen();

        long now = System.currentTimeMillis();
        if (now - lastCommandAt < COOLDOWN_MS) return;
        lastCommandAt = now;
        Log.i(TAG, "Heard: " + text);
        callback.onCommand(isOn && !isOff);
    }

    @Override public void onResult(Hypothesis hypothesis) {}
    @Override public void onBeginningOfSpeech() {}
    @Override public void onEndOfSpeech() {}

    @Override
    public void onError(Exception e) {
        // Usually: the microphone is busy (phone call, another recording app).
        Log.w(TAG, "Recognizer error", e);
        callback.onStatus("Hindi magamit ang mic, susubukan ulit…");
        retryLater();
    }

    @Override
    public void onTimeout() {
        listen();
    }

    // ---- Model files ----

    private static final String[] MODEL_FILES = {
            "cmudict-en-us.dict",
            "en-us-ptm/feat.params",
            "en-us-ptm/mdef",
            "en-us-ptm/means",
            "en-us-ptm/noisedict",
            "en-us-ptm/sendump",
            "en-us-ptm/transition_matrices",
            "en-us-ptm/variances",
    };

    /** Copies the model from the APK to app storage once. */
    static synchronized File syncModels(Context context) throws IOException {
        File dir = new File(context.getFilesDir(), "sync");
        File marker = new File(dir, ".version");
        if (marker.exists() && MODEL_VERSION.equals(readFirstLine(marker))) return dir;

        AssetManager am = context.getAssets();
        byte[] buf = new byte[64 * 1024];
        for (String name : MODEL_FILES) {
            File out = new File(dir, name);
            //noinspection ResultOfMethodCallIgnored
            out.getParentFile().mkdirs();
            InputStream in = am.open("sync/" + name);
            OutputStream os = new FileOutputStream(out);
            try {
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            } finally {
                in.close();
                os.close();
            }
        }
        Writer w = new OutputStreamWriter(new FileOutputStream(marker), "UTF-8");
        try { w.write(MODEL_VERSION); } finally { w.close(); }
        return dir;
    }

    /** Returns the words of the phrase that the dictionary does not know. */
    static List<String> unknownWords(Context context, String phrase) throws IOException {
        Set<String> wanted = new HashSet<>();
        for (String word : Prefs.normalize(phrase).split(" ")) {
            if (!word.isEmpty()) wanted.add(word);
        }
        Set<String> found = new HashSet<>();
        File dict = new File(syncModels(context), "cmudict-en-us.dict");
        BufferedReader br = new BufferedReader(new FileReader(dict));
        try {
            String line;
            while ((line = br.readLine()) != null) {
                int space = line.indexOf(' ');
                if (space > 0) {
                    String word = line.substring(0, space);
                    if (wanted.contains(word)) found.add(word);
                }
            }
        } finally {
            br.close();
        }
        List<String> missing = new ArrayList<>();
        for (String word : wanted) if (!found.contains(word)) missing.add(word);
        return missing;
    }

    private static String readFirstLine(File f) throws IOException {
        BufferedReader br = new BufferedReader(new FileReader(f));
        try {
            String s = br.readLine();
            return s == null ? "" : s.trim();
        } finally {
            br.close();
        }
    }
}
