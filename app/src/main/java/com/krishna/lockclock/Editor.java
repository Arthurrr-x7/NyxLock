package com.krishna.lockclock;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.graphics.fonts.SystemFonts;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

import de.robv.android.xposed.XposedBridge;

/**
 * Adds a frame with a corner handle around the clock in Xiaomi's own editor:
 * drag inside to move, drag the handle to resize, tap "Aa" for font, width and weight.
 * A plain tap still goes to the editor. Changes are saved as soon as the finger lifts.
 */
final class Editor extends View {
    private static final int NONE = 0, PENDING = 1, MOVE = 2, RESIZE = 3, BUTTON = 4;

    private final Activity activity;
    private final ViewGroup decor;
    private final Class<?> clockType;
    private final Layout layout = new Layout();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF frame = new RectF(), button = new RectF(); // screen coordinates
    private final List<String> fontPaths = new ArrayList<>();
    private String entry; // the style to go back to if Cancel is tapped
    private LinearLayout panel;
    private TextView fontName;
    private SeekBar widthBar, weightBar;
    private int mode;
    private float downX, downY, lastX, lastY, rawDx, rawDy;
    private boolean snapX, snapY; // the clock is being held on a centre line
    private boolean replaying;

    static void attach(Activity activity, Class<?> clockType) {
        ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
        if (of(activity) != null) return;
        Editor editor = new Editor(activity, decor, clockType);
        editor.setElevation(editor.dp(20));
        decor.addView(editor, new FrameLayout.LayoutParams(-1, -1));
        XposedBridge.log("LockClock: editor frame added to " + activity.getClass().getSimpleName());
    }

    static Editor of(Activity activity) {
        View v = activity.getWindow().getDecorView().findViewWithTag("lockclock_editor");
        return v instanceof Editor ? (Editor) v : null;
    }

    private Editor(Activity activity, ViewGroup decor, Class<?> clockType) {
        super(activity);
        this.activity = activity;
        this.decor = decor;
        this.clockType = clockType;
        setTag("lockclock_editor");
        entry = Layout.read(activity);
        layout.decode(entry);
        decor.getViewTreeObserver().addOnPreDrawListener(() -> {
            try {
                refresh();
            } catch (Throwable t) {
                XposedBridge.log(t);
            }
            return true;
        });
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    /** Keeps the preview styled and the frame around it. */
    private void refresh() {
        List<Layout.Digit> digits = Layout.find(decor, clockType);
        layout.apply(digits);
        RectF next = new RectF();
        int screen = getResources().getDisplayMetrics().widthPixels;
        for (Layout.Digit d : digits) {
            RectF r = new RectF(0, 0, d.view.getWidth(), d.view.getHeight());
            if (d.view.getAnimationMatrix() != null) d.view.getAnimationMatrix().mapRect(r);
            Matrix toScreen = new Matrix();
            d.view.transformMatrixToGlobal(toScreen);
            toScreen.mapRect(r);
            // the editor keeps neighbouring previews just off screen
            float[] centre = {d.piece.getWidth() / 2f, d.piece.getHeight() / 2f};
            Matrix pieceToScreen = new Matrix();
            d.piece.transformMatrixToGlobal(pieceToScreen);
            pieceToScreen.mapPoints(centre);
            if (centre[0] > 0 && centre[0] < screen) next.union(r);
        }
        if (!next.equals(frame)) {
            frame.set(next);
            invalidate();
        }
    }

    /** Sees every touch before the editor does. Returns true to keep it from the editor. */
    boolean onActivityTouch(MotionEvent e) {
        if (replaying) return false;
        float x = e.getRawX(), y = e.getRawY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mode = NONE;
                downX = lastX = x;
                downY = lastY = y;
                rawDx = layout.dx;
                rawDy = layout.dy;
                snapX = snapY = false;
                if (panel != null && inside(panel, x, y)) return false;
                if (frame.isEmpty()) return false;
                if (button.contains(x, y)) mode = BUTTON;
                else if (Math.hypot(x - frame.right, y - frame.bottom) < dp(28)) mode = RESIZE;
                else if (frame.contains(x, y)) mode = PENDING;
                return mode == BUTTON || mode == RESIZE;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (mode == PENDING) mode = NONE; // two fingers zoom the wallpaper
                return mode != NONE;
            case MotionEvent.ACTION_MOVE:
                if (mode == PENDING) {
                    if (Math.hypot(x - downX, y - downY) < ViewConfiguration.get(activity).getScaledTouchSlop()) return false;
                    cancelEditorTouch(e);
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    mode = MOVE;
                }
                if (mode == MOVE) move(x - lastX, y - lastY);
                if (mode == RESIZE && !frame.isEmpty()) {
                    // scaling is centred horizontally, so the right edge moves half of the width change
                    layout.sx = clamp(layout.sx + 2 * (x - lastX) / (frame.width() / layout.sx), 0.3f, 1.6f);
                    layout.sy = clamp(layout.sy + (y - lastY) / (frame.height() / layout.sy), 0.3f, 1.6f);
                }
                lastX = x;
                lastY = y;
                if (mode == MOVE || mode == RESIZE) {
                    refresh();
                    syncPanel();
                    return true;
                }
                return mode == BUTTON;
            case MotionEvent.ACTION_UP: {
                snapX = snapY = false;
                invalidate();
                int was = mode;
                mode = NONE;
                if (was == BUTTON) {
                    togglePanel();
                    return true;
                }
                if (was == MOVE || was == RESIZE) {
                    layout.save(activity);
                    return true;
                }
                if (Math.hypot(x - downX, y - downY) < dp(12)) watchEditorButtons(x, y);
                return false;
            }
            default: {
                snapX = snapY = false;
                invalidate();
                boolean ours = mode == MOVE || mode == RESIZE || mode == BUTTON;
                mode = NONE;
                return ours;
            }
        }
    }

