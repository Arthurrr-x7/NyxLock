package com.arthur.nyxlock;

import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.format.DateFormat;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Date;
import java.util.List;
import java.util.function.Consumer;

/**
 * The "Add widget" sheet, laid out like ColorOS 17's: a handle and a title, a grid of quick picks,
 * then one row per app with its widget count. A row opens to show that app's widgets; tapping one adds it.
 */
final class WidgetSheet {
    private static final int COLUMNS = 3;
    private final Context context;
    private final List<Items.Item> items;
    private final Consumer<Items.Item> picked;
    private final float d;
    private Dialog dialog;

    static void show(Context context, List<Items.Item> items, Consumer<Items.Item> picked) {
        new WidgetSheet(context, items, picked).open();
    }

    private WidgetSheet(Context context, List<Items.Item> items, Consumer<Items.Item> picked) {
        this.context = context;
        this.items = items;
        this.picked = picked;
        d = context.getResources().getDisplayMetrics().density;
    }

    private void open() {
        DisplayMetrics screen = context.getResources().getDisplayMetrics();
        dialog = new Dialog(context, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);

        LinearLayout sheet = new LinearLayout(context);
        sheet.setOrientation(LinearLayout.VERTICAL);
        float r = 28 * d;
        GradientDrawable back = new GradientDrawable();
        back.setColor(0xFF1C1C1E);
        back.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        sheet.setBackground(back);

        View handle = new View(context);
        handle.setBackground(round(0x40FFFFFF, 2));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams((int) (36 * d), (int) (4 * d));
        hp.gravity = Gravity.CENTER_HORIZONTAL;
        hp.topMargin = (int) (8 * d);
        sheet.addView(handle, hp);

        TextView title = text("Add widget", 17, 0xFFFFFFFF);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, (int) (16 * d), 0, (int) (14 * d));
        sheet.addView(title, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding((int) (16 * d), 0, (int) (16 * d), (int) (28 * d));
        styleChoice(list);
        quickPicks(list);
        for (Catalog.Group group : Catalog.groups(context)) {
            if (Catalog.forLockScreen(group)) app(list, group);
        }
        list.setLayoutTransition(new android.animation.LayoutTransition()); // rows slide open

        ScrollView scroll = new ScrollView(context);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(list);
        sheet.addView(scroll, new LinearLayout.LayoutParams(-1, (int) (screen.heightPixels * 0.56f)));

        dialog.setContentView(sheet);
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(0));
        window.setGravity(Gravity.BOTTOM);
        window.setWindowAnimations(android.R.style.Animation_InputMethod); // slides up and down
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setDimAmount(0.5f);
        dialog.show();
    }

    private void styleChoice(LinearLayout list) {
        LinearLayout row = new LinearLayout(context);
        row.setBackground(round(0x14FFFFFF, 18));
        row.setPadding((int) (3 * d), (int) (3 * d), (int) (3 * d), (int) (3 * d));
        TextView[] both = {text("Liquid Glass", 13, 0xFFFFFFFF), text("Blend", 13, 0xFFFFFFFF)};
        int now = android.provider.Settings.Secure.getInt(context.getContentResolver(), Widgets.STYLE, 0);
        for (int i = 0; i < both.length; i++) {
            final int index = i;
            both[i].setGravity(Gravity.CENTER);
            both[i].setBackground(i == now ? round(0x40FFFFFF, 15) : null);
            both[i].setOnClickListener(v -> {
                try {
                    android.provider.Settings.Secure.putInt(context.getContentResolver(), Widgets.STYLE, index);
                } catch (Throwable t) {
                    Toast.makeText(context, "Could not save the style", Toast.LENGTH_SHORT).show();
                    return;
                }
                for (int j = 0; j < both.length; j++) both[j].setBackground(j == index ? round(0x40FFFFFF, 15) : null);
            });
            row.addView(both[i], new LinearLayout.LayoutParams(0, (int) (32 * d), 1));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = (int) (14 * d);
        list.addView(row, lp);
    }

    /** Our own widgets first, as in the video: round tiles with the name underneath. */
    private void quickPicks(LinearLayout list) {
        LinearLayout row = new LinearLayout(context);
        for (String key : Catalog.OURS) {
            LinearLayout cell = cell();
            TextView tile = text(glyph(key), 22, 0xFFFFFFFF);
            tile.setGravity(Gravity.CENTER);
            tile.setBackground(round(0x26FFFFFF, 20));
            cell.addView(tile, new LinearLayout.LayoutParams((int) (64 * d), (int) (64 * d)));
            cell.addView(caption(Catalog.name(context, key)));
            cell.setOnClickListener(v -> pick(key));
            row.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
        }
        for (int i = Catalog.OURS.length; i < COLUMNS; i++) row.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1));
        list.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    private String glyph(String key) {
        if (key.equals("date")) return DateFormat.format("d", new Date()).toString();
        if (key.equals("alarm")) return "⏰";
        return "⚡";
    }

    /** An app row: icon, name, how many widgets, and a chevron. Opens in place. */
    private void app(LinearLayout list, Catalog.Group group) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, (int) (10 * d), 0, (int) (10 * d));
        ImageView icon = new ImageView(context);
        icon.setImageDrawable(group.icon);
        row.addView(icon, new LinearLayout.LayoutParams((int) (40 * d), (int) (40 * d)));
        TextView name = text(group.label, 16, 0xFFFFFFFF);
        name.setSingleLine();
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(0, -2, 1);
        np.leftMargin = (int) (14 * d);
        row.addView(name, np);
        row.addView(text(String.valueOf(group.keys.size()), 14, 0x99FFFFFF));
        TextView chevron = text("▾", 16, 0x99FFFFFF);
        chevron.setPadding((int) (8 * d), 0, (int) (4 * d), 0);
        row.addView(chevron);
        list.addView(row, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(View.GONE);
        body.setPadding(0, (int) (2 * d), 0, (int) (8 * d));
        list.addView(body, new LinearLayout.LayoutParams(-1, -2));

        row.setOnClickListener(v -> {
            boolean open = body.getVisibility() != View.VISIBLE;
            if (open && body.getChildCount() == 0) fillApp(body, group); // previews load on first open
            body.setVisibility(open ? View.VISIBLE : View.GONE);
            chevron.setText(open ? "▴" : "▾");
        });
    }

    private void fillApp(LinearLayout body, Catalog.Group group) {
        LinearLayout row = null;
        int column = 0;
        for (String key : group.keys) {
            if (row == null || column == COLUMNS) {
                row = new LinearLayout(context);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
                rp.topMargin = (int) (6 * d);
                body.addView(row, rp);
                column = 0;
            }
            LinearLayout cell = cell();
            previewCard(cell, key);
            cell.addView(caption(Catalog.shortName(context, key)));
            cell.setOnClickListener(v -> pick(key));
            row.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
            column++;
        }
        // the last row keeps its cells as wide as the others
        while (row != null && column > 0 && column < COLUMNS) {
            row.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1));
            column++;
        }
    }

    /** The widget's own preview in a rounded card. */
    private void previewCard(LinearLayout cell, String key) {
        ImageView image = new ImageView(context);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setBackground(round(0x1FFFFFFF, 18));
        int pad = (int) (8 * d);
        image.setPadding(pad, pad, pad, pad);
        Drawable preview = Catalog.picture(context, key);
        if (preview != null) image.setImageDrawable(preview);
        cell.addView(image, new LinearLayout.LayoutParams(-1, (int) (84 * d)));
    }

    private void pick(String key) {
        for (Items.Item item : items) {
            if (item.key.equals(key)) {
                Toast.makeText(context, "Already on the lock screen", Toast.LENGTH_SHORT).show();
                return;
            }
        }
        dialog.dismiss();
        picked.accept(Catalog.create(context, key));
    }

    private LinearLayout cell() {
        LinearLayout cell = new LinearLayout(context);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding((int) (4 * d), 0, (int) (4 * d), 0);
        return cell;
    }

    private TextView caption(String s) {
        TextView v = text(s, 11, 0xB3FFFFFF);
        v.setGravity(Gravity.CENTER);
        v.setMaxLines(2);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        v.setPadding(0, (int) (6 * d), 0, (int) (8 * d));
        return v;
    }

    private TextView text(String s, int size, int colour) {
        TextView v = new TextView(context);
        v.setText(s);
        v.setTextSize(size);
        v.setTextColor(colour);
        return v;
    }

    private GradientDrawable round(int colour, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(colour);
        g.setCornerRadius(radiusDp * d);
        return g;
    }
}
