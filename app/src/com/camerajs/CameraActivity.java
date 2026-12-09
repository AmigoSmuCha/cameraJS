package com.camerajs;

import android.Manifest;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.OrientationEventListener;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.Toast;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;

import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * cameraJS: the viewfinder, its controls and the settings. The picture runs
 * Cam (Camera2, own thread) -> Gl (filter, own thread) -> the SurfaceView;
 * Hud draws everything else and takes every touch; Pages are the settings.
 */
public class CameraActivity extends Activity implements Gl.Listener, Cam.Listener, SurfaceHolder.Callback {
    static final String[] QUICK = {"torch", "timer", "watermark", "grid", "settings"};
    static final String[][] QUICK_VALUES = {
        {"on", "off"}, {"off", "3 s", "5 s", "10 s"}, {"on", "off"}, {"off", "thirds", "level", "both"}, null
    };
    static final int[] TIMER_S = {0, 3, 5, 10};
    static final int[] QUALITY = {85, 90, 95, 100};
    static final int SIDE_KEY = 401;   // the Jelly's programmable key (agui func1)
    private static final String PTT_DOWN = "android.intent.action.PTT.down";

    private Gl gl;
    private Cam cam;
    private Saver saver;
    private Hud hud;
    private Pages pages;
    private SurfaceView sv;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Recorder recorder = new Recorder();
    private final ConcurrentLinkedQueue<Saver.Shot> shots = new ConcurrentLinkedQueue<>();

    // the setup, remembered between visits
    private boolean front, video, torch;
    private int filter, timerIdx, grid;
    private Theme theme;

    private Cam.Info info;
    private boolean ready, camOpen, started, resumed, recording, stopping;
    private long recStart;
    private String message;
    private int deviceDeg;
    private OrientationEventListener orient;
    private int countdown;
    private Runnable afterCountdown;
    private ValueAnimator filterFade;
    private Uri lastUri;
    private String lastMime;
    private long lastKey;
    private boolean ledsLit;
    // y2k: the look, the strip and the sticker set the next photo gets
    private int y2kLook, y2kStrip;
    private final java.util.Random rnd = new java.util.Random();
    private boolean learning;
    private float zoom = 1f;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        L.catchCrashes(this);
        Motion.load(this);
        Heading.setFace(this, L.heading(this));
        front = L.getInt(this, "front", 0) == 1;
        video = L.getInt(this, "video", 0) == 1;
        torch = L.getInt(this, "torch", 0) == 1;
        filter = Math.max(0, Math.min(Grade.NAMES.length - 1, L.getInt(this, "filter", 0)));
        timerIdx = Math.max(0, Math.min(TIMER_S.length - 1, L.getInt(this, "timer", 0)));
        grid = Math.max(0, Math.min(3, L.getInt(this, "grid", 0)));
        theme = Theme.get(this);
        // a theme and its filter go together (the user, 2026-11-28): the theme decides
        if (filter != 0 && filter != Grade.Y2K) filter = Theme.index(theme.key) + 1;
        y2kLook = Math.max(0, Math.min(Grade.LOOKS.length - 1, L.getInt(this, "y2kNow", 0)));
        y2kStrip = Math.max(0, Math.min(Grade.STRIPS.length - 1, L.getInt(this, "y2kStripNow", 0)));
        // the generated sticker sets are gone: so is their choice
        L.p(this).edit().remove("y2kSet").remove("y2kSetNow").apply();
        settleY2k();
        L.putInt(this, "filter", filter);
        if (Intent.ACTION_MAIN.equals(getIntent().getAction()) || getIntent().getAction() == null) {
            // a plain launch keeps the mode; the camera shortcuts ask for one
        } else if ("android.media.action.VIDEO_CAMERA".equals(getIntent().getAction())) {
            video = true;
        } else if ("android.media.action.STILL_IMAGE_CAMERA".equals(getIntent().getAction())) {
            video = false;
        }

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout root = new FrameLayout(this);
        sv = new SurfaceView(this);
        sv.getHolder().addCallback(this);
        root.addView(sv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        hud = new Hud(this);
        root.addView(hud, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        pages = new Pages(this);
        pages.setVisibility(View.GONE);
        root.addView(pages, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
        // the status bar stays (the phone shows it anyway); everything sits below it
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                int top = in.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top;
                top = Math.max(top, in.getInsets(WindowInsets.Type.displayCutout()).top);
                int bottom = in.getInsets(WindowInsets.Type.navigationBars()).bottom;
                hud.setInsets(top, bottom);
                pages.setPadding(0, top, 0, bottom);
                return in;
            }
        });
        hideBars();
        hud.setFull(video || wide());

