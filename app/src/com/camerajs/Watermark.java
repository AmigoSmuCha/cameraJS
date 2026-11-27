package com.camerajs;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * The stamp on photos (and videos): date, time and/or the user's words, in
 * one of the photosJS faces or an old camera's (seven-segment date-back
 * digits, a digicam's dot matrix), sized as a share of the photo's short side
 * so it reads alike on any photo. Drawn the same way on the photo, on the
 * video (as a picture the GL thread lays over every frame) and in the
 * viewfinder.
 *
 * The pieces (date, time, words, and the words inside them) are set apart by
 * a narrow gap of their own, not by the face's space, which is wide in some
 * faces (the user, 2026-11-28).
 */
final class Watermark {
    private Watermark() {}

    static final String[] SHOWS = {"date · time", "date", "time", "words", "date · words", "words · date · time"};
    // the first five are photosJS's faces (Heading), then the old cameras'
    static final String[] FONTS = {"blocks", "plain", "alagard", "spaced caps", "thin blocks", "segments", "dot matrix"};
    private static final int[] FACE = {Heading.BLOCKS, Heading.PLAIN, Heading.ALAGARD, Heading.CAPS, Heading.THIN};
    static final int SEGMENTS = 5, DOTS = 6;
    static final int[] SIZES = {2, 3, 4, 5, 6};
    static final String[] PLACES = {"low right", "low left", "low middle", "top right", "top left"};
    static final int[] ALPHAS = {40, 60, 80, 100};
    // cream and lamp follow the theme; the rest are the old date stamps' lights
    static final String[] COLOURS = {"cream", "lamp", "white", "black", "date orange", "amber", "yellow", "red",
            "lcd green"};
    private static final int[] FIXED = {0, 0, 0xFFFFFFFF, 0xFF000000, 0xFFFF7A1A, 0xFFFFB21E, 0xFFFFE04A,
            0xFFFF3B2E, 0xFF9CFF6E};
    static final String[] FINISHES = {"shadow", "glow", "flat"};
    static final String[] DATES = {"27.11.2026", "27 nov 2026", "2026-11-27", "'26 11 27", "27 11 '26", "2026/11/27"};
    static final String[] TIMES = {"24 h", "12 h"};
    private static final String[] MONTHS = {"jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep",
            "oct", "nov", "dec"};
    /** between the pieces, in letter heights */
    private static final float GAP = 0.45f;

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
            // the film cameras' date backs
            case 3: return String.format(Locale.ROOT, "'%02d %d %d", y % 100, m + 1, d);
            case 4: return String.format(Locale.ROOT, "%d %d '%02d", d, m + 1, y % 100);
            case 5: return String.format(Locale.ROOT, "%04d/%02d/%02d", y, m + 1, d);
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

    /** what the stamp says at this moment, piece by piece */
    static List<String> pieces(Context c, long when) {
        Calendar t = Calendar.getInstance();
        t.setTimeInMillis(when);
        String d = date(c, t), tm = time(c, t), w = words(c);
        String[] parts;
        switch (pick(c, "wmShow", 0, SHOWS.length)) {
            case 1: parts = new String[]{d}; break;
            case 2: parts = new String[]{tm}; break;
            case 3: parts = new String[]{w}; break;
            case 4: parts = new String[]{d, w}; break;
            case 5: parts = new String[]{w, d, tm}; break;
            default: parts = new String[]{d, tm};
        }
        List<String> out = new ArrayList<>();
        for (String part : parts) {
            for (String piece : part.trim().split("\\s+")) if (!piece.isEmpty()) out.add(piece);
        }
        return out;
    }

    static int colour(Context c, Theme t) {
        int i = pick(c, "wmColour", 0, COLOURS.length);
        if (i == 0) return t.text;
        if (i == 1) return t.accent;
        return FIXED[i];
    }

    static float alpha(Context c) {
        return ALPHAS[pick(c, "wmAlpha", 2, ALPHAS.length)] / 100f;
    }

    /** the letters' height on a picture with this short side */
    static float letterHeight(Context c, float shortSide) {
        return shortSide * SIZES[pick(c, "wmSize", 1, SIZES.length)] / 100f;
    }

    /** how one stamp is set: face, letter height, the paint for typeface faces */
    private static final class Set {
        int font;
        float lh;
        Paint p;
        List<String> pieces;
        float width;
    }

    private static Set set(Context c, List<String> pieces, float lh) {
        Set k = new Set();
        k.font = pick(c, "wmFont", 0, FONTS.length);
        k.lh = lh;
        k.p = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (k.font < FACE.length) {
            switch (FACE[k.font]) {
                case Heading.ALAGARD:
                    k.p.setTypeface(Heading.alagard(c));
                    k.p.setTextSize(lh / 0.62f);
                    break;
                case Heading.CAPS:
                    k.p.setTypeface(L.fontBold(c));
                    k.p.setTextSize(lh / 0.7f);
                    k.p.setLetterSpacing(0.14f);
                    break;
                case Heading.PLAIN:
                    k.p.setTypeface(L.font(c));
                    k.p.setTextSize(lh / 0.72f);
                    break;
                default:
                    k.p.setTypeface(Typeface.DEFAULT);
            }
        }
        k.pieces = new ArrayList<>();
        for (String s : pieces) k.pieces.add(k.font < FACE.length ? Heading.text(s, FACE[k.font]) : s);
        float w = 0;
        for (int i = 0; i < k.pieces.size(); i++) {
            if (i > 0) w += GAP * lh;
            w += width(k, k.pieces.get(i));
        }
        k.width = w;
        return k;
    }

