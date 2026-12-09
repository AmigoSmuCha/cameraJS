package com.camerajs;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.net.Uri;
import android.util.LruCache;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * The y2k stickers: the user's own, imported from a zip on the phone (the
 * app ships none). Each sticker belongs to one or more of the y2k looks
 * (Grade.LOOKS), so a photo's stickers sit in its colours; a photo with the
 * drain look takes drain stickers.
 *
 * The zip: images (webp, png, jpg) anywhere in it, and a header, stickers.txt,
 * saying where each belongs, one line per sticker:
 *
 *   name | look[, look]
 *
 * A sticker the header doesn't name goes by its folder (stickers/drain/x.webp
 * is drain), else to "unsorted" until the sticker manager gives it a look.
 * Importing again replaces the images; looks the user changed by hand stay.
 *
 * Kept in the app's own files: stickers/ with the images and index.txt
 * (name|file|looks|on|class|turn|edited).
 *
 * A photo has twelve places where a sticker may sit, around the subject and
 * on the strip; each photo fills a few of them (the setting says how many).
 * Classes, from the image's shape: S about square, W wide, T tall.
 */
final class Stickers {
    private Stickers() {}

    static final String HEADER = "stickers.txt";

    static final class One {
        String name, file;
        final Set<String> looks = new LinkedHashSet<>();
        boolean on = true, edited;
        char cls = 'S';
        int rot = 10;

        boolean in(String look) {
            return on && looks.contains(look);
        }
    }

    private static List<One> all;
    private static final LruCache<String, Bitmap> thumbs = new LruCache<String, Bitmap>(12 * 1024 * 1024) {
        @Override
        protected int sizeOf(String k, Bitmap b) {
            return b.getByteCount();
        }
    };

