package com.camerajs;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.text.TextPaint;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.List;
import java.util.Locale;

/**
 * Everything over the picture, and every touch. The layout never moves:
 *
 *   top line     theme + filter (tap: next, hold: the list) . time / zoom . quick setting
 *                (tap: as set, hold: the quick list)
 *   picture      tap: focus, drag up / down: exposure, sideways: filter,
 *                pinch: zoom
 *   bottom       asterisk (tap: front / back, hold: photo / video) . shutter .
 *                the last shot (tap: photosJS)
 *
 * Photos show the 4:3 picture between a thin top band and the bottom panel;
 * videos (and 16:9 photos) fill the screen, with the same things in the same
 * places over soft shades. Holding opens a straight list of pills; slide to
 * one and let go, or let go where you started and tap one.
 */
final class Hud extends View {
    private static final int NONE = 0, LEFT = 1, RIGHT = 2, AST = 3, SHUTTER = 4, THUMB = 5, IMAGE = 6;
    // the top left's list is the themes with their filters (M_FILTER)
    static final int M_QUICK = 2, M_MODE = 3, M_FILTER = 4;
    private static final long HOLD = 320, DWELL = 420;

    private final CameraActivity a;
    private final float dp;
    private final int slop;
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint big = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint pill = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();
    private final ScaleGestureDetector pinch;

    // the theme on screen, fading from one to the next
    private Theme from, to;
    private long themeAt = -1;
    private int lastGround;
    private float textScale = 1f;

    // layout: the 4:3 picture, the full screen, the one showing now
    private final RectF photo = new RectF(), full = new RectF(), image = new RectF();
    private float topY, botY, astX, shutX, thumbX;
    // the phone's status bar above everything (its height), and the bottom controls' sizes
    private float insetTop, insetBottom;
    private float shutR, thumbHalf, astHalf;
    private boolean fullFrame;
    private LinearGradient shadeTop, shadeBottom;
    private int shadeFor;

    // live things
    private boolean curtainDown = true;
    private float curtainFrom = 1f;
    private long curtainAt = -1;
    private long flashAt = -1;
    private float focusX = -1, focusY;
    private long focusAt = -1, evAt = -1;
    private float evPos;
    private long filterAt = -1;
    private String zoomLabel;
    private long zoomAt = -1;
    private float tilt;
    private boolean tiltOk;
    private Bitmap thumb;

    // touch
    private int zone = NONE, gesture;
    private float downX, downY, lastY, evStart;
    private boolean pinching, pressed;
    private Menu menu;
    private boolean swallow;

    Hud(CameraActivity act) {
        super(act);
        a = act;
        dp = getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(act).getScaledTouchSlop();
        from = to = Theme.get(act);
        text.setTypeface(L.font(act));
        pill.setTypeface(L.font(act));
        big.setTypeface(L.fontBold(act));
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.SQUARE);
        pinch = new ScaleGestureDetector(act, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector d) {
                if (zone != IMAGE || menu != null) return false;
                pinching = true;
                gesture = 3;
                return true;
            }

