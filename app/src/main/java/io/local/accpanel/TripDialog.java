package io.local.accpanel;

import android.app.Dialog;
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
        Bundle args = getArguments();
        int lower = args.getInt("lower"), upper = args.getInt("upper");
        int level = args.getInt("level"), minimum = Math.max(upper, level + 1);
        LinearLayout body = new LinearLayout(owner);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setFocusableInTouchMode(true);
        int dp = Math.round(16 * getResources().getDisplayMetrics().density);
        if (!CareDialog.needsScroll(owner)) body.setPadding(dp, dp, dp, 0);

        boolean review = args.containsKey("target");
        Button next = new Button(owner);
        next.setAllCaps(false);
        next.setSingleLine(false);
        next.setMinHeight(dp * 3);
        if (review) {
            int target = args.getInt("target"), minutes = args.getInt("minutes");
            paragraph(body, "常规巡航 " + lower + "–" + upper + "%。本次目标 " + target + "%，最多 "
                    + minutes + " 分钟，从确认后开始计时。");
            paragraph(body, "到达目标、到期或主动取消后恢复常规巡航。中途拔线不会延长时限。沿用 ACC 温控，"
                    + "充电条件由驱动核验。兼容的旧版归根插件可能需要更新并重新载入。");
            next.setText("确认本次出行目标");
            next.setOnClickListener(v -> {
                if (owner.confirmTrip(lower, upper, target, minutes)) dismiss();
            });
        } else {
            paragraph(body, "常规上限 " + upper + "%，上次驱动读数 " + level + "%。选择本次目标和最多补电时间。");
            targetField = field(body, "本次目标（" + minimum + "–100%）",
                    saved == null ? String.valueOf(Math.max(minimum, 90)) : saved.getString("goal"));
            minutesField = field(body, "最多补电时间（10–360 分钟）",
                    saved == null ? "90" : saved.getString("duration"));
            next.setText("复核出行目标");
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
        body.addView(next);
        return new CareDialog(owner).setTitle(review ? "确认一次出行补电" : "设置一次出行目标")
                .setBody(body).setNegativeButton("取消", null).create();
    }

    private TextView paragraph(LinearLayout parent, String text) {
        TextView view = new TextView(getActivity());
        view.setText(text);
        view.setTextSize(16);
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
        input.setError("请输入 " + min + " 至 " + max + " 之间的整数");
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
