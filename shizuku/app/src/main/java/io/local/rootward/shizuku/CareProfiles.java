package io.local.rootward.shizuku;

import static io.github.rootleaf.ui.CareLanguage.text;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

final class CareProfiles {
  interface Apply {
    void limits(int lower, int upper, int hot);
  }

  private static final class Profile {
    final String name, displayName;
    final int lower, upper, hot;
    final boolean custom;

    Profile(String name, int lower, int upper, int hot, boolean custom) {
      this(name, name, lower, upper, hot, custom);
    }

    Profile(String name, String displayName, int lower, int upper, int hot, boolean custom) {
      this.name = name;
      this.displayName = displayName;
      this.lower = lower;
      this.upper = upper;
      this.hot = hot;
      this.custom = custom;
    }

    String label() {
      return displayName + "　" + lower + "–" + upper + "%  ·  " + hot + "°C";
    }
  }

  private static void incompatible(Activity a, int hot) {
    new AlertDialog.Builder(a)
        .setTitle(text(a, "温度设置冲突", "Temperature conflict"))
        .setMessage(text(a, "高温提醒为 " + hot + " °C 时，需先调整低温保护。",
                "Adjust cold protection before using a " + hot + " °C heat alert.")
            + "\n\n" + ClimatePlan.temperatureRange(a, hot))
        .setPositiveButton(text(a, "关闭", "Close"), null).show();
  }

  static void show(Activity a, SharedPreferences current, Apply apply) {
    SharedPreferences store = a.getSharedPreferences("care_profiles", 0);
    List<Profile> list = new ArrayList<>();
    list.add(new Profile("长期接电", text(a, "长期接电", "Plugged in"), 45, 55, 38, false));
    list.add(new Profile("日常", text(a, "日常", "Everyday"), 50, 75, 40, false));
    list.add(new Profile("出行", text(a, "出行", "Travel"), 65, 90, 40, false));
    Map<String, ?> saved = store.getAll();
    List<String> names = new ArrayList<>(saved.keySet());
    Collections.sort(names);
    for (String name : names) {
      Object value = saved.get(name);
      if (!(value instanceof String)) continue;
      String[] parts = ((String) value).split(",");
      if (parts.length == 3)
        try {
          int l = Integer.parseInt(parts[0]),
              u = Integer.parseInt(parts[1]),
              h = Integer.parseInt(parts[2]);
          if (l >= 0 && l < u && u <= 100 && h >= 20 && h <= 65)
            list.add(new Profile(name, l, u, h, true));
        } catch (NumberFormatException ignored) {
        }
    }
    List<String> labels = new ArrayList<>();
    for (Profile p : list) labels.add(p.custom ? p.label() + text(a, " · 自定", " · Custom") : p.label());
    new AlertDialog.Builder(a)
        .setTitle(text(a, "养护方案", "Care profiles"))
        .setAdapter(
            ScheduleText.rows(a, labels.toArray(new String[0])),
            (dialog, i) -> {
              Profile p = list.get(i);
              AlertDialog.Builder b =
                  new AlertDialog.Builder(a)
                      .setTitle(p.displayName)
                      .setMessage(text(a, "恢复 " + p.lower + "% · 上限 " + p.upper + "% · 高温 " + p.hot
                              + " °C\n\n已启用的提醒、巡航或插座会采用新策略。更改阈值会清除预约、每周与逐日出发计划。系统固件阈值须在原生限充页单独修改。",
                          "Resume " + p.lower + "% · Limit " + p.upper + "% · Heat " + p.hot
                              + " °C\n\nEnabled alerts, cruise control and outlets use these settings. "
                              + "Changing thresholds clears one-time, weekly and departure plans. "
                              + "Edit firmware limits separately in native charge limits."))
                      .setPositiveButton(text(a, "应用方案", "Apply"), (d, w) -> {
                        if (!ClimatePlan.compatible(current, p.hot)) {
                          incompatible(a, p.hot);
                          return;
                        }
                        apply.limits(p.lower, p.upper, p.hot);
                      })
                      .setNegativeButton(text(a, "取消", "Cancel"), null);
              if (p.custom)
                b.setNeutralButton(
                    text(a, "删除方案", "Delete"),
                    (d, w) ->
                        new AlertDialog.Builder(a)
                            .setTitle(text(a, "删除「" + p.name + "」？", "Delete “" + p.name + "”?"))
                            .setNegativeButton(text(a, "取消", "Cancel"), null)
                            .setPositiveButton(text(a, "删除", "Delete"),
                                (x, y) -> store.edit().remove(p.name).apply())
                            .show());
              b.show();
            })
        .setNegativeButton(text(a, "返回", "Back"), null)
        .setPositiveButton(
            text(a, "保存当前阈值为方案", "Save current"),
            (d, w) -> {
              LinearLayout form = new LinearLayout(a);
              form.setOrientation(LinearLayout.VERTICAL);
              int pad = Math.round(20 * a.getResources().getDisplayMetrics().density);
              form.setPadding(pad, pad / 2, pad, pad / 2);
              TextView label = new TextView(a);
              label.setText(text(a, "方案名称", "Profile name"));
              form.addView(label);
              EditText input = new EditText(a);
              input.setSingleLine(true);
              DisplayLayout.labelInput(label, input);
              form.addView(input);
              AlertDialog edit =
                  new AlertDialog.Builder(a)
                      .setTitle(text(a, "保存当前阈值", "Save current limits"))
                      .setView(DisplayLayout.scrollForm(form))
                      .setPositiveButton(text(a, "保存", "Save"), null)
                      .setNegativeButton(text(a, "取消", "Cancel"), null)
                      .create();
              edit.show();
              edit.getButton(AlertDialog.BUTTON_POSITIVE)
                  .setOnClickListener(
                      v -> {
                        String name = input.getText().toString().trim();
                        if (name.isEmpty() || name.length() > 32) {
                          input.setError(text(a, "请输入 1–32 字的名称", "Enter a name of 1–32 characters"));
                          return;
                        }
                        if (store.contains(name)) {
                          input.setError(text(a, "此名称已存在", "This name is already in use"));
                          return;
                        }
                        for (Profile p : list)
                          if (p.name.equals(name) || p.displayName.equals(name)) {
                            input.setError(text(a, "此名称已存在", "This name is already in use"));
                            return;
                          }
                        int heat = current.getInt("heat", 40);
                        if (!ClimatePlan.compatible(current, heat)) {
                          incompatible(a, heat);
                          return;
                        }
                        String range =
                            current.getInt("low", 50)
                                + ","
                                + current.getInt("high", 75)
                                + ","
                                + heat;
                        store.edit().putString(name, range).apply();
                        edit.dismiss();
                        Toast.makeText(a, text(a, "已保存方案", "Profile saved"), Toast.LENGTH_SHORT).show();
                      });
            })
        .show();
  }

  private CareProfiles() {}
}
