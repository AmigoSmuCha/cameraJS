package com.camerajs;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * The y2k stickers: original sets drawn for cameraJS (tools/stickers.py makes
 * them; assets/stickers/<set>/<name>.png, listed in stickers.txt as
 * set|name|class|rotation|alpha|pixel).
 *
 * A photo has twelve places where a sticker may sit, around the subject and
 * on the strip; each photo fills a few of them (the setting says how many),
 * all from one set, chosen by the shot's seed. The lace of draincore takes
 * the seam between the picture and the strip, top to bottom.
 *
 * Classes: S a small icon, W wide, T tall, X the seam.
 */
final class Stickers {
    private Stickers() {}

    static final String[] SETS = {"y2k", "pixel", "draincore", "chrome", "sigil", "aero", "sparkle", "tumblr"};
    static final String[] SET_NAMES = {"y2k", "pixel", "draincore", "chrome", "sigil", "aero", "sparkle", "2016 tumblr"};

    private static final class One {
        String set, name;
        char cls;
        int rot;
        float alpha;
        boolean pixel;
    }

    private static List<One> all;

    private static synchronized List<One> list(Context c) {
        if (all != null) return all;
        List<One> out = new ArrayList<>();
        try (InputStream in = c.getAssets().open("stickers/stickers.txt")) {
            BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.trim().split("\\|");
                if (p.length < 6) continue;
                One o = new One();
                o.set = p[0];
                o.name = p[1];
                o.cls = p[2].charAt(0);
                o.rot = Integer.parseInt(p[3]);
                o.alpha = Float.parseFloat(p[4]);
                o.pixel = "1".equals(p[5]);
                out.add(o);
            }
        } catch (java.io.FileNotFoundException e) {
            // no stickers bundled (the user's bank comes separately)
        } catch (Throwable e) {
            L.note(c, e);
        }
        all = out;
        return out;
    }

    // x, y (0..1 of the photo; the strip is the right third), size (the long side, as a share of the photo's short side)
    private static final float[][] PLACES = {
        {0.13f, 0.11f, 0.30f},   // the top left corner
        {0.47f, 0.08f, 0.26f},   // the top of the picture
        {0.56f, 0.30f, 0.20f},   // beside the subject, high
        {0.10f, 0.48f, 0.30f},   // the left edge
        {0.15f, 0.87f, 0.32f},   // the bottom left corner
        {0.45f, 0.90f, 0.26f},   // the bottom of the picture
        {0.57f, 0.70f, 0.22f},   // beside the subject, low
        {0.835f, 0.17f, 0.30f},  // the strip's top
        {0.835f, 0.52f, 0.24f},  // the strip's middle
        {0.835f, 0.86f, 0.28f},  // the strip's foot
        {Shaders.SPLIT, 0.5f, 1f}, // the seam
        {0.30f, 0.14f, 0.34f},   // across the top of the picture
    };
    private static final String[] TAKES = {"SWT", "SW", "S", "ST", "SWT", "SW", "S", "STW", "ST", "SWT", "X", "W"};

    /**
     * Up to count stickers of set (an index of SETS) on a photo w x h, chosen
     * and turned by seed.
     */
    static void draw(Context c, Canvas cv, int w, int h, int set, int count, long seed) {
        if (count <= 0 || set < 0 || set >= SETS.length) return;
        List<One> mine = new ArrayList<>();
        for (One o : list(c)) if (o.set.equals(SETS[set])) mine.add(o);
        if (mine.isEmpty()) return;
        Random r = new Random(seed);
        List<Integer> places = new ArrayList<>();
        for (int i = 0; i < PLACES.length; i++) places.add(i);
        Collections.shuffle(places, r);
        List<One> used = new ArrayList<>();
        int placed = 0;
        float shortSide = Math.min(w, h);
        for (int pi : places) {
            if (placed >= count) break;
            List<One> fit = new ArrayList<>(), fresh = new ArrayList<>();
            for (One o : mine) {
                if (TAKES[pi].indexOf(o.cls) < 0) continue;
                fit.add(o);
                if (!used.contains(o)) fresh.add(o);
            }
            if (fit.isEmpty()) continue;
            One o = (fresh.isEmpty() ? fit : fresh).get(r.nextInt((fresh.isEmpty() ? fit : fresh).size()));
            Bitmap b = load(c, o);
            if (b == null) continue;
            used.add(o);
            placed++;
            float[] pl = PLACES[pi];
            float scale, angle, cx = pl[0] * w, cy = pl[1] * h;
            if (o.cls == 'X') {
                // the seam: top to bottom, upright
                scale = h / (float) b.getHeight();
                angle = 0;
            } else {
                float size = pl[2] * shortSide * (0.85f + 0.3f * r.nextFloat());
                scale = size / Math.max(b.getWidth(), b.getHeight());
                angle = o.rot == 0 ? 0 : (r.nextFloat() * 2 - 1) * o.rot;
                // a little play around the place, and kept on the photo
                cx += (r.nextFloat() - 0.5f) * 0.05f * w;
                cy += (r.nextFloat() - 0.5f) * 0.05f * h;
                float hw = b.getWidth() * scale / 2f, hh = b.getHeight() * scale / 2f;
                cx = Math.max(hw * 0.8f, Math.min(w - hw * 0.8f, cx));
                cy = Math.max(hh * 0.8f, Math.min(h - hh * 0.8f, cy));
            }
            Matrix m = new Matrix();
            m.postTranslate(-b.getWidth() / 2f, -b.getHeight() / 2f);
            m.postScale(scale, scale);
            m.postRotate(angle);
            m.postTranslate(cx, cy);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            // pixel art stays sharp when it grows
            p.setFilterBitmap(!o.pixel);
            p.setAlpha(Math.round(255 * o.alpha));
            cv.drawBitmap(b, m, p);
            b.recycle();
        }
    }

    private static Bitmap load(Context c, One o) {
        try (InputStream in = c.getAssets().open("stickers/" + o.set + "/" + o.name + ".png")) {
            BitmapFactory.Options opt = new BitmapFactory.Options();
            opt.inPreferredConfig = Bitmap.Config.ARGB_8888;
            return BitmapFactory.decodeStream(in, null, opt);
        } catch (Throwable e) {
            return null;
        }
    }
}
