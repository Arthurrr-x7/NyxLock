package com.arthur.nyxlock;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Turns any clock or date view into glass: whatever the view would draw is used only as a shape.
 * Xiaomi's blend effect is kept off these views, or it paints over the glass a few seconds later.
 */
final class Liquid {
    private static final class Pane {
        String key, outline;
        Glass.Shape shape; // only the painted part of the view, starting at left, top
        int left, top;
        boolean solid;     // a filled rectangle such as a picture: left as it is
        Bitmap picture;
    }

    private static final class Call {
        final Method method;
        final Object[] args;

        Call(Method method, Object[] args) {
            this.method = method;
            this.args = args;
        }
    }

    private static final WeakHashMap<View, Pane> PANES = new WeakHashMap<>();
    /** The glass views and the layers around them: Xiaomi's blur calls on these are held back. */
    private static final Set<View> HELD = Collections.newSetFromMap(new WeakHashMap<>());
    /** The blur calls Xiaomi made on each view, to give its effect back when glass is turned off. */
    private static final WeakHashMap<View, List<Call>> EFFECTS = new WeakHashMap<>();
    private static final Set<Class<?>> DRAWS = new java.util.HashSet<>();
    private static boolean capturing, replaying, told;

    static void hook() {
        String[] names = {"setMiViewBlurMode", "setMiBackgroundBlurMode", "setMiBackgroundBlurRadius",
                "addMiBackgroundBlendColor", "setMiBackgroundBlendColors", "clearMiBackgroundBlendColor"};
        for (String name : names) {
            try {
                int n = XposedBridge.hookAllMethods(View.class, name, blurCall).size();
                XposedBridge.log("NyxLock: " + name + " x" + n);
            } catch (Throwable t) {
                XposedBridge.log("NyxLock: cannot watch " + name + ": " + t);
            }
        }
        hookDraw(View.class);
    }

    private static final XC_MethodHook blurCall = new XC_MethodHook() {
        @Override
        protected void beforeHookedMethod(MethodHookParam p) {
            // the maps are only safe on the main thread, which is where the clock lives
            if (replaying || Looper.myLooper() != Looper.getMainLooper()) return;
            View v = (View) p.thisObject;
            Method method = (Method) p.method;
            List<Call> calls = EFFECTS.get(v);
            if (calls == null) EFFECTS.put(v, calls = new ArrayList<>());
            boolean clears = method.getName().startsWith("clear");
            boolean adds = method.getName().startsWith("add");
            for (int i = calls.size() - 1; i >= 0; i--) {
                String old = calls.get(i).method.getName();
                if (clears && old.contains("BlendColor") || !adds && old.equals(method.getName())) calls.remove(i);
            }
            if (!clears && calls.size() < 24) calls.add(new Call(method, p.args.clone()));
            if (!HELD.contains(v) || clears) return;
            if (!told) {
                told = true;
                XposedBridge.log("NyxLock: held back " + method.getName() + " on " + v.getClass().getName());
            }
            Class<?> returns = method.getReturnType();
            p.setResult(returns == boolean.class ? Boolean.FALSE : returns == int.class ? Integer.valueOf(0) : null);
        }
    };

    private static final XC_MethodHook drawCall = new XC_MethodHook() {
        @Override
        protected void beforeHookedMethod(MethodHookParam p) {
            View v = (View) p.thisObject;
            if (capturing || Stretch.measuring || Looper.myLooper() != Looper.getMainLooper()) return;
            Pane pane = PANES.get(v);
            if (pane == null) return;
            try {
                if (paint(v, pane, (Canvas) p.args[0])) p.setResult(null);
            } catch (Throwable t) {
                XposedBridge.log(t); // the view draws itself instead
            }
        }
    };