    private static File dir(Context c) {
        File d = new File(c.getFilesDir(), "stickers");
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    // ---------------------------------------------------------------- the list

    static synchronized List<One> list(Context c) {
        if (all != null) return all;
        List<One> out = new ArrayList<>();
        File idx = new File(dir(c), "index.txt");
        if (idx.isFile()) {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(idx), "UTF-8"))) {
                String line;
                while ((line = r.readLine()) != null) {
                    String[] p = line.split("\\|", -1);
                    if (p.length < 7) continue;
                    One o = new One();
                    o.name = p[0];
                    o.file = p[1];
                    for (String l : p[2].split(",")) if (isLook(l.trim())) o.looks.add(l.trim());
                    o.on = !"0".equals(p[3]);
                    o.cls = p[4].isEmpty() ? 'S' : p[4].charAt(0);
                    try {
                        o.rot = Integer.parseInt(p[5]);
                    } catch (NumberFormatException e) {
                        o.rot = 10;
                    }
                    o.edited = "1".equals(p[6]);
                    if (new File(dir(c), o.file).isFile()) out.add(o);
                }
            } catch (Throwable e) {
                L.note(c, e);
            }
        }
        all = out;
        return out;
    }

    static synchronized void save(Context c) {
        if (all == null) return;
        File idx = new File(dir(c), "index.txt"), tmp = new File(dir(c), "index.tmp");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), "UTF-8")) {
            for (One o : all) {
                w.write(o.name + "|" + o.file + "|" + join(o.looks) + "|" + (o.on ? 1 : 0) + "|" + o.cls + "|"
                        + o.rot + "|" + (o.edited ? 1 : 0) + "\n");
            }
        } catch (Throwable e) {
            L.note(c, e);
            return;
        }
        tmp.renameTo(idx);
    }

    static boolean isLook(String s) {
        for (String l : Grade.LOOKS) if (l.equals(s)) return true;
        return false;
    }

    private static String join(Set<String> s) {
        StringBuilder b = new StringBuilder();
        for (String x : s) {
            if (b.length() > 0) b.append(',');
            b.append(x);
        }
        return b.toString();
    }

    /** how many a look has (switched on) */
    static int count(Context c, String look) {
        int n = 0;
        for (One o : list(c)) if (o.in(look)) n++;
        return n;
    }

    static int total(Context c) {
        return list(c).size();
    }

    static int off(Context c) {
        int n = 0;
        for (One o : list(c)) if (!o.on) n++;
        return n;
    }

    // ---------------------------------------------------------------- the manager's changes

    static synchronized void toggleLook(Context c, One o, String look) {
        if (!o.looks.remove(look)) o.looks.add(look);
        o.edited = true;
        save(c);
    }

    static synchronized void toggleOn(Context c, One o) {
        o.on = !o.on;
        o.edited = true;
        save(c);
    }

    static synchronized void delete(Context c, One o) {
        List<One> left = new ArrayList<>(list(c));
        left.remove(o);
        all = left;
        new File(dir(c), o.file).delete();
        thumbs.remove(o.name);
        save(c);
    }

    // ---------------------------------------------------------------- import

    static final class Result {
        int added, updated, sorted, unsorted, skipped;
        String problem;

        String say() {
            if (problem != null) return problem;
            if (added + updated == 0) return "no stickers in that zip";
            StringBuilder b = new StringBuilder();
            b.append(added).append(added == 1 ? " sticker added" : " stickers added");
            if (updated > 0) b.append(", ").append(updated).append(" replaced");
            if (unsorted > 0) b.append("; ").append(unsorted).append(" unsorted: give them a look in the sticker manager");
            return b.toString();
        }
    }

    /** reads a zip of stickers (see the class note); runs off the main thread */
    static Result importZip(Context c, Uri uri) {
        Result res = new Result();
        File stage = new File(c.getCacheDir(), "sticker-import");
        wipe(stage);
        stage.mkdirs();
        // the images first (the header may come anywhere in the zip)
        Map<String, File> files = new HashMap<>();
        Map<String, Set<String>> byFolder = new HashMap<>();
        Map<String, Set<String>> header = new HashMap<>();
        try (InputStream raw = c.getContentResolver().openInputStream(uri);
             ZipInputStream z = new ZipInputStream(raw)) {
            ZipEntry e;
            byte[] buf = new byte[64 * 1024];
            while ((e = z.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                String path = e.getName().replace('\\', '/');
                String base = path.substring(path.lastIndexOf('/') + 1);
                if (base.startsWith(".") || path.contains("__MACOSX")) continue;
                String low = base.toLowerCase(Locale.ROOT);
                if (low.equals(HEADER)) {
                    readHeader(z, header);
                    continue;
                }
                String ext = low.endsWith(".webp") ? ".webp" : low.endsWith(".png") ? ".png"
                        : low.endsWith(".jpg") || low.endsWith(".jpeg") ? ".jpg" : null;
                if (ext == null) continue;
                String name = clean(base.substring(0, base.lastIndexOf('.')));
                if (name.isEmpty() || files.size() >= 600) {
                    res.skipped++;
                    continue;
                }
                File out = new File(stage, name + ext);
                long n = 0;
                try (OutputStream o = new FileOutputStream(out)) {
                    int k;
                    while ((k = z.read(buf)) > 0) {
                        n += k;
                        if (n > 12 * 1024 * 1024) break;
                        o.write(buf, 0, k);
                    }
                }
                if (n > 12 * 1024 * 1024) {
                    out.delete();
                    res.skipped++;
                    continue;
                }
                File was = files.put(name, out);
                if (was != null && !was.equals(out)) was.delete();
                // the folders on its path that name a look
                Set<String> f = byFolder.get(name);
                if (f == null) byFolder.put(name, f = new LinkedHashSet<>());
                for (String part : path.toLowerCase(Locale.ROOT).split("/")) if (isLook(part)) f.add(part);
            }
        } catch (Throwable e) {
            L.note(c, e);
            res.problem = "couldn't read that zip";
            wipe(stage);
            return res;
        }
        synchronized (Stickers.class) {
            // a new list, swapped in at the end: the screen may be drawing the old one
            List<One> have = new ArrayList<>(list(c));
            Map<String, One> byName = new HashMap<>();
            for (One o : have) byName.put(o.name, o);
            for (Map.Entry<String, File> en : files.entrySet()) {
                String name = en.getKey();
                File src = en.getValue();
                BitmapFactory.Options b = new BitmapFactory.Options();
                b.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(src.getPath(), b);
                if (b.outWidth <= 0 || b.outHeight <= 0) {
                    res.skipped++;
                    continue;
                }
                String fname = src.getName();
                One o = byName.get(name);
                if (o == null) {
                    o = new One();
                    o.name = name;
                    have.add(o);
                    byName.put(name, o);
                    res.added++;
                } else {
                    if (!o.file.equals(fname)) new File(dir(c), o.file).delete();
                    res.updated++;
                }
                o.file = fname;
                File dst = new File(dir(c), fname);
                dst.delete();
                if (!src.renameTo(dst) && !copy(src, dst)) {
                    res.skipped++;
                    have.remove(o);
                    continue;
                }
                thumbs.remove(name);
                float ar = b.outWidth / (float) b.outHeight;
                o.cls = ar > 1.6f ? 'W' : ar < 1 / 1.6f ? 'T' : 'S';
                if (!o.edited) {
                    Set<String> looks = header.containsKey(name) ? header.get(name) : byFolder.get(name);
                    o.looks.clear();
                    if (looks != null) o.looks.addAll(looks);
                }
                if (o.looks.isEmpty()) res.unsorted++;
                else res.sorted++;
            }
            all = have;
            save(c);
        }
        wipe(stage);
        return res;
    }

    private static void readHeader(InputStream z, Map<String, Set<String>> header) throws java.io.IOException {
        // read the entry without closing the zip under it
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int k;
        while ((k = z.read(buf)) > 0 && bo.size() < 2 * 1024 * 1024) bo.write(buf, 0, k);
        for (String line : bo.toString("UTF-8").split("\r?\n")) {
            String s = line.trim();
            if (s.isEmpty() || s.startsWith("#")) continue;
            String[] p = s.split("\\|");
            if (p.length < 2) continue;
            String name = clean(p[0].trim().replaceAll("\\.(webp|png|jpe?g)$", ""));
            Set<String> looks = new LinkedHashSet<>();
            for (String l : p[1].split(",")) {
                String t = l.trim().toLowerCase(Locale.ROOT);
                if (isLook(t)) looks.add(t);
            }
            if (!name.isEmpty()) header.put(name, looks);
        }
    }

    private static String clean(String s) {
        return s.replaceAll("[^A-Za-z0-9._-]", "_").replaceAll("^[._]+", "");
    }

    private static boolean copy(File a, File b) {
        try (InputStream in = new FileInputStream(a); OutputStream out = new FileOutputStream(b)) {
            byte[] buf = new byte[64 * 1024];
            int k;
            while ((k = in.read(buf)) > 0) out.write(buf, 0, k);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    private static void wipe(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) wipe(k);
        f.delete();
    }

    // ---------------------------------------------------------------- pictures

    static Bitmap thumb(Context c, One o, int px) {
        Bitmap b = thumbs.get(o.name);
        if (b != null) return b;
        BitmapFactory.Options opt = new BitmapFactory.Options();
        opt.inJustDecodeBounds = true;
        String path = new File(dir(c), o.file).getPath();
        BitmapFactory.decodeFile(path, opt);
        int s = 1;
        while (Math.max(opt.outWidth, opt.outHeight) / (s * 2) >= px) s *= 2;
        opt = new BitmapFactory.Options();
        opt.inSampleSize = s;
        b = BitmapFactory.decodeFile(path, opt);
        if (b != null) thumbs.put(o.name, b);
        return b;
    }

    private static Bitmap load(Context c, One o) {
        try {
            BitmapFactory.Options opt = new BitmapFactory.Options();
            opt.inPreferredConfig = Bitmap.Config.ARGB_8888;
            return BitmapFactory.decodeFile(new File(dir(c), o.file).getPath(), opt);
        } catch (Throwable e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- on the photo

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
        {0.835f, 0.86f, 0.28f},  // the strip's bottom
        {0.30f, 0.14f, 0.34f},   // across the top of the picture
    };
    private static final String[] TAKES = {"SWT", "SW", "S", "ST", "SWT", "SW", "S", "STW", "ST", "SWT", "W"};

    /**
     * Up to count stickers of the look (an index of Grade.LOOKS) on a photo
     * w x h, chosen and turned by seed.
     */
    static void draw(Context c, Canvas cv, int w, int h, int look, int count, long seed) {
        if (count <= 0 || look < 0 || look >= Grade.LOOKS.length) return;
        List<One> mine = new ArrayList<>();
        for (One o : new ArrayList<>(list(c))) if (o.in(Grade.LOOKS[look])) mine.add(o);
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
            List<One> from = fresh.isEmpty() ? fit : fresh;
            One o = from.get(r.nextInt(from.size()));
            Bitmap b = load(c, o);
            if (b == null) continue;
            used.add(o);
            placed++;
            float[] pl = PLACES[pi];
            float cx = pl[0] * w, cy = pl[1] * h;
            float size = pl[2] * shortSide * (0.85f + 0.3f * r.nextFloat());
            float scale = size / Math.max(b.getWidth(), b.getHeight());
            float angle = o.rot == 0 ? 0 : (r.nextFloat() * 2 - 1) * o.rot;
            // a little play around the place, and kept on the photo
            cx += (r.nextFloat() - 0.5f) * 0.05f * w;
            cy += (r.nextFloat() - 0.5f) * 0.05f * h;
            float hw = b.getWidth() * scale / 2f, hh = b.getHeight() * scale / 2f;
            cx = Math.max(hw * 0.8f, Math.min(w - hw * 0.8f, cx));
            cy = Math.max(hh * 0.8f, Math.min(h - hh * 0.8f, cy));
            Matrix m = new Matrix();
            m.postTranslate(-b.getWidth() / 2f, -b.getHeight() / 2f);
            m.postScale(scale, scale);
            m.postRotate(angle);
            m.postTranslate(cx, cy);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setFilterBitmap(true);
            cv.drawBitmap(b, m, p);
            b.recycle();
        }
    }
}
