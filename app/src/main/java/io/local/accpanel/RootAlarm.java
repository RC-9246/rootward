package io.local.accpanel;

import android.app.AlarmManager;
import android.content.Context;
import android.content.SharedPreferences;
import java.io.*;
import java.nio.charset.StandardCharsets;

public final class RootAlarm {
  static SharedPreferences prefs(Context c) {
    return c.getSharedPreferences("alarm_departure", 0);
  }

  public static boolean enabled(Context c) {
    return prefs(c).getBoolean("enabled", false);
  }

  static long next(Context c) {
    AlarmManager.AlarmClockInfo n = c.getSystemService(AlarmManager.class).getNextAlarmClock();
    return n == null ? 0 : n.getTriggerTime();
  }

  static String resource(Context c, int id) throws IOException {
    try (InputStream in = c.getResources().openRawResource(id);
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      byte[] b = new byte[4096];
      int n;
      while ((n = in.read(b)) != -1) out.write(b, 0, n);
      return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
  }

  public static synchronized void sync(Context c) {
    SharedPreferences p = prefs(c);
    long now = System.currentTimeMillis(), end = next(c);
    long lead = p.getInt("lead", 60) * 60000L;
    boolean grant = enabled(c) && end > now && end - now <= lead;
    if (!grant && !p.getBoolean("leased", false)) return;
    try {
      String body = resource(c, R.raw.rootward_tools);
      if (grant) {
        if (!p.edit().putBoolean("leased", true).commit()) throw new IOException("无法保存授权状态");
        AccBackend.tools(body, "alarm", end / 1000, p.getInt("target", 75));
        if (!enabled(c) || next(c) != end) {
          AccBackend.tools(body, "alarm-clear", 0, 0);
          grant = false;
        }
      } else AccBackend.tools(body, "alarm-clear", 0, 0);
      p.edit()
          .putBoolean("leased", grant)
          .putString("status", grant ? "已向 ACC 更新本次授权" : "已撤销上次窗口")
          .apply();
    } catch (Exception e) {
      p.edit().putString("status", "未确认更新，之前授权最长两分钟自动到期。").apply();
    }
  }

  private RootAlarm() {}
}
