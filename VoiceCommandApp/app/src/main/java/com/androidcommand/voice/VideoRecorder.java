package com.androidcommand.voice;

import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.MediaRecorder;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.view.Surface;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;

/**
 * Records video from the BACK camera with NO preview, so it works with the
 * screen off / locked (the foreground service must have the camera type on).
 *
 * The video has no audio on purpose: the microphone is left for the voice
 * recognizer, so you can say the command again to stop the recording.
 */
final class VideoRecorder {

    interface Result {
        void started(File file);
        void failed(String message);
    }

    private static final String TAG = "VideoRecorder";

    private HandlerThread bg;
    private Handler handler;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private MediaRecorder recorder;
    private File file;
    private volatile boolean recording;

    boolean isRecording() {
        return recording;
    }

    void start(final Context context, final Result result) {
        if (recording) {
            result.failed("Nagvi-video na");
            return;
        }
        if (context.checkSelfPermission(android.Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            result.failed("Walang Camera permission");
            return;
        }
        bg = new HandlerThread("video");
        bg.start();
        handler = new Handler(bg.getLooper());
        handler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    open(context, result);
                } catch (Exception e) {
                    Log.e(TAG, "start failed", e);
                    cleanup();
                    result.failed(e.getMessage());
                }
            }
        });
    }

    @SuppressWarnings("MissingPermission")
    private void open(Context context, final Result result) throws Exception {
        final CameraManager cm = context.getSystemService(CameraManager.class);
        final String id = backCameraId(cm);
        if (id == null) throw new Exception("Walang back camera");

        file = outputFile(context);
        int orientation = 90;
        try {
            Integer so = cm.getCameraCharacteristics(id).get(CameraCharacteristics.SENSOR_ORIENTATION);
            if (so != null) orientation = so;
        } catch (Exception ignored) {}

        recorder = new MediaRecorder();
        recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
        recorder.setVideoSize(1280, 720);
        recorder.setVideoFrameRate(30);
        recorder.setVideoEncodingBitRate(5_000_000);
        recorder.setOrientationHint(orientation);
        recorder.setOutputFile(file.getAbsolutePath());
        recorder.prepare();

        final Surface surface = recorder.getSurface();

        cm.openCamera(id, new CameraDevice.StateCallback() {
            @Override
            public void onOpened(CameraDevice cam) {
                camera = cam;
                try {
                    cam.createCaptureSession(Collections.singletonList(surface),
                            new CameraCaptureSession.StateCallback() {
                                @Override
                                public void onConfigured(CameraCaptureSession s) {
                                    session = s;
                                    try {
                                        CaptureRequest.Builder b =
                                                camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
                                        b.addTarget(surface);
                                        s.setRepeatingRequest(b.build(), null, handler);
                                        recorder.start();
                                        recording = true;
                                        result.started(file);
                                    } catch (Exception e) {
                                        Log.e(TAG, "configure failed", e);
                                        cleanup();
                                        result.failed(e.getMessage());
                                    }
                                }

                                @Override
                                public void onConfigureFailed(CameraCaptureSession s) {
                                    cleanup();
                                    result.failed("Hindi ma-configure ang camera");
                                }
                            }, handler);
                } catch (CameraAccessException e) {
                    cleanup();
                    result.failed(e.getMessage());
                }
            }

            @Override
            public void onDisconnected(CameraDevice cam) {
                stop();
            }

            @Override
            public void onError(CameraDevice cam, int error) {
                cleanup();
                result.failed("Camera error " + error);
            }
        }, handler);
    }

    /** Stops and returns the finished file (may be null if nothing recorded). */
    File stop() {
        recording = false;
        File done = file;
        boolean good = true;
        try {
            if (session != null) {
                session.stopRepeating();
                session.abortCaptures();
                session.close();
            }
        } catch (Exception ignored) {}
        session = null;
        try {
            if (recorder != null) recorder.stop();
        } catch (Exception e) {
            // Thrown if stopped too early (almost no frames). The file is unusable.
            good = false;
            Log.w(TAG, "recorder stop", e);
        }
        try {
            if (recorder != null) recorder.release();
        } catch (Exception ignored) {}
        recorder = null;
        try {
            if (camera != null) camera.close();
        } catch (Exception ignored) {}
        camera = null;
        quitThread();
        if (!good && done != null) {
            //noinspection ResultOfMethodCallIgnored
            done.delete();
            return null;
        }
        return done;
    }

    private void cleanup() {
        recording = false;
        try { if (session != null) session.close(); } catch (Exception ignored) {}
        session = null;
        try { if (recorder != null) recorder.release(); } catch (Exception ignored) {}
        recorder = null;
        try { if (camera != null) camera.close(); } catch (Exception ignored) {}
        camera = null;
        quitThread();
    }

    private void quitThread() {
        if (bg != null) {
            bg.quitSafely();
            bg = null;
            handler = null;
        }
    }

    private static String backCameraId(CameraManager cm) throws CameraAccessException {
        String first = null;
        for (String id : cm.getCameraIdList()) {
            if (first == null) first = id;
            Integer facing = cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
            if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) return id;
        }
        return first;
    }

    private static File outputFile(Context c) {
        File dir = c.getExternalFilesDir(Environment.DIRECTORY_MOVIES);
        if (dir == null) dir = new File(c.getFilesDir(), "Movies");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        return new File(dir, "VID_" + ts + ".mp4");
    }
}
