package com.camerajs;

import android.content.Context;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.MeteringRectangle;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Range;
import android.util.Size;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;

/**
 * Camera2, on its own thread. One session at a time: the picture goes to the
 * GL thread's SurfaceTexture, and in photo mode a JPEG reader waits beside it.
 * Torch, zoom, exposure and the focus point are kept here and put into every
 * request, so nothing is lost when the session is rebuilt.
 */
final class Cam {
    interface Listener {
        /** a session runs (camera thread) */
        void onReady(Cam.Info info);

        /** the camera could not open or was lost (camera thread) */
        void onFailed(String why);

        /** the shutter: the sensor is taking the photo now (camera thread) */
        void onShutter();

        /** the photo's JPEG, upright as the camera wrote it (camera thread) */
        void onJpeg(byte[] jpeg);
    }

    /** what a session gives: the shapes, the ranges */
    static final class Info {
        boolean front, video, focus, torch;
        Size preview, jpeg;
        int sensor;
        float zoomMin = 1f, zoomMax = 1f;
        int evMin, evMax;
        float evStep = 1f / 3f;
        long tsOffset;
    }

    private final CameraManager mgr;
    private final Listener listener;
    private final HandlerThread thread = new HandlerThread("cameraJS camera");
    private final Handler h;
    private final Executor exec;

    private SurfaceTexture st;
    private Surface previewSurface;
    private CameraDevice dev;
    private String devId;
    private CameraCaptureSession session;
    private ImageReader reader;
    private CameraCharacteristics chars;
    private Info info;
    // a newer open / setup makes older callbacks stale
    private int generation, sessionGen;

    // asked for
    private boolean wantFront, wantVideo, wantWide;
    private int videoHeight = 1080;
    // kept across sessions
    private boolean torch;
    private volatile float zoom = 1f;
    private int ev;
    private MeteringRectangle[] regions;
    private boolean useZoomRatio;
    private Rect active;
    private boolean torchHeld = true;

    Cam(Context c, Listener l) {
        mgr = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
        listener = l;
        thread.start();
        h = new Handler(thread.getLooper());
        exec = new Executor() {
            @Override
            public void execute(Runnable r) {
                h.post(r);
            }
        };
    }

    /** the GL thread's texture, once it exists */
    void setTarget(final SurfaceTexture s) {
        h.post(new Runnable() {
            @Override
            public void run() {
                st = s;
                if (devId != null || wantSet) start();
            }
        });
    }

    private boolean wantSet;

    /** front or back, photo or video, 16:9 photos, the video's height (1080 or 720) */
    void open(final boolean front, final boolean video, final boolean wide, final int vh) {
        h.post(new Runnable() {
            @Override
            public void run() {
                wantSet = true;
                boolean same = dev != null && front == wantFront;
                wantFront = front;
                wantVideo = video;
                wantWide = wide;
                videoHeight = vh;
                if (st == null) return;
                if (same) configure();
                else start();
            }
        });
    }

    /** closes everything; returns once the camera is free for other apps */
    void close() {
        final CountDownLatch done = new CountDownLatch(1);
        h.post(new Runnable() {
            @Override
            public void run() {
                shut();
                wantSet = false;
                done.countDown();
            }
        });
        try {
            done.await();
        } catch (InterruptedException ignored) {
        }
    }

    void release() {
        close();
        thread.quitSafely();
    }

    private void shut() {
        generation++;
        sessionGen++;
        h.removeCallbacks(backToAuto);
        try {
            if (session != null) session.close();
        } catch (Throwable ignored) {
        }
        session = null;
        try {
            if (dev != null) dev.close();
        } catch (Throwable ignored) {
        }
        dev = null;
        devId = null;
        if (reader != null) reader.close();
        reader = null;
    }

    private String pick(boolean front) throws CameraAccessException {
        String fallback = null;
        for (String id : mgr.getCameraIdList()) {
            CameraCharacteristics c = mgr.getCameraCharacteristics(id);
            Integer f = c.get(CameraCharacteristics.LENS_FACING);
            if (f == null) continue;
            if (fallback == null) fallback = id;
            if (front && f == CameraMetadata.LENS_FACING_FRONT) return id;
            if (!front && f == CameraMetadata.LENS_FACING_BACK) return id;
        }
        return fallback;
    }

