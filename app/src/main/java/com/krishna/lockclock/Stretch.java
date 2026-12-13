package com.krishna.lockclock;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.text.Layout;
import android.view.View;
import android.widget.TextView;

import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Makes digits taller the way tall phone clocks do: only two narrow bands of each glyph are
 * lengthened, so curves and stroke thickness keep their shape.
 */
final class Stretch {
    private static final String GLASS = "com.miui.clock.MiuiTextGlassView";
    private static final WeakHashMap<View, Float> TALL = new WeakHashMap<>();
    private static boolean hooked;

    static void hook(ClassLoader loader) {
        try {
            XposedHelpers.findAndHookMethod(GLASS, loader, "onDraw", Canvas.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    Float tall = TALL.get((View) p.thisObject);
                    if (tall == null) return;
                    try {
                        draw((TextView) p.thisObject, (Canvas) p.args[0], tall);
                        p.setResult(null);
                    } catch (Throwable t) {
                        XposedBridge.log(t); // MIUI's own drawing runs instead
                    }
                }
            });
            hooked = true;
        } catch (Throwable t) {
            XposedBridge.log("LockClock: tall digits unavailable: " + t);
        }
    }

    static boolean supports(View v) {
        if (!hooked) return false;
        for (Class<?> c = v.getClass(); c != null; c = c.getSuperclass()) {
            if (c.getName().equals(GLASS)) return true;
        }
        return false;
    }

    static void set(View v, float tall) {
        Float old = TALL.get(v);
        if (tall == 1) {
            if (old == null) return;
            TALL.remove(v);
        } else {
            if (old != null && Math.abs(old - tall) < 0.005f) return;
            TALL.put(v, tall);
        }
        v.invalidate();
    }

    private static void draw(TextView v, Canvas canvas, float tall) {
        Layout layout = v.getLayout();
        Paint paint = v.getPaint();
        int colour = paint.getColor();
        paint.setColor(v.getCurrentTextColor());
        Rect zero = new Rect();
        paint.getTextBounds("0", 0, 1, zero);
        float height = zero.height(), extra = (tall - 1) * height;
        String text = v.getText().toString();
        for (int line = 0; line < layout.getLineCount(); line++) {
            float baseline = v.getTotalPaddingTop() + layout.getLineBaseline(line) + line * extra;
            for (int i = layout.getLineStart(line); i < layout.getLineEnd(line); i++) {
                char c = text.charAt(i);
                if (Character.isWhitespace(c)) continue;
                float x = v.getTotalPaddingLeft() + layout.getPrimaryHorizontal(i);
                Path glyph = new Path();
                paint.getTextPath(text, i, i + 1, x, baseline, glyph);
                if (Character.isDigit(c)) {
                    canvas.drawPath(lengthen(glyph, baseline + zero.top, height, extra), paint);
                } else {
                    glyph.offset(0, extra / 2); // the colon moves to the middle and keeps round dots
                    canvas.drawPath(glyph, paint);
                }
            }
        }
        paint.setColor(colour);
    }

    private static Path lengthen(Path glyph, float top, float height, float extra) {
        float[] points = glyph.approximate(0.3f); // fraction, x, y for each point
        Path out = new Path();
        out.setFillType(glyph.getFillType());
        for (int i = 0; i < points.length; i += 3) {
            float at = (points[i + 2] - top) / height;
            float y = points[i + 2] + extra / 2 * (ramp(at, 0.28f) + ramp(at, 0.66f));
            // two points with the same fraction mark the start of a new outline
            if (i == 0 || points[i] == points[i - 3]) out.moveTo(points[i + 1], y);
            else out.lineTo(points[i + 1], y);
        }
        return out;
    }

    private static float ramp(float at, float from) {
        return Math.max(0, Math.min(1, (at - from) / 0.08f));
    }
}
