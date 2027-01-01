package io.local.accpanel;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import io.github.rootleaf.ui.ThemePack;

/** Opaque review sheets share the active palette, with actions reachable at large type. */
final class CareDialog {
    private final Activity activity;
    private final ThemePack theme;
    private final LinearLayout content;
    private final ScrollView scroll;
    private AlertDialog dialog;
    private boolean handled;

    static boolean needsScroll(Activity activity) {
        Configuration c = activity.getResources().getConfiguration();
        return c.screenHeightDp < 460 || c.screenWidthDp < 340 || c.fontScale >= 1.5f;
    }

    CareDialog(Activity activity) {
        this.activity = activity;
        theme = ThemePack.load(activity, true);
        scroll = new ScrollView(activity);
        content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(20), dp(20), dp(18));
        scroll.addView(content);
    }

    private int dp(int n) { return Math.round(n * activity.getResources().getDisplayMetrics().density); }

    CareDialog setTitle(String title) {
        TextView heading = new TextView(activity);
        heading.setText(title);
        heading.setTextColor(theme.ink);
        heading.setTextSize(21);
        heading.setPadding(0, 0, 0, dp(8));
        heading.setTypeface(theme.titleFace);
        if (Build.VERSION.SDK_INT >= 28) {
            heading.setAccessibilityHeading(true);
            scroll.setAccessibilityPaneTitle(title);
        }
        content.addView(heading);
        return this;
    }

    CareDialog setMessage(String text) {
        TextView message = new TextView(activity);
        message.setText(text);
        message.setTextColor(theme.ink);
        message.setTextSize(16);
        message.setLineSpacing(dp(2), 1f);
        message.setPadding(0, dp(4), 0, dp(10));
        content.addView(message);
        return this;
    }

    CareDialog setBody(View view) {
        content.addView(view);
        return this;
    }

    private static GradientDrawable shape(int color, float radius) {
        GradientDrawable body = new GradientDrawable();
        body.setColor(color);
        body.setCornerRadius(radius);
        return body;
    }

    static void styleButton(Button button, ThemePack theme, boolean confirm) {
        float density = button.getResources().getDisplayMetrics().density;
        button.setAllCaps(false);
        button.setSingleLine(false);
        button.setMaxLines(Integer.MAX_VALUE);
        button.setMinHeight(Math.round(50 * density));
        button.setMinWidth(Math.round(48 * density));
        button.setTextSize(16);
        button.setTextColor(confirm ? Color.WHITE : theme.accent);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setBackgroundTintList(null);
        button.setStateListAnimator(null);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33888888),
                shape(confirm ? 0xff8b281d : theme.soft, 19 * density), null));
        int x = Math.round(14 * density), y = Math.round(10 * density);
        button.setPadding(x, y, x, y);
    }

    private void addAction(String label, int which, DialogInterface.OnClickListener listener, boolean confirm) {
        Button button = new Button(activity);
        button.setText(label);
        styleButton(button, theme, confirm);
        if (which >= 0) button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setOnClickListener(v -> {
            if (handled || dialog == null || !dialog.isShowing()) return;
            handled = true;
            dialog.dismiss();
            if (listener != null && !activity.isFinishing() && !activity.isDestroyed()) listener.onClick(dialog, which);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(7);
        content.addView(button, lp);
    }

    CareDialog setItems(String[] labels, DialogInterface.OnClickListener listener) {
        for (int i = 0; i < labels.length; i++) addAction(labels[i], i, listener, false);
        return this;
    }

    CareDialog setPositiveButton(String label, DialogInterface.OnClickListener action) {
        addAction(label, DialogInterface.BUTTON_POSITIVE, action, false);
        return this;
    }

    CareDialog setConfirmAction(String label, DialogInterface.OnClickListener action) {
        addAction(label, DialogInterface.BUTTON_POSITIVE, action, true);
        return this;
    }

    CareDialog setNegativeButton(String label, DialogInterface.OnClickListener action) {
        addAction(label, DialogInterface.BUTTON_NEGATIVE, action, false);
        return this;
    }

    CareDialog setNeutralButton(String label, DialogInterface.OnClickListener action) {
        addAction(label, DialogInterface.BUTTON_NEUTRAL, action, false);
        return this;
    }

    AlertDialog create() {
        dialog = new AlertDialog.Builder(activity).setView(scroll).create();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(shape(theme.surface, dp(26)));
            window.setDimAmount(0.43f);
        }
        return dialog;
    }

    void show() { create().show(); }
}
