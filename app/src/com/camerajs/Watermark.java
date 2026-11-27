package com.camerajs;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;

import java.util.Calendar;
import java.util.Locale;

/**
 * The stamp on photos (and videos): date, time and/or the user's words, in
 * one of the photosJS faces, sized as a share of the photo's short side so it
 * reads alike on any photo. Drawn the same way on the photo, on the video
 * (as a picture the GL thread lays over every frame) and in the viewfinder.
 */
final class Watermark {
    private Watermark() {}

    static final String[] SHOWS = {"date · time", "date", "time", "words", "date · words", "words · date · time"};
    static final int[] FONTS = {Heading.BLOCKS, Heading.PLAIN, Heading.ALAGARD, Heading.CAPS, Heading.THIN};
    static final int[] SIZES = {2, 3, 4, 5, 6};
    static final String[] PLACES = {"low right", "low left", "low middle", "top right", "top left"};
    static final int[] ALPHAS = {40, 60, 80, 100};
    static final String[] COLOURS = {"cream", "lamp", "white", "black"};
    static final String[] DATES = {"27.11.2026", "27 nov 2026", "2026-11-27"};
    static final String[] TIMES = {"24 h", "12 h"};
    private static final String[] MONTHS = {"jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep",
            "oct", "nov", "dec"};

    static boolean on(Context c) {
        return L.getInt(c, "wm", 1) == 1;
    }

    static int pick(Context c, String key, int def, int count) {
        return Math.max(0, Math.min(count - 1, L.getInt(c, key, def)));
    }

    static String date(Context c, Calendar t) {
        int d = t.get(Calendar.DAY_OF_MONTH), m = t.get(Calendar.MONTH), y = t.get(Calendar.YEAR);
        switch (pick(c, "wmDate", 0, DATES.length)) {
            case 1: return d + " " + MONTHS[m] + " " + y;
            case 2: return String.format(Locale.ROOT, "%04d-%02d-%02d", y, m + 1, d);
            default: return String.format(Locale.ROOT, "%02d.%02d.%04d", d, m + 1, y);
        }
    }

    static String time(Context c, Calendar t) {
        int hh = t.get(Calendar.HOUR_OF_DAY), mm = t.get(Calendar.MINUTE);
        if (pick(c, "wmTime", 0, TIMES.length) == 1) {
            int h12 = hh % 12 == 0 ? 12 : hh % 12;
            return String.format(Locale.ROOT, "%d:%02d %s", h12, mm, hh < 12 ? "am" : "pm");
        }
        return String.format(Locale.ROOT, "%02d:%02d", hh, mm);
    }

    static String words(Context c) {
        return L.getString(c, "wmWords", "").trim();
    }

    /** what the stamp says at this moment */
    static String text(Context c, long when) {
        Calendar t = Calendar.getInstance();
        t.setTimeInMillis(when);
        String d = date(c, t), tm = time(c, t), w = words(c);
        String s;
        switch (pick(c, "wmShow", 0, SHOWS.length)) {
            case 1: s = d; break;
            case 2: s = tm; break;
            case 3: s = w; break;
            case 4: s = join(d, w); break;
            case 5: s = join(join(w, d), tm); break;
            default: s = d + " " + tm;
        }
        return s.trim();
    }

    private static String join(String a, String b) {
        if (a.isEmpty()) return b;
        if (b.isEmpty()) return a;
        return a + "  " + b;
    }

    static int colour(Context c, Theme t) {
        switch (pick(c, "wmColour", 0, COLOURS.length)) {
            case 1: return t.accent;
            case 2: return 0xFFFFFFFF;
            case 3: return 0xFF000000;
            default: return t.text;
        }
    }

    static float alpha(Context c) {
        return ALPHAS[pick(c, "wmAlpha", 2, ALPHAS.length)] / 100f;
    }

    /** the letters' height on a picture with this short side */
    static float letterHeight(Context c, float shortSide) {
        return shortSide * SIZES[pick(c, "wmSize", 1, SIZES.length)] / 100f;
    }

