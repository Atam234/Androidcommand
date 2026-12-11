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
 * Offline AI speech recognition (Vosk). Always listening for four commands:
 * OFF, ON, RECORD (audio), VIDEO. One command only fires on a complete, exact,
 * confident utterance, so noise / music / TV are ignored.
 *
 * The microphone is owned by {@link AudioCapture}, which also lets the app save
 * the same audio to a WAV file while still listening.
 */
final class VoiceEngine implements AudioCapture.Listener {

    static final int CMD_OFF = 0;
    static final int CMD_ON = 1;
    static final int CMD_RECORD = 2;
    static final int CMD_VIDEO = 3;

    interface Callback {
        void onCommand(int command);
        void onStatus(String status);
    }

    private static final String TAG = "VoiceEngine";
    private static final String MODEL_ASSET = "model-en-us";
    private static final int SAMPLE_RATE = 16000;
    private static final long COOLDOWN_MS = 2500;
    private static final long RETRY_MS = 5000;
    private static final double MIN_WORD_SECONDS = 0.12;
    private static final double MAX_PHRASE_SECONDS = 3.0;

    private static final String[] DECOYS = {
            "the", "a", "and", "of", "to", "in", "it", "is", "you", "i", "we", "he", "she",
            "they", "that", "this", "yes", "no", "okay", "hello", "hey", "what", "go", "so",
            "one", "two", "up", "down", "now", "oh", "ah", "um", "hmm", "well", "come",
            "phony", "often", "own", "fun", "fan", "fine", "home", "bone", "tone",
            "done", "gone", "upon", "honey", "money", "funny", "word", "world", "ready",
    };

    private final Context context;
    private final Callback callback;
    private final Handler main = new Handler(Looper.getMainLooper());

    private static Model model; // large, loaded once per process

    private AudioCapture capture;
    private Recognizer recognizer;
    private String[] phrases; // indexed by CMD_*
    private double minConfidence;
    private long lastCommandAt;
    private volatile boolean running;

    VoiceEngine(Context context, Callback callback) {
        this.context = context.getApplicationContext();
        this.callback = callback;
    }

    void start() {
        stop();
        running = true;
        phrases = new String[] {
                Prefs.offPhrase(context),
                Prefs.onPhrase(context),
                Prefs.recordPhrase(context),
                Prefs.videoPhrase(context),
        };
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
                                capture = new AudioCapture(SAMPLE_RATE, VoiceEngine.this);
                                capture.start();
                                callback.onStatus(listeningText());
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
        if (capture != null) {
            capture.stop();
            capture = null;
        }
        if (recognizer != null) {
            recognizer.close();
            recognizer = null;
        }
    }

    // ---- Audio recording to a file (uses the same mic, keeps listening) ----

    boolean isRecordingAudio() {
        return capture != null && capture.isWriting();
    }

    boolean startAudioRecording(File file) {
        return capture != null && capture.startWav(file);
    }

    void stopAudioRecording() {
        if (capture != null) capture.stopWav();
    }

    private String listeningText() {
        StringBuilder sb = new StringBuilder("Nakikinig (AI): ");
        String[] labels = {"OFF", "ON", "REC", "VID"};
        boolean first = true;
        for (int i = 0; i < phrases.length; i++) {
            if (phrases[i] == null || phrases[i].isEmpty()) continue;
            if (!first) sb.append(", ");
            sb.append(labels[i]).append("=\"").append(phrases[i]).append("\"");
            first = false;
        }
        return sb.toString();
    }

    private void fail(Exception e) {
        Log.e(TAG, "Voice engine error", e);
        callback.onStatus("Hindi magamit ang mic/AI, susubukan ulit… (" + e.getMessage() + ")");
        boolean wasRunning = running;
        stop();
        if (!wasRunning) return;
        running = true;
        main.postDelayed(new Runnable() {
            @Override public void run() { if (running) start(); }
        }, RETRY_MS);
    }

