package io.local.accpanel;

import static io.github.rootleaf.ui.CareLanguage.text;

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
    try {
      AlarmManager manager = c.getSystemService(AlarmManager.class);
      if (manager == null) return -1;
      AlarmManager.AlarmClockInfo n = manager.getNextAlarmClock();
      return n == null ? 0 : n.getTriggerTime();
    } catch (RuntimeException unavailable) {
      // A service error must not renew a lease or prevent access to Stop.
      return -1;
    }
  }

  static String status(Context c) {
    switch (prefs(c).getString("status", "")) {
      case "recorded":
        return text(c, "上次授权已读回，实际充电仍受温控和驱动限制。",
            "Last request verified. Temperature limits and the driver still govern charging.");
      case "cleared":
        return text(c, "已确认撤销上次窗口。", "Previous charging window cleared.");
      case "pending":
      case "未确认更新，之前授权最长两分钟自动到期。":
        return text(c, "未确认更新，之前授权最长两分钟自动到期。",
            "Update unconfirmed. A previous request expires within two minutes without renewal.");
      default:
        // Older versions did not verify deletion. Do not claim a confirmed outcome.
        return "";
    }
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

  static synchronized String stop(Context c) throws IOException {
    // Recheck even when a previous release believed the lease was already gone.
    SharedPreferences p = prefs(c);
    if (!p.edit().putBoolean("enabled", false).putBoolean("leased", true).commit())
      throw new IOException(text(c, "未确认保存停用设置，请重试。", "Could not verify the stop setting. Retry."));
    sync(c);
    return p.getBoolean("leased", true)
        ? text(c, "已停止续期，尚未确认撤销。上次授权最长两分钟到期，可重试撤销。",
            "Renewal stopped. Removal is unconfirmed. Retry, or allow up to two minutes for expiry.")
        : text(c, "已停止跟随，并确认当前没有闹钟补电授权。",
            "Alarm tracking stopped. No alarm charging request remains.");
  }

  public static synchronized void sync(Context c) {
    SharedPreferences p = prefs(c);
    try {
      boolean following = enabled(c);
      long now = System.currentTimeMillis(), end = following ? next(c) : 0;
      int minutes = p.getInt("lead", 60), target = p.getInt("target", 75);
      long lead = minutes * 60000L;
      boolean grant = following && minutes >= 10 && minutes <= 360 && target > 0 && target <= 100
          && end > now && end - now <= lead;
      if (!grant && !p.getBoolean("leased", false)) return;
      String body = resource(c, R.raw.rootward_tools);
      if (grant) {
        if (!p.edit().putBoolean("leased", true).commit()) throw new IOException("无法保存授权状态");
        String result = AccBackend.tools(body, "alarm", end / 1000, target);
        // The clock and preferences can change while su is waiting. A malformed
        // acknowledgement can also follow a successful write. Revoke immediately
        // in both cases and retain the retry flag if removal cannot be verified.
        grant = "alarm=recorded".equals(result) && enabled(c) && next(c) == end
            && p.getInt("target", 75) == target && p.getInt("lead", 60) == minutes;
        long verified = System.currentTimeMillis();
        grant = grant && verified >= now && verified < end && end - verified <= lead;
      }
      if (!grant && !"alarm=cleared".equals(AccBackend.tools(body, "alarm-clear", 0, 0)))
        throw new IOException("未确认撤销授权。");
      p.edit()
          .putBoolean("leased", grant)
          .putString("status", grant ? "recorded" : "cleared")
          .apply();
    } catch (Exception e) {
      p.edit().putString("status", "pending").apply();
    }
  }

  private RootAlarm() {}
}