    @SuppressWarnings("MissingPermission")
    private void start() {
        shut();
        final int gen = generation;
        try {
            final String id = pick(wantFront);
            if (id == null) {
                listener.onFailed("no camera");
                return;
            }
            chars = mgr.getCameraCharacteristics(id);
            devId = id;
            // another lens: back to the whole picture
            zoom = 1f;
            mgr.openCamera(id, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice d) {
                    if (gen != generation) {
                        d.close();
                        return;
                    }
                    dev = d;
                    configure();
                }

                @Override
                public void onDisconnected(CameraDevice d) {
                    d.close();
                    if (gen == generation) {
                        dev = null;
                        devId = null;
                        listener.onFailed("the camera was taken by another app");
                    }
                }

                @Override
                public void onError(CameraDevice d, int error) {
                    d.close();
                    if (gen == generation) {
                        dev = null;
                        devId = null;
                        listener.onFailed("the camera stopped (" + error + ")");
                    }
                }
            }, h);
        } catch (Throwable e) {
            devId = null;
            listener.onFailed(e.getMessage() == null ? "the camera did not open" : e.getMessage());
        }
    }

    private static boolean shape(Size s, int a, int b) {
        return s.getWidth() * b == s.getHeight() * a;
    }

    /** the largest size of this shape no wider than maxW, or the nearest shape */
    private static Size choose(Size[] sizes, int a, int b, int maxW, long maxPixels) {
        Size best = null;
        for (Size s : sizes) {
            if (!shape(s, a, b) || s.getWidth() > maxW || (long) s.getWidth() * s.getHeight() > maxPixels) continue;
            if (best == null || s.getWidth() > best.getWidth()) best = s;
        }
        if (best != null) return best;
        float want = a / (float) b;
        float bestErr = Float.MAX_VALUE;
        for (Size s : sizes) {
            if (s.getWidth() > maxW || (long) s.getWidth() * s.getHeight() > maxPixels) continue;
            float err = Math.abs(s.getWidth() / (float) s.getHeight() - want) * 10000f - s.getWidth();
            if (err < bestErr) {
                bestErr = err;
                best = s;
            }
        }
        return best != null ? best : sizes[0];
    }

    private void configure() {
        if (dev == null || st == null) return;
        final int gen = ++sessionGen;
        try {
            if (session != null) {
                try {
                    session.close();
                } catch (Throwable ignored) {
                }
                session = null;
            }
            if (reader != null) {
                reader.close();
                reader = null;
            }
            StreamConfigurationMap map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            boolean wide = wantVideo || wantWide;
            int a = wide ? 16 : 4, b = wide ? 9 : 3;
            Size pv = choose(map.getOutputSizes(SurfaceTexture.class), a, b,
                    wantVideo ? (videoHeight >= 1080 ? 1920 : 1280) : (wide ? 1920 : 1440), Long.MAX_VALUE);
            st.setDefaultBufferSize(pv.getWidth(), pv.getHeight());
            if (previewSurface == null) previewSurface = new Surface(st);

            info = new Info();
            info.front = wantFront;
            info.video = wantVideo;
            info.preview = pv;
            Integer so = chars.get(CameraCharacteristics.SENSOR_ORIENTATION);
            info.sensor = so == null ? 90 : so;
            Float minFocus = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
            info.focus = minFocus != null && minFocus > 0;
            Boolean flash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
            info.torch = flash != null && flash;
            active = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            useZoomRatio = false;
            if (Build.VERSION.SDK_INT >= 30) {
                Range<Float> zr = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
                if (zr != null && zr.getUpper() > 1f) {
                    useZoomRatio = true;
                    info.zoomMin = Math.max(1f, zr.getLower());
                    info.zoomMax = Math.min(10f, zr.getUpper());
                }
            }
            if (!useZoomRatio) {
                Float dz = chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
                info.zoomMax = dz == null ? 1f : Math.min(10f, dz);
            }
            zoom = Math.max(info.zoomMin, Math.min(info.zoomMax, zoom));
            Range<Integer> er = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
            if (er != null) {
                info.evMin = er.getLower();
                info.evMax = er.getUpper();
            }
            android.util.Rational step = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP);
            if (step != null && step.floatValue() > 0) info.evStep = step.floatValue();
            // a new picture meters afresh
            ev = 0;
            Integer src = chars.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE);
            info.tsOffset = src != null && src == CameraMetadata.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME
                    ? SystemClock.elapsedRealtimeNanos() - System.nanoTime() : 0;
            regions = null;

            List<OutputConfiguration> outs = new ArrayList<>();
            outs.add(new OutputConfiguration(previewSurface));
            if (!wantVideo) {
                Size jp = choose(map.getOutputSizes(ImageFormat.JPEG), a, b, Integer.MAX_VALUE, 13_000_000L);
                info.jpeg = jp;
                reader = ImageReader.newInstance(jp.getWidth(), jp.getHeight(), ImageFormat.JPEG, 3);
                reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                    @Override
                    public void onImageAvailable(ImageReader r) {
                        Image img = null;
                        try {
                            img = r.acquireNextImage();
                            if (img == null) return;
                            ByteBuffer buf = img.getPlanes()[0].getBuffer();
                            byte[] bytes = new byte[buf.remaining()];
                            buf.get(bytes);
                            img.close();
                            img = null;
                            listener.onJpeg(bytes);
                        } catch (Throwable e) {
                            if (img != null) img.close();
                        }
                    }
                }, h);
                outs.add(new OutputConfiguration(reader.getSurface()));
            }
            SessionConfiguration sc = new SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outs, exec,
                    new CameraCaptureSession.StateCallback() {
                        @Override
                        public void onConfigured(CameraCaptureSession s) {
                            if (gen != sessionGen) {
                                s.close();
                                return;
                            }
                            session = s;
                            repeat();
                            listener.onReady(info);
                        }

                        @Override
                        public void onConfigureFailed(CameraCaptureSession s) {
                            if (gen == sessionGen) listener.onFailed("the camera refused this setup");
                        }
                    });
            dev.createCaptureSession(sc);
        } catch (Throwable e) {
            listener.onFailed(e.getMessage() == null ? "the camera did not start" : e.getMessage());
        }
    }

    // ---------------------------------------------------------------- requests

    private CaptureRequest.Builder previewRequest() throws CameraAccessException {
        CaptureRequest.Builder b = dev.createCaptureRequest(
                wantVideo ? CameraDevice.TEMPLATE_RECORD : CameraDevice.TEMPLATE_PREVIEW);
        b.addTarget(previewSurface);
        apply(b, false);
        return b;
    }

    private void apply(CaptureRequest.Builder b, boolean still) {
        b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
        b.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON);
        b.set(CaptureRequest.FLASH_MODE, torch && torchHeld && info.torch
                ? CameraMetadata.FLASH_MODE_TORCH : CameraMetadata.FLASH_MODE_OFF);
        b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, ev);
        if (useZoomRatio && Build.VERSION.SDK_INT >= 30) {
            b.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoom);
        } else if (active != null && zoom > 1f) {
            b.set(CaptureRequest.SCALER_CROP_REGION, cropRegion());
        }
        if (info.focus) {
            if (regions != null) {
                b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO);
                b.set(CaptureRequest.CONTROL_AF_REGIONS, regions);
            } else {
                b.set(CaptureRequest.CONTROL_AF_MODE, wantVideo
                        ? CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                        : CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            }
        }
        if (regions != null) {
            Integer n = chars.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE);
            if (n != null && n > 0) b.set(CaptureRequest.CONTROL_AE_REGIONS, regions);
        }
        if (wantVideo) {
            Range<Integer>[] fps = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
            if (fps != null) {
                for (Range<Integer> r : fps) {
                    if (r.getLower() == 30 && r.getUpper() == 30) b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, r);
                }
            }
        }
        if (still) {
            b.set(CaptureRequest.CONTROL_CAPTURE_INTENT, CameraMetadata.CONTROL_CAPTURE_INTENT_STILL_CAPTURE);
            b.set(CaptureRequest.JPEG_QUALITY, (byte) 97);
        }
    }

    private Rect cropRegion() {
        int w = Math.round(active.width() / zoom), hh = Math.round(active.height() / zoom);
        int x = active.left + (active.width() - w) / 2, y = active.top + (active.height() - hh) / 2;
        return new Rect(x, y, x + w, y + hh);
    }

    private void repeat() {
        if (session == null || dev == null) return;
        try {
            session.setRepeatingRequest(previewRequest().build(), null, h);
        } catch (Throwable ignored) {
        }
    }

    private void post(Runnable r) {
        h.post(r);
    }

    void setTorch(final boolean on) {
        post(new Runnable() {
            @Override
            public void run() {
                torch = on;
                repeat();
            }
        });
    }

    /** the torch goes dark while another screen is in front (photosJS) and comes back after */
    void holdTorch(final boolean lit) {
        post(new Runnable() {
            @Override
            public void run() {
                torchHeld = lit;
                repeat();
            }
        });
    }

    void setZoom(final float z) {
        post(new Runnable() {
            @Override
            public void run() {
                if (info == null) return;
                float nz = Math.max(info.zoomMin, Math.min(info.zoomMax, z));
                if (Math.abs(nz - zoom) < 0.005f) return;
                zoom = nz;
                repeat();
            }
        });
    }

    float zoom() {
        return zoom;
    }

    void setEv(final int steps) {
        post(new Runnable() {
            @Override
            public void run() {
                if (info == null) return;
                int n = Math.max(info.evMin, Math.min(info.evMax, steps));
                if (n == ev) return;
                ev = n;
                repeat();
            }
        });
    }

    private final Runnable backToAuto = new Runnable() {
        @Override
        public void run() {
            regions = null;
            repeat();
        }
    };

    /**
     * Focus and meter at (u, v): 0..1 across the upright picture as the sensor
     * sees it (not mirrored). Goes back to following the scene after a while.
     */
    void focus(final float u, final float v) {
        post(new Runnable() {
            @Override
            public void run() {
                if (session == null || dev == null || active == null) return;
                // upright -> sensor: undo the sensor's turn
                float x, y;
                switch (info.sensor) {
                    case 90: x = v; y = 1 - u; break;
                    case 180: x = 1 - u; y = 1 - v; break;
                    case 270: x = 1 - v; y = u; break;
                    default: x = u; y = v;
                }
                // the stream may be a trimmed part of the sensor (16:9 from 4:3)
                float sa = info.preview.getWidth() / (float) info.preview.getHeight();
                float aa = active.width() / (float) active.height();
                if (sa > aa) y = 0.5f + (y - 0.5f) * (aa / sa);
                else x = 0.5f + (x - 0.5f) * (sa / aa);
                Rect area = useZoomRatio || zoom <= 1f ? new Rect(0, 0, active.width(), active.height()) : cropRegion();
                int cx = area.left + Math.round(x * area.width()), cy = area.top + Math.round(y * area.height());
                int half = Math.max(16, area.width() / 12);
                Rect r = new Rect(Math.max(area.left, cx - half), Math.max(area.top, cy - half),
                        Math.min(area.right - 1, cx + half), Math.min(area.bottom - 1, cy + half));
                regions = new MeteringRectangle[]{new MeteringRectangle(r, MeteringRectangle.METERING_WEIGHT_MAX)};
                try {
                    CaptureRequest.Builder b = previewRequest();
                    session.setRepeatingRequest(b.build(), null, h);
                    if (info.focus) {
                        b.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START);
                        session.capture(b.build(), null, h);
                    }
                } catch (Throwable ignored) {
                }
                h.removeCallbacks(backToAuto);
                h.postDelayed(backToAuto, 8000);
            }
        });
    }

    /** back to following the scene (the picture changed: lens, mode) */
    void autoFocus() {
        post(new Runnable() {
            @Override
            public void run() {
                h.removeCallbacks(backToAuto);
                if (regions != null) backToAuto.run();
            }
        });
    }

    /** a photo, turned for how the phone is held (degrees, clockwise from upright) */
    void shoot(final int deviceDegrees) {
        post(new Runnable() {
            @Override
            public void run() {
                if (session == null || dev == null || reader == null) {
                    listener.onFailed("not ready for a photo yet");
                    return;
                }
                try {
                    CaptureRequest.Builder b = dev.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
                    b.addTarget(reader.getSurface());
                    apply(b, true);
                    int d = info.front ? -deviceDegrees : deviceDegrees;
                    b.set(CaptureRequest.JPEG_ORIENTATION, (info.sensor + d + 360) % 360);
                    session.capture(b.build(), new CameraCaptureSession.CaptureCallback() {
                        @Override
                        public void onCaptureStarted(CameraCaptureSession s, CaptureRequest r, long ts, long n) {
                            listener.onShutter();
                        }

                        @Override
                        public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest r, TotalCaptureResult res) {
                        }
                    }, h);
                } catch (Throwable e) {
                    listener.onFailed("the photo failed");
                }
            }
        });
    }
}
