package com.arthur.nyxlock;

import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.SparseArray;

import java.util.Arrays;

import de.robv.android.xposed.XposedBridge;

/** A copy of the lock wallpaper, cut to the screen's shape, for the glass to show. */
final class Backdrop {
    static final int SHRINK = 1;
    static int width, height, version;
    private static int id = Integer.MIN_VALUE;
    private static long nextCheck;
    private static int[] sharp; // null if the wallpaper cannot be read (live wallpapers, or no permission)
    private static final SparseArray<Soft> SOFT = new SparseArray<>();

    static void refresh(Context context) {
        long now = SystemClock.uptimeMillis();
        if (now < nextCheck) return;
        nextCheck = now + 3000;
        try {
            WallpaperManager manager = WallpaperManager.getInstance(context);
            int which = manager.getWallpaperId(WallpaperManager.FLAG_LOCK) >= 0
                    ? WallpaperManager.FLAG_LOCK : WallpaperManager.FLAG_SYSTEM;
            int current = manager.getWallpaperId(which);
            if (current == id) return;
            id = current;
            sharp = null;
            SOFT.clear();
            version++;
            try (ParcelFileDescriptor file = manager.getWallpaperFile(which)) {
                if (file == null) {
                    XposedBridge.log("NyxLock: no wallpaper file, glass stays see-through");
                    return;
                }
                load(context, file);
            }
        } catch (Throwable t) {
            XposedBridge.log("NyxLock: wallpaper not readable: " + t);
        }
    }

    private static void load(Context context, ParcelFileDescriptor file) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = SHRINK;
        Bitmap picture = BitmapFactory.decodeFileDescriptor(file.getFileDescriptor(), null, options);
        if (picture == null) return;
        int w = context.getResources().getDisplayMetrics().widthPixels / SHRINK;
        int h = context.getResources().getDisplayMetrics().heightPixels / SHRINK;
        Bitmap screen = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        float scale = Math.max(w / (float) picture.getWidth(), h / (float) picture.getHeight());
        Matrix crop = new Matrix();
        crop.setScale(scale, scale);
        crop.postTranslate((w - picture.getWidth() * scale) / 2, (h - picture.getHeight() * scale) / 2);
        new Canvas(screen).drawBitmap(picture, crop, new Paint(Paint.FILTER_BITMAP_FLAG));
        int[] all = new int[w * h];
        screen.getPixels(all, 0, w, 0, 0, w, h);
        picture.recycle();
        screen.recycle();

        width = w;
        height = h;
        sharp = all;
    }

    /** The wallpaper blurred as much as asked, or null if it cannot be read. */
    static Soft blurred(int amount) {
        // amount was chosen for a half size wallpaper
        int radius = amount * 2 / SHRINK;
        if (sharp == null) return null;
        Soft soft = SOFT.get(amount);
        if (soft != null) return soft;
        int w = width, h = height;
        int[] channel = new int[w * h];
        int[] out = new int[w * h];
        Arrays.fill(out, 0xFF000000);
        for (int shift = 0; shift <= 16; shift += 8) {
            for (int i = 0; i < sharp.length; i++) channel[i] = (sharp[i] >> shift) & 255;
            if (radius > 0) {
                Glass.blur(channel, w, h, radius);
                Glass.blur(channel, w, h, radius);
            }
            for (int i = 0; i < sharp.length; i++) out[i] |= channel[i] << shift;
        }
        if (SOFT.size() > 2) SOFT.clear(); // a slider being dragged
        SOFT.put(amount, soft = new Soft(out, Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)));
        return soft;
    }

    static final class Soft {
        final int[] pixels;
        final Bitmap picture;

        private Soft(int[] pixels, Bitmap picture) {
            this.pixels = pixels;
            this.picture = picture;
        }
    }
}
