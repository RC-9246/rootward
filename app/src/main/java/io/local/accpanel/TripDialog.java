package io.local.accpanel;

import android.app.Dialog;
import io.github.rootleaf.ui.ThemePack;
import io.github.rootleaf.ui.CareLanguage;
import android.app.DialogFragment;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Separates editing a proposed trip from authorizing its one-time target. */
public final class TripDialog extends DialogFragment {
    private EditText targetField, minutesField;
    private ThemePack theme;
    private boolean english;
    private String t(String zh, String en) { return english ? en : zh; }

    static void open(MainActivity owner, int lower, int upper, int level) {
        if (owner.getFragmentManager().findFragmentByTag("tripInput") != null
                || owner.getFragmentManager().findFragmentByTag("tripReview") != null) return;
        Bundle args = new Bundle();
        args.putInt("lower", lower);
        args.putInt("upper", upper);
        args.putInt("level", level);
        TripDialog dialog = new TripDialog();
        dialog.setArguments(args);
        dialog.show(owner.getFragmentManager(), "tripInput");
    }

    @Override public Dialog onCreateDialog(Bundle saved) {
        MainActivity owner = (MainActivity) getActivity();
        theme = ThemePack.load(owner, true);
        english = CareLanguage.english(owner);
        Bundle args = getArguments();
        int lower = args.getInt("lower"), upper = args.getInt("upper");
        int level = args.getInt("level"), minimum = Math.max(upper, level + 1);
        LinearLayout body = new LinearLayout(owner);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setFocusableInTouchMode(true);
        int dp = Math.round(16 * getResources().getDisplayMetrics().density);
        body.setPadding(0, dp / 2, 0, 0);

        boolean review = args.containsKey("target");
        Button next = new Button(owner);
        CareDialog.styleButton(next, theme, review);
        if (review) {
            int target = args.getInt("target"), minutes = args.getInt("minutes");
            paragraph(body, english
                    ? "Usual limits " + lower + "–" + upper + "%. This trip only, charge to " + target + "% for up to " + minutes + " minutes after confirmation."
                    : "常规巡航 " + lower + "–" + upper + "%。本次目标 " + target + "%，最多 " + minutes + " 分钟，从确认后开始计时。");
            paragraph(body, t("达到目标、到期或主动取消后恢复常规巡航。拔线不会延长时限。仍受 ACC 温控和系统保护限制，实际充电需核对驱动。",
                    "The normal limits return when the target is met, time runs out or you cancel. Reconnecting does not extend the deadline. ACC thermal and system protections still apply. Check the driver for the actual state."));
            next.setText(t("确认本次出行目标", "Confirm trip target"));
            next.setOnClickListener(v -> {
                if (owner.confirmTrip(lower, upper, target, minutes)) dismiss();
            });
        } else {
            paragraph(body, english ? "Usual limit " + upper + "%. The driver last reported " + level + "%. Choose a one-time target and duration."
                    : "常规上限 " + upper + "%，上次驱动读数 " + level + "%。选择本次目标和最多补电时间。");
            targetField = field(body, t("本次目标（" + minimum + "–100%）", "Trip target (" + minimum + "–100%)"),
                    saved == null ? String.valueOf(Math.max(minimum, 90)) : saved.getString("goal"));
            minutesField = field(body, t("最多补电时间（10–360 分钟）", "Duration (10–360 minutes)"),
                    saved == null ? "90" : saved.getString("duration"));
            next.setText(t("复核出行目标", "Review trip target"));
            next.setOnClickListener(v -> {
                int target = value(targetField, minimum, 100);
                if (target < 0) return;
                int minutes = value(minutesField, 10, 360);
                if (minutes < 0) return;
                Bundle reviewArgs = new Bundle(args);
                reviewArgs.putInt("target", target);
                reviewArgs.putInt("minutes", minutes);
                TripDialog confirmation = new TripDialog();
                confirmation.setArguments(reviewArgs);
                dismiss();
                confirmation.show(owner.getFragmentManager(), "tripReview");
            });
        }
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.topMargin = dp;
        body.addView(next, size);
        return new CareDialog(owner).setTitle(review ? t("确认一次出行补电", "Confirm trip top-up") : t("设置一次出行目标", "Set a trip target"))
                .setBody(body).setNegativeButton(t("取消", "Cancel"), null).create();
    }

    private TextView paragraph(LinearLayout parent, String text) {
        TextView view = new TextView(getActivity());
        view.setText(text);
        view.setTextSize(16);
        view.setTextColor(theme.ink);
        view.setPadding(0, 0, 0, Math.round(9 * getResources().getDisplayMetrics().density));
        parent.addView(view);
        return view;
    }

    private EditText field(LinearLayout parent, String label, String value) {
        TextView title = paragraph(parent, label);
        EditText field = new EditText(getActivity());
        field.setId(View.generateViewId());
        title.setLabelFor(field.getId());
        field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setSingleLine(true);
        field.setTextColor(theme.ink);
        field.setMinHeight(Math.round(48 * getResources().getDisplayMetrics().density));
        field.setSelectAllOnFocus(true);
        field.setText(value);
        parent.addView(field);
        return field;
    }

    private int value(EditText input, int min, int max) {
        try {
            int result = Integer.parseInt(input.getText().toString().trim());
            if (result >= min && result <= max) return result;
        } catch (NumberFormatException ignored) { }
        input.setError(t("请输入 " + min + " 至 " + max + " 之间的整数", "Enter an integer from " + min + " to " + max));
        input.requestFocus();
        return -1;
    }

    @Override public void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (targetField != null) {
            state.putString("goal", targetField.getText().toString());
            state.putString("duration", minutesField.getText().toString());
        }
    }
}