    private void move(float x, float y) {
        List<Layout.Digit> digits = Layout.find(decor, clockType);
        if (digits.isEmpty()) return;
        View piece = digits.get(0).piece;
        Matrix toScreen = new Matrix(), toPiece = new Matrix();
        piece.transformMatrixToGlobal(toScreen);
        if (!toScreen.invert(toPiece)) return;
        float[] delta = {x, y};
        toPiece.mapVectors(delta); // allows for the preview being scaled down
        rawDx += delta[0] / piece.getWidth();
        rawDy += delta[1] / piece.getHeight();

        RectF all = Layout.union(digits);
        if (all == null) return;
        float[] o = Layout.origin(piece);
        float centreDx = (o[0] + piece.getWidth() / 2f - all.centerX()) / piece.getWidth();
        float centreDy = (o[1] + piece.getHeight() / 2f - all.top - layout.sy * all.height() / 2) / piece.getHeight();
        boolean nowX = Math.abs(rawDx - centreDx) < 0.025f, nowY = Math.abs(rawDy - centreDy) < 0.015f;
        if (nowX && !snapX || nowY && !snapY) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        snapX = nowX;
        snapY = nowY;
        layout.dx = snapX ? centreDx : rawDx;
        layout.dy = snapY ? centreDy : rawDy;
        invalidate();
    }

    /** Yellow lines through the middle of the preview while the clock is snapped to them. */
    private void drawGuides(Canvas canvas) {
        if (!snapX && !snapY) return;
        List<Layout.Digit> digits = Layout.find(decor, clockType);
        if (digits.isEmpty()) return;
        View piece = digits.get(0).piece;
        Matrix toScreen = new Matrix();
        piece.transformMatrixToGlobal(toScreen);
        RectF preview = new RectF(0, 0, piece.getWidth(), piece.getHeight());
        toScreen.mapRect(preview);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        paint.setColor(0xFFFFD60A);
        if (snapX) canvas.drawLine(preview.centerX(), preview.top, preview.centerX(), preview.bottom, paint);
        if (snapY) canvas.drawLine(preview.left, preview.centerY(), preview.right, preview.centerY(), paint);
    }

    private void cancelEditorTouch(MotionEvent e) {
        MotionEvent cancel = MotionEvent.obtain(e);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        replaying = true;
        try {
            activity.dispatchTouchEvent(cancel);
        } finally {
            replaying = false;
            cancel.recycle();
        }
    }

    /** Cancel undoes this visit's changes, Apply makes them the new starting point. */
    private void watchEditorButtons(float x, float y) {
        String cancel = activity.getString(android.R.string.cancel);
        if (hasText(decor, cancel, x, y)) {
            layout.decode(entry);
            layout.save(activity);
        } else if (hasText(decor, "Apply", x, y)) {
            entry = layout.encode();
            layout.save(activity);
        }
    }

