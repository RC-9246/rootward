package io.local.accpanel;

import android.app.Activity;
import android.content.SharedPreferences;
import android.text.InputFilter;
import android.widget.EditText;
import android.widget.Toast;

import java.util.Map;
import java.util.TreeMap;

final class CareProfiles {
    interface Apply { void accept(CareProfile profile); }

    private static final String[] BUILT_INS = {"长期接电", "日常巡航", "出行"};
    private static final CareProfile[] PRESETS = {
            new CareProfile(45, 55, 35, 38), new CareProfile(50, 75, 35, 40),
            new CareProfile(65, 90, 35, 40)
    };

    static void open(Activity activity, AccBackend.State current, boolean writable, Apply apply) {
        SharedPreferences store = activity.getSharedPreferences("care_profiles", Activity.MODE_PRIVATE);
        TreeMap<String, CareProfile> saved = new TreeMap<>();
        for (Map.Entry<String, ?> entry : store.getAll().entrySet()) {
            if (!(entry.getValue() instanceof String)) continue;
            CareProfile profile = CareProfile.decode((String) entry.getValue());
            if (profile != null) saved.put(entry.getKey(), profile);
        }
        String[] names = saved.keySet().toArray(new String[0]);
        String[] rows = new String[BUILT_INS.length + names.length];
        for (int i = 0; i < BUILT_INS.length; i++)
            rows[i] = BUILT_INS[i] + "  " + PRESETS[i].describe();
        for (int i = 0; i < names.length; i++)
            rows[i + BUILT_INS.length] = "自定义 · " + names[i] + "  " + saved.get(names[i]).describe();
        CareDialog menu = new CareDialog(activity).setTitle("电量与温控方案")
                .setItems(rows, (d, index) -> {
                    boolean custom = index >= BUILT_INS.length;
                    String name = custom ? names[index - BUILT_INS.length] : BUILT_INS[index];
                    CareProfile profile = custom ? saved.get(name) : PRESETS[index];
                    String original = current == null ? "尚未读到 ACC 配置"
                            : current.capacityRange()
                                + " · " + current.resumeTemp + "–" + current.maxTemp + " °C";
                    String detail = "当前  " + original + "\n所选  " + profile.describe()
                            + "\n\n应用后按新电量和温度执行，并读回四个阈值。"
                            + (current != null && current.resumeOverridesCapacity
                                ? "此机已有温度覆盖下限的 r 设置，应用方案将沿用。" : "")
                            + (writable ? "" : "\n请先刷新并确认 ACC 处于可写的百分比模式。");
                    CareDialog confirm = new CareDialog(activity).setTitle(name).setMessage(detail)
                            .setNegativeButton("关闭", null);
                    if (writable) confirm.setPositiveButton("应用并核对", (ignored, w) -> apply.accept(profile));
                    if (custom) confirm.setNeutralButton("删除本机方案", (ignored, w) ->
                            new CareDialog(activity).setTitle("删除「" + name + "」？")
                                    .setMessage("当前 ACC 的阈值继续生效。").setNegativeButton("取消", null)
                                    .setPositiveButton("删除", (del, which) -> store.edit().remove(name).apply()).show());
                    confirm.show();
                }).setNegativeButton("关闭", null);
        CareProfile snapshot = current == null ? null
                : new CareProfile(current.lower, current.upper, current.resumeTemp, current.maxTemp);
        if (snapshot != null && CareProfile.decode(snapshot.encode()) != null)
            menu.setNeutralButton("保存当前阈值", (d, w) -> save(activity, store, snapshot));
        menu.show();
    }

    private static void save(Activity activity, SharedPreferences store, CareProfile profile) {
        EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setHint("方案名称");
        input.setContentDescription("方案名称");
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(32)});
        new CareDialog(activity).setTitle("保存当前阈值 · " + profile.describe()).setBody(input)
                .setNegativeButton("取消", null).setPositiveButton("保存", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        Toast.makeText(activity, "请输入方案名称。", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (store.contains(name)) {
                        new CareDialog(activity).setTitle("覆盖「" + name + "」？").setMessage(profile.describe())
                                .setNegativeButton("取消", null)
                                .setPositiveButton("覆盖", (dlg, which) -> persist(activity, store, name, profile)).show();
                    } else persist(activity, store, name, profile);
                }).show();
    }

    private static void persist(Activity activity, SharedPreferences store, String name, CareProfile profile) {
        store.edit().putString(name, profile.encode()).apply();
        Toast.makeText(activity, "已保存「" + name + "」", Toast.LENGTH_SHORT).show();
    }

    private CareProfiles() {}
}