            @Override
            public boolean onScale(ScaleGestureDetector d) {
                float z = a.zoomBy(d.getScaleFactor());
                showZoom(z);
                return true;
            }
        });
        pinch.setQuickScaleEnabled(false);
        setTextScale(L.textScale(act));
    }

    // ---------------------------------------------------------------- from the activity

    void setTheme(Theme t, boolean fade) {
        from = fade ? shown(SystemClock.uptimeMillis()) : t;
        to = t;
        themeAt = fade ? SystemClock.uptimeMillis() : -1;
        invalidate();
    }

    void setTextScale(float s) {
        textScale = s;
        text.setTextSize(11 * dp * s);
        pill.setTextSize(10.5f * dp * s);
        big.setTextSize(15 * dp * s);
        invalidate();
    }

    /** the status bar's and the navigation's heights: the layout keeps clear of them */
    void setInsets(float top, float bottom) {
        if (top == insetTop && bottom == insetBottom) return;
        insetTop = top;
        insetBottom = bottom;
        place();
    }

    /** the picture fills the screen (videos, 16:9 photos) */
    void setFull(boolean f) {
        if (f == fullFrame && image.width() > 0) return;
        fullFrame = f;
        place();
    }

    /** covers the picture (it is about to change) */
    void drop() {
        curtainFrom = curtain(SystemClock.uptimeMillis());
        curtainDown = true;
        curtainAt = SystemClock.uptimeMillis();
        invalidate();
    }

    /** uncovers it (the first frame is there) */
    void lift() {
        if (!curtainDown) return;
        curtainFrom = curtain(SystemClock.uptimeMillis());
        curtainDown = false;
        curtainAt = SystemClock.uptimeMillis();
        invalidate();
    }

    /** the shutter: the picture dims for a moment */
    void flash() {
        flashAt = SystemClock.uptimeMillis();
        invalidate();
    }

    void showFilter() {
        filterAt = SystemClock.uptimeMillis();
        invalidate();
    }

    void showZoom(float z) {
        zoomLabel = String.format(Locale.ROOT, "%.1f×", z);
        zoomAt = SystemClock.uptimeMillis();
        invalidate();
    }

    void setThumb(Bitmap b) {
        thumb = b;
        invalidate();
    }

    /** the phone's tilt from level, degrees (ok = near enough to upright or sideways to tell) */
    void setTilt(float deg, boolean ok) {
        if (Math.abs(deg - tilt) < 0.4f && ok == tiltOk) return;
        tilt = deg;
        tiltOk = ok;
        int g = a.grid();
        if (g == 2 || g == 3) invalidate();
    }

    /** the last shot's place on screen (photosJS grows the photo from there) */
    Rect thumbRect() {
        int[] loc = new int[2];
        getLocationOnScreen(loc);
        float s = thumbHalf;
        return new Rect(Math.round(loc[0] + thumbX - s), Math.round(loc[1] + botY - s),
                Math.round(loc[0] + thumbX + s), Math.round(loc[1] + botY + s));
    }

    /** the last shot's corner radius (photosJS lands the photo back into it) */
    float thumbRadius() {
        return thumbHalf * 0.4f;
    }

    RectF image() {
        return image;
    }

    boolean menuOpen() {
        return menu != null;
    }

    void closeMenu() {
        menu = null;
        removeCallbacks(dwell);
        invalidate();
    }

    void resetFocus() {
        focusX = -1;
        focusAt = -1;
        evAt = -1;
        evPos = 0;
        invalidate();
    }

    // ---------------------------------------------------------------- layout

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        place();
    }

    private void place() {
        float W = getWidth(), H = getHeight();
        if (W <= 0 || H <= 0) return;
        float ph = W * 4f / 3f;
        // below the status bar: the top line, then the picture, the rest is the bottom panel
        float rest = Math.max(0, H - insetTop - insetBottom - ph);
        // the panel keeps at least 64 dp for the bigger buttons (the user, 2026-11-28);
        // the top line gives way down to 18 dp
        float band = Math.max(22 * dp, rest * 0.25f);
        if (rest - band < 64 * dp) band = Math.max(18 * dp, rest - 64 * dp);
        band = Math.round(band);
        float top = insetTop + band;
        photo.set(0, top, W, top + ph);
        topY = insetTop + band / 2f;
        float panel = H - insetBottom - photo.bottom;
        botY = photo.bottom + panel / 2f;
        if (panel < 48 * dp) {
            botY = H - insetBottom - 34 * dp;
            panel = 68 * dp;
        }
        // as large as asked (2026-11-28: last shot +50 %, shutter and asterisk +20 %),
        // as far as the panel lets them be
        shutR = Math.max(18 * dp, Math.min(26.4f * dp, panel / 2f - 3 * dp));
        thumbHalf = Math.max(15 * dp, Math.min(30 * dp, panel / 2f - 2 * dp));
        astHalf = Math.max(13 * dp, Math.min(20.4f * dp, panel / 2f - 4 * dp));
        float fh = W * 16f / 9f;
        full.set(0, (H - fh) / 2f, W, (H + fh) / 2f);
        if (full.top < 0) full.set((W - H * 9f / 16f) / 2f, 0, (W + H * 9f / 16f) / 2f, H);
        image.set(fullFrame ? full : photo);
        astX = W / 6f;
        shutX = W / 2f;
        thumbX = W * 5f / 6f;
        shadeTop = null;
        a.onImageRect(image);
        invalidate();
    }

    // ---------------------------------------------------------------- drawing

    private Theme shown(long now) {
        if (themeAt < 0) return to;
        float u = (now - themeAt) / (float) Math.max(1, Motion.ms(320));
        if (u >= 1f) {
            themeAt = -1;
            return to;
        }
        return from.toward(to, Motion.fade(u));
    }

    private float curtain(long now) {
        if (curtainAt < 0) return curtainDown ? 1f : 0f;
        float u = (now - curtainAt) / (float) Math.max(1, curtainDown ? 110 : Motion.ms(260));
        if (u >= 1f) return curtainDown ? 1f : 0f;
        float e = Spring.out(u);
        return curtainDown ? curtainFrom + (1f - curtainFrom) * e : curtainFrom * (1f - e);
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        boolean again = false;
        Theme t = shown(now);
        if (themeAt >= 0) again = true;
        if (t.bg != lastGround) {
            lastGround = t.bg;
            a.onGround(t.bg);
        }
        float W = getWidth(), H = getHeight();

        // the ground around the picture, or soft shades over it
        if (!fullFrame) {
            fill.setShader(null);
            fill.setColor(t.bg);
            c.drawRect(0, 0, W, photo.top, fill);
            c.drawRect(0, photo.bottom, W, H, fill);
        } else {
            if (shadeTop == null || shadeFor != t.bg) {
                shadeFor = t.bg;
                shadeTop = new LinearGradient(0, 0, 0, photo.top + 48 * dp,
                        Theme.alpha(t.bg, 0.62f), Theme.alpha(t.bg, 0f), Shader.TileMode.CLAMP);
                shadeBottom = new LinearGradient(0, photo.bottom - 40 * dp, 0, H,
                        Theme.alpha(t.bg, 0f), Theme.alpha(t.bg, 0.6f), Shader.TileMode.CLAMP);
            }
            fill.setColor(0xFFFFFFFF);
            fill.setShader(shadeTop);
            c.drawRect(0, 0, W, photo.top + 48 * dp, fill);
            fill.setShader(shadeBottom);
            c.drawRect(0, photo.bottom - 40 * dp, W, H, fill);
            fill.setShader(null);
        }

        // the curtain while the camera changes
        float cu = curtain(now);
        if (curtainAt >= 0 && cu != (curtainDown ? 1f : 0f)) again = true;
        if (cu > 0f) {
            fill.setColor(Theme.alpha(t.bg, cu));
            c.drawRect(image, fill);
        }

        drawGrid(c, t);
        again |= drawFocus(c, t, now);
        if (a.wmInView()) {
            Watermark.draw(getContext(), c, image.left, image.top, image.width(), image.height(),
                    System.currentTimeMillis(), t);
        }

        // the countdown: the picture dims, the seconds stand in a corner
        int cd = a.countdown();
        if (cd > 0) {
            fill.setColor(Theme.alpha(t.bg, 0.34f));
            c.drawRect(image, fill);
            String s = String.valueOf(cd);
            float block = 11 * dp;
            fill.setColor(t.accent);
            float wdt = BlockFont.width(s, block);
            BlockFont.draw(c, s, photo.right - 13 * dp - wdt, photo.top + 37 * dp + 2.5f * block, block, fill);
        }

        // the shutter's soft dim
        if (flashAt >= 0) {
            float u = (now - flashAt) / 240f;
            if (u >= 1f) {
                flashAt = -1;
            } else {
                fill.setColor(Theme.alpha(t.bg, 0.55f * (1f - Spring.out(u))));
                c.drawRect(image, fill);
                again = true;
            }
        }

        again |= drawTopLine(c, t, now);
        again |= drawFilterLabel(c, t, now);
        drawBottom(c, t, cd);

        String msg = a.message();
        if (msg != null) {
            text.setColor(t.s1);
            List<String> lines = Heading.wrap(msg, text, W - 48 * dp, 4);
            float lh = text.getTextSize() * 1.5f;
            float y0 = photo.centerY() - lines.size() * lh / 2f + text.getTextSize() * 0.36f;
            for (int i = 0; i < lines.size(); i++) {
                String l = lines.get(i);
                Heading.text(c, l, (W - Heading.measure(l, text)) / 2f, y0 + i * lh, text);
            }
        }

        if (menu != null) again |= drawMenu(c, t, now);
        if (again) postInvalidateOnAnimation();
    }

    private void drawGrid(Canvas c, Theme t) {
        int g = a.grid();
        if (g == 1 || g == 3) {
            line.setColor(Theme.alpha(t.text, 0.16f));
            line.setStrokeWidth(1);
            RectF b = fullFrame ? full : photo;
            for (int i = 1; i <= 2; i++) {
                float x = Math.round(b.left + b.width() * i / 3f) + 0.5f;
                float y = Math.round(b.top + b.height() * i / 3f) + 0.5f;
                c.drawLine(x, b.top, x, b.bottom, line);
                c.drawLine(b.left, y, b.right, y, line);
            }
        }
        if ((g == 2 || g == 3) && tiltOk) {
            boolean level = Math.abs(tilt) < 1f;
            line.setColor(level ? t.text : Theme.alpha(t.text, 0.42f));
            line.setStrokeWidth(Math.max(2, dp));
            float cx = photo.centerX(), cy = photo.centerY(), half = 20 * dp;
            c.save();
            c.rotate(-tilt, cx, cy);
            c.drawLine(cx - half, cy, cx + half, cy, line);
            c.restore();
        }
    }

    private boolean drawFocus(Canvas c, Theme t, long now) {
        boolean ev = gesture == 1 || (evAt >= 0 && now - evAt < 1600);
        boolean shown = focusAt >= 0 && now - focusAt < 2600;
        if (!shown && !ev) {
            focusAt = -1;
            return false;
        }
        float fx = focusX >= 0 ? focusX : image.centerX(), fy = focusX >= 0 ? focusY : photo.centerY();
        float fade = 1f;
        long since = Math.max(focusAt >= 0 ? now - focusAt : 0, 0);
        if (!ev && since > 2200) fade = 1f - (since - 2200) / 400f;
        if (ev && gesture != 1 && evAt >= 0 && now - evAt > 1200) fade = Math.min(fade, 1f - (now - evAt - 1200) / 400f);
        fade = Math.max(0f, Math.min(1f, fade));
        if (focusX >= 0 && shown) {
            float grow = since < 200 ? 1.18f - 0.18f * Spring.out(since / 200f) : 1f;
            float s = 16 * dp * grow, k = 7 * dp;
            line.setColor(Theme.alpha(t.text, fade));
            line.setStrokeWidth(Math.max(2, dp));
            path.reset();
            path.moveTo(fx - s, fy - s + k); path.lineTo(fx - s, fy - s); path.lineTo(fx - s + k, fy - s);
            path.moveTo(fx + s - k, fy - s); path.lineTo(fx + s, fy - s); path.lineTo(fx + s, fy - s + k);
            path.moveTo(fx - s, fy + s - k); path.lineTo(fx - s, fy + s); path.lineTo(fx - s + k, fy + s);
            path.moveTo(fx + s - k, fy + s); path.lineTo(fx + s, fy + s); path.lineTo(fx + s, fy + s - k);
            c.drawPath(path, line);
        }
        if (ev || shown) {
            // the exposure: a short rail beside the point, the knob shows how far
            float x = fx + 23 * dp, half = 19 * dp;
            if (x > getWidth() - 12 * dp) x = fx - 23 * dp;
            line.setColor(Theme.alpha(t.text, 0.35f * fade));
            line.setStrokeWidth(Math.max(2, dp));
            c.drawLine(x, fy - half, x, fy + half, line);
            fill.setColor(Theme.alpha(t.text, fade));
            c.drawCircle(x, fy - evPos * half, 3 * dp, fill);
        }
        return true;
    }

    private boolean drawTopLine(Canvas c, Theme t, long now) {
        boolean again = false;
        float W = getWidth();
        float base = topY + text.getTextSize() * 0.36f;
        float pad = 10 * dp;
        text.setColor(t.s1);
        String left = Heading.fitText(a.filterName(), text, W / 3f - pad);
        Heading.text(c, left, pad, base, text);
        String right = Heading.fitText(a.quickText(), text, W / 3f - pad);
        Heading.text(c, right, W - pad - Heading.measure(right, text), base, text);
        String mid = null;
        int col = t.text;
        if (a.recording()) {
            long s = Math.max(0, (System.currentTimeMillis() - a.recStart()) / 1000);
            mid = String.format(Locale.ROOT, "%02d:%02d", s / 60, s % 60);
            col = t.accent;
            long wait = 1000 - (System.currentTimeMillis() - a.recStart()) % 1000;
            postInvalidateDelayed(Math.max(16, wait));
        } else if (zoomAt >= 0 && (now - zoomAt < 1300 || pinching)) {
            mid = zoomLabel;
            again = true;
        } else {
            zoomAt = -1;
            mid = a.timerText();
        }
        if (mid != null && !mid.isEmpty()) {
            text.setColor(col);
            Heading.text(c, mid, (W - Heading.measure(mid, text)) / 2f, base, text);
        }
        return again;
    }

    private boolean drawFilterLabel(Canvas c, Theme t, long now) {
        if (filterAt < 0) return false;
        long since = now - filterAt;
        if (since > 1500) {
            filterAt = -1;
            return false;
        }
        float alpha = since < 120 ? since / 120f : since > 1100 ? 1f - (since - 1100) / 400f : 1f;
        String name = a.filterName();
        float y = photo.top + photo.height() * 0.17f;
        big.setColor(Theme.alpha(t.text, alpha));
        big.setShadowLayer(6 * dp, 0, dp / 2, Theme.alpha(t.bg, 0.7f * alpha));
        float w = Heading.measure(name, big);
        Heading.text(c, name, (getWidth() - w) / 2f, y, big);
        big.clearShadowLayer();
        int n = Grade.NAMES.length, cur = a.filter();
        float d = 2 * dp, gap = 5 * dp + 2 * d;
        float x0 = getWidth() / 2f - (n - 1) * gap / 2f;
        for (int i = 0; i < n; i++) {
            fill.setColor(i == cur ? Theme.alpha(t.accent, alpha) : Theme.alpha(t.text, 0.4f * alpha));
            c.drawCircle(x0 + i * gap, y + 14 * dp, d, fill);
        }
        return true;
    }

    private void drawBottom(Canvas c, Theme t, int cd) {
        // the asterisk: six plain, bold arms in the lamp colour
        float s = zone == AST && pressed && menu == null ? 0.88f : 1f;
        float arm = astHalf * s, half = astHalf * 0.235f * s;
        fill.setColor(t.accent);
        for (int i = 0; i < 3; i++) {
            c.save();
            c.rotate(i * 60, astX, botY);
            r.set(astX - half, botY - arm, astX + half, botY + arm);
            c.drawRoundRect(r, dp * 0.6f, dp * 0.6f, fill);
            c.restore();
        }

        // the shutter
        boolean down = zone == SHUTTER && pressed;
        line.setStrokeWidth(1.5f * dp);
        line.setColor(cd > 0 ? t.accent : t.text);
        c.drawCircle(shutX, botY, shutR - 0.75f * dp, line);
        float disc = shutR - 5 * dp;
        if (a.recording()) {
            fill.setColor(t.accent);
            float q = disc * 0.47f;
            r.set(shutX - q, botY - q, shutX + q, botY + q);
            c.drawRoundRect(r, 3 * dp, 3 * dp, fill);
        } else {
            fill.setColor(cd > 0 ? t.s2 : a.video() ? t.accent : t.text);
            c.drawCircle(shutX, botY, down ? disc - 2 * dp : disc, fill);
        }

        // the last shot
        float ts = zone == THUMB && pressed ? 0.94f : 1f;
        float q = thumbHalf * ts, rad = thumbHalf * 0.4f * ts;
        r.set(thumbX - q, botY - q, thumbX + q, botY + q);
        if (thumb != null && !thumb.isRecycled()) {
            c.save();
            path.reset();
            path.addRoundRect(r, rad, rad, Path.Direction.CW);
            c.clipPath(path);
            int bw = thumb.getWidth(), bh = thumb.getHeight(), side = Math.min(bw, bh);
            Rect src = new Rect((bw - side) / 2, (bh - side) / 2, (bw + side) / 2, (bh + side) / 2);
            c.drawBitmap(thumb, src, r, bmpPaint);
            c.restore();
        } else {
            fill.setColor(t.plate);
            c.drawRoundRect(r, rad, rad, fill);
        }
        line.setStrokeWidth(1);
        line.setColor(t.hair);
        r.inset(-0.5f, -0.5f);
        c.drawRoundRect(r, rad, rad, line);
    }

    // ---------------------------------------------------------------- the lists

    private final class Menu {
        final int kind;
        String[] items;
        int current = -1;
        int parent = -1;   // in a quick setting's values: which one (items[0] is its name)
        int hover = -1;
        boolean sticky, tracking, visited, armed = true;
        float armY;
        RectF[] rects;
        float colL, colR;
        long at;

        Menu(int kind) {
            this.kind = kind;
        }
    }

    private void openMenu(int kind, boolean sticky) {
        Menu m = new Menu(kind);
        m.at = SystemClock.uptimeMillis();
        m.sticky = sticky;
        m.tracking = !sticky;
        // opened under a resting finger: nothing is chosen until it moves
        m.armed = sticky;
        m.armY = lastY;
        switch (kind) {
            case M_FILTER:
                m.items = Grade.NAMES.clone();
                m.current = a.filter();
                break;
            case M_MODE:
                m.items = new String[]{"photo", "video"};
                m.current = a.video() ? 1 : 0;
                break;
            default:
                m.items = CameraActivity.QUICK.clone();
                m.current = -1;
        }
        menu = m;
        layoutMenu(m);
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        invalidate();
    }

    /** a quick setting's values, its name at the top */
    private void openValues(int item) {
        String[] vals = a.quickValues(item);
        if (vals == null) return;
        Menu m = new Menu(M_QUICK);
        m.at = SystemClock.uptimeMillis();
        m.parent = item;
        m.items = new String[vals.length + 1];
        m.items[0] = CameraActivity.QUICK[item];
        System.arraycopy(vals, 0, m.items, 1, vals.length);
        m.current = a.quickValue(item) + 1;
        m.tracking = menu != null && menu.tracking;
        m.sticky = !m.tracking;
        // the finger is somewhere over the new list: wait for it to move
        m.armed = false;
        m.armY = lastY;
        menu = m;
        layoutMenu(m);
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        invalidate();
    }

    private float pillH() {
        return Math.max(22 * dp, pill.getTextSize() * 2.1f);
    }

    private void layoutMenu(Menu m) {
        float h = pillH(), step = h + 6 * dp, padX = 9 * dp, dotW = 4 * dp + 5 * dp;
        float W = getWidth();
        m.rects = new RectF[m.items.length];
        float maxR = 0, minL = W;
        for (int i = 0; i < m.items.length; i++) {
            float w = padX * 2 + Heading.measure(m.items[i], pill) + (i == m.current ? dotW : 0);
            RectF b;
            if (m.kind == M_QUICK) {
                float top = photo.top + 8 * dp + i * step;
                b = new RectF(W - 10 * dp - w, top, W - 10 * dp, top + h);
            } else if (m.kind == M_MODE) {
                float bottom = photo.bottom - 8 * dp - i * step;
                b = new RectF(17 * dp, bottom - h, 17 * dp + w, bottom);
            } else {
                float top = photo.top + 8 * dp + i * step;
                b = new RectF(10 * dp, top, 10 * dp + w, top + h);
            }
            m.rects[i] = b;
            maxR = Math.max(maxR, b.right);
            minL = Math.min(minL, b.left);
        }
        if (m.kind == M_QUICK) {
            m.colL = minL - 28 * dp;
            m.colR = W;
        } else {
            m.colL = 0;
            m.colR = maxR + 28 * dp;
        }
    }

    private int hit(Menu m, float x, float y) {
        if (x < m.colL || x > m.colR) return -1;
        float gap = 3 * dp;
        for (int i = 0; i < m.rects.length; i++) {
            RectF b = m.rects[i];
            if (y >= b.top - gap && y <= b.bottom + gap) return i;
        }
        return -1;
    }

    private final Runnable dwell = new Runnable() {
        @Override
        public void run() {
            Menu m = menu;
            if (m == null || m.kind != M_QUICK || m.parent >= 0 || m.hover < 0) return;
            if (a.quickValues(m.hover) != null) openValues(m.hover);
        }
    };

    private void hover(Menu m, int i) {
        if (i == m.hover) return;
        m.hover = i;
        removeCallbacks(dwell);
        if (i >= 0) {
            m.visited = true;
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            if (m.kind == M_QUICK && m.parent < 0 && a.quickValues(i) != null) postDelayed(dwell, DWELL);
        }
        invalidate();
    }

    /** let go on item i */
    private void choose(Menu m, int i) {
        removeCallbacks(dwell);
        switch (m.kind) {
            case M_FILTER:
                menu = null;
                a.chooseFilter(i);
                break;
            case M_MODE:
                menu = null;
                a.chooseMode(i == 1);
                break;
            default:
                if (m.parent >= 0) {
                    if (i == 0) {
                        // its name: back to the list
                        openMenu(M_QUICK, true);
                        if (menu != null) menu.hover = -1;
                        return;
                    }
                    menu = null;
                    a.chooseQuick(m.parent, i - 1);
                } else if (a.quickValues(i) != null) {
                    openValues(i);
                    if (menu != null) {
                        menu.tracking = false;
                        menu.sticky = true;
                    }
                    return;
                } else {
                    menu = null;
                    a.chooseQuick(i, 0);
                }
        }
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        invalidate();
    }

    private boolean drawMenu(Canvas c, Theme t, long now) {
        Menu m = menu;
        float u = Math.min(1f, (now - m.at) / (float) Math.max(1, Motion.ms(150)));
        float e = Motion.fade(u);
        fill.setColor(Theme.alpha(0xFF141414, 0.5f * e));
        c.drawRect(0, 0, getWidth(), getHeight(), fill);
        float h = pillH(), rad = h / 2f, padX = 9 * dp;
        for (int i = 0; i < m.items.length; i++) {
            RectF b = new RectF(m.rects[i]);
            // each pill slides in a little from where the finger started
            float slide = (1f - e) * 8 * dp * (m.kind == M_MODE ? 1 : -1);
            b.offset(0, slide);
            boolean over = i == m.hover;
            boolean head = m.parent >= 0 && i == 0;
            int alpha = Math.round(255 * e);
            if (over) {
                fill.setColor(t.accent);
                fill.setAlpha(alpha);
                c.drawRoundRect(b, rad, rad, fill);
            } else {
                fill.setColor(t.plate);
                fill.setAlpha(alpha);
                c.drawRoundRect(b, rad, rad, fill);
                line.setStrokeWidth(1);
                line.setColor(head ? t.accent : t.hair);
                line.setAlpha(alpha);
                RectF o = new RectF(b);
                o.inset(0.5f, 0.5f);
                c.drawRoundRect(o, rad, rad, line);
                line.setAlpha(255);
            }
            float x = b.left + padX;
            if (i == m.current) {
                fill.setColor(over ? t.bg : t.accent);
                fill.setAlpha(alpha);
                c.drawCircle(x + 2 * dp, b.centerY(), 2 * dp, fill);
                x += 9 * dp;
            }
            fill.setAlpha(255);
            pill.setColor(over ? t.bg : head ? t.accent : t.text);
            pill.setAlpha(alpha);
            Heading.text(c, m.items[i], x, b.centerY() + pill.getTextSize() * 0.36f, pill);
            pill.setAlpha(255);
        }
        return u < 1f;
    }

    // ---------------------------------------------------------------- touch

    private int zoneAt(float x, float y) {
        float W = getWidth();
        float reach = Math.max(48 * dp, photo.top + 20 * dp);
        if (y < reach) {
            if (x < W / 3f) return LEFT;
            if (x > W * 2f / 3f) return RIGHT;
        }
        if (dist(x, y, shutX, botY) < 46 * dp) return SHUTTER;
        if (dist(x, y, astX, botY) < 40 * dp) return AST;
        if (Math.abs(x - thumbX) < 38 * dp && Math.abs(y - botY) < 38 * dp) return THUMB;
        if (image.contains(x, y) && y < photo.bottom) return IMAGE;
        return NONE;
    }

    private static float dist(float x, float y, float cx, float cy) {
        return (float) Math.hypot(x - cx, y - cy);
    }

    private final Runnable hold = new Runnable() {
        @Override
        public void run() {
            if (!pressed) return;
            // the top left holds the themes with their filters (and no filter)
            int kind = zone == LEFT ? M_FILTER : zone == RIGHT ? M_QUICK : zone == AST ? M_MODE : 0;
            if (kind == 0) return;
            pressed = false;
            openMenu(kind, false);
        }
    };

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (zone == IMAGE || e.getActionMasked() == MotionEvent.ACTION_DOWN) pinch.onTouchEvent(e);
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = x;
                downY = y;
                lastY = y;
                gesture = 0;
                pinching = false;
                swallow = false;
                if (a.onAnyTouch()) {
                    swallow = true;
                    return true;
                }
                if (menu != null) {
                    int i = hit(menu, x, y);
                    if (i >= 0) {
                        menu.tracking = true;
                        menu.armed = true;
                        hover(menu, i);
                    } else {
                        closeMenu();
                        swallow = true;
                    }
                    zone = NONE;
                    return true;
                }
                zone = zoneAt(x, y);
                pressed = true;
                if (zone == LEFT || zone == RIGHT || zone == AST) postDelayed(hold, HOLD);
                if (zone == IMAGE) evStart = evPos;
                invalidate();
                return true;

            case MotionEvent.ACTION_POINTER_DOWN:
                removeCallbacks(hold);
                return true;

            case MotionEvent.ACTION_MOVE: {
                if (swallow) return true;
                lastY = y;
                float dx = x - downX, dy = y - downY;
                if (menu != null && menu.tracking) {
                    if (!menu.armed && Math.abs(y - menu.armY) > slop) menu.armed = true;
                    if (menu.armed) hover(menu, hit(menu, x, y));
                    return true;
                }
                if (pressed && (Math.abs(dx) > slop || Math.abs(dy) > slop) && zone != IMAGE) {
                    // a press that wanders is no tap and no hold
                    removeCallbacks(hold);
                    if (zone == SHUTTER || zone == THUMB || zone == AST) {
                        if (dist(x, y, zone == SHUTTER ? shutX : zone == AST ? astX : thumbX, botY) > 50 * dp) pressed = false;
                    } else {
                        pressed = false;
                    }
                    invalidate();
                }
                if (zone == IMAGE && !pinching) {
                    if (gesture == 0) {
                        if (Math.abs(dx) > slop * 2 && Math.abs(dx) > Math.abs(dy) * 1.3f) gesture = 2;
                        else if (Math.abs(dy) > slop && Math.abs(dy) > Math.abs(dx)) gesture = 1;
                    }
                    if (gesture == 1) {
                        evPos = Math.max(-1f, Math.min(1f, evStart - dy / (photo.height() * 0.45f)));
                        evAt = SystemClock.uptimeMillis();
                        a.setEvPos(evPos);
                        invalidate();
                    }
                }
                return true;
            }

            case MotionEvent.ACTION_UP: {
                removeCallbacks(hold);
                if (swallow) {
                    swallow = false;
                    return true;
                }
                if (menu != null) {
                    Menu m = menu;
                    if (m.tracking) {
                        int i = m.armed ? hit(m, x, y) : -1;
                        if (i >= 0) {
                            choose(m, i);
                        } else if (!m.visited || (!m.armed)) {
                            // let go where it started: the list stays for a tap
                            m.tracking = false;
                            m.sticky = true;
                            m.hover = -1;
                            removeCallbacks(dwell);
                        } else {
                            closeMenu();
                        }
                    }
                    zone = NONE;
                    pressed = false;
                    invalidate();
                    return true;
                }
                boolean tap = pressed;
                pressed = false;
                int z = zone;
                zone = NONE;
                invalidate();
                if (z == IMAGE) {
                    boolean wasPinch = pinching;
                    pinching = false;
                    if (gesture == 0 && !wasPinch) {
                        focusX = x;
                        focusY = y;
                        focusAt = SystemClock.uptimeMillis();
                        evPos = 0;
                        a.setEvPos(0);
                        a.focus((x - image.left) / image.width(), (y - image.top) / image.height());
                    } else if (gesture == 2) {
                        float dx = x - downX;
                        if (Math.abs(dx) > 56 * dp) a.nextFilter(dx < 0 ? 1 : -1);
                    }
                    gesture = 0;
                    return true;
                }
                if (!tap) return true;
                switch (z) {
                    case LEFT:
                        if (a.topLeftOpensList()) openMenu(M_FILTER, true);
                        else a.nextFilter(1);
                        break;
                    case RIGHT:
                        a.quickTap();
                        break;
                    case AST:
                        a.flip();
                        break;
                    case SHUTTER:
                        a.shutter();
                        break;
                    case THUMB:
                        a.openLast(thumbRect());
                        break;
                    default:
                }
                return true;
            }

            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(hold);
                removeCallbacks(dwell);
                pressed = false;
                zone = NONE;
                gesture = 0;
                pinching = false;
                if (menu != null && menu.tracking) closeMenu();
                invalidate();
                return true;
        }
        return true;
    }
}
