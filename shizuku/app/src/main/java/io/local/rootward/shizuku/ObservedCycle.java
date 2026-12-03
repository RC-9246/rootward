package io.local.rootward.shizuku;

import android.app.*;
import android.content.*;
import android.os.SystemClock;
import io.local.rootward.analysis.CycleReport;

/** Private bounded trace; the service's session identity breaks the chain across restarts. */
final class ObservedCycle {
  private static SharedPreferences prefs(Context c) {
    return c.getSharedPreferences("observed_cycle", 0);
  }

  static void sample(Context c, long session, Reading r, int phase, boolean special) {
    SharedPreferences p = prefs(c);
    if (!p.getBoolean("on", false)) return;
    long up = SystemClock.elapsedRealtime(), prev = p.getLong("seen", 0);
    if (r == null) {
      p.edit().putBoolean("gap", true).apply();
      return;
    }
    SharedPreferences settings = ObserverApp.prefs(c);
    String charging =
        r.status == 2
            ? "Charging"
            : r.status == 3
                ? "Discharging"
                : r.status == 4 ? "Idle" : r.status == 5 ? "Full" : "Unknown";
    String policy =
        special
            ? "override"
            : phase == ChargePhase.MANUAL
                ? "override"
                : phase == ChargePhase.WAIT ? "wait" : "fill";
    int low = settings.getInt("low", 50), high = settings.getInt("high", 75);
    String signature =
        r.level + " " + r.plug + " " + charging + " " + policy + " " + low + " " + high;
    boolean gap =
        p.getBoolean("gap", true)
            || p.getLong("segment", 0) != session
            || up < prev
            || up - prev > 180000;
    SharedPreferences.Editor e =
        p.edit().putLong("segment", session).putLong("seen", up).putBoolean("gap", false);
    if (gap
        || !signature.equals(p.getString("signature", ""))
        || up - p.getLong("written", 0) >= 300000) {
      String rows = p.getString("rows", "");
      if (rows.length() > 80000) rows = rows.substring(rows.indexOf('\n', 20000) + 1);
      rows +=
          r.time / 1000
              + " "
              + r.level
              + " "
              + (r.plug < 0 ? "-" : r.plug > 0 ? "1" : "0")
              + " "
              + charging
              + " "
              + (r.current == null ? "-" : r.current)
              + " "
              + policy
              + " "
              + low
              + " "
              + high
              + " "
              + (gap ? "gap" : "ok")
              + "\n";
      e.putString("rows", rows).putString("signature", signature).putLong("written", up);
    }
    e.apply();
  }

  static void show(Activity a) {
    SharedPreferences p = prefs(a);
    boolean active = p.getBoolean("on", false);
    String report =
        active
            ? CycleReport.describe(p.getString("rows", ""), "外部电源 ")
            : "开启后随记录服务采样。纯提醒模式下，停充和复充取决于手机或外部电源。";
    new AlertDialog.Builder(a)
        .setTitle("本轮跨插拔巡航实测")
        .setMessage(report)
        .setNegativeButton("关闭", null)
        .setPositiveButton(
            active ? "结束并清除本轮" : "开始验证",
            (d, w) -> {
              if (active)
                new AlertDialog.Builder(a)
                    .setTitle("清除此轮验证记录？")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("清除", (x, y) -> p.edit().clear().apply())
                    .show();
              else if (ObserverApp.prefs(a).getBoolean("watch", false))
                p.edit().clear().putBoolean("on", true).apply();
              else
                android.widget.Toast.makeText(a, "请先开始记录与提醒。", android.widget.Toast.LENGTH_LONG)
                    .show();
            })
        .show();
  }

  private ObservedCycle() {}
}