        saver = new Saver(this);
        cam = new Cam(this, this);
        cam.setTorch(torch);
        gl = new Gl(this);
        gl.setFilter(param(filter), param(filter), 0);
        gl.setStrip(y2kStrip);
        gl.setGround(theme.bg);

        orient = new OrientationEventListener(this) {
            @Override
            public void onOrientationChanged(int deg) {
                if (deg == ORIENTATION_UNKNOWN) {
                    hud.setTilt(0, false);
                    return;
                }
                // the nearest quarter, held until the phone is clearly past the middle
                int near = ((deg + 45) / 90 * 90) % 360;
                int diff = Math.abs(((deg - deviceDeg) + 540) % 360 - 180);
                if (diff > 55) deviceDeg = near;
                float tilt = ((deg - near) + 540) % 360 - 180;
                hud.setTilt(tilt, Math.abs(tilt) < 40);
            }
        };

        if (!hasCamera()) {
            message = "cameraJS needs the camera: tap to allow it";
            requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, 1);
        }
    }

    private boolean hasCamera() {
        return checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasMic() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (hasCamera()) {
            message = null;
            if (started) openCamera();
        } else {
            message = "cameraJS needs the camera: tap to allow it";
        }
        hud.invalidate();
    }

    private void hideBars() {
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(0);
        getWindow().setNavigationBarColor(0);
        WindowInsetsController c = getWindow().getInsetsController();
        if (c != null) {
            c.show(WindowInsets.Type.statusBars());
            c.hide(WindowInsets.Type.navigationBars());
            c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) hideBars();
    }

    @Override
    protected void onStart() {
        super.onStart();
        started = true;
        if (hasCamera() && !camOpen) openCamera();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        gl.setPaused(false);
        cam.holdTorch(true);
        orient.enable();
        IntentFilter f = new IntentFilter(PTT_DOWN);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(ptt, f, Context.RECEIVER_EXPORTED);
        else registerReceiver(ptt, f);
        leds();
        refreshLast();
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        cam.holdTorch(false);
        if (recording) stopRecording();
        cancelCountdown();
        orient.disable();
        try {
            unregisterReceiver(ptt);
        } catch (Throwable ignored) {
        }
        leds();
    }

    @Override
    protected void onStop() {
        super.onStop();
        started = false;
        ready = false;
        camOpen = false;
        cam.close();
        gl.setPaused(true);
        hud.drop();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        cam.release();
        gl.release();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        String act = i.getAction();
        if ("android.media.action.VIDEO_CAMERA".equals(act)) chooseMode(true);
        else if ("android.media.action.STILL_IMAGE_CAMERA".equals(act)) chooseMode(false);
    }

    private void openCamera() {
        camOpen = true;
        ready = false;
        hud.drop();
        cam.open(front, video, wide(), L.getInt(this, "vq", 0) == 0 ? 1080 : 720);
    }

    boolean wide() {
        return L.getInt(this, "shape", 0) == 1;
    }

    boolean mirrorSelfies() {
        return L.getInt(this, "mirror", 0) == 0;
    }

    // ---------------------------------------------------------------- the picture's threads

    @Override
    public void onTexture(SurfaceTexture st) {
        cam.setTarget(st);
    }

    @Override
    public void onFrame() {
        main.post(new Runnable() {
            @Override
            public void run() {
                hud.lift();
            }
        });
    }

    @Override
    public void onReady(final Cam.Info i) {
        main.post(new Runnable() {
            @Override
            public void run() {
                info = i;
                ready = true;
                message = null;
                // the curtain lifts on the first frame of this session
                gl.expectFrame();
                boolean turned = i.sensor % 180 != 0;
                float w = i.preview.getWidth(), h = i.preview.getHeight();
                gl.setFrameAspect(turned ? h / w : w / h);
                gl.setFlip(i.front && !mirrorSelfies());
                hud.setFull(i.video || wide());
                zoom = cam.zoom();
                hud.invalidate();
            }
        });
    }

    @Override
    public void onFailed(final String why) {
        main.post(new Runnable() {
            @Override
            public void run() {
                message = why;
                hud.invalidate();
            }
        });
    }

    @Override
    public void onShutter() {
        main.post(new Runnable() {
            @Override
            public void run() {
                hud.flash();
            }
        });
    }

    @Override
    public void onJpeg(byte[] jpeg) {
        Saver.Shot s = shots.poll();
        if (s == null) s = shot();
        saver.photo(jpeg, s, gl, new Saver.Done() {
            @Override
            public void saved(Uri uri, String mime, Bitmap thumb) {
                lastUri = uri;
                lastMime = mime;
                hud.setThumb(thumb);
            }

            @Override
            public void failed(String why) {
                message = why;
                hud.invalidate();
                main.postDelayed(clearMessage, 2500);
            }
        });
    }

    private final Runnable clearMessage = new Runnable() {
        @Override
        public void run() {
            if (ready) message = null;
            hud.invalidate();
        }
    };

    @Override
    public void surfaceCreated(SurfaceHolder h) {
    }

    @Override
    public void surfaceChanged(SurfaceHolder h, int format, int w, int hh) {
        gl.setDisplay(h.getSurface(), w, hh);
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder h) {
        gl.dropDisplay();
    }

    /** where the picture sits (from the Hud's layout) */
    void onImageRect(RectF r) {
        if (gl != null) gl.setRect(r);
    }

    void onGround(int color) {
        if (gl != null) gl.setGround(color);
    }

    // ---------------------------------------------------------------- what the Hud shows

    String filterName() {
        if (filter == Grade.Y2K) return "y2k · " + Grade.LOOKS[y2kLook];
        return Grade.NAMES[filter];
    }

    /** a filter's recipe in Grade.P: y2k is its current look */
    private int param(int f) {
        return f == Grade.Y2K ? Grade.Y2K_BASE + y2kLook : f;
    }

    int filter() {
        return filter;
    }

    int themeIndex() {
        return Theme.index(theme.key);
    }

    Theme theme() {
        return theme;
    }

    boolean video() {
        return video;
    }

    boolean recording() {
        return recording;
    }

    long recStart() {
        return recStart;
    }

    int countdown() {
        return countdown;
    }

    int grid() {
        return grid;
    }

    String message() {
        return message;
    }

    String timerText() {
        return timerIdx > 0 ? TIMER_S[timerIdx] + "s" : null;
    }

    boolean wmInView() {
        if (!Watermark.on(this) || L.getInt(this, "wmView", 0) == 0) return false;
        return !video || L.getInt(this, "wmVideo", 1) == 1;
    }

    boolean topLeftOpensList() {
        return L.getInt(this, "topLeft", 0) == 1;
    }

    /** the quick setting the top right shows and its tap acts on */
    int quickItem() {
        int tap = L.getInt(this, "quickTap", 0);
        if (tap <= 0 || tap > QUICK.length) return Math.max(0, Math.min(QUICK.length - 1, L.getInt(this, "lastTweaked", 0)));
        return tap - 1;
    }

    String quickText() {
        int i = quickItem();
        if (QUICK_VALUES[i] == null) return QUICK[i];
        return QUICK[i] + " " + QUICK_VALUES[i][quickValue(i)];
    }

    String[] quickValues(int i) {
        return QUICK_VALUES[i];
    }

    int quickValue(int i) {
        switch (i) {
            case 0: return torch ? 0 : 1;
            case 1: return timerIdx;
            case 2: return Watermark.on(this) ? 0 : 1;
            case 3: return grid;
            default: return 0;
        }
    }

    // ---------------------------------------------------------------- what the Hud asks for

    /** a touch while something else needs answering first (the permission): true takes it */
    boolean onAnyTouch() {
        if (hasCamera()) return false;
        if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) || !L.has(this, "asked")) {
            L.putInt(this, "asked", 1);
            requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, 1);
        } else {
            // refused for good: the app's page in Android's settings
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            } catch (Throwable ignored) {
            }
        }
        return true;
    }

    void chooseQuick(int item, int value) {
        if (item != 4) L.putInt(this, "lastTweaked", item);
        switch (item) {
            case 0: setTorch(value == 0); break;
            case 1: timerIdx = value; L.putInt(this, "timer", value); break;
            case 2: L.putInt(this, "wm", value == 0 ? 1 : 0); break;
            case 3: grid = value; L.putInt(this, "grid", value); break;
            default: openSettings();
        }
        hud.invalidate();
    }

    /** the top right's tap: one step of the setting it shows */
    void quickTap() {
        int i = quickItem();
        String[] v = QUICK_VALUES[i];
        if (v == null) {
            openSettings();
            return;
        }
        int now = quickValue(i);
        // on / off settings flip; the others go round
        int next = v.length == 2 ? 1 - now : (now + 1) % v.length;
        chooseQuick(i, next);
        hud.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    }

    private void setTorch(boolean on) {
        torch = on;
        L.putInt(this, "torch", on ? 1 : 0);
        cam.setTorch(on);
        leds();
    }

    /** a theme, and with it its filter */
    void chooseTheme(int i) {
        i = Math.max(0, Math.min(Theme.ALL.length - 1, i));
        if (i == themeIndex() && filter == i + 1) return;
        chooseFilter(i + 1);
    }

    private void setThemeOnly(int i) {
        Theme t = Theme.ALL[Math.max(0, Math.min(Theme.ALL.length - 1, i))];
        if (t == theme) return;
        theme = t;
        L.putString(this, "theme", t.key);
        hud.setTheme(t, true);
        pages.setTheme(t);
    }

    /** the theme's filter on or off (the theme stays) */
    void setFilterOn(boolean on) {
        chooseFilter(on ? themeIndex() + 1 : 0);
    }

    /**
     * A filter, and with it its theme: 0 is no filter (the theme stays), i + 1
     * is theme i's filter.
     */
    void chooseFilter(final int f) {
        // the themes' filters bring their themes; y2k and no filter keep the one there is
        if (f > 0 && f <= Theme.ALL.length) setThemeOnly(f - 1);
        if (f == filter) {
            hud.showFilter();
            return;
        }
        int was = param(filter);
        filter = f;
        L.putInt(this, "filter", f);
        fadeTo(was, param(f));
        hud.showFilter();
        hud.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    }

    /** the picture's recipe cross-fades from one to the other (the split comes halfway) */
    private void fadeTo(final int old, final int f) {
        if (filterFade != null) filterFade.cancel();
        filterFade = ValueAnimator.ofFloat(0f, 1f);
        filterFade.setDuration(Math.max(1, Motion.ms(320)));
        filterFade.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator va) {
                float u = (Float) va.getAnimatedValue();
                if (u >= 1f) gl.setFilter(f, f, 0);
                else gl.setFilter(old, f, u);
            }
        });
        filterFade.start();
    }

    /** the settings' fixed choices take hold now (an "every shot" one keeps what is there) */
    private void settleY2k() {
        int look = L.getInt(this, "y2kLook", 0), strip = L.getInt(this, "y2kStrip", 0);
        if (look > 0) y2kLook = Math.min(Grade.LOOKS.length - 1, look - 1);
        if (strip > 0) y2kStrip = Math.min(Grade.STRIPS.length - 1, strip - 1);
    }

    /** settings › y2k changed */
    void onY2kChanged() {
        int was = param(filter);
        settleY2k();
        saveY2k();
        if (gl != null) {
            gl.setStrip(y2kStrip);
            if (param(filter) != was) fadeTo(was, param(filter));
        }
        hud.invalidate();
    }

    private void saveY2k() {
        L.putInt(this, "y2kNow", y2kLook);
        L.putInt(this, "y2kStripNow", y2kStrip);
    }

    /** another one, not the one there is */
    private int other(int now, int n) {
        return n < 2 ? now : (now + 1 + rnd.nextInt(n - 1)) % n;
    }

    /**
     * After a y2k shot: the next look and strip, where the settings
     * say "every shot". The viewfinder shows the next look at once.
     */
    private void nextY2k() {
        if (filter != Grade.Y2K) return;
        int was = param(filter);
        if (L.getInt(this, "y2kLook", 0) == 0) y2kLook = other(y2kLook, Grade.LOOKS.length);
        if (L.getInt(this, "y2kStrip", 0) == 0) y2kStrip = other(y2kStrip, Grade.STRIPS.length);
        settleY2k();
        saveY2k();
        gl.setStrip(y2kStrip);
        if (param(filter) != was) {
            fadeTo(was, param(filter));
            hud.showFilter();
        }
    }

    void nextFilter(int dir) {
        int n = Grade.NAMES.length;
        chooseFilter((filter + dir + n) % n);
    }

    void chooseMode(boolean v) {
        if (v == video || recording) return;
        cancelCountdown();
        video = v;
        L.putInt(this, "video", v ? 1 : 0);
        hud.resetFocus();
        if (camOpen) openCamera();
        hud.invalidate();
    }

    void flip() {
        if (recording) return;
        cancelCountdown();
        front = !front;
        L.putInt(this, "front", front ? 1 : 0);
        hud.resetFocus();
        hud.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        if (camOpen) openCamera();
    }

    void focus(float u, float v) {
        if (!ready || info == null) return;
        // y2k: the left 67 % is the frame's middle, the strip that middle squashed
        if (filter == Grade.Y2K) {
            float sp = Shaders.SPLIT, lead = 0.5f - sp / 2f;
            u = u < sp ? u + lead : lead + (u - sp) / (1f - sp) * sp;
        }
        // the picture on screen is trimmed to its place, and a mirror for selfies
        RectF r = hud.image();
        float fa = info.preview.getHeight() / (float) info.preview.getWidth();
        if (info.sensor % 180 == 0) fa = 1f / fa;
        float pa = r.width() / r.height();
        if (fa > pa) u = 0.5f + (u - 0.5f) * (pa / fa);
        else v = 0.5f + (v - 0.5f) * (fa / pa);
        boolean mirrored = info.front && mirrorSelfies();
        cam.focus(mirrored ? 1f - u : u, v);
    }

    void setEvPos(float p) {
        if (info == null) return;
        // up to two stops either way
        int most = Math.max(1, Math.round(2f / info.evStep));
        int steps = Math.round(p * (p > 0 ? Math.min(most, info.evMax) : Math.min(most, -info.evMin)));
        cam.setEv(steps);
    }

    float zoomBy(float f) {
        if (info == null) return zoom;
        zoom = Math.max(info.zoomMin, Math.min(info.zoomMax, zoom * f));
        cam.setZoom(zoom);
        return zoom;
    }

    void openSettings() {
        hud.closeMenu();
        pages.showSettings();
    }

    void openLast(Rect from) {
        if (lastUri == null) return;
        Intent i = new Intent(Intent.ACTION_VIEW);
        String mime = lastMime == null ? "image/jpeg" : lastMime;
        // the gallery's usual address for it (photosJS reads it by that one)
        Uri u = lastUri;
        try {
            long id = android.content.ContentUris.parseId(lastUri);
            u = android.content.ContentUris.withAppendedId(mime.startsWith("video/")
                    ? android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    : android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id);
        } catch (Throwable ignored) {
        }
        i.setDataAndType(u, mime);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setSourceBounds(from);
        // the thumbnail's corners, so photosJS lands the photo back into the same shape
        i.putExtra("com.photosjs.extra.RADIUS", hud.thumbRadius());
        i.setPackage("com.photosjs");
        try {
            startActivity(i);
            overridePendingTransition(0, 0);
        } catch (ActivityNotFoundException e) {
            i.setPackage(null);
            try {
                startActivity(i);
            } catch (Throwable ignored) {
                message = "no app here can show it";
                hud.invalidate();
                main.postDelayed(clearMessage, 2500);
            }
        }
    }

    private void refreshLast() {
        saver.later(new Runnable() {
            @Override
            public void run() {
                Object[] n = Saver.newest(CameraActivity.this);
                final Uri u = n == null ? null : (Uri) n[0];
                final String m = n == null ? null : (String) n[1];
                final Bitmap b = u == null ? null : Saver.thumb(CameraActivity.this, u);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        lastUri = u;
                        lastMime = m;
                        hud.setThumb(b);
                    }
                });
            }
        });
    }

    // ---------------------------------------------------------------- the shutter

    void shutter() {
        if (countdown > 0) {
            cancelCountdown();
            return;
        }
        if (!ready) return;
        if (video) {
            if (recording) {
                stopRecording();
                return;
            }
            if (stopping) return;
            if (TIMER_S[timerIdx] > 0) startCountdown(new Runnable() {
                @Override
                public void run() {
                    startRecording();
                }
            });
            else startRecording();
            return;
        }
        if (TIMER_S[timerIdx] > 0) startCountdown(new Runnable() {
            @Override
            public void run() {
                shoot();
            }
        });
        else shoot();
    }

    private Saver.Shot shot() {
        Saver.Shot s = new Saver.Shot();
        s.filter = param(filter);
        s.side = y2kStrip;
        s.stickers = Math.max(0, Math.min(6, L.getInt(this, "y2kStickers", 3)));
        s.look = y2kLook;  // its stickers come from the look's own
        s.seed = rnd.nextLong();
        s.mirror = front && mirrorSelfies();
        s.stamp = Watermark.on(this);
        s.when = System.currentTimeMillis();
        s.theme = theme;
        s.quality = QUALITY[Math.max(0, Math.min(QUALITY.length - 1, L.getInt(this, "quality", 2)))];
        return s;
    }

    private void shoot() {
        if (!ready) return;
        shots.add(shot());
        cam.shoot(deviceDeg);
        hud.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        nextY2k();
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (countdown <= 0) return;
            countdown--;
            if (countdown == 0) {
                Runnable then = afterCountdown;
                afterCountdown = null;
                hud.invalidate();
                if (then != null) then.run();
                return;
            }
            hud.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            hud.invalidate();
            main.postDelayed(this, 1000);
        }
    };

    private void startCountdown(Runnable then) {
        countdown = TIMER_S[timerIdx];
        afterCountdown = then;
        hud.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        hud.invalidate();
        main.postDelayed(tick, 1000);
    }

    private void cancelCountdown() {
        if (countdown == 0) return;
        countdown = 0;
        afterCountdown = null;
        main.removeCallbacks(tick);
        hud.invalidate();
    }

    private void startRecording() {
        if (recording || !ready || info == null || !info.video) return;
        boolean hd = L.getInt(this, "vq", 0) == 0;
        int vw = hd ? 1920 : 1280, vh = hd ? 1080 : 720;
        int d = deviceDeg;
        // the buffer holds the picture a quarter turned to the left; the file turns it back,
        // and further for a phone held sideways (the other way for the mirrored front)
        int portraitTurn = front ? (360 - d) % 360 : d;
        int hint = (90 + portraitTurn) % 360;
        long when = System.currentTimeMillis();
        boolean sound = L.getInt(this, "sound", 0) == 0 && hasMic();
        try {
            android.view.Surface s = recorder.start(this, vw, vh, hint, sound, when);
            RectF where = new RectF();
            Bitmap mark = null;
            if (Watermark.on(this) && L.getInt(this, "wmVideo", 1) == 1) {
                mark = videoMark(vh, vw, portraitTurn, when, where);
            }
            gl.startRecording(s, vw, vh, info.tsOffset, mark, where, Watermark.alpha(this));
            if (mark != null) mark.recycle();
            recording = true;
            recStart = recorder.started();
            hud.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            hud.invalidate();
        } catch (Throwable e) {
            L.note(this, e);
            message = "the video did not start";
            hud.invalidate();
            main.postDelayed(clearMessage, 2500);
        }
    }

    /**
     * The stamp for a video whose portrait picture is pw x ph and which plays
     * turned by 'turn' degrees: drawn upright for the player, then turned back
     * into the portrait picture (where the GL thread lays it).
     */
    private Bitmap videoMark(int pw, int ph, int turn, long when, RectF where) {
        boolean side = turn % 180 != 0;
        int uw = side ? ph : pw, uh = side ? pw : ph;
        RectF u = new RectF();
        Bitmap b = Watermark.forVideo(this, uw, uh, when, theme, u);
        if (b == null) return null;
        if (turn != 0) {
            Matrix m = new Matrix();
            m.postRotate(360 - turn);
            Bitmap turned = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            b.recycle();
            b = turned;
        }
        float[] p1 = toPortrait(u.left, u.top, turn), p2 = toPortrait(u.right, u.bottom, turn);
        where.set(Math.min(p1[0], p2[0]), Math.min(p1[1], p2[1]), Math.max(p1[0], p2[0]), Math.max(p1[1], p2[1]));
        return b;
    }

    /** a point (0..1, y down) of the upright video in the portrait picture it was turned from */
    private static float[] toPortrait(float x, float y, int turn) {
        switch (turn) {
            case 90: return new float[]{y, 1 - x};
            case 180: return new float[]{1 - x, 1 - y};
            case 270: return new float[]{1 - y, x};
            default: return new float[]{x, y};
        }
    }

    private void stopRecording() {
        if (!recording) return;
        recording = false;
        stopping = true;
        // the next clip gets the next look (a running clip keeps its own)
        nextY2k();
        hud.invalidate();
        new Thread(new Runnable() {
            @Override
            public void run() {
                gl.stopRecording();
                final Uri u = recorder.stop(CameraActivity.this);
                final Bitmap b = u == null ? null : Saver.thumb(CameraActivity.this, u);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        stopping = false;
                        if (u != null) {
                            lastUri = u;
                            lastMime = "video/mp4";
                            hud.setThumb(b);
                        } else {
                            message = "the video was too short to keep";
                            main.postDelayed(clearMessage, 2500);
                        }
                        hud.invalidate();
                    }
                });
            }
        }, "cameraJS stop").start();
    }

    // ---------------------------------------------------------------- keys

    private final BroadcastReceiver ptt = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (PTT_DOWN.equals(i.getAction()) && L.getInt(c, "side", 0) == 0) keyShutter();
        }
    };

    /** the shutter from a key: the key and the PTT broadcast may both come, once is enough */
    private void keyShutter() {
        long now = SystemClock.uptimeMillis();
        if (now - lastKey < 600) return;
        lastKey = now;
        if (pages.getVisibility() == View.VISIBLE) return;
        hud.closeMenu();
        shutter();
    }

    int sideKey() {
        return L.getInt(this, "sideKey", SIDE_KEY);
    }

    /** settings › side key: the next key pressed becomes the one */
    void learnKey() {
        learning = true;
    }

    boolean learning() {
        return learning;
    }

    private boolean ours(int code) {
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) {
            return L.getInt(this, "vol", 0) != 2 && pages.getVisibility() != View.VISIBLE;
        }
        if (code == KeyEvent.KEYCODE_CAMERA || code == KeyEvent.KEYCODE_FOCUS) return true;
        return code == sideKey() && L.getInt(this, "side", 0) == 0;
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (learning && code != KeyEvent.KEYCODE_BACK && code != KeyEvent.KEYCODE_POWER
                && code != KeyEvent.KEYCODE_HOME) {
            learning = false;
            L.putInt(this, "sideKey", code);
            pages.refresh();
            return true;
        }
        if (!ours(code)) return super.onKeyDown(code, e);
        if (code == KeyEvent.KEYCODE_FOCUS) return true;
        boolean vol = code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN;
        if (vol && L.getInt(this, "vol", 0) == 1) {
            hud.showZoom(zoomBy(code == KeyEvent.KEYCODE_VOLUME_UP ? 1.12f : 1f / 1.12f));
            return true;
        }
        if (e.getRepeatCount() == 0) keyShutter();
        return true;
    }

    @Override
    public boolean onKeyUp(int code, KeyEvent e) {
        if (ours(code)) return true;
        return super.onKeyUp(code, e);
    }

    // ---------------------------------------------------------------- stickers

    private static final int PICK_STICKERS = 41;

    /** settings › y2k › import stickers: the system's file picker, for a zip */
    void pickStickerZip() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed",
                "application/x-zip", "application/octet-stream"});
        try {
            startActivityForResult(i, PICK_STICKERS);
        } catch (Throwable e) {
            L.note(this, e);
            Toast.makeText(this, "no file picker on this phone", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != PICK_STICKERS || res != RESULT_OK || data == null || data.getData() == null) return;
        final android.net.Uri uri = data.getData();
        stickerNote = "importing…";
        pages.refresh();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Stickers.Result r = Stickers.importZip(getApplicationContext(), uri);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        stickerNote = r.say();
                        pages.refresh();
                        Toast.makeText(CameraActivity.this, r.say(), Toast.LENGTH_LONG).show();
                    }
                });
            }
        }, "sticker-import").start();
    }

    /** what the last import did, for the settings row */
    String stickerNote = "";

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (learning) {
            learning = false;
            pages.refresh();
            return;
        }
        if (hud.menuOpen()) {
            hud.closeMenu();
            return;
        }
        if (pages.getVisibility() == View.VISIBLE) {
            pages.back();
            return;
        }
        if (countdown > 0) {
            cancelCountdown();
            return;
        }
        super.onBackPressed();
    }

    // ---------------------------------------------------------------- settings that reach out

    /** something in the settings changed what the camera does */
    void reopen() {
        if (camOpen && !recording) openCamera();
    }

    void onMirrorChanged() {
        if (info != null) gl.setFlip(info.front && !mirrorSelfies());
    }

    void onLookChanged() {
        Heading.setFace(this, L.heading(this));
        hud.setTextScale(L.textScale(this));
        pages.setLook();
        hud.invalidate();
    }

    void onGridChanged() {
        grid = Math.max(0, Math.min(3, L.getInt(this, "grid", 0)));
        hud.invalidate();
    }

    void onThemeChanged() {
        chooseTheme(Theme.index(L.getString(this, "theme", "clay")));
    }

    /** the back lights follow the torch while cameraJS is in front (Shizuku) */
    void leds() {
        final boolean want = resumed && torch && L.getInt(this, "leds", 0) == 0;
        if (want == ledsLit) return;
        if (want && !Sh.granted()) {
            if (Sh.running()) Sh.request();
            return;
        }
        ledsLit = want;
        final Context c = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                if (want) {
                    String prev = Sh.run("settings", "get", "system", "led_belt_always_on_enabled");
                    if (!L.has(c, "ledPrev")) {
                        L.putString(c, "ledPrev", prev == null ? "0" : prev.trim().equals("1") ? "1" : "0");
                    }
                    Sh.run("settings", "put", "system", "led_belt_always_on_enabled", "1");
                } else {
                    String prev = L.getString(c, "ledPrev", "0");
                    Sh.run("settings", "put", "system", "led_belt_always_on_enabled", prev);
                    L.p(c).edit().remove("ledPrev").apply();
                }
            }
        }, "cameraJS lights").start();
    }

    void onLedsChanged() {
        leds();
    }
}
