package com.arthur.nyxlock;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/** A full screen board standing for the lock screen: drag a box to move it, drag its corner to resize. */
final class Arrange {
    static void show(Activity activity, List<Items.Item> items, Function<String, String> name,
                     Consumer<List<Items.Item>> save) {
        float d = activity.getResources().getDisplayMetrics().density;
        Dialog dialog = new Dialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen);
        FrameLayout board = new FrameLayout(activity);
        board.setBackgroundColor(0xFF101418);

        TextView guide = new TextView(activity);
        guide.setText("09:41\nDrag to move, drag the bottom right corner to resize");
        guide.setGravity(Gravity.CENTER_HORIZONTAL);
        guide.setTextColor(0x66FFFFFF);
        guide.setTextSize(18);
        guide.setPadding(0, (int) (110 * d), 0, 0);
        board.addView(guide);

        for (Items.Item item : items) {
            TextView box = new TextView(activity);
            box.setText(name.apply(item.key));
            box.setGravity(Gravity.CENTER);
            box.setTextColor(0xFFFFFFFF);
            GradientDrawable shape = new GradientDrawable();
            shape.setColor(0x44FFFFFF);
            shape.setCornerRadius(18 * d);
            shape.setStroke((int) (1.5f * d), 0x99FFFFFF);
            box.setBackground(shape);
            board.addView(box, new FrameLayout.LayoutParams((int) (item.w * d), (int) (item.h * d)));
            box.setOnTouchListener(new View.OnTouchListener() {
                private float downX, downY, fromX, fromY;
                private int fromW, fromH;
                private boolean resize;

                @Override
                public boolean onTouch(View v, MotionEvent e) {
                    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                        downX = e.getRawX();
                        downY = e.getRawY();
                        fromX = item.x;
                        fromY = item.y;
                        fromW = item.w;
                        fromH = item.h;
                        resize = e.getX() > v.getWidth() - 36 * d && e.getY() > v.getHeight() - 36 * d;
                    } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                        float movedX = e.getRawX() - downX, movedY = e.getRawY() - downY;
                        if (resize) {
                            item.w = Math.max(60, Math.min(400, fromW + Math.round(movedX / d)));
                            item.h = Math.max(48, Math.min(500, fromH + Math.round(movedY / d)));
                            // the top left corner stays where it is
                            item.x = fromX + (item.w - fromW) * d / 2 / board.getWidth();
                            item.y = fromY + (item.h - fromH) * d / 2 / board.getHeight();
                        } else {
                            item.x = Math.max(0, Math.min(1, fromX + movedX / board.getWidth()));
                            item.y = Math.max(0, Math.min(1, fromY + movedY / board.getHeight()));
                            if (Math.abs(item.x - 0.5f) < 0.02f) item.x = 0.5f; // snaps to the centre
                        }
                        place(board, v, item, d);
                    }
                    return true;
                }
            });
            board.post(() -> place(board, box, item, d));
        }

        TextView done = new TextView(activity);
        done.setText("Save");
        done.setTextColor(0xFFFFFFFF);
        done.setTextSize(17);
        GradientDrawable blue = new GradientDrawable();
        blue.setColor(0xFF0A84FF);
        blue.setCornerRadius(24 * d);
        done.setBackground(blue);
        done.setPadding((int) (34 * d), (int) (12 * d), (int) (34 * d), (int) (12 * d));
        done.setOnClickListener(v -> {
            save.accept(items);
            dialog.dismiss();
        });
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        at.bottomMargin = (int) (28 * d);
        board.addView(done, at);

        dialog.setContentView(board);
        WindowManager.LayoutParams window = dialog.getWindow().getAttributes();
        window.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        dialog.getWindow().setAttributes(window);
        dialog.show();
    }

    private static void place(View board, View box, Items.Item item, float d) {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) box.getLayoutParams();
        int w = (int) (item.w * d), h = (int) (item.h * d);
        if (lp.width != w || lp.height != h) {
            lp.width = w;
            lp.height = h;
            box.setLayoutParams(lp);
        }
        box.setTranslationX(item.x * board.getWidth() - w / 2f);
        box.setTranslationY(item.y * board.getHeight() - h / 2f);
    }
}
