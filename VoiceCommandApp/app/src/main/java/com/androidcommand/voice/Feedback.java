package com.androidcommand.voice;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;

/**
 * Sound + vibration so you know the phone obeyed:
 *  OFF   = two falling beeps + one long buzz
 *  ON    = two rising beeps  + two short buzzes
 *  ERROR = low double buzz tone (command heard but could not be done)
 * Plays on the media volume, so keep media volume up.
 */
final class Feedback {

    private static final String TAG = "Feedback";
    private static final int RATE = 22050;

    private Feedback() {}

    static void off(Context c) {
        play(c, new double[] {880, 440}, 160);
        vibrate(c, new long[] {0, 400});
    }

    static void on(Context c) {
        play(c, new double[] {523, 1046}, 140);
        vibrate(c, new long[] {0, 80, 100, 80});
    }

    static void recordStart(Context c) {
        play(c, new double[] {660, 990}, 130);
        vibrate(c, new long[] {0, 120});
    }

    static void recordStop(Context c) {
        play(c, new double[] {990, 660}, 130);
        vibrate(c, new long[] {0, 120});
    }

    static void videoStart(Context c) {
        play(c, new double[] {784, 1174}, 130);
        vibrate(c, new long[] {0, 120});
    }

    static void videoStop(Context c) {
        play(c, new double[] {1174, 784}, 130);
        vibrate(c, new long[] {0, 120});
    }

    static void error(Context c) {
        play(c, new double[] {220, 220}, 200);
        vibrate(c, new long[] {0, 150, 100, 150, 100, 150});
    }

    private static void play(Context c, double[] freqs, int toneMs) {
        if (!Prefs.sound(c)) return;
        try {
            int toneSamples = RATE * toneMs / 1000;
            int gapSamples = RATE * 60 / 1000;
            short[] pcm = new short[freqs.length * (toneSamples + gapSamples)];
            int pos = 0;
            for (double f : freqs) {
                for (int i = 0; i < toneSamples; i++) {
                    // Short fade in/out avoids clicks.
                    double env = Math.min(1.0, Math.min(i, toneSamples - i) / (RATE * 0.01));
                    pcm[pos++] = (short) (Math.sin(2 * Math.PI * f * i / RATE) * env * 0.8 * Short.MAX_VALUE);
                }
                pos += gapSamples;
            }
            final AudioTrack track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(pcm.length * 2)
                    .build();
            track.write(pcm, 0, pcm.length);
            track.play();
            long durationMs = pcm.length * 1000L / RATE + 200;
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override public void run() { track.release(); }
            }, durationMs);
        } catch (Exception e) {
            Log.w(TAG, "Could not play sound", e);
        }
    }

    private static void vibrate(Context c, long[] pattern) {
        if (!Prefs.vibrate(c)) return;
        try {
            Vibrator v = c.getSystemService(Vibrator.class);
            if (v != null && v.hasVibrator()) v.vibrate(VibrationEffect.createWaveform(pattern, -1));
        } catch (Exception e) {
            Log.w(TAG, "Could not vibrate", e);
        }
    }
}
