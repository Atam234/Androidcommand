package com.androidcommand.voice;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

/**
 * One microphone stream, shared by two jobs:
 *  - every buffer is handed to the recognizer (always listening), and
 *  - while a WAV file is open, the same buffer is also written to it.
 *
 * Because there is only one AudioRecord, the app can record your voice to a
 * file AND keep listening for the stop command at the same time.
 */
final class AudioCapture {

    interface Listener {
        /** Called on the capture thread for each chunk of audio. */
        void onBuffer(short[] buffer, int length);
        void onError(Exception e);
    }

    private static final String TAG = "AudioCapture";

    private final int sampleRate;
    private final Listener listener;
    private final int chunk;

    private AudioRecord recorder;
    private Thread thread;
    private volatile boolean running;

    private final Object wavLock = new Object();
    private RandomAccessFile wav;
    private int wavDataBytes;

    AudioCapture(int sampleRate, Listener listener) {
        this.sampleRate = sampleRate;
        this.listener = listener;
        this.chunk = sampleRate / 5; // 0.2s chunks
    }

    void start() throws IOException {
        int min = AudioRecord.getMinBufferSize(sampleRate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) min = sampleRate * 2;
        int bufferSize = Math.max(min, chunk * 2 * 4);

        recorder = create(MediaRecorder.AudioSource.VOICE_RECOGNITION, bufferSize);
        if (recorder == null) recorder = create(MediaRecorder.AudioSource.MIC, bufferSize);
        if (recorder == null) throw new IOException("Hindi ma-buksan ang mikropono");

        recorder.startRecording();
        if (recorder.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
            recorder.release();
            recorder = null;
            throw new IOException("Hindi makapag-record; baka ginagamit ang mic");
        }

        running = true;
        thread = new Thread(new Runnable() {
            @Override
            public void run() {
                short[] buffer = new short[chunk];
                while (running) {
                    int n = recorder.read(buffer, 0, buffer.length);
                    if (n > 0) {
                        writeWav(buffer, n);
                        try {
                            listener.onBuffer(buffer, n);
                        } catch (Exception e) {
                            Log.w(TAG, "listener error", e);
                        }
                    } else if (n < 0) {
                        if (running) listener.onError(new IOException("AudioRecord read " + n));
                        break;
                    }
                }
            }
        }, "audio-capture");
        thread.start();
    }

    private AudioRecord create(int source, int bufferSize) {
        try {
            AudioRecord r = new AudioRecord(source, sampleRate,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferSize);
            if (r.getState() == AudioRecord.STATE_INITIALIZED) return r;
            r.release();
        } catch (Exception e) {
            Log.w(TAG, "source " + source + " failed", e);
        }
        return null;
    }

    void stop() {
        running = false;
        Thread t = thread;
        thread = null;
        if (t != null) {
            try { t.join(500); } catch (InterruptedException ignored) {}
        }
        stopWav();
        if (recorder != null) {
            try { recorder.stop(); } catch (Exception ignored) {}
            recorder.release();
            recorder = null;
        }
    }

    // ---- WAV tap ----

    boolean isWriting() {
        synchronized (wavLock) { return wav != null; }
    }

    boolean startWav(File file) {
        synchronized (wavLock) {
            if (wav != null) return false;
            try {
                //noinspection ResultOfMethodCallIgnored
                file.getParentFile().mkdirs();
                RandomAccessFile raf = new RandomAccessFile(file, "rw");
                raf.setLength(0);
                writeHeader(raf, 0);
                wav = raf;
                wavDataBytes = 0;
                return true;
            } catch (IOException e) {
                Log.w(TAG, "startWav failed", e);
                return false;
            }
        }
    }

    void stopWav() {
        synchronized (wavLock) {
            if (wav == null) return;
            try {
                writeHeader(wav, wavDataBytes);
            } catch (IOException e) {
                Log.w(TAG, "patch header failed", e);
            }
            try { wav.close(); } catch (IOException ignored) {}
            wav = null;
        }
    }

    private void writeWav(short[] buffer, int n) {
        synchronized (wavLock) {
            if (wav == null) return;
            try {
                byte[] bytes = new byte[n * 2];
                for (int i = 0; i < n; i++) {
                    short s = buffer[i];
                    bytes[i * 2] = (byte) (s & 0xff);
                    bytes[i * 2 + 1] = (byte) ((s >> 8) & 0xff);
                }
                wav.seek(44 + wavDataBytes);
                wav.write(bytes);
                wavDataBytes += bytes.length;
            } catch (IOException e) {
                Log.w(TAG, "wav write failed", e);
            }
        }
    }

    private void writeHeader(RandomAccessFile raf, int dataLen) throws IOException {
        int byteRate = sampleRate * 2; // mono, 16-bit
        raf.seek(0);
        raf.writeBytes("RIFF");
        writeIntLE(raf, 36 + dataLen);
        raf.writeBytes("WAVE");
        raf.writeBytes("fmt ");
        writeIntLE(raf, 16);
        writeShortLE(raf, (short) 1);  // PCM
        writeShortLE(raf, (short) 1);  // mono
        writeIntLE(raf, sampleRate);
        writeIntLE(raf, byteRate);
        writeShortLE(raf, (short) 2);  // block align
        writeShortLE(raf, (short) 16); // bits
        raf.writeBytes("data");
        writeIntLE(raf, dataLen);
    }

    private static void writeIntLE(RandomAccessFile raf, int v) throws IOException {
        raf.write(v & 0xff);
        raf.write((v >> 8) & 0xff);
        raf.write((v >> 16) & 0xff);
        raf.write((v >> 24) & 0xff);
    }

    private static void writeShortLE(RandomAccessFile raf, short v) throws IOException {
        raf.write(v & 0xff);
        raf.write((v >> 8) & 0xff);
    }
}
