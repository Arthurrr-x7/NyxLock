package com.arthur.nyxlock;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The widget editor: a full screen picture of the lock screen. Drag a widget to move it, drag its bottom
 * right corner to resize, tap its cross to remove it.
 */
final class Arrange {
    private final Activity activity;
    private final List<Items.Item> items;
    private final List<View> boxes = new ArrayList<>();
    private final FrameLayout board, layer;
    private final float d;

    static void show(Activity activity, List<Items.Item> items, Consumer<List<Items.Item>> save) {
        new Arrange(activity, items).open(save);
    }

    private Arrange(Activity activity, List<Items.Item> items) {
        this.activity = activity;
        this.items = new ArrayList<>(items);
        board = new FrameLayout(activity);
        layer = new FrameLayout(activity);
        d = activity.getResources().getDisplayMetrics().density;
    }

    private void open(Consumer<List<Items.Item>> save) {
        Dialog dialog = new Dialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen);
        board.setBackgroundColor(0xFF101418);
        Backdrop.refresh(activity);
        Backdrop.Soft wall = Backdrop.blurred(0);
        if (wall != null) {
            ImageView back = new ImageView(activity);
            back.setImageBitmap(wall.picture);
            back.setScaleType(ImageView.ScaleType.CENTER_CROP);
            board.addView(back, new FrameLayout.LayoutParams(-1, -1));
        }
        TextView guide = text("09:41", 64, 0xAAFFFFFF);
        guide.setGravity(Gravity.CENTER_HORIZONTAL);
        guide.setPadding(0, (int) (80 * d), 0, 0);
        board.addView(guide, new FrameLayout.LayoutParams(-1, -2));
        board.addView(layer, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout bar = new LinearLayout(activity);
        bar.addView(pill("Cancel", 0xCC333333, dialog::dismiss));
        bar.addView(pill("Add", 0xCC333333, this::openSheet));
        bar.addView(pill("Save", 0xFF3482FF, () -> {
            save.accept(items);
            dialog.dismiss();
        }));
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        at.bottomMargin = (int) (28 * d);
        board.addView(bar, at);

        dialog.setContentView(board);
        WindowManager.LayoutParams window = dialog.getWindow().getAttributes();
        window.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        dialog.getWindow().setAttributes(window);
        dialog.show();
        board.post(this::rebuild); // the board has a size by then
    }

    /** The ColorOS style Add widget sheet; what is picked lands in the first free place below the clock. */
    private void openSheet() {
        WidgetSheet.show(activity, items, item -> {
            Items.placeFree(items, item, board.getWidth() / d, board.getHeight() / d);
            items.add(item);
            rebuild();
        });
    }

    private TextView text(String s, int size, int colour) {
        TextView v = new TextView(activity);
        v.setText(s);
        v.setTextSize(size);
        v.setTextColor(colour);
        return v;
    }

    private View pill(String label, int colour, Runnable action) {
        TextView v = text(label, 16, 0xFFFFFFFF);
        GradientDrawable g = new GradientDrawable();
        g.setColor(colour);
        g.setCornerRadius(24 * d);
        v.setBackground(g);
        v.setPadding((int) (26 * d), (int) (12 * d), (int) (26 * d), (int) (12 * d));
        v.setOnClickListener(x -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = lp.rightMargin = (int) (6 * d);
        v.setLayoutParams(lp);
        return v;
    }

    private void rebuild() {
        layer.removeAllViews();
        boxes.clear();
        if (items.isEmpty()) {
            // the empty widget area under the clock: tap it to add the first one
            TextView empty = text("+  Widget", 15, 0xDDFFFFFF);
            empty.setGravity(Gravity.CENTER);
            GradientDrawable outline = new GradientDrawable();
            outline.setColor(0x1FFFFFFF);
            outline.setCornerRadius(22 * d);
            outline.setStroke((int) (1.5f * d), 0x80FFFFFF, 6 * d, 4 * d);
            empty.setBackground(outline);
            empty.setOnClickListener(v -> openSheet());
            FrameLayout.LayoutParams at = new FrameLayout.LayoutParams((int) (230 * d), (int) (96 * d),
                    Gravity.CENTER_HORIZONTAL);
            at.topMargin = (int) (board.getHeight() * 0.55f);
            layer.addView(empty, at);
        }
        for (Items.Item item : items) {
            FrameLayout box = new FrameLayout(activity);
            box.setBackground(frame(false));
            Drawable preview = Catalog.picture(activity, item.key);
            if (preview != null) {
                ImageView image = new ImageView(activity);
                image.setImageDrawable(preview);
                box.addView(image, new FrameLayout.LayoutParams(-1, -1));
            }
            TextView name = text(Catalog.name(activity, item.key), 13, 0xFFFFFFFF);
            name.setShadowLayer(4 * d, 0, d, 0xCC000000);
            name.setGravity(Gravity.CENTER);
            box.addView(name, new FrameLayout.LayoutParams(-1, -1));
            // a minus badge in the corner, as ColorOS shows on a widget being edited
            TextView minus = text("\u2212", 18, 0xFFFFFFFF);
            minus.setGravity(Gravity.CENTER);
            GradientDrawable dot = new GradientDrawable();
            dot.setShape(GradientDrawable.OVAL);
            dot.setColor(0xE6555558);
            dot.setStroke((int) (1.5f * d), 0x66FFFFFF);
            minus.setBackground(dot);
            minus.setOnClickListener(v -> {
                items.remove(item);
                rebuild();
            });
            FrameLayout.LayoutParams badge = new FrameLayout.LayoutParams((int) (26 * d), (int) (26 * d));
            badge.leftMargin = badge.topMargin = (int) (4 * d);
            box.addView(minus, badge);
            drag(box, item);
            boxes.add(box);
            layer.addView(box, new FrameLayout.LayoutParams((int) (item.w * d), (int) (item.h * d)));
            place(box, item);
        }
        mark();
    }

    private void drag(View box, Items.Item item) {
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
                    place(v, item);
                    mark();
                }
                return true;
            }
        });
    }

    private void place(View box, Items.Item item) {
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

    /** Red round a widget that covers another. */
    private void mark() {
        for (int i = 0; i < items.size(); i++) {
            boolean covers = false;
            for (int j = 0; j < items.size(); j++) {
                covers |= i != j && Items.overlap(items.get(i), items.get(j), board.getWidth() / d, board.getHeight() / d);
            }
            boxes.get(i).setBackground(frame(covers));
        }
    }

    private GradientDrawable frame(boolean bad) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x33FFFFFF);
        g.setCornerRadius(18 * d);
        g.setStroke((int) (2 * d), bad ? 0xFFFF453A : 0x99FFFFFF);
        return g;
    }
}
