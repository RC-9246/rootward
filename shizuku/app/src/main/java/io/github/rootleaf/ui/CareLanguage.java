package io.github.rootleaf.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.DialogFragment;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import java.util.Locale;

/** Display preference only. Recorded values, protocol strings and policy keys are language independent. */
public final class CareLanguage {
    private static final String STORE = "interface_themes";
    private static final String KEY = "care_language";
    private static final String[] CHOICES = {"system", "zh", "en"};

    private CareLanguage() {}

    public static boolean english(Context context) {
        String choice = context.getSharedPreferences(STORE, 0).getString(KEY, "system");
        if ("zh".equals(choice)) return false;
        if ("en".equals(choice)) return true;
        android.content.res.Configuration config = context.getResources().getConfiguration();
        Locale locale = Build.VERSION.SDK_INT >= 24 ? config.getLocales().get(0) : config.locale;
        return !"zh".equals(locale.getLanguage());
    }

    public static String text(Context context, String zh, String en) {
        return english(context) ? en : zh;
    }

    public static String themeName(Context context, ThemePack.Design design) {
        if (!english(context)) return design.label;
        switch (design) {
            case CHARGE_OVERVIEW: return "Charge overview";
            case JOURNAL: return "Field notes";
            case INSTRUMENT: return "Instruments";
            case HEALTH: return "Health summary";
            case SETTINGS: return "Grouped settings";
            case STOCKS: return "Live trends";
            default: return "Classic";
        }
    }

    static void choose(Activity activity) {
        if (activity.getFragmentManager().findFragmentByTag(KEY) == null)
            new Picker().show(activity.getFragmentManager(), KEY);
    }

    public static final class Picker extends DialogFragment {
        @Override public Dialog onCreateDialog(Bundle state) {
            Activity activity = getActivity();
            SharedPreferences prefs = activity.getSharedPreferences(STORE, 0);
            String saved = prefs.getString(KEY, CHOICES[0]);
            int selected = Math.max(0, java.util.Arrays.asList(CHOICES).indexOf(saved));
            String[] labels = {text(activity, "跟随系统", "System default"), "简体中文", "English"};
            return new AlertDialog.Builder(activity).setTitle("语言 / Language")
                    .setSingleChoiceItems(labels, selected, (dialog, index) -> {
                        dismiss();
                        if (index == selected) return;
                        prefs.edit().putString(KEY, CHOICES[index]).apply();
                        ThemePack.notifyAppearanceChanged(activity);
                        activity.getWindow().getDecorView().post(() -> {
                            if (!activity.isFinishing() && !activity.isDestroyed()) activity.recreate();
                        });
                    })
                    .setNegativeButton(text(activity, "取消", "Cancel"), null).create();
        }
    }
}
