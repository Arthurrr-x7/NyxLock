package com.arthur.nyxlock;

import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import de.robv.android.xposed.XposedBridge;

/**
 * A round background behind the two corner shortcuts: frosted with Xiaomi's effects, glass with Liquid
 * Glass. Its look is fixed, so the clock's tint and sliders never change it.
 */
final class Shortcuts {
    private static final Pattern NAME = Pattern.compile(
            "(?i)shortcut|affordance|bottom_?area|bottom_?button|start_button|end_button|left_?view|camera");
    private final List<View> found = new ArrayList<>();
    private long nextScan;
    private String lastLook, lastReport;

    /** Called every frame on the lock screen. */
    void apply(View root) {
        long now = SystemClock.uptimeMillis();
        if (now >= nextScan) {
            nextScan = now + 1000;
            found.clear();
            StringBuilder seen = new StringBuilder();
            scan(root, seen);
            Backdrop.refresh(root.getContext());
            String report = found.size() + " shortcuts; corner views:" + seen;
            if (!report.equals(lastReport)) {
                lastReport = report;
                XposedBridge.log("NyxLock: " + report);
            }
        }
        String look = Liquid.on() + " " + Backdrop.version;
        boolean changed = !look.equals(lastLook);
        lastLook = look;
        for (View v : found) {
            if (!(v.getBackground() instanceof Disc)) {
                v.setBackground(new Disc(v));
                for (View p = v; p.getParent() instanceof ViewGroup; p = (View) p.getParent()) {
                    ((ViewGroup) p.getParent()).setClipChildren(false);
                }
            } else if (changed) {
                v.invalidate();
            }
        }
    }

    private void scan(View v, StringBuilder seen) {
        if (v.getVisibility() != View.VISIBLE) return;
        if (v instanceof ImageView && ((ImageView) v).getDrawable() != null && inCorner(v)) {
            seen.append(' ').append(v.getClass().getName()).append('/').append(id(v));
            View step = v;
            for (int i = 0; i < 4; i++) {
                if (NAME.matcher(step.getClass().getSimpleName() + " " + id(step)).find()) {
                    found.add(v);
                    break;
                }
                if (!(step.getParent() instanceof View)) break;
                step = (View) step.getParent();
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) scan(g.getChildAt(i), seen);
        }
    }

    private static boolean inCorner(View v) {
        DisplayMetrics screen = v.getResources().getDisplayMetrics();
        float w = v.getWidth(), h = v.getHeight(), most = 110 * screen.density;
        if (w < 16 * screen.density || h < 16 * screen.density || w > most || h > most) return false;
        int[] at = new int[2];
        v.getLocationOnScreen(at);
        float x = at[0] + w / 2, y = at[1] + h / 2;
        return y > screen.heightPixels * 0.82f && y < screen.heightPixels
                && (x > 0 && x < screen.widthPixels * 0.25f
                || x > screen.widthPixels * 0.75f && x < screen.widthPixels);
    }

    private static String id(View v) {
        if (v.getId() == View.NO_ID) return "-";
        try {
            return v.getResources().getResourceEntryName(v.getId());
        } catch (RuntimeException e) {
            return "-";
        }
    }

    private static final class Disc extends Drawable {
        private final View view;
        private Pane pane;
        private int size;

        Disc(View view) {
            this.view = view;
        }

        @Override
        public void draw(Canvas canvas) {
            float density = view.getResources().getDisplayMetrics().density;
            int d = Math.round(52 * density);
            float left = (view.getWidth() - d) / 2f, top = (view.getHeight() - d) / 2f;
            float[] at = Stretch.place(view);
            canvas.save();
            canvas.translate(left, top);
            float[] corner = {at[0] + left, at[1] + top};
            if (Liquid.on()) {
                if (pane == null || size != d) {
                    pane = circle(d, density);
                    size = d;
                }
                pane.draw(canvas, corner, 0xFFFFFFFF, 2, 100, 90, 0);
            } else {
                frosted(canvas, corner, d / 2f);
            }
            canvas.restore();
        }

        private static void frosted(Canvas canvas, float[] corner, float r) {
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            Backdrop.Soft soft = Backdrop.blurred(14);
            if (soft != null) {
                BitmapShader wall = new BitmapShader(soft.picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                Matrix m = new Matrix();
                m.setScale(Backdrop.SHRINK, Backdrop.SHRINK);
                m.postTranslate(-corner[0], -corner[1]);
                wall.setLocalMatrix(m);
                paint.setShader(wall);
                canvas.drawCircle(r, r, r, paint);
                paint.setShader(null);
            }
            paint.setColor(0x33FFFFFF);
            canvas.drawCircle(r, r, r, paint);
        }

        private static Pane circle(int d, float density) {
            int n = Math.round(d * Pane.SCALE);
            int[] cover = new int[n * n];
            float r = n / 2f;
            for (int y = 0; y < n; y++) {
                for (int x = 0; x < n; x++) {
                    float inside = r - (float) Math.hypot(x + 0.5f - r, y + 0.5f - r);
                    cover[y * n + x] = (int) (Math.max(0, Math.min(1, inside + 0.5f)) * 255);
                }
            }
            return new Pane(cover, n, n, 0, 0, density);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter filter) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