    /** a paint set up for the face at this letter height; blocks are drawn by BlockFont */
    private static Paint paint(Context c, int face, float lh) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        switch (face) {
            case Heading.ALAGARD:
                p.setTypeface(Heading.alagard(c));
                p.setTextSize(lh / 0.62f);
                break;
            case Heading.CAPS:
                p.setTypeface(L.fontBold(c));
                p.setTextSize(lh / 0.7f);
                p.setLetterSpacing(0.14f);
                break;
            case Heading.PLAIN:
                p.setTypeface(L.font(c));
                p.setTextSize(lh / 0.72f);
                break;
            default:
                p.setTypeface(Typeface.DEFAULT);
        }
        return p;
    }

    private static String shaped(String s, int face) {
        return Heading.text(s, face);
    }

    private static float width(String t, int face, Paint p, float lh) {
        if (Heading.blocks(face)) return BlockFont.width(t, lh / 5f);
        return p.measureText(t);
    }

    /** the words drawn with their left edge at x and their middle at cy, in this colour */
    private static void words(Canvas cv, String t, int face, Paint p, float lh, float x, float cy) {
        if (Heading.blocks(face)) {
            BlockFont.draw(cv, t, x, cy, lh / 5f, p);
        } else {
            cv.drawText(t, x, cy + lh / 2f, p);
        }
    }

    /**
     * The stamp on a picture placed at (left, top, w x h) on the canvas. A soft
     * dark shade under the letters, then the letters, both at the stamp's opacity.
     */
    static void draw(Context c, Canvas cv, float left, float top, float w, float h, long when, Theme theme) {
        String s = text(c, when);
        if (s.isEmpty()) return;
        int face = FONTS[pick(c, "wmFont", 0, FONTS.length)];
        String t = shaped(s, face);
        float lh = Math.max(4f, letterHeight(c, Math.min(w, h)));
        Paint p = paint(c, face, lh);
        float tw = width(t, face, p, lh);
        float margin = Math.min(w, h) * 0.04f;
        int place = pick(c, "wmPlace", 0, PLACES.length);
        float x, cy;
        boolean low = place <= 2;
        cy = low ? top + h - margin - lh / 2f : top + margin + lh / 2f;
        if (place == 1 || place == 4) x = left + margin;
        else if (place == 2) x = left + (w - tw) / 2f;
        else x = left + w - margin - tw;
        stamp(c, cv, t, face, p, lh, x, cy, tw, theme, alpha(c));
    }

    private static void stamp(Context c, Canvas cv, String t, int face, Paint p, float lh, float x, float cy,
                              float tw, Theme theme, float alpha) {
        int colour = colour(c, theme);
        float pad = lh * 0.6f;
        RectF bounds = new RectF(x - pad, cy - lh / 2f - pad, x + tw + pad, cy + lh / 2f + pad);
        int layer = cv.saveLayerAlpha(bounds, Math.round(255 * alpha));
        boolean dark = (colour & 0xFFFFFF) == 0;
        Paint shade = new Paint(p);
        shade.setColor(dark ? 0x40FFFFFF : 0x48000000);
        shade.setMaskFilter(new BlurMaskFilter(Math.max(1f, lh * 0.14f), BlurMaskFilter.Blur.NORMAL));
        words(cv, t, face, shade, lh, x, cy + lh * 0.05f);
        p.setColor(colour);
        words(cv, t, face, p, lh, x, cy);
        cv.restoreToCount(layer);
    }

    /**
     * The stamp for a video of this (upright) size, as a picture of its own and
     * where it goes (0..1 of the frame, y down). Null when there is nothing to say.
     */
    static Bitmap forVideo(Context c, int w, int h, long when, Theme theme, RectF where) {
        String s = text(c, when);
        if (s.isEmpty()) return null;
        int face = FONTS[pick(c, "wmFont", 0, FONTS.length)];
        String t = shaped(s, face);
        float lh = Math.max(4f, letterHeight(c, Math.min(w, h)));
        Paint p = paint(c, face, lh);
        float tw = width(t, face, p, lh);
        float pad = lh * 0.6f;
        int bw = Math.max(2, Math.round(tw + 2 * pad)), bh = Math.max(2, Math.round(lh + 2 * pad));
        Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        stamp(c, cv, t, face, p, lh, pad, bh / 2f, tw, theme, 1f);
        float margin = Math.min(w, h) * 0.04f;
        int place = pick(c, "wmPlace", 0, PLACES.length);
        boolean low = place <= 2;
        float x = place == 1 || place == 4 ? margin - pad : place == 2 ? (w - bw) / 2f : w - margin - tw - pad;
        float y = low ? h - margin - lh - pad : margin - pad;
        where.set(x / w, y / h, (x + bw) / w, (y + bh) / h);
        return b;
    }
}