    private static float width(Set k, String t) {
        if (k.font == SEGMENTS) return Digits.segWidth(t, k.lh);
        if (k.font == DOTS) return Digits.dotWidth(t, k.lh);
        if (Heading.blocks(FACE[k.font])) return BlockFont.width(t, k.lh / 5f);
        return k.p.measureText(t);
    }

    /** every piece from x, their middle at cy, in paint p */
    private static void drawPieces(Canvas cv, Set k, float x, float cy, Paint p) {
        for (int i = 0; i < k.pieces.size(); i++) {
            String t = k.pieces.get(i);
            if (k.font == SEGMENTS) Digits.segDraw(cv, t, x, cy, k.lh, p);
            else if (k.font == DOTS) Digits.dotDraw(cv, t, x, cy, k.lh, p);
            else if (Heading.blocks(FACE[k.font])) BlockFont.draw(cv, t, x, cy, k.lh / 5f, p);
            else cv.drawText(t, x, cy + k.lh / 2f, p);
            x += width(k, t) + GAP * k.lh;
        }
    }

    /**
     * The stamp on a picture placed at (left, top, w x h) on the canvas: its
     * finish (a soft shade, a lamp's glow, or nothing), then the letters, all
     * at the stamp's opacity.
     */
    static void draw(Context c, Canvas cv, float left, float top, float w, float h, long when, Theme theme) {
        List<String> ps = pieces(c, when);
        if (ps.isEmpty()) return;
        float lh = Math.max(4f, letterHeight(c, Math.min(w, h)));
        Set k = set(c, ps, lh);
        float margin = Math.min(w, h) * 0.04f;
        int place = pick(c, "wmPlace", 0, PLACES.length);
        float x, cy;
        boolean low = place <= 2;
        cy = low ? top + h - margin - lh / 2f : top + margin + lh / 2f;
        if (place == 1 || place == 4) x = left + margin;
        else if (place == 2) x = left + (w - k.width) / 2f;
        else x = left + w - margin - k.width;
        stamp(c, cv, k, x, cy, theme, alpha(c));
    }

    private static void stamp(Context c, Canvas cv, Set k, float x, float cy, Theme theme, float alpha) {
        int colour = colour(c, theme);
        int finish = pick(c, "wmFinish", 0, FINISHES.length);
        float lh = k.lh, pad = lh * 0.9f;
        RectF bounds = new RectF(x - pad, cy - lh / 2f - pad, x + k.width + pad, cy + lh / 2f + pad);
        int layer = cv.saveLayerAlpha(bounds, Math.round(255 * alpha));
        if (finish == 0) {
            boolean dark = (colour & 0xFFFFFF) == 0;
            Paint shade = new Paint(k.p);
            shade.setColor(dark ? 0x40FFFFFF : 0x48000000);
            shade.setMaskFilter(new BlurMaskFilter(Math.max(1f, lh * 0.14f), BlurMaskFilter.Blur.NORMAL));
            drawPieces(cv, k, x, cy + lh * 0.05f, shade);
        } else if (finish == 1) {
            // a lamp behind frosted glass: a wide soft halo, then a tight one
            Paint glow = new Paint(k.p);
            glow.setColor(Theme.alpha(colour, 0.5f));
            glow.setMaskFilter(new BlurMaskFilter(Math.max(1f, lh * 0.32f), BlurMaskFilter.Blur.NORMAL));
            drawPieces(cv, k, x, cy, glow);
            glow.setColor(Theme.alpha(colour, 0.8f));
            glow.setMaskFilter(new BlurMaskFilter(Math.max(1f, lh * 0.1f), BlurMaskFilter.Blur.NORMAL));
            drawPieces(cv, k, x, cy, glow);
        }
        Paint p = new Paint(k.p);
        p.setColor(colour);
        drawPieces(cv, k, x, cy, p);
        cv.restoreToCount(layer);
    }

    /**
     * The stamp for a video of this (upright) size, as a picture of its own and
     * where it goes (0..1 of the frame, y down). Null when there is nothing to say.
     */
    static Bitmap forVideo(Context c, int w, int h, long when, Theme theme, RectF where) {
        List<String> ps = pieces(c, when);
        if (ps.isEmpty()) return null;
        float lh = Math.max(4f, letterHeight(c, Math.min(w, h)));
        Set k = set(c, ps, lh);
        float pad = lh * 0.9f;
        int bw = Math.max(2, Math.round(k.width + 2 * pad)), bh = Math.max(2, Math.round(lh + 2 * pad));
        Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        stamp(c, cv, k, pad, bh / 2f, theme, 1f);
        float margin = Math.min(w, h) * 0.04f;
        int place = pick(c, "wmPlace", 0, PLACES.length);
        boolean low = place <= 2;
        float x = place == 1 || place == 4 ? margin - pad : place == 2 ? (w - bw) / 2f : w - margin - k.width - pad;
        float y = low ? h - margin - lh - pad : margin - pad;
        where.set(x / w, y / h, (x + bw) / w, (y + bh) / h);
        return b;
    }
}
