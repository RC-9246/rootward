package io.github.rootleaf.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.DialogFragment;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Toast;

/** Per-install choice. Never infer consent or change preferences from device characteristics. */
public final class PerformanceMode {
    private static final String STORE = "display_options";
    private static final String ENABLED = "solid";
    private static final String OFFERED = "offered";
    private static final String TAG = "rootward.display-options";
    private PerformanceMode() {}

    private static SharedPreferences settings(Context c) {
        return c.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }
    public static boolean enabled(Context c) {
        return settings(c).getBoolean(ENABLED, false);
    }

    /** Called only for normal launcher visits. Recreated dialogs restore via FragmentManager. */
    public static void offer(Activity host) {
        SharedPreferences p = settings(host);
        if (p.contains(ENABLED) || p.getBoolean(OFFERED, false)) return;
        show(host, true);
    }

    static void show(Activity host, boolean first) {
        if (host.isFinishing() || host.isDestroyed()
                || host.getFragmentManager().findFragmentByTag(TAG) != null) return;
        Panel panel = new Panel();
        Bundle options = new Bundle();
        options.putBoolean("first", first);
        panel.setArguments(options);
        panel.show(host.getFragmentManager(), TAG);
    }

    public static final class Panel extends DialogFragment {
        private String t(String cn, String en) { return CareLanguage.text(getActivity(), cn, en); }
        private boolean first() { return getArguments().getBoolean("first"); }

        @Override public Dialog onCreateDialog(Bundle state) {
            boolean solid = enabled(getActivity());
            String intro = first()
                ? t("默认使用玻璃界面。如果设备较慢或滑动卡顿，建议开启低性能模式。",
                    "Glass is the default. On slower devices, turn on Low-performance mode for smoother scrolling.")
                : solid ? t("当前已开启。", "Currently on. ") : t("当前已关闭。", "Currently off. ");
            String details = t("使用实色底栏和卡片，简化动效。电池记录、保护和所有功能保持不变。",
                "Solid tabs, simpler cards and lighter motion keep every feature, including logging and protection.");
            String path = t("随时可在首页「主题包」中更改。","Change this anytime in Theme on the home screen.");
            return new AlertDialog.Builder(getActivity())
                .setTitle(t("低性能模式", "Low-performance mode"))
                .setMessage(intro+"\n\n"+details+"\n\n"+path)
                .setNegativeButton(first() ? t("跳过", "Skip") : t("取消", "Cancel"), (d,w) -> skip())
                .setPositiveButton(solid ? t("关闭", "Turn off") : t("开启", "Turn on"), (d,w) -> save(!solid))
                .create();
        }
        private void skip() {
            if (first() && getActivity()!=null) settings(getActivity()).edit().putBoolean(OFFERED,true).apply();
        }
        @Override public void onCancel(DialogInterface dialog) { skip(); super.onCancel(dialog); }

        private void save(boolean next) {
            Activity a = getActivity();
            if (a == null || a.isFinishing()) return;
            SharedPreferences p=settings(a);
            boolean known=p.contains(ENABLED), was=enabled(a), seen=p.getBoolean(OFFERED,false);
            if (!p.edit().putBoolean(ENABLED,next).putBoolean(OFFERED,true).commit()) {
                SharedPreferences.Editor rollback=p.edit().putBoolean(OFFERED,seen);
                if (known) rollback.putBoolean(ENABLED,was); else rollback.remove(ENABLED);
                rollback.apply();
                Toast.makeText(a,t("保存失败，请检查可用空间。","Could not save. Check available storage."),Toast.LENGTH_LONG).show();
                return;
            }
            if (next!=was) {
                ThemePack.notifyAppearanceChanged(a);
                a.getWindow().getDecorView().post(() -> {
                    if (!a.isFinishing() && !a.isDestroyed()) a.recreate();
                });
            }
        }
    }
}
