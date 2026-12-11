package com.androidcommand.voice;

import android.content.Context;
import android.content.res.AssetManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;
import org.vosk.LibVosk;
import org.vosk.LogLevel;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.RecognitionListener;
import org.vosk.android.SpeechService;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Offline AI speech recognition (Vosk, a neural-network recognizer).
 *
 * To avoid reacting to random noise, a command only counts when ALL of these hold:
 *  - the recognizer heard a complete utterance (you stopped talking),
 *  - the whole utterance is exactly the command phrase, nothing more,
 *  - the AI is confident about every word (confidence threshold from "sensitivity"),
 *  - the phrase lasted a plausible time for human speech.
 * Anything else (noise, music, TV, other talk) is mapped to "[unk]" and ignored.
 */
final class VoiceEngine implements RecognitionListener {

    interface Callback {
        void onCommand(boolean turnOn);
        void onStatus(String status);
    }

    private static final String TAG = "VoiceEngine";
    private static final String MODEL_ASSET = "model-en-us";
    private static final float SAMPLE_RATE = 16000f;
    private static final long COOLDOWN_MS = 2500;
    private static final long RETRY_MS = 5000;
    private static final double MIN_WORD_SECONDS = 0.12;
    private static final double MAX_PHRASE_SECONDS = 3.0;

    private static final String[] DECOYS = {
            "the", "a", "and", "of", "to", "in", "it", "is", "you", "i", "we", "he", "she",
            "they", "that", "this", "yes", "no", "okay", "hello", "hey", "what", "go", "so",
            "one", "two", "up", "down", "now", "oh", "ah", "um", "hmm", "well", "come",
            "phony", "often", "own", "of", "fun", "fan", "fine", "home", "bone", "tone",
            "done", "gone", "upon", "honey", "money", "funny",
    };

    private final Context context;
    private final Callback callback;
    private final Handler main = new Handler(Looper.getMainLooper());

