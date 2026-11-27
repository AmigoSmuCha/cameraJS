package com.camerajs;

import android.graphics.Bitmap;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.opengl.Matrix;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.concurrent.CountDownLatch;

/**
 * The picture's own thread. The camera draws into a SurfaceTexture; every
 * frame is graded here (Grade) and drawn into the viewfinder's surface, and,
 * while a video records, into the recorder's surface as well. A saved photo
 * goes through the same grade off screen, so the file matches the viewfinder.
 */
final class Gl {
    interface Listener {
        /** the camera's target is ready (gl thread) */
        void onTexture(SurfaceTexture st);

        /** the first frame after expectFrame() has been drawn (gl thread) */
        void onFrame();
    }

    private static final int EGL_RECORDABLE_ANDROID = 0x3142;

    private final HandlerThread thread = new HandlerThread("cameraJS gl");
    private final Handler h;
    private final Listener listener;

    private EGLDisplay dpy = EGL14.EGL_NO_DISPLAY;
    private EGLContext ctx = EGL14.EGL_NO_CONTEXT;
    private EGLConfig cfg;
    private EGLSurface pbuf = EGL14.EGL_NO_SURFACE, win = EGL14.EGL_NO_SURFACE, rec = EGL14.EGL_NO_SURFACE;
    private int winW, winH, recW, recH;
    private int oesTex;
    private SurfaceTexture st;
    private int progOes, prog2d, progOver;
    private FloatBuffer quad;
    private int maxTex = 4096;
    private final float[] texM = new float[16];
    private boolean haveFrame;

    // what to draw, set from the main thread
    private volatile RectF rect = new RectF();
    private volatile int ground = 0xFF1C1C1C;
    private volatile int filterA, filterB;
    private volatile float filterMix;
    private volatile float frameAspect = 0.75f;
    private volatile boolean flip, paused, expect;
    // the recorder: its rotation (portrait picture into a landscape buffer), the watermark
    private float[] recPos = {1, 0, 0, 1};
    private long tsOffset;
    private int wmTex;
    private RectF wmRect;
    private float wmAlpha;

    Gl(Listener l) {
        listener = l;
        thread.start();
        h = new Handler(thread.getLooper());
        h.post(new Runnable() {
            @Override
            public void run() {
                init();
            }
        });
    }

    // ---------------------------------------------------------------- setup

    private void init() {
        dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] ver = new int[2];
        EGL14.eglInitialize(dpy, ver, 0, ver, 1);
        int[] attr = {
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT | EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_NONE
        };
        EGLConfig[] configs = new EGLConfig[1];
        int[] n = new int[1];
        EGL14.eglChooseConfig(dpy, attr, 0, configs, 0, 1, n, 0);
        if (n[0] == 0) {
            // without "recordable" (videos may then fail, photos still work)
            attr[8] = EGL14.EGL_NONE;
            EGL14.eglChooseConfig(dpy, attr, 0, configs, 0, 1, n, 0);
        }
        cfg = configs[0];
        ctx = EGL14.eglCreateContext(dpy, cfg, EGL14.EGL_NO_CONTEXT,
                new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
        pbuf = EGL14.eglCreatePbufferSurface(dpy, cfg,
                new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
        EGL14.eglMakeCurrent(dpy, pbuf, pbuf, ctx);

        int[] mt = new int[1];
        GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, mt, 0);
        if (mt[0] > 0) maxTex = mt[0];

        quad = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        quad.put(new float[]{0, 0, 1, 0, 0, 1, 1, 1}).position(0);

        progOes = program(VERT, "#extension GL_OES_EGL_image_external : require\n"
                + "precision highp float;\n"
                + "uniform samplerExternalOES uTexS;\n"
                + "varying vec2 vTex;\nvarying vec2 vQ;\n"
                + Grade.GLSL
                + "void main() { gl_FragColor = vec4(grade(texture2D(uTexS, vTex).rgb, vQ), 1.0); }\n");
        prog2d = program(VERT, "precision highp float;\n"
                + "uniform sampler2D uTexS;\n"
                + "varying vec2 vTex;\nvarying vec2 vQ;\n"
                + Grade.GLSL
                + "void main() { gl_FragColor = vec4(grade(texture2D(uTexS, vTex).rgb, vQ), 1.0); }\n");
        progOver = program(VERT, "precision mediump float;\n"
                + "uniform sampler2D uTexS;\nuniform float uAlpha;\n"
                + "varying vec2 vTex;\nvarying vec2 vQ;\n"
                + "void main() { gl_FragColor = texture2D(uTexS, vTex) * uAlpha; }\n");

        int[] t = new int[1];
        GLES20.glGenTextures(1, t, 0);
        oesTex = t[0];
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        st = new SurfaceTexture(oesTex);
        st.setOnFrameAvailableListener(new SurfaceTexture.OnFrameAvailableListener() {
            @Override
            public void onFrameAvailable(SurfaceTexture s) {
                frame();
            }
        }, h);
        listener.onTexture(st);
    }

