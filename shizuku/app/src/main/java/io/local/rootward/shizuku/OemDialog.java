package io.local.rootward.shizuku;

import android.app.*;
import android.content.SharedPreferences;

final class OemDialog {
  static void show(Activity a, ShellLink link) {
    link.oem(
        "",
        "",
        "",
        r -> {
          if (a.isDestroyed() || a.isFinishing()) return;
          if (r == null || r.containsKey("error")) {
            new AlertDialog.Builder(a)
                .setTitle("原厂电池保护")
                .setMessage(r == null ? "请先在 Shizuku 区域授权并读取驱动。" : r.getString("error"))
                .setNeutralButton("系统电池设置", (d, w) -> PowerCareDialog.settings(a, false))
                .setPositiveButton("关闭", null)
                .show();
            return;
          }
          SharedPreferences journal = a.getSharedPreferences("oem_undo", 0);
          String id = r.getString("id"), value = r.getString("value"), goal = r.getString("goal");
          boolean has = journal.contains("old");
          String note =
              r.getString("kind") + "　" + r.getString("label") + "\n设置回读描述固件配置，实际停充可对照巡航记录。";
          AlertDialog.Builder b =
              new AlertDialog.Builder(a)
                  .setTitle("原厂电池保护")
                  .setMessage(note)
                  .setNegativeButton("关闭", null)
                  .setNeutralButton("系统设置", (d, w) -> PowerCareDialog.settings(a, false));
          if (has) {
            String old = journal.getString("old", ""), saved = journal.getString("goal", "");
            if (id.equals(journal.getString("id", ""))
                && (value.equals(saved) || value.equals(old)))
              b.setPositiveButton(
                  "恢复上次原值", (d, w) -> confirm(a, link, journal, id, value, old, true));
            else
              b.setMessage(note + "\n配置已由系统或其他工具更改。原记录 " + old + " → " + saved)
                  .setPositiveButton(
                      "放弃撤销记录",
                      (d, w) ->
                          new AlertDialog.Builder(a)
                              .setTitle("仅移除此地保存的撤销记录？")
                              .setNegativeButton("取消", null)
                              .setPositiveButton("移除", (dd, ww) -> journal.edit().clear().apply())
                              .show());
          } else if (!goal.isEmpty() && !value.equals(goal))
            b.setPositiveButton(
                "启用原厂限充", (d, w) -> confirm(a, link, journal, id, value, goal, false));
          b.show();
        });
  }

  private static void confirm(
      Activity a,
      ShellLink link,
      SharedPreferences j,
      String id,
      String from,
      String to,
      boolean undo) {
    new AlertDialog.Builder(a)
        .setTitle(undo ? "恢复之前的原厂保护？" : "启用该固件提供的固定限充？")
        .setMessage("系统可能在退出归根后继续执行该设置。提交后会重新读取固件状态。")
        .setNegativeButton("取消", null)
        .setPositiveButton(
            "确认",
            (d, w) -> {
              if (ObserverApp.prefs(a).getBoolean("cruise", false)) {
                android.widget.Toast.makeText(a, "请先关闭前台硬件巡航。", 1).show();
                return;
              }
              if (!undo
                  && !j.edit()
                      .putString("id", id)
                      .putString("old", from)
                      .putString("goal", to)
                      .commit()) return;
              link.oem(
                  id,
                  from,
                  to,
                  r -> {
                    if (r != null
                        && id.equals(r.getString("id"))
                        && to.equals(r.getString("value"))
                        && undo) j.edit().clear().commit();
                    if (!a.isDestroyed() && !a.isFinishing()) {
                      if (r == null || r.containsKey("error"))
                        new AlertDialog.Builder(a)
                            .setTitle("未确认写入")
                            .setMessage(r == null ? "请重新读取原厂状态。" : r.getString("error"))
                            .setPositiveButton("重新读取", (x, y) -> show(a, link))
                            .show();
                      else show(a, link);
                    }
                  });
            })
        .show();
  }

  private OemDialog() {}
}
