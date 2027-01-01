package io.local.rootward.shizuku;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import io.github.rootleaf.ui.CareLanguage;
import io.local.accpanel.AccBackend;
import io.local.accpanel.MainActivity;
import io.local.accpanel.R;

public final class AccWidget extends BatteryWidget {
  public AccWidget() {
    super(R.layout.care_widget, R.layout.care_widget_compact, R.id.widget_open, R.id.widget_background, R.id.widget_level,
        R.id.widget_state, R.id.widget_note, R.id.widget_refresh, R.id.widget_health, R.id.widget_trends);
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
    boolean en = CareLanguage.english(c);
    String level = r != null && r.level >= 0 ? r.level + "%" : "—";
    String temp = r == null ? "—" : r.temperature();
    long at = p.getLong("at", 0);
    String range = p.getString("range", "");
    String last = en ? "ACC limits unverified" : "ACC 阈值待核实";
    String compact = last;
    if (at > 0 && at <= System.currentTimeMillis() && !range.isEmpty()) {
      if (en) range = range.replace("（超出电量范围）", " (out of range)");
      last = (en ? "ACC read " : "ACC 读回 ") + range + " · " + clock(at);
      compact = (en ? "Last ACC " : "上次读回 ACC ") + range;
    }
    String fault = systemFault(r, en);
    return new Content(level + "   " + temp, systemLine(r, en), last, level, fault.isEmpty() ? compact : fault);
  }

  @Override Intent open(Context c) {
    return new Intent(c, MainActivity.class).setAction(CONTROLS);
  }
}
