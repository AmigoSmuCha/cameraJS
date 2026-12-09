package com.camerajs;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.OverScroller;

import java.util.ArrayList;
import java.util.List;

/**
 * Settings › y2k › sticker manager: every imported sticker under a header for
 * each y2k look it belongs to (one sticker can sit under two), then the
 * unsorted ones. A tap on a sticker opens a panel: its looks as pills to put
 * it in or take it out of each, "in use" / "left out" (left out = never on a
 * photo, but kept), and delete. The first line imports a zip.
 */
final class StickerManager extends View {
    private final CameraActivity a;
    private final float dp;
    private final int slop;
    private final TextPaint head = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint small = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final OverScroller scroller;
    private VelocityTracker vt;
    private Theme t;
    private float textScale = 1f, scroll, contentH, downX, downY, downScroll;
    private boolean moved, importDown;
    private int heading;

    // what is laid out: headers and cells, in content coordinates
    private static final class Cell {
        Stickers.One one;
        RectF r;
    }

    private final List<Cell> cells = new ArrayList<>();
    private final List<String> heads = new ArrayList<>();
    private final List<Float> headY = new ArrayList<>();
    private RectF importRow = new RectF();

    // the panel for one sticker, and its pills
    private Stickers.One open;
    private final List<RectF> pills = new ArrayList<>();
    private final List<String> pillWhat = new ArrayList<>();
    private RectF panel = new RectF();
    private int pressedPill = -1;

    StickerManager(CameraActivity act) {
        super(act);
        a = act;
        dp = getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(act).getScaledTouchSlop();
        scroller = new OverScroller(act);
        head.setTypeface(L.font(act));
        text.setTypeface(L.font(act));
        small.setTypeface(L.font(act));
        setLook(L.heading(act), L.textScale(act));
    }

    void setTheme(Theme th) {
        t = th;
        invalidate();
    }

    void setLook(int heading, float s) {
        this.heading = heading;
        textScale = s;
        text.setTextSize(10.5f * dp * s);
        small.setTextSize(8.5f * dp * s);
        relayout();
    }

    /** the list changed (an import, a delete): lay it out again */
    void relayout() {
        cells.clear();
        heads.clear();
        headY.clear();
        float W = getWidth() > 0 ? getWidth() : getResources().getDisplayMetrics().widthPixels;
        float pad = 14 * dp, gap = 8 * dp;
        float y = 6 * dp;
        float rowH = Math.max(46 * dp * textScale, 2 * 7 * dp * textScale + text.getTextSize() * 1.42f
                + small.getTextSize() * 1.5f * 2);
        importRow = new RectF(0, y, W, y + rowH);
        y += rowH;
        int cols = 4;
        float cw = (W - 2 * pad - (cols - 1) * gap) / cols;
        List<Stickers.One> all = Stickers.list(getContext());
        String[] groups = new String[Grade.LOOKS.length + 1];
        System.arraycopy(Grade.LOOKS, 0, groups, 0, Grade.LOOKS.length);
        groups[Grade.LOOKS.length] = "";
        for (String g : groups) {
            List<Stickers.One> mine = new ArrayList<>();
            for (Stickers.One o : all) {
                if (g.isEmpty() ? o.looks.isEmpty() : o.looks.contains(g)) mine.add(o);
            }
            if (g.isEmpty() && mine.isEmpty()) continue;
            int on = 0;
            for (Stickers.One o : mine) if (o.on) on++;
            String title = g.isEmpty() ? "unsorted · " + mine.size() + " (on no photo yet)"
                    : g + " · " + on + (on == mine.size() ? "" : " of " + mine.size());
            heads.add(title);
            y += 34 * dp * textScale;
            headY.add(y);
            y += gap;
            for (int i = 0; i < mine.size(); i++) {
                Cell c = new Cell();
                c.one = mine.get(i);
                float x = pad + (i % cols) * (cw + gap);
                float yy = y + (i / cols) * (cw + gap);
                c.r = new RectF(x, yy, x + cw, yy + cw);
                cells.add(c);
            }
            if (mine.isEmpty()) y += small.getTextSize() * 2f;
            else y += ((mine.size() + cols - 1) / cols) * (cw + gap);
        }
        contentH = y + 16 * dp;
        scroll = Math.max(0, Math.min(scroll, maxScroll()));
        if (open != null && !all.contains(open)) open = null;
        invalidate();
    }

    private float maxScroll() {
        // with the panel open, the last row can still come up above it
        return Math.max(0, contentH + (open != null ? panel.height() : 0) - getHeight());
    }

    /** the back key: the panel first */
    boolean back() {
        if (open == null) return false;
        open = null;
        invalidate();
        return true;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        relayout();
    }

    // ---------------------------------------------------------------- drawing

