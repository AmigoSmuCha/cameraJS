package com.camerajs;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

import java.text.Normalizer;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Two old-camera faces for the watermark, drawn as shapes (no font files):
 *
 *   segments    the seven-segment LED digits of film cameras' date backs
 *               ('26 11 27), slanted a little, letters as near as seven
 *               segments get
 *   dot matrix  the 5 x 7 dots of early digicams' screens
 *
 * Both measure and draw at a letter height lh, the text's middle on cy.
 */
final class Digits {
    private Digits() {}

    // ---------------------------------------------------------------- seven segments

    private static final Map<Character, String> SEG = new HashMap<>();
    private static final float SLANT = 0.1f;

    private static void s(String chars, String segs) {
        for (char ch : chars.toCharArray()) SEG.put(ch, segs);
    }

    static {
        s("0o", "abcdef");
        s("1", "bc");
        s("2z", "abdeg");
        s("3", "abcdg");
        s("4", "bcfg");
        s("5s", "acdfg");
        s("6", "acdefg");
        s("7", "abc");
        s("8", "abcdefg");
        s("9", "abcdfg");
        s("a", "abcefg");
        s("b", "cdefg");
        s("c", "adef");
        s("d", "bcdeg");
        s("e", "adefg");
        s("f", "aefg");
        s("g", "acdef");
        s("hkx", "bcefg");
        s("i", "ef");
        s("j", "bcde");
        s("l", "def");
        s("m", "abcef");
        s("n", "ceg");
        s("p", "abefg");
        s("q", "abcfg");
        s("r", "eg");
        s("t", "defg");
        s("uvw", "bcdef");
        s("y", "bcdfg");
        s("-", "g");
        s("_", "d");
        s("=", "dg");
        s("/", "be");
        s("?", "abeg");
        s("!", "bc");
        s("°", "abfg");
    }

    private static String plain(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    private static boolean narrow(char ch) {
        return ch == '.' || ch == ':' || ch == '\'' || ch == ',' || ch == '·';
    }

    private static float segAdvance(char ch, float lh) {
        if (ch == ' ') return 0.35f * lh;
        if (narrow(ch)) return 0.26f * lh;
        return 0.64f * lh;
    }

    static float segWidth(String s, float lh) {
        String t = plain(s);
        float w = 0;
        for (int i = 0; i < t.length(); i++) w += segAdvance(t.charAt(i), lh);
        // the last glyph's gap off, its slant on
        return Math.max(0, w - 0.12f * lh) + SLANT * lh;
    }

    static void segDraw(Canvas c, String s, float x, float cy, float lh, Paint p) {
        String t = plain(s);
        Path path = new Path();
        float top = cy - lh / 2f;
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            if (narrow(ch)) {
                marks(path, ch, x, top, lh);
            } else if (ch != ' ') {
                String segs = SEG.get(ch);
                if (segs == null) segs = "g";
                digit(path, segs, x, top, lh);
            }
            x += segAdvance(ch, lh);
        }
        c.drawPath(path, p);
    }

    /** one glyph's lit segments: pointed bars, a little apart, slanted */
    private static void digit(Path path, String segs, float x, float top, float lh) {
        float w = 0.52f * lh, t = 0.13f * lh, h = t / 2f, g = 0.025f * lh;
        float xl = h, xr = w - h, yt = h, ym = lh / 2f, yb = lh - h;
        for (int k = 0; k < segs.length(); k++) {
            switch (segs.charAt(k)) {
                case 'a': across(path, x, top, lh, xl + g, xr - g, yt, h); break;
                case 'g': across(path, x, top, lh, xl + g, xr - g, ym, h); break;
                case 'd': across(path, x, top, lh, xl + g, xr - g, yb, h); break;
                case 'f': down(path, x, top, lh, xl, yt + g, ym - g, h); break;
                case 'b': down(path, x, top, lh, xr, yt + g, ym - g, h); break;
                case 'e': down(path, x, top, lh, xl, ym + g, yb - g, h); break;
                case 'c': down(path, x, top, lh, xr, ym + g, yb - g, h); break;
                default:
            }
        }
    }

    private static void across(Path path, float x, float top, float lh, float x0, float x1, float y, float h) {
        poly(path, x, top, lh, new float[]{x0, y, x0 + h, y - h, x1 - h, y - h, x1, y, x1 - h, y + h, x0 + h, y + h});
    }

    private static void down(Path path, float x, float top, float lh, float xc, float y0, float y1, float h) {
        poly(path, x, top, lh, new float[]{xc, y0, xc + h, y0 + h, xc + h, y1 - h, xc, y1, xc - h, y1 - h, xc - h, y0 + h});
    }

    /** the small marks: dot, colon, the year's tick */
    private static void marks(Path path, char ch, float x, float top, float lh) {
        float t = 0.13f * lh, x0 = 0.04f * lh;
        switch (ch) {
            case ':':
                square(path, x, top, lh, x0, 0.27f * lh, t);
                square(path, x, top, lh, x0, 0.73f * lh - t, t);
                break;
            case '·':
                square(path, x, top, lh, x0, 0.5f * lh - t / 2f, t);
                break;
            case '\'':
                poly(path, x, top, lh, new float[]{x0, 0, x0 + t, 0, x0 + t, 0.32f * lh, x0, 0.32f * lh});
                break;
            default:   // . and ,
                square(path, x, top, lh, x0, lh - t, t);
        }
    }

    private static void square(Path path, float x, float top, float lh, float x0, float y0, float t) {
        poly(path, x, top, lh, new float[]{x0, y0, x0 + t, y0, x0 + t, y0 + t, x0, y0 + t});
    }

    /** points in the glyph's box (y down), slanted: the top leans right */
    private static void poly(Path path, float x, float top, float lh, float[] pts) {
        for (int i = 0; i < pts.length; i += 2) {
            float px = x + pts[i] + (lh - pts[i + 1]) * SLANT, py = top + pts[i + 1];
            if (i == 0) path.moveTo(px, py);
            else path.lineTo(px, py);
        }
        path.close();
    }

    // ---------------------------------------------------------------- dot matrix

    private static final Map<Character, int[]> DOT = new HashMap<>();

    private static void d(char ch, int... rows) {
        DOT.put(ch, rows);
    }

    static {
        d('0', 0x0E, 0x11, 0x13, 0x15, 0x19, 0x11, 0x0E);
        d('1', 0x04, 0x0C, 0x04, 0x04, 0x04, 0x04, 0x0E);
        d('2', 0x0E, 0x11, 0x01, 0x02, 0x04, 0x08, 0x1F);
        d('3', 0x1F, 0x02, 0x04, 0x02, 0x01, 0x11, 0x0E);
        d('4', 0x02, 0x06, 0x0A, 0x12, 0x1F, 0x02, 0x02);
        d('5', 0x1F, 0x10, 0x1E, 0x01, 0x01, 0x11, 0x0E);
        d('6', 0x06, 0x08, 0x10, 0x1E, 0x11, 0x11, 0x0E);
        d('7', 0x1F, 0x01, 0x02, 0x04, 0x08, 0x08, 0x08);
        d('8', 0x0E, 0x11, 0x11, 0x0E, 0x11, 0x11, 0x0E);
        d('9', 0x0E, 0x11, 0x11, 0x0F, 0x01, 0x02, 0x0C);
        d('a', 0x0E, 0x11, 0x11, 0x11, 0x1F, 0x11, 0x11);
        d('b', 0x1E, 0x11, 0x11, 0x1E, 0x11, 0x11, 0x1E);
        d('c', 0x0E, 0x11, 0x10, 0x10, 0x10, 0x11, 0x0E);
        d('d', 0x1C, 0x12, 0x11, 0x11, 0x11, 0x12, 0x1C);
        d('e', 0x1F, 0x10, 0x10, 0x1E, 0x10, 0x10, 0x1F);
        d('f', 0x1F, 0x10, 0x10, 0x1E, 0x10, 0x10, 0x10);
        d('g', 0x0E, 0x11, 0x10, 0x17, 0x11, 0x11, 0x0F);
        d('h', 0x11, 0x11, 0x11, 0x1F, 0x11, 0x11, 0x11);
        d('i', 0x0E, 0x04, 0x04, 0x04, 0x04, 0x04, 0x0E);
        d('j', 0x07, 0x02, 0x02, 0x02, 0x02, 0x12, 0x0C);
        d('k', 0x11, 0x12, 0x14, 0x18, 0x14, 0x12, 0x11);
        d('l', 0x10, 0x10, 0x10, 0x10, 0x10, 0x10, 0x1F);
        d('m', 0x11, 0x1B, 0x15, 0x15, 0x11, 0x11, 0x11);
        d('n', 0x11, 0x11, 0x19, 0x15, 0x13, 0x11, 0x11);
        d('o', 0x0E, 0x11, 0x11, 0x11, 0x11, 0x11, 0x0E);
        d('p', 0x1E, 0x11, 0x11, 0x1E, 0x10, 0x10, 0x10);
        d('q', 0x0E, 0x11, 0x11, 0x11, 0x15, 0x12, 0x0D);
        d('r', 0x1E, 0x11, 0x11, 0x1E, 0x14, 0x12, 0x11);
        d('s', 0x0F, 0x10, 0x10, 0x0E, 0x01, 0x01, 0x1E);
        d('t', 0x1F, 0x04, 0x04, 0x04, 0x04, 0x04, 0x04);
        d('u', 0x11, 0x11, 0x11, 0x11, 0x11, 0x11, 0x0E);
        d('v', 0x11, 0x11, 0x11, 0x11, 0x11, 0x0A, 0x04);
        d('w', 0x11, 0x11, 0x11, 0x15, 0x15, 0x15, 0x0A);
        d('x', 0x11, 0x11, 0x0A, 0x04, 0x0A, 0x11, 0x11);
        d('y', 0x11, 0x11, 0x11, 0x0A, 0x04, 0x04, 0x04);
        d('z', 0x1F, 0x01, 0x02, 0x04, 0x08, 0x10, 0x1F);
        d('.', 0, 0, 0, 0, 0, 0x0C, 0x0C);
        d(',', 0, 0, 0, 0, 0x0C, 0x04, 0x08);
        d(':', 0, 0x0C, 0x0C, 0, 0x0C, 0x0C, 0);
        d('·', 0, 0, 0, 0x0C, 0x0C, 0, 0);
        d('\'', 0x0C, 0x04, 0x08, 0, 0, 0, 0);
        d('-', 0, 0, 0, 0x1F, 0, 0, 0);
        d('_', 0, 0, 0, 0, 0, 0, 0x1F);
        d('/', 0, 0x01, 0x02, 0x04, 0x08, 0x10, 0);
        d('!', 0x04, 0x04, 0x04, 0x04, 0x04, 0, 0x04);
        d('?', 0x0E, 0x11, 0x01, 0x02, 0x04, 0, 0x04);
        d('+', 0, 0x04, 0x04, 0x1F, 0x04, 0x04, 0);
        d('&', 0x0C, 0x12, 0x14, 0x08, 0x15, 0x12, 0x0D);
        d('#', 0x0A, 0x0A, 0x1F, 0x0A, 0x1F, 0x0A, 0x0A);
        d('%', 0x18, 0x19, 0x02, 0x04, 0x08, 0x13, 0x03);
        d('(', 0x02, 0x04, 0x08, 0x08, 0x08, 0x04, 0x02);
        d(')', 0x08, 0x04, 0x02, 0x02, 0x02, 0x04, 0x08);
        d('°', 0x0C, 0x12, 0x12, 0x0C, 0, 0, 0);
    }

    private static int[] dotGlyph(char ch) {
        int[] g = DOT.get(ch);
        return g != null ? g : DOT.get('?');
    }

    /** the columns a glyph uses: signs are drawn tight, letters and digits keep all five */
    private static int[] cols(char ch, int[] g) {
        if (Character.isLetterOrDigit(ch)) return new int[]{0, 4};
        int lo = 4, hi = 0;
        for (int row : g) {
            for (int col = 0; col < 5; col++) {
                if ((row & (0x10 >> col)) != 0) {
                    lo = Math.min(lo, col);
                    hi = Math.max(hi, col);
                }
            }
        }
        return lo > hi ? new int[]{0, 4} : new int[]{lo, hi};
    }

    private static float dotAdvance(char ch, float pitch) {
        if (ch == ' ') return 3 * pitch;
        int[] c = cols(ch, dotGlyph(ch));
        return (c[1] - c[0] + 2) * pitch;
    }

    static float dotWidth(String s, float lh) {
        String t = plain(s);
        float pitch = lh / 7f, w = 0;
        for (int i = 0; i < t.length(); i++) w += dotAdvance(t.charAt(i), pitch);
        return Math.max(0, w - pitch);
    }

    static void dotDraw(Canvas c, String s, float x, float cy, float lh, Paint p) {
        String t = plain(s);
        float pitch = lh / 7f, r = pitch * 0.42f, top = cy - lh / 2f;
        Path path = new Path();
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            if (ch != ' ') {
                int[] g = dotGlyph(ch);
                int[] cl = cols(ch, g);
                for (int row = 0; row < 7; row++) {
                    for (int col = cl[0]; col <= cl[1]; col++) {
                        if ((g[row] & (0x10 >> col)) == 0) continue;
                        path.addCircle(x + (col - cl[0] + 0.5f) * pitch, top + (row + 0.5f) * pitch, r, Path.Direction.CW);
                    }
                }
            }
            x += dotAdvance(ch, pitch);
        }
        c.drawPath(path, p);
    }
}
