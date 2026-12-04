package io.local.rootward.shizuku;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.text.format.DateUtils;
import io.local.accpanel.AccBackend;
import io.local.accpanel.MainActivity;
import io.local.accpanel.R;

public final class AccWidget extends BatteryWidget {
  public AccWidget() {
    super(R.layout.care_widget, R.layout.care_widget_compact, R.id.widget_open, R.id.widget_background, R.id.widget_level,
        R.id.widget_state, R.id.widget_refresh);
  }

  public static final String CONTROLS = "io.local.accpanel.widget.CONTROLS";
  private static final String SNAPSHOT = "widget_acc_readback";

  public static void remember(Context c, AccBackend.State s) {
    storeReadback(c, s);
    new AccWidget().refreshInstalled(c);
  }

  static synchronized void storeReadback(Context c, AccBackend.State s) {
    SharedPreferences p = c.getSharedPreferences(SNAPSHOT, Context.MODE_PRIVATE);
    if (s == null) {
      if (!p.contains("at")) return;
      p.edit().clear().apply();
    } else {
      p.edit().putLong("at", s.snapshotMillis).putString("range", s.capacityRange()).apply();
    }
  }

  @Override Content content(Context c, Reading r) {
    SharedPreferences p = c.getSharedPreferences(SNAPSHOT, Context.MODE_PRIVATE);
    String level = r != null && r.level >= 0 ? r.level + "%" : "—";
    long at = p.getLong("at", 0);
    String range = at > 0 ? "ACC " + p.getString("range", "—") : "ACC 阈值待核实";
    String verified = at > 0 ? " · " + DateUtils.formatDateTime(c, at,
        DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME) + " 读回" : "";
    return new Content(level + " · " + (r == null ? "—" : r.temperature()), range + verified + "\n"
        + (r == null ? "等待电池读数" : r.state()), level, at > 0 ? "上次读回 " + range : range);
  }

  @Override Intent open(Context c) {
    return new Intent(c, MainActivity.class).setAction(CONTROLS);
  }
}