    @Override
    protected void onDraw(Canvas cv) {
        if (t == null) return;
        cv.drawColor(t.bg);
        if (scroller.computeScrollOffset()) {
            scroll = Math.max(0, Math.min(maxScroll(), scroller.getCurrY()));
            postInvalidateOnAnimation();
        }
        float pad = 14 * dp;
        Context c = getContext();
        // the import line
        float iy = importRow.top - scroll;
        float l1 = iy + 7 * dp * textScale + text.getTextSize();
        text.setColor(t.text);
        Heading.text(cv, "import stickers", pad, l1, text);
        text.setColor(importDown ? t.accent : t.s2);
        String go = "choose a zip ›";
        Heading.text(cv, go, getWidth() - pad - Heading.measure(go, text), l1, text);
        small.setColor(t.s1);
        String note = a.stickerNote;
        if (note == null || note.isEmpty()) {
            int n = Stickers.total(c), off = Stickers.off(c);
            note = n == 0 ? "none yet: a zip of images, its stickers.txt says which look each belongs to"
                    : n + " stickers" + (off > 0 ? ", " + off + " left out" : "") + ": tap one to change where it goes";
        }
        List<String> nl = Heading.wrap(note, small, getWidth() - 2 * pad, 2);
        for (int k = 0; k < nl.size(); k++) Heading.text(cv, nl.get(k), pad, l1 + small.getTextSize() * 1.5f * (k + 1), small);
        fill.setColor(t.hair);
        cv.drawRect(pad, importRow.bottom - scroll - 1, getWidth() - pad, importRow.bottom - scroll, fill);
        // the headers
        for (int i = 0; i < heads.size(); i++) {
            float y = headY.get(i) - scroll;
            if (y < -40 * dp || y > getHeight() + 40 * dp) continue;
            Heading.style(head, c, heading, 9 * dp * textScale);
            head.setColor(t.s2);
            Heading.draw(cv, heads.get(i), heading, pad, y - 34 * dp * textScale * 0.28f - head.getTextSize() * 0.36f, head);
            cv.drawRect(pad, y - 1, getWidth() - pad, y, fill);
        }
        // the stickers
        for (Cell cell : cells) {
            RectF r = new RectF(cell.r);
            r.offset(0, -scroll);
            if (r.bottom < 0 || r.top > getHeight()) continue;
            drawSticker(cv, cell.one, r, cell.one == open);
        }
        if (open != null) drawPanel(cv);
    }

    private void drawSticker(Canvas cv, Stickers.One o, RectF r, boolean chosen) {
        fill.setColor(t.plate);
        cv.drawRoundRect(r, 8 * dp, 8 * dp, fill);
        Bitmap b = Stickers.thumb(getContext(), o, Math.round(r.width()));
        if (b != null) {
            float in = 5 * dp;
            float s = Math.min((r.width() - 2 * in) / b.getWidth(), (r.height() - 2 * in) / b.getHeight());
            float w = b.getWidth() * s, h = b.getHeight() * s;
            RectF d = new RectF(r.centerX() - w / 2, r.centerY() - h / 2, r.centerX() + w / 2, r.centerY() + h / 2);
            bmp.setAlpha(o.on ? 255 : 70);
            cv.drawBitmap(b, null, d, bmp);
        }
        if (!o.on) {
            // left out: a slash across it
            fill.setColor(t.s2);
            fill.setStrokeWidth(1.5f * dp);
            cv.drawLine(r.left + 6 * dp, r.bottom - 6 * dp, r.right - 6 * dp, r.top + 6 * dp, fill);
        }
        if (chosen) {
            fill.setStyle(Paint.Style.STROKE);
            fill.setStrokeWidth(1.5f * dp);
            fill.setColor(t.accent);
            cv.drawRoundRect(r, 8 * dp, 8 * dp, fill);
            fill.setStyle(Paint.Style.FILL);
        }
    }