    // the quad's corners come in as 0..1; uRect places it (NDC), uPos turns it (the
    // recorder), uCrop trims the picture to the place's shape, uFlip mirrors it
    private static final String VERT =
            "attribute vec2 aUv;\n"
            + "uniform mat4 uTex;\nuniform vec4 uRect;\nuniform vec4 uPos;\n"
            + "uniform vec2 uCrop;\nuniform float uFlip;\n"
            + "varying vec2 vTex;\nvarying vec2 vQ;\n"
            + "void main() {\n"
            + "  vec2 p = mix(uRect.xy, uRect.zw, aUv);\n"
            + "  vec2 uv = 0.5 + (aUv - 0.5) * uCrop;\n"
            + "  uv.x = mix(uv.x, 1.0 - uv.x, uFlip);\n"
            + "  vTex = (uTex * vec4(uv, 0.0, 1.0)).xy;\n"
            + "  vQ = aUv;\n"
            + "  gl_Position = vec4(uPos.x * p.x + uPos.y * p.y, uPos.z * p.x + uPos.w * p.y, 0.0, 1.0);\n"
            + "}\n";

    private static int shader(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException("shader: " + GLES20.glGetShaderInfoLog(s));
        return s;
    }

    private static int program(String v, String f) {
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, v));
        GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, f));
        GLES20.glBindAttribLocation(p, 0, "aUv");
        GLES20.glLinkProgram(p);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException("program: " + GLES20.glGetProgramInfoLog(p));
        return p;
    }

    // ---------------------------------------------------------------- from the main thread

    /** the viewfinder's surface appeared or changed size */
    void setDisplay(final Surface s, final int w, final int hgt) {
        h.post(new Runnable() {
            @Override
            public void run() {
                if (win != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglMakeCurrent(dpy, pbuf, pbuf, ctx);
                    EGL14.eglDestroySurface(dpy, win);
                    win = EGL14.EGL_NO_SURFACE;
                }
                try {
                    win = EGL14.eglCreateWindowSurface(dpy, cfg, s, new int[]{EGL14.EGL_NONE}, 0);
                } catch (Throwable e) {
                    win = EGL14.EGL_NO_SURFACE;
                }
                winW = w;
                winH = hgt;
                drawDisplay();
            }
        });
    }

    /** the viewfinder's surface is going away: returns once it is let go */
    void dropDisplay() {
        sync(new Runnable() {
            @Override
            public void run() {
                if (win != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglMakeCurrent(dpy, pbuf, pbuf, ctx);
                    EGL14.eglDestroySurface(dpy, win);
                    win = EGL14.EGL_NO_SURFACE;
                }
            }
        });
    }

    /** where the picture sits on the surface, in pixels */
    void setRect(RectF r) {
        rect = new RectF(r);
        redraw();
    }

    void setGround(int color) {
        if (color == ground) return;
        ground = color;
        redraw();
    }

    /** filter a, part way (mix) to filter b */
    void setFilter(int a, int b, float mix) {
        filterA = a;
        filterB = b;
        filterMix = mix;
        redraw();
    }

    /** the camera's picture, upright: width / height */
    void setFrameAspect(float a) {
        frameAspect = a;
    }

    /** mirror the picture once more (the front camera, when selfies aren't mirrored) */
    void setFlip(boolean f) {
        flip = f;
    }

    void setPaused(boolean p) {
        paused = p;
        if (!p) redraw();
    }

    /** onFrame() is called after the next frame (a camera just started) */
    void expectFrame() {
        expect = true;
    }

    private void redraw() {
        h.post(new Runnable() {
            @Override
            public void run() {
                drawDisplay();
            }
        });
    }

    /**
     * Starts feeding a recorder: w x h landscape buffer, the portrait picture
     * turned a quarter to the left (the file says to turn it back). The
     * watermark (or null) sits at wm, in the portrait picture's 0..1 space.
     */
    void startRecording(final Surface s, final int w, final int hgt, final long offsetNs,
                        final Bitmap mark, final RectF wm, final float alpha) {
        sync(new Runnable() {
            @Override
            public void run() {
                try {
                    rec = EGL14.eglCreateWindowSurface(dpy, cfg, s, new int[]{EGL14.EGL_NONE}, 0);
                } catch (Throwable e) {
                    rec = EGL14.EGL_NO_SURFACE;
                }
                recW = w;
                recH = hgt;
                tsOffset = offsetNs;
                // (x, y) -> (-y, x): a quarter turn to the left
                recPos = w > hgt ? new float[]{0, -1, 1, 0} : new float[]{1, 0, 0, 1};
                if (mark != null && rec != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglMakeCurrent(dpy, rec, rec, ctx);
                    wmTex = texture(mark);
                    wmRect = new RectF(wm);
                    wmAlpha = alpha;
                }
            }
        });
    }

    void stopRecording() {
        sync(new Runnable() {
            @Override
            public void run() {
                if (rec != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglMakeCurrent(dpy, pbuf, pbuf, ctx);
                    EGL14.eglDestroySurface(dpy, rec);
                    rec = EGL14.EGL_NO_SURFACE;
                }
                if (wmTex != 0) {
                    GLES20.glDeleteTextures(1, new int[]{wmTex}, 0);
                    wmTex = 0;
                }
                wmRect = null;
            }
        });
    }

    boolean recording() {
        return rec != EGL14.EGL_NO_SURFACE;
    }

    /**
     * The photo through a filter (and mirrored), off screen. Returns a new
     * bitmap; src is recycled. Called from a worker thread: it waits.
     */
    Bitmap grade(final Bitmap src, final int filter, final boolean mirror) {
        final Bitmap[] out = new Bitmap[1];
        sync(new Runnable() {
            @Override
            public void run() {
                out[0] = gradeHere(src, filter, mirror);
            }
        });
        return out[0];
    }

    void release() {
        h.post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (st != null) st.release();
                    EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                    if (win != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, win);
                    if (rec != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, rec);
                    EGL14.eglDestroySurface(dpy, pbuf);
                    EGL14.eglDestroyContext(dpy, ctx);
                    EGL14.eglTerminate(dpy);
                } catch (Throwable ignored) {
                }
                thread.quitSafely();
            }
        });
    }

    private void sync(final Runnable r) {
        if (Thread.currentThread() == thread) {
            r.run();
            return;
        }
        final CountDownLatch done = new CountDownLatch(1);
        boolean posted = h.post(new Runnable() {
            @Override
            public void run() {
                try {
                    r.run();
                } finally {
                    done.countDown();
                }
            }
        });
        if (!posted) return;
        try {
            done.await();
        } catch (InterruptedException ignored) {
        }
    }

    // ---------------------------------------------------------------- drawing (gl thread)

    private void frame() {
        try {
            st.updateTexImage();
        } catch (Throwable e) {
            return;
        }
        st.getTransformMatrix(texM);
        haveFrame = true;
        drawDisplay();
        if (rec != EGL14.EGL_NO_SURFACE) drawRecorder();
        if (expect) {
            expect = false;
            listener.onFrame();
        }
    }

    private void drawDisplay() {
        if (win == EGL14.EGL_NO_SURFACE || paused) return;
        if (!EGL14.eglMakeCurrent(dpy, win, win, ctx)) return;
        GLES20.glViewport(0, 0, winW, winH);
        int g = ground;
        GLES20.glClearColor(((g >> 16) & 255) / 255f, ((g >> 8) & 255) / 255f, (g & 255) / 255f, 1f);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        RectF r = rect;
        if (haveFrame && r.width() > 0 && r.height() > 0 && winW > 0 && winH > 0) {
            float[] ndc = {r.left / winW * 2 - 1, 1 - r.bottom / winH * 2,
                    r.right / winW * 2 - 1, 1 - r.top / winH * 2};
            drawPicture(ndc, new float[]{1, 0, 0, 1}, crop(r.width() / r.height()), flip);
        }
        EGL14.eglSwapBuffers(dpy, win);
    }

    private void drawRecorder() {
        if (!EGL14.eglMakeCurrent(dpy, rec, rec, ctx)) return;
        GLES20.glViewport(0, 0, recW, recH);
        GLES20.glClearColor(0, 0, 0, 1);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        // the portrait picture's shape (the buffer is turned)
        float shape = recW > recH ? recH / (float) recW : recW / (float) recH;
        drawPicture(new float[]{-1, -1, 1, 1}, recPos, crop(shape), flip);
        if (wmTex != 0 && wmRect != null) {
            RectF m = wmRect;
            // 0..1 with y down -> NDC with y up
            float[] ndc = {m.left * 2 - 1, 1 - m.bottom * 2, m.right * 2 - 1, 1 - m.top * 2};
            GLES20.glEnable(GLES20.GL_BLEND);
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
            GLES20.glUseProgram(progOver);
            bindQuad(progOver, ndc, recPos, FLIP_Y, new float[]{1, 1}, false);
            GLES20.glUniform1f(GLES20.glGetUniformLocation(progOver, "uAlpha"), wmAlpha);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, wmTex);
            GLES20.glUniform1i(GLES20.glGetUniformLocation(progOver, "uTexS"), 0);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            GLES20.glDisable(GLES20.GL_BLEND);
        }
        EGLExt.eglPresentationTimeANDROID(dpy, rec, st.getTimestamp() - tsOffset);
        EGL14.eglSwapBuffers(dpy, rec);
    }

    // a bitmap's first row is the texture's t = 0; a quad's bottom is aUv.y = 0
    private static final float[] FLIP_Y = {1, 0, 0, 0, 0, -1, 0, 0, 0, 0, 1, 0, 0, 1, 0, 1};
    private static final float[] IDENTITY = new float[16];

    static {
        Matrix.setIdentityM(IDENTITY, 0);
    }

    /** the picture's trim to fill a place of this shape (width / height) */
    private float[] crop(float placeAspect) {
        float fa = frameAspect;
        if (fa <= 0 || placeAspect <= 0) return new float[]{1, 1};
        // wider picture: trim its sides; taller: trim top and bottom
        return fa > placeAspect ? new float[]{placeAspect / fa, 1} : new float[]{1, fa / placeAspect};
    }

    private void drawPicture(float[] ndc, float[] pos, float[] crop, boolean mirror) {
        GLES20.glUseProgram(progOes);
        bindQuad(progOes, ndc, pos, texM, crop, mirror);
        setGrade(progOes);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(progOes, "uTexS"), 0);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

    private void bindQuad(int p, float[] ndc, float[] pos, float[] tex, float[] crop, boolean mirror) {
        GLES20.glEnableVertexAttribArray(0);
        quad.position(0);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, quad);
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(p, "uTex"), 1, false, tex, 0);
        GLES20.glUniform4f(GLES20.glGetUniformLocation(p, "uRect"), ndc[0], ndc[1], ndc[2], ndc[3]);
        GLES20.glUniform4f(GLES20.glGetUniformLocation(p, "uPos"), pos[0], pos[1], pos[2], pos[3]);
        GLES20.glUniform2f(GLES20.glGetUniformLocation(p, "uCrop"), crop[0], crop[1]);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(p, "uFlip"), mirror ? 1f : 0f);
    }

    private void setGrade(int p) {
        setGrade(p, filterA, filterB, filterMix);
    }

    private static void setGrade(int p, int a, int b, float mix) {
        float[][] fa = Grade.P[Math.max(0, Math.min(Grade.P.length - 1, a))];
        float[][] fb = Grade.P[Math.max(0, Math.min(Grade.P.length - 1, b))];
        for (int i = 0; i < Grade.PARTS.length; i++) {
            GLES20.glUniform3fv(GLES20.glGetUniformLocation(p, "a" + Grade.PARTS[i]), 1, fa[i], 0);
            GLES20.glUniform3fv(GLES20.glGetUniformLocation(p, "b" + Grade.PARTS[i]), 1, fb[i], 0);
        }
        GLES20.glUniform1f(GLES20.glGetUniformLocation(p, "uMix"), a == b ? 0f : mix);
    }

    private static int texture(Bitmap b) {
        int[] t = new int[1];
        GLES20.glGenTextures(1, t, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0]);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0);
        return t[0];
    }

    private Bitmap gradeHere(Bitmap src, int filter, boolean mirror) {
        if (src.getWidth() > maxTex || src.getHeight() > maxTex) {
            float s = maxTex / (float) Math.max(src.getWidth(), src.getHeight());
            Bitmap smaller = Bitmap.createScaledBitmap(src, Math.round(src.getWidth() * s),
                    Math.round(src.getHeight() * s), true);
            src.recycle();
            src = smaller;
        }
        int w = src.getWidth(), hh = src.getHeight();
        EGL14.eglMakeCurrent(dpy, pbuf, pbuf, ctx);
        int inTex = texture(src);
        src.recycle();
        int[] t = new int[1];
        GLES20.glGenTextures(1, t, 0);
        int outTex = t[0];
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, outTex);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, hh, 0, GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE, null);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST);
        int[] fb = new int[1];
        GLES20.glGenFramebuffers(1, fb, 0);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fb[0]);
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                GLES20.GL_TEXTURE_2D, outTex, 0);
        GLES20.glViewport(0, 0, w, hh);
        GLES20.glUseProgram(prog2d);
        bindQuad(prog2d, new float[]{-1, -1, 1, 1}, new float[]{1, 0, 0, 1}, IDENTITY, new float[]{1, 1}, mirror);
        setGrade(prog2d, filter, filter, 0f);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, inTex);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(prog2d, "uTexS"), 0);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        ByteBuffer px = ByteBuffer.allocateDirect(w * hh * 4).order(ByteOrder.nativeOrder());
        // the bottom row first, which is the bitmap's top (the quad was drawn that way up)
        GLES20.glReadPixels(0, 0, w, hh, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, px);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        GLES20.glDeleteFramebuffers(1, fb, 0);
        GLES20.glDeleteTextures(2, new int[]{inTex, outTex}, 0);
        Bitmap out = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888);
        px.position(0);
        out.copyPixelsFromBuffer(px);
        return out;
    }
}