    private Recognizer buildRecognizer(Model m) throws IOException {
        // Restrict the AI to the commands plus common decoy words, so other
        // speech and noise is matched to a decoy (and ignored) instead of a command.
        Set<String> vocab = new HashSet<>();
        JSONArray grammar = new JSONArray();
        for (String p : phrases) {
            if (p == null || p.isEmpty()) continue;
            grammar.put(p);
            for (String w : p.split(" ")) vocab.add(w);
        }
        for (String w : DECOYS) vocab.add(w);
        for (String w : vocab) grammar.put(w);
        grammar.put("[unk]");
        Recognizer r = new Recognizer(m, SAMPLE_RATE, grammar.toString());
        r.setWords(true);
        return r;
    }

    /** sensitivity 1 -> 0.97 (very strict) ... 10 -> 0.70 (easy). Default 5 -> 0.85. */
    static double confidenceFor(int sensitivity) {
        return 1.0 - 0.03 * Math.max(1, Math.min(10, sensitivity));
    }

    // ---- AudioCapture.Listener (capture thread) ----

    @Override
    public void onBuffer(short[] buffer, int length) {
        Recognizer r = recognizer;
        if (r == null) return;
        try {
            if (r.acceptWaveForm(buffer, length)) {
                final String json = r.getResult();
                main.post(new Runnable() {
                    @Override public void run() { handle(json); }
                });
            }
        } catch (Exception e) {
            Log.w(TAG, "recognize error", e);
        }
    }

    @Override
    public void onError(final Exception e) {
        main.post(new Runnable() {
            @Override public void run() { fail(e); }
        });
    }

    private void handle(String json) {
        try {
            JSONObject o = new JSONObject(json);
            String text = Prefs.normalize(o.optString("text"));
            if (text.isEmpty()) return;

            int command = -1;
            for (int i = 0; i < phrases.length; i++) {
                if (phrases[i] != null && !phrases[i].isEmpty() && text.equals(phrases[i])) {
                    command = i;
                    break;
                }
            }
            if (command < 0) {
                Log.d(TAG, "Ignored: " + text);
                return;
            }

            JSONArray words = o.optJSONArray("result");
            if (words == null || words.length() == 0) return;
            double minConf = 1.0;
            for (int i = 0; i < words.length(); i++) {
                JSONObject w = words.getJSONObject(i);
                double len = w.optDouble("end", 0) - w.optDouble("start", 0);
                if (len < MIN_WORD_SECONDS) {
                    Log.d(TAG, "Ignored (too short): " + text);
                    return;
                }
                minConf = Math.min(minConf, w.optDouble("conf", 0));
            }
            double total = words.getJSONObject(words.length() - 1).optDouble("end", 0)
                    - words.getJSONObject(0).optDouble("start", 0);
            if (total > MAX_PHRASE_SECONDS) return;
            if (minConf < minConfidence) {
                callback.onStatus("Hindi sigurado (" + Math.round(minConf * 100)
                        + "%), hindi sinunod: \"" + text + "\"");
                return;
            }

            long now = System.currentTimeMillis();
            if (now - lastCommandAt < COOLDOWN_MS) return;
            lastCommandAt = now;
            Log.i(TAG, "Command " + command + ": " + text + " conf=" + minConf);
            callback.onStatus("Narinig: \"" + text + "\" (" + Math.round(minConf * 100) + "%)");
            callback.onCommand(command);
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

    static List<String> unknownWords(Context context, String phrase) throws IOException {
        Set<String> wanted = new HashSet<>();
        for (String word : Prefs.normalize(phrase).split(" ")) {
            if (!word.isEmpty()) wanted.add(word);
        }
        File dir = syncModel(context);
        File words = new File(dir, "graph/words.txt");
        if (!words.exists()) words = new File(dir, "words.txt");
        if (!words.exists()) return new ArrayList<>();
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
