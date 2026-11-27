package com.camerajs;

import android.content.Context;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.view.Surface;

/**
 * One video: MediaRecorder fed by the GL thread through its input surface,
 * writing straight into a hidden gallery entry that shows up when it stops.
 */
final class Recorder {
    private MediaRecorder mr;
    private ParcelFileDescriptor fd;
    private Uri uri;
    private long started;

    /**
     * Starts and returns the surface to draw frames into: w x h (landscape),
     * turned on playback by hint degrees. Throws if it cannot record.
     */
    Surface start(Context c, int w, int h, int hint, boolean sound, long when) throws Exception {
        try {
            return open(c, w, h, hint, sound, when);
        } catch (Exception e) {
            stopQuietly(c);
            if (!sound) throw e;
            // the microphone may be busy: a silent video rather than none
            return open(c, w, h, hint, false, when);
        }
    }

    private Surface open(Context c, int w, int h, int hint, boolean sound, long when) throws Exception {
        uri = Saver.newVideo(c, when);
        if (uri == null) throw new IllegalStateException("no place for the video");
        fd = c.getContentResolver().openFileDescriptor(uri, "rw");
        mr = Build.VERSION.SDK_INT >= 31 ? new MediaRecorder(c) : new MediaRecorder();
        if (sound) mr.setAudioSource(MediaRecorder.AudioSource.CAMCORDER);
        mr.setVideoSource(MediaRecorder.VideoSource.SURFACE);
        mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        mr.setOutputFile(fd.getFileDescriptor());
        mr.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
        mr.setVideoEncodingBitRate(h >= 1080 ? 17_000_000 : 9_000_000);
        mr.setVideoFrameRate(30);
        mr.setVideoSize(w, h);
        if (sound) {
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            mr.setAudioSamplingRate(48000);
            mr.setAudioEncodingBitRate(192000);
            mr.setAudioChannels(2);
        }
        mr.setOrientationHint(hint);
        mr.prepare();
        Surface s = mr.getSurface();
        mr.start();
        started = System.currentTimeMillis();
        return s;
    }

    long started() {
        return started;
    }

    boolean on() {
        return mr != null;
    }

    /** stops; the video's uri, or null if nothing usable was recorded */
    Uri stop(Context c) {
        boolean ok = false;
        if (mr != null) {
            try {
                mr.stop();
                ok = true;
            } catch (Throwable ignored) {
                // stopped before any frame arrived
            }
            mr.release();
            mr = null;
        }
        closeFd();
        Uri u = uri;
        uri = null;
        Saver.finishVideo(c, u, ok);
        return ok ? u : null;
    }

    private void stopQuietly(Context c) {
        if (mr != null) {
            try {
                mr.release();
            } catch (Throwable ignored) {
            }
            mr = null;
        }
        closeFd();
        Saver.finishVideo(c, uri, false);
        uri = null;
    }

    private void closeFd() {
        if (fd != null) {
            try {
                fd.close();
            } catch (Throwable ignored) {
            }
            fd = null;
        }
    }
}