    private static Model model; // loaded once per process, it is large
    private SpeechService speech;
    private Recognizer recognizer;
    private String offPhrase;
    private String onPhrase;
    private double minConfidence;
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
        minConfidence = confidenceFor(Prefs.sensitivity(context));
        callback.onStatus("Hinahanda ang AI voice model…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final Recognizer r = buildRecognizer(loadModel(context));
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!running) {
                                r.close();
                                return;
                            }
                            try {
                                recognizer = r;
                                speech = new SpeechService(recognizer, SAMPLE_RATE);
                                speech.startListening(VoiceEngine.this);
                                callback.onStatus("Nakikinig (AI): \"" + offPhrase + "\" / \"" + onPhrase + "\"");
                            } catch (Exception e) {
                                fail(e);
                            }
                        }
                    });
                } catch (final Exception e) {
                    main.post(new Runnable() {
                        @Override public void run() { fail(e); }
                    });
                }
            }
        }, "voice-setup").start();
    }

    void stop() {
        running = false;
        main.removeCallbacksAndMessages(null);
        if (speech != null) {
            speech.stop();
            speech.shutdown();
            speech = null;
        }
        if (recognizer != null) {
            recognizer.close();
            recognizer = null;
        }
    }

    private void fail(Exception e) {
        Log.e(TAG, "Voice engine error", e);
        callback.onStatus("Hindi magamit ang mic/AI, susubukan ulit… (" + e.getMessage() + ")");
        final boolean wasRunning = running;
        stop();
        if (!wasRunning) return;
        running = true;
        main.postDelayed(new Runnable() {
            @Override public void run() { if (running) start(); }
        }, RETRY_MS);
    }

    private Recognizer buildRecognizer(Model m) throws IOException {
        // Restrict the AI to the two commands; everything else becomes [unk].
        // Common words are added as "decoys": other speech and noise is matched to
        // them (and ignored) instead of being forced into a command.
        JSONArray grammar = new JSONArray();
        grammar.put(offPhrase);
        grammar.put(onPhrase);
        Set<String> decoys = new HashSet<>();
        for (String w : (offPhrase + " " + onPhrase).split(" ")) decoys.add(w);
        for (String w : DECOYS) decoys.add(w);
        for (String w : decoys) grammar.put(w);
        grammar.put("[unk]");
        Recognizer r = new Recognizer(m, SAMPLE_RATE, grammar.toString());
        r.setWords(true);
        return r;
    }

    /** sensitivity 1 -> 0.97 (very strict) ... 10 -> 0.70 (easy). Default 5 -> 0.85. */
    static double confidenceFor(int sensitivity) {
        return 1.0 - 0.03 * Math.max(1, Math.min(10, sensitivity)) ;
    }

    // ---- RecognitionListener ----

    @Override
    public void onResult(String json) {
        handle(json);
    }

    @Override
    public void onFinalResult(String json) {
        handle(json);
    }

    @Override
    public void onPartialResult(String json) {
        // Ignored on purpose: partial guesses cause false triggers.
    }

    @Override
    public void onError(Exception e) {
        fail(e);
    }

    @Override
    public void onTimeout() {
        if (speech != null) speech.startListening(this);
    }

    private void handle(String json) {
        try {
            JSONObject o = new JSONObject(json);
            String text = Prefs.normalize(o.optString("text"));
            if (text.isEmpty()) return;
            boolean isOff = text.equals(offPhrase);
            boolean isOn = text.equals(onPhrase);
            if (!isOff && !isOn) {
                Log.d(TAG, "Ignored: " + text);
                return;
            }

            JSONArray words = o.optJSONArray("result");
            if (words == null || words.length() == 0) return;
            double minConf = 1.0;
            for (int i = 0; i < words.length(); i++) {
                JSONObject w = words.getJSONObject(i);
                double conf = w.optDouble("conf", 0);
                double len = w.optDouble("end", 0) - w.optDouble("start", 0);
                if (len < MIN_WORD_SECONDS) {
                    Log.d(TAG, "Ignored (too short): " + text);
                    return;
                }
                minConf = Math.min(minConf, conf);
            }
            double total = words.getJSONObject(words.length() - 1).optDouble("end", 0)
                    - words.getJSONObject(0).optDouble("start", 0);
            if (total > MAX_PHRASE_SECONDS) return;
            if (minConf < minConfidence) {
                Log.d(TAG, "Ignored (confidence " + minConf + "): " + text);
                callback.onStatus("Hindi sigurado (" + Math.round(minConf * 100) + "%), hindi sinunod: \""
                        + text + "\"");
                return;
            }

            long now = System.currentTimeMillis();
            if (now - lastCommandAt < COOLDOWN_MS) return;
            lastCommandAt = now;
            Log.i(TAG, "Command: " + text + " conf=" + minConf);
            callback.onStatus("Narinig: \"" + text + "\" (" + Math.round(minConf * 100) + "% sigurado)");
            callback.onCommand(isOn);
        } catch (Exception e) {
            Log.w(TAG, "Bad result: " + json, e);
        }
    }

    // ---- Model files ----

    static synchronized Model loadModel(Context context) throws IOException {
        if (model == null) {
            LibVosk.setLogLevel(LogLevel.WARNINGS);
            model = new Model(syncModel(context).getAbsolutePath());
        }
        return model;
    }

    /** Copies the AI model from the APK into app storage (once per model version). */
    static synchronized File syncModel(Context context) throws IOException {
        File dir = new File(context.getFilesDir(), "model");
        AssetManager am = context.getAssets();
        String wanted = readStream(am.open(MODEL_ASSET + "/uuid"));
        File marker = new File(dir, "uuid");
        if (marker.exists() && wanted.equals(readStream(new FileInputStream(marker)))) return dir;

        deleteRecursive(dir);
        copyAssetDir(am, MODEL_ASSET, dir, new byte[64 * 1024]);
        return dir;
    }

    private static void copyAssetDir(AssetManager am, String path, File out, byte[] buf) throws IOException {
        String[] children = am.list(path);
        if (children == null || children.length == 0) {
            //noinspection ResultOfMethodCallIgnored
            out.getParentFile().mkdirs();
            InputStream in = am.open(path);
            OutputStream os = new FileOutputStream(out);
            try {
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            } finally {
                in.close();
                os.close();
            }
            return;
        }
        //noinspection ResultOfMethodCallIgnored
        out.mkdirs();
        for (String child : children) {
            copyAssetDir(am, path + "/" + child, new File(out, child), buf);
        }
    }

    private static void deleteRecursive(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursive(k);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    /** Returns the words of the phrase that the AI model does not know. */
    static List<String> unknownWords(Context context, String phrase) throws IOException {
        Set<String> wanted = new HashSet<>();
        for (String word : Prefs.normalize(phrase).split(" ")) {
            if (!word.isEmpty()) wanted.add(word);
        }
        File dir = syncModel(context);
        File words = new File(dir, "graph/words.txt");
        if (!words.exists()) words = new File(dir, "words.txt");
        if (!words.exists()) return new ArrayList<>(); // cannot check, accept
        Set<String> found = new HashSet<>();
        BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(words), "UTF-8"));
        try {
            String line;
            while ((line = br.readLine()) != null) {
                int space = line.indexOf(' ');
                String word = space > 0 ? line.substring(0, space) : line.trim();
                if (wanted.contains(word)) found.add(word);
            }
        } finally {
            br.close();
        }
        List<String> missing = new ArrayList<>();
        for (String word : wanted) if (!found.contains(word)) missing.add(word);
        return missing;
    }

    private static String readStream(InputStream in) throws IOException {
        try {
            BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            String s = br.readLine();
            return s == null ? "" : s.trim();
        } finally {
            in.close();
        }
    }
}