    /** Some clock views have their own draw, which has to be caught as well as View's. */
    private static void hookDraw(Class<?> type) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            if (!DRAWS.add(c)) return;
            try {
                XposedBridge.hookMethod(c.getDeclaredMethod("draw", Canvas.class), drawCall);
            } catch (NoSuchMethodException ignored) {
                // this class draws the way its parent does
            } catch (Throwable t) {
                XposedBridge.log("NyxLock: cannot hook draw of " + c.getName() + ": " + t);
            }
            if (c == View.class) return;
        }
    }

    static boolean on() {
        return Layout.glassOn && Look.selected;
    }

    /** Called every frame: moving the clock changes what shows through. */
    static void apply(List<Layout.Digit> digits) {
        if (!on()) {
            if (PANES.isEmpty() && HELD.isEmpty()) return;
            List<View> were = new ArrayList<>(HELD);
            List<View> drawn = new ArrayList<>(PANES.keySet());
            HELD.clear();
            PANES.clear();
            for (View v : were) giveBack(v);
            for (View v : drawn) v.invalidate();
            return;
        }
        if (digits.isEmpty()) return;
        List<View> pieces = new ArrayList<>(), targets = new ArrayList<>();
        for (Layout.Digit d : digits) {
            if (!pieces.contains(d.piece)) pieces.add(d.piece);
        }
        for (View piece : pieces) leaves(piece, targets);
        for (View date : Layout.dates(digits)) leaves(date, targets);
        Backdrop.refresh(digits.get(0).view.getContext());
        for (View v : targets) {
            Pane pane = PANES.get(v);
            if (pane == null) {
                PANES.put(v, pane = new Pane());
                hookDraw(v.getClass());
                v.invalidate();
            }
            // the layers around the view can carry the effect too
            View step = v;
            while (true) {
                if (HELD.add(step)) takeOff(step);
                if (pieces.contains(step) || !(step.getParent() instanceof View)) break;
                step = (View) step.getParent();
            }
            if (!key(v).equals(pane.key)) v.invalidate();
        }
    }

    private static void leaves(View v, List<View> out) {
        if (v.getVisibility() != View.VISIBLE || v.getWidth() == 0 || v.getHeight() == 0 || Layout.isSheet(v)
                || v.getClass().getSimpleName().contains("Signature") || Layout.isSignature(v)) return;
        if (v instanceof ViewGroup && ((ViewGroup) v).getChildCount() > 0) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) leaves(g.getChildAt(i), out);
        } else if (!v.willNotDraw() && !out.contains(v)
                && !(v instanceof TextView && ((TextView) v).getText().length() == 0)) {
            out.add(v);
        }
    }

    private static void takeOff(View v) {
        List<Call> calls = EFFECTS.get(v);
        if (calls == null) return; // Xiaomi never put an effect on this one
        replaying = true;
        try {
            for (String name : new String[]{"setMiViewBlurMode", "setMiBackgroundBlurMode"}) {
                try {
                    de.robv.android.xposed.XposedHelpers.callMethod(v, name, 0);
                } catch (Throwable ignored) {
                    // not on this ROM
                }
            }
            try {
                de.robv.android.xposed.XposedHelpers.callMethod(v, "clearMiBackgroundBlendColor");
            } catch (Throwable ignored) {
                // not on this ROM
            }
        } finally {
            replaying = false;
        }
        v.invalidate();
    }

    private static void giveBack(View v) {
        List<Call> calls = EFFECTS.get(v);
        if (calls == null) return;
        replaying = true;
        try {
            for (Call call : calls) call.method.invoke(v, call.args);
        } catch (Throwable t) {
            XposedBridge.log("NyxLock: could not restore the effect: " + t);
        } finally {
            replaying = false;
        }
        v.invalidate();
    }

    private static String outline(View v) {
        String what = v instanceof TextView
                ? ((TextView) v).getText() + " " + ((TextView) v).getTextSize() + " "
                + System.identityHashCode(((TextView) v).getTypeface())
                : v instanceof android.widget.ImageView
                ? String.valueOf(System.identityHashCode(((android.widget.ImageView) v).getDrawable())) : "";
        return what + " " + v.getWidth() + "x" + v.getHeight() + " " + Stretch.tall(v);
    }

    private static String key(View v) {
        float[] at = Stretch.place(v);
        int own = v instanceof TextView ? ((TextView) v).getCurrentTextColor() : 0;
        return outline(v) + " " + own + " " + Math.round(at[0] / 2) + "," + Math.round(at[1] / 2) + " "
                + Backdrop.version + " " + Look.encode();
    }

    private static boolean paint(View v, Pane pane, Canvas canvas) {
        int w = v.getWidth(), h = v.getHeight();
        if (w < 1 || h < 1 || w * h > 4000000) return false;
        String outline = outline(v);
        if (!outline.equals(pane.outline)) {
            cut(v, pane, w, h);
            pane.outline = outline;
            pane.key = null;
        }
        if (pane.solid || pane.shape == null) return false;
        String key = key(v);
        if (!key.equals(pane.key)) {
            Backdrop.soften(Look.blur);
            float[] at = Stretch.place(v);
            int colour = Look.colour != 0 ? Look.colour
                    : v instanceof TextView ? ((TextView) v).getCurrentTextColor() : 0xFFFFFFFF;
            int[] painted = Glass.paint(pane.shape, colour, Backdrop.pixels, Backdrop.width, Backdrop.height,
                    (at[0] + pane.left) / Backdrop.SHRINK, (at[1] + pane.top) / Backdrop.SHRINK,
                    1f / Backdrop.SHRINK, Look.bend / 100f, Look.clear / 100f, Look.tint / 100f);
            pane.picture = Bitmap.createBitmap(painted, pane.shape.w, pane.shape.h, Bitmap.Config.ARGB_8888);
            pane.key = key;
        }
        canvas.drawBitmap(pane.picture, pane.left, pane.top, new Paint(Paint.FILTER_BITMAP_FLAG));
        return true;
    }

    /** Draws the view off screen and keeps the part of it that has anything in it. */
    private static void cut(View v, Pane pane, int w, int h) {
        pane.shape = null;
        pane.solid = false;
        Bitmap picture = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        int[] all = new int[w * h];
        capturing = true;
        try {
            if (v instanceof TextView && ((TextView) v).getLayout() != null) {
                letters((TextView) v, new Canvas(picture));
            } else {
                v.draw(new Canvas(picture));
            }
            picture.getPixels(all, 0, w, 0, 0, w, h);
        } catch (RuntimeException e) {
            XposedBridge.log("NyxLock: no shape for " + v.getClass().getName() + ": " + e);
            pane.solid = true;
            return;
        } finally {
            capturing = false;
            picture.recycle();
        }
        int left = w, top = h, right = -1, bottom = -1, strongest = 0, filled = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int a = all[y * w + x] >>> 24;
                if (a < 8) continue;
                filled++;
                strongest = Math.max(strongest, a);
                left = Math.min(left, x);
                right = Math.max(right, x);
                top = Math.min(top, y);
                bottom = y;
            }
        }
        if (right < 0) return;
        int cw = right - left + 1, ch = bottom - top + 1;
        if (cw > 200 && ch > 200 && filled > cw * ch * 0.85f) {
            pane.solid = true;
            return;
        }
        int[] cover = new int[cw * ch];
        for (int y = 0; y < ch; y++) {
            for (int x = 0; x < cw; x++) {
                // a faint original colour must not make faint glass
                cover[y * cw + x] = Math.min(255, (all[(y + top) * w + x + left] >>> 24) * 255 / strongest);
            }
        }
        pane.left = left;
        pane.top = top;
        pane.shape = Glass.shape(cover, cw, ch);
    }

    private static void letters(TextView v, Canvas canvas) {
        float tall = Stretch.tall(v);
        Paint paint = v.getPaint();
        int colour = paint.getColor();
        Shader shader = paint.getShader();
        paint.setShader(null);
        try {
            if (tall != 1) {
                Stretch.draw(v, canvas, tall, 0xFFFFFFFF);
            } else {
                paint.setColor(0xFFFFFFFF);
                android.text.Layout layout = v.getLayout();
                canvas.translate(v.getTotalPaddingLeft() - v.getScrollX(), v.getTotalPaddingTop() - v.getScrollY());
                layout.draw(canvas);
            }
        } finally {
            paint.setColor(colour);
            paint.setShader(shader);
        }
    }
}