    private static boolean hasText(View v, String text, float x, float y) {
        if (v.getVisibility() != VISIBLE) return false;
        if (v instanceof TextView && text.equalsIgnoreCase(((TextView) v).getText().toString())) return inside(v, x, y);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                if (hasText(g.getChildAt(i), text, x, y)) return true;
            }
        }
        return false;
    }

    private static boolean inside(View v, float x, float y) {
        int[] at = new int[2];
        v.getLocationOnScreen(at);
        Rect r = new Rect(at[0], at[1], at[0] + v.getWidth(), at[1] + v.getHeight());
        return v.isShown() && r.contains((int) x, (int) y);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (frame.isEmpty()) {
            button.setEmpty();
            return;
        }
        int[] at = new int[2];
        getLocationOnScreen(at);
        canvas.translate(-at[0], -at[1]);
        drawGuides(canvas);

        float corner = dp(22);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(dp(1.5f));
        paint.setColor(0xCCFFFFFF);
        canvas.drawRoundRect(frame, corner, corner, paint);
        // thick curved handle on the bottom right corner
        paint.setStrokeWidth(dp(5));
        paint.setColor(0xFFFFFFFF);
        canvas.drawArc(frame.right - 2 * corner, frame.bottom - 2 * corner, frame.right, frame.bottom, 10, 70, false, paint);

        float r = dp(14), cx = frame.right, cy = frame.top;
        button.set(cx - r, cy - r, cx + r, cy + r);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xE6000000);
        canvas.drawCircle(cx, cy, r, paint);
        paint.setColor(0xFFFFFFFF);
        paint.setTextSize(dp(13));
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("Aa", cx, cy + dp(4.5f), paint);
    }

    private void togglePanel() {
        if (panel != null) {
            decor.removeView(panel);
            panel = null;
            return;
        }
        loadFonts();
        panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) dp(16);
        panel.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF21C1C1E);
        bg.setCornerRadius(dp(24));
        panel.setBackground(bg);
        panel.setClickable(true);

        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(chip("‹", () -> stepFont(-1)));
        fontName = label("");
        fontName.setGravity(Gravity.CENTER);
        row.addView(fontName, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(chip("›", () -> stepFont(1)));
        panel.addView(row);

        panel.addView(label("Width"));
        widthBar = slider(130, p -> layout.sx = 0.3f + p / 100f);
        panel.addView(widthBar);
        panel.addView(label("Weight (far left keeps the original)"));
        weightBar = slider(801, p -> layout.weight = p == 0 ? 0 : 99 + p);
        panel.addView(weightBar);

        LinearLayout buttons = new LinearLayout(activity);
        buttons.setGravity(Gravity.END);
        buttons.addView(chip("Reset", () -> {
            layout.reset();
            changed();
        }));
        buttons.addView(chip("Close", this::togglePanel));
        panel.addView(buttons);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        lp.setMargins(pad / 2, 0, pad / 2, (int) dp(24));
        panel.setElevation(dp(30));
        decor.addView(panel, lp);
        syncPanel();
    }

    private void changed() {
        refresh();
        syncPanel();
        layout.save(activity);
    }

    private void syncPanel() {
        if (panel == null) return;
        widthBar.setProgress(Math.round((layout.sx - 0.3f) * 100));
        weightBar.setProgress(layout.weight == 0 ? 0 : layout.weight - 99);
        String name = layout.font.isEmpty() ? "Original font"
                : new File(layout.font).getName().replaceAll("\\.[ot]t[fc]$", "");
        fontName.setText(name);
    }

    private void loadFonts() {
        if (!fontPaths.isEmpty()) return;
        TreeMap<String, String> byName = new TreeMap<>();
        for (android.graphics.fonts.Font f : SystemFonts.getAvailableFonts()) {
            File file = f.getFile();
            // Noto files are mostly for other scripts and have no clock digits of their own
            if (file == null || file.getName().startsWith("Noto") || file.getName().contains("Italic")
                    || file.getName().contains("Emoji")) continue;
            byName.put(file.getName(), file.getPath());
        }
        fontPaths.add("");
        fontPaths.addAll(byName.values());
    }

    private void stepFont(int step) {
        int i = Math.max(0, fontPaths.indexOf(layout.font));
        layout.font = fontPaths.get((i + step + fontPaths.size()) % fontPaths.size());
        changed();
    }

    private TextView label(String text) {
        TextView v = new TextView(activity);
        v.setText(text);
        v.setTextColor(0xFFFFFFFF);
        v.setTextSize(14);
        return v;
    }

    private TextView chip(String text, Runnable action) {
        TextView v = label(text);
        v.setTextSize(16);
        v.setPadding((int) dp(16), (int) dp(8), (int) dp(16), (int) dp(8));
        v.setOnClickListener(x -> action.run());
        return v;
    }

    private interface Progress {
        void set(int value);
    }

    private SeekBar slider(int max, Progress onChange) {
        SeekBar bar = new SeekBar(activity);
        bar.setMax(max);
        bar.setPadding((int) dp(8), (int) dp(10), (int) dp(8), (int) dp(14));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int value, boolean fromUser) {
                if (!fromUser) return;
                onChange.set(value);
                refresh();
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                layout.save(activity);
            }
        });
        return bar;
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