    private void drawPanel(Canvas cv) {
        float pad = 14 * dp, W = getWidth();
        float ph = 8 * dp;
        float pillH = text.getTextSize() * 2.1f;
        // lay the pills out: the looks, then in use / left out, then delete
        pills.clear();
        pillWhat.clear();
        List<String> what = new ArrayList<>();
        for (String l : Grade.LOOKS) what.add(l);
        what.add(open.on ? "in use" : "left out");
        what.add("delete");
        float pic = 84 * dp;
        float x0 = pad + pic + 12 * dp, x = x0, y = 0;
        float right = W - pad;
        List<float[]> place = new ArrayList<>();
        for (String s : what) {
            float w = Heading.measure(s, text) + 2 * 12 * dp;
            if (x + w > right && x > x0) {
                x = x0;
                y += pillH + ph;
            }
            place.add(new float[]{x, y, w});
            x += w + ph;
        }
        float body = Math.max(pic, y + pillH);
        float top = getHeight() - body - 2 * pad - small.getTextSize() * 1.6f;
        panel = new RectF(0, top - pad, W, getHeight());
        fill.setColor(t.bg);
        cv.drawRect(panel, fill);
        fill.setColor(t.hair);
        cv.drawRect(0, panel.top, W, panel.top + Math.max(1, dp / 2), fill);
        small.setColor(t.s1);
        Heading.text(cv, open.name + " · tap a look to put it in or take it out", pad, top, small);
        float by = top + small.getTextSize() * 0.9f;
        drawSticker(cv, open, new RectF(pad, by, pad + pic, by + pic), false);
        for (int i = 0; i < what.size(); i++) {
            float[] p = place.get(i);
            RectF r = new RectF(p[0], by + p[1], p[0] + p[2], by + p[1] + pillH);
            pills.add(r);
            pillWhat.add(what.get(i));
            String s = what.get(i);
            boolean member = i < Grade.LOOKS.length && open.looks.contains(s);
            boolean state = i == Grade.LOOKS.length;
            boolean pressed = i == pressedPill;
            fill.setColor(member ? t.accent : pressed ? Theme.mix(t.plate, t.accent, 0.35f) : t.plate);
            cv.drawRoundRect(r, pillH / 2, pillH / 2, fill);
            fill.setStyle(Paint.Style.STROKE);
            fill.setStrokeWidth(Math.max(1, dp / 2));
            fill.setColor(state && !open.on ? t.s2 : t.hair);
            cv.drawRoundRect(r, pillH / 2, pillH / 2, fill);
            fill.setStyle(Paint.Style.FILL);
            text.setColor(member ? t.bg : s.equals("delete") ? t.s2 : t.text);
            Heading.text(cv, s, r.centerX() - Heading.measure(s, text) / 2, r.centerY() + text.getTextSize() * 0.36f, text);
        }
    }

    // ---------------------------------------------------------------- touch

    private int pillAt(float x, float y) {
        for (int i = 0; i < pills.size(); i++) {
            RectF r = new RectF(pills.get(i));
            r.inset(-3 * dp, -3 * dp);
            if (r.contains(x, y)) return i;
        }
        return -1;
    }

    private Cell cellAt(float x, float y) {
        for (Cell c : cells) if (c.r.contains(x, y + scroll)) return c;
        return null;
    }

    private void tapPill(int i) {
        Context c = getContext();
        if (i < Grade.LOOKS.length) {
            Stickers.toggleLook(c, open, Grade.LOOKS[i]);
        } else if (i == Grade.LOOKS.length) {
            Stickers.toggleOn(c, open);
        } else {
            Stickers.delete(c, open);
            open = null;
        }
        a.stickerNote = "";
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        relayout();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (vt == null) vt = VelocityTracker.obtain();
        vt.addMovement(e);
        boolean inPanel = open != null && panel.contains(e.getX(), e.getY());
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                scroller.forceFinished(true);
                downX = e.getX();
                downY = e.getY();
                downScroll = scroll;
                moved = false;
                pressedPill = inPanel ? pillAt(e.getX(), e.getY()) : -1;
                importDown = !inPanel && importRow.contains(e.getX(), e.getY() + scroll) && e.getX() > getWidth() * 0.5f;
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = e.getX() - downX, dy = e.getY() - downY;
                if (!moved && (Math.abs(dx) > slop || Math.abs(dy) > slop)) {
                    moved = true;
                    pressedPill = -1;
                    importDown = false;
                }
                if (moved && !(open != null && panel.contains(downX, downY))) {
                    scroll = Math.max(0, Math.min(maxScroll(), downScroll - dy));
                }
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP:
                if (!moved) {
                    if (open != null && panel.contains(downX, downY)) {
                        int p = pillAt(e.getX(), e.getY());
                        if (p >= 0 && p == pressedPill) tapPill(p);
                    } else if (importDown) {
                        a.pickStickerZip();
                    } else {
                        Cell c = cellAt(e.getX(), e.getY());
                        open = c == null || c.one == open ? null : c.one;
                    }
                } else if (!(open != null && panel.contains(downX, downY))) {
                    vt.computeCurrentVelocity(1000);
                    scroller.fling(0, Math.round(scroll), 0, Math.round(-vt.getYVelocity()), 0, 0, 0,
                            Math.round(maxScroll()));
                }
                pressedPill = -1;
                importDown = false;
                vt.recycle();
                vt = null;
                invalidate();
                return true;
            case MotionEvent.ACTION_CANCEL:
                pressedPill = -1;
                importDown = false;
                if (vt != null) {
                    vt.recycle();
                    vt = null;
                }
                invalidate();
                return true;
        }
        return true;
    }
}
