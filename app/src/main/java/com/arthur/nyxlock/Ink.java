package com.arthur.nyxlock;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.text.Layout;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.HashMap;
import java.util.WeakHashMap;

/** The part of a digit view that is actually painted: clock views are often much bigger than their digits. */
final class Ink {
    private static final float SCALE = 0.25f;
    private static final WeakHashMap<View, HashMap<String, RectF>> CACHE = new WeakHashMap<>();

    /** Bounds in the view's own coordinates. tall is how much Stretch lengthens the digits. */
    static RectF of(View v, float tall) {
        String key = v.getWidth() + "x" + v.getHeight() + " " + tall + " "
                + (v instanceof TextView ? ((TextView) v).getText() + " " + ((TextView) v).getTextSize()
                        + " " + System.identityHashCode(((TextView) v).getTypeface())
                : v instanceof ImageView ? String.valueOf(System.identityHashCode(((ImageView) v).getDrawable())) : "");
        HashMap<String, RectF> known = CACHE.get(v);
        if (known == null) CACHE.put(v, known = new HashMap<>());
        RectF found = known.get(key);
        if (found == null) {
            Stretch.plain = tall == 1;
            Stretch.measuring = true;
            try {
                found = painted(v, tall);
            } finally {
                Stretch.plain = false;
                Stretch.measuring = false;
            }
            if (found == null) found = letters(v, tall);
            if (found == null) found = new RectF(0, 0, v.getWidth(), v.getHeight() * tall);
            if (known.size() > 3) known.clear(); // the minute changed a few times
            known.put(key, found);
        }
        return new RectF(found);
    }

    /** Draws the view small and looks for the pixels it painted. Null if it cannot be drawn this way. */
    private static RectF painted(View v, float tall) {
        int w = Math.round(v.getWidth() * SCALE), h = Math.round(v.getHeight() * SCALE);
        if (w < 1 || h < 1 || w * h > 4000000) return null;
        Bitmap picture = null;
        try {
            picture = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8);
            Canvas canvas = new Canvas(picture);
            canvas.scale(SCALE, SCALE);
            v.draw(canvas);
            int[] row = new int[w];
            int left = w, top = h, right = -1, bottom = -1;
            for (int y = 0; y < h; y++) {
                picture.getPixels(row, 0, w, 0, y, w, 1);
                for (int x = 0; x < w; x++) {
                    if ((row[x] >>> 24) < 40) continue;
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                    top = Math.min(top, y);
                    bottom = y;
                }
            }
            if (right < 0) return null;
            return new RectF(left / SCALE, top / SCALE, (right + 1) / SCALE, (bottom + 1) / SCALE);
        } catch (RuntimeException e) {
            return null; // glass and blur effects need the real screen
        } finally {
            if (picture != null) picture.recycle();
        }
    }

    private static RectF letters(View v, float tall) {
        if (!(v instanceof TextView)) return null;
        TextView text = (TextView) v;
        Layout layout = text.getLayout();
        if (layout == null) return null;
        Paint paint = text.getPaint();
        Rect zero = new Rect(), b = new Rect();
        paint.getTextBounds("0", 0, 1, zero);
        float extra = (tall - 1) * zero.height();
        RectF all = new RectF();
        String s = text.getText().toString();
        for (int line = 0; line < layout.getLineCount(); line++) {
            paint.getTextBounds(s, layout.getLineStart(line), layout.getLineEnd(line), b);
            if (b.isEmpty()) continue;
            float x = text.getTotalPaddingLeft() + layout.getLineLeft(line);
            float y = text.getTotalPaddingTop() + layout.getLineBaseline(line) + line * extra;
            all.union(x + b.left, y + b.top, x + b.right, y + b.bottom + extra);
        }
        return all.isEmpty() ? null : all;
    }
}
