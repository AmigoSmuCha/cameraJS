package com.camerajs;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ImageDecoder;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Size;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Photos from the camera's JPEG to the gallery: decoded upright, through the
 * filter (and mirrored for selfies) on the GL thread, stamped, written as a
 * JPEG with the camera's EXIF kept, and put in DCIM/Camera. One at a time,
 * off the main thread. Also finds the newest shot for the thumbnail.
 */
final class Saver {
    interface Done {
        /** main thread; thumb may be null */
        void saved(Uri uri, String mime, Bitmap thumb);

        void failed(String why);
    }

    /** how one photo is to be finished, fixed when the shutter was pressed */
    static final class Shot {
        /** filter: a recipe of Grade.P (the y2k looks split the photo) */
        int filter, quality;
        boolean mirror, stamp;
        long when;
        Theme theme;
        // y2k: the strip (Grade.STRIPS), how many stickers, from which set, placed by seed
        int side, stickers, stickerSet;
        long seed;
    }

    static final String FOLDER = "DCIM/Camera";
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Context app;

    Saver(Context c) {
        app = c.getApplicationContext();
    }

    void photo(final byte[] jpeg, final Shot s, final Gl gl, final Done done) {
        work.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final Uri uri = finish(jpeg, s, gl);
                    final Bitmap thumb = thumb(app, uri);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            done.saved(uri, "image/jpeg", thumb);
                        }
                    });
                } catch (final Throwable e) {
                    L.note(app, e);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            done.failed("the photo was not saved");
                        }
                    });
                }
            }
        });
    }

    /** runs r off the main thread, in turn with the photos */
    void later(Runnable r) {
        work.execute(r);
    }

    private Uri finish(byte[] jpeg, Shot s, Gl gl) throws Exception {
        Bitmap bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(jpeg)),
                new ImageDecoder.OnHeaderDecodedListener() {
                    @Override
                    public void onHeaderDecoded(ImageDecoder d, ImageDecoder.ImageInfo info, ImageDecoder.Source src) {
                        d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                        d.setMutableRequired(true);
                    }
                });
        if (s.filter != 0 || s.mirror) {
            Bitmap graded = gl.grade(bmp, s.filter, s.mirror, s.side);
            if (graded != null) bmp = graded;
        }
        if (Grade.split(s.filter) && s.stickers > 0) {
            // the stickers come only on the saved photo, under the watermark
            Stickers.draw(app, new Canvas(bmp), bmp.getWidth(), bmp.getHeight(), s.stickerSet, s.stickers, s.seed);
        }
        if (s.stamp) {
            Canvas cv = new Canvas(bmp);
            Watermark.draw(app, cv, 0, 0, bmp.getWidth(), bmp.getHeight(), s.when, s.theme);
        }
        File tmp = new File(app.getCacheDir(), "shot-" + s.when + ".jpg");
        FileOutputStream out = new FileOutputStream(tmp);
        bmp.compress(Bitmap.CompressFormat.JPEG, s.quality, out);
        out.close();
        bmp.recycle();
        exif(jpeg, tmp, s.when);

        ContentResolver cr = app.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, "IMG_" + stamp(s.when) + ".jpg");
        v.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg");
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, FOLDER);
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        v.put(MediaStore.Images.Media.DATE_TAKEN, s.when);
        Uri uri = cr.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
        if (uri == null) throw new IllegalStateException("no place for the photo");
        try {
            OutputStream os = cr.openOutputStream(uri);
            InputStream is = new FileInputStream(tmp);
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = is.read(buf)) > 0) os.write(buf, 0, n);
            is.close();
            os.close();
        } catch (Exception e) {
            cr.delete(uri, null, null);
            throw e;
        } finally {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
        ContentValues done = new ContentValues();
        done.put(MediaStore.MediaColumns.IS_PENDING, 0);
        cr.update(uri, done, null, null);
        return uri;
    }

    private static final String[] KEEP = {
        ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_EXPOSURE_TIME,
        ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_APERTURE_VALUE, ExifInterface.TAG_ISO_SPEED_RATINGS,
        ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
        ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
        ExifInterface.TAG_SHUTTER_SPEED_VALUE, ExifInterface.TAG_EXPOSURE_PROGRAM,
        ExifInterface.TAG_METERING_MODE, ExifInterface.TAG_FLASH, ExifInterface.TAG_DIGITAL_ZOOM_RATIO,
    };

    /** the camera's settings carried over, the time it was taken, upright */
    private static void exif(byte[] original, File to, long when) {
        try {
            ExifInterface src = new ExifInterface(new ByteArrayInputStream(original));
            ExifInterface dst = new ExifInterface(to.getPath());
            for (String tag : KEEP) {
                String val = src.getAttribute(tag);
                if (val != null) dst.setAttribute(tag, val);
            }
            if (dst.getAttribute(ExifInterface.TAG_MAKE) == null) dst.setAttribute(ExifInterface.TAG_MAKE, Build.MANUFACTURER);
            if (dst.getAttribute(ExifInterface.TAG_MODEL) == null) dst.setAttribute(ExifInterface.TAG_MODEL, Build.MODEL);
            String t = new SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.ROOT).format(new Date(when));
            dst.setAttribute(ExifInterface.TAG_DATETIME, t);
            dst.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, t);
            dst.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, t);
            int off = TimeZone.getDefault().getOffset(when) / 60000;
            String zone = String.format(Locale.ROOT, "%s%02d:%02d", off < 0 ? "-" : "+", Math.abs(off) / 60, Math.abs(off) % 60);
            dst.setAttribute(ExifInterface.TAG_OFFSET_TIME, zone);
            dst.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, zone);
            dst.setAttribute(ExifInterface.TAG_ORIENTATION, String.valueOf(ExifInterface.ORIENTATION_NORMAL));
            dst.setAttribute(ExifInterface.TAG_SOFTWARE, "cameraJS");
            dst.saveAttributes();
        } catch (Throwable ignored) {
        }
    }

    static String stamp(long when) {
        return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date(when));
    }

    // ---------------------------------------------------------------- videos

    /** a new, hidden video entry for the recorder to write into */
    static Uri newVideo(Context c, long when) {
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, "VID_" + stamp(when) + ".mp4");
        v.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4");
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, FOLDER);
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        v.put(MediaStore.Video.Media.DATE_TAKEN, when);
        return c.getContentResolver().insert(
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
    }

    /** shows the video in the gallery, or throws it away if recording failed */
    static void finishVideo(Context c, Uri uri, boolean ok) {
        if (uri == null) return;
        try {
            if (ok) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.IS_PENDING, 0);
                c.getContentResolver().update(uri, v, null, null);
            } else {
                c.getContentResolver().delete(uri, null, null);
            }
        } catch (Throwable ignored) {
        }
    }

    // ---------------------------------------------------------------- the newest shot

    /** the newest photo or video this app took that is still there: {uri, mime}, or null */
    static Object[] newest(Context c) {
        Object[] img = newestIn(c, MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY));
        Object[] vid = newestIn(c, MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY));
        if (img == null) return vid;
        if (vid == null) return img;
        return (Long) img[2] >= (Long) vid[2] ? img : vid;
    }

    private static Object[] newestIn(Context c, Uri table) {
        // without a reading permission the gallery shows an app only its own shots
        String[] cols = {MediaStore.MediaColumns._ID, MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.DATE_ADDED};
        try (Cursor q = c.getContentResolver().query(table, cols, null, null,
                MediaStore.MediaColumns.DATE_ADDED + " DESC")) {
            if (q == null || !q.moveToFirst()) return null;
            Uri u = ContentUris.withAppendedId(table, q.getLong(0));
            return new Object[]{u, q.getString(1), q.getLong(2)};
        } catch (Throwable e) {
            return null;
        }
    }

    static Bitmap thumb(Context c, Uri uri) {
        try {
            return c.getContentResolver().loadThumbnail(uri, new Size(180, 180), null);
        } catch (Throwable e) {
            return null;
        }
    }
}
