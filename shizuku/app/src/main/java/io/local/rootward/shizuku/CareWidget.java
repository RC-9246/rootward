package io.local.rootward.shizuku;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

public final class CareWidget extends BatteryWidget {
  static final String OPEN = "io.local.rootward.shizuku.widget.CARE";

  public CareWidget() {
    super(R.layout.care_widget, R.layout.care_widget_compact, R.id.widget_open, R.id.widget_background, R.id.widget_level,
        R.id.widget_state, R.id.widget_refresh);
  }

  static void refresh(Context c) {
    new CareWidget().refreshInstalled(c);
    new PowerWidget().refreshInstalled(c);
  }

  static void refreshSampled(Context c, Reading sample) {
    new CareWidget().refreshSample(c, sample);
    new PowerWidget().refreshSample(c, sample);
  }

  @Override public void onReceive(Context c, Intent i) {
    if ("io.local.rootward.shizuku.WIDGET_REFRESH".equals(i.getAction())) refreshInstalled(c);
    else super.onReceive(c, i);
  }

  @Override Content content(Context c, Reading r) {
    SharedPreferences p = ObserverApp.prefs(c);
    String level = r != null && r.level >= 0 ? r.level + "%" : "—";
    String temp = r == null ? "—" : r.temperature();
    int lo = p.getInt("low", 50), hi = p.getInt("high", 75);
    String state = "记录已停";
    if (p.getBoolean("watch", false) && !WatchService.running) state = "等待记录服务";
    else if (p.getBoolean("watch", false)) {
      int phase = p.getInt("phase", ChargePhase.FILL);
      boolean hot =
          p.getBoolean("thermal", false)
              || (r != null && r.temp != Integer.MIN_VALUE && r.temp >= p.getInt("heat", 40) * 10);
      if (r == null ? p.getBoolean(Reading.HEALTH_HOLD, false) : r.healthHold(p)) state = "系统电池保护";
      else if (hot) state = "高温保护";
      else if (ClimatePlan.cold(p, r == null ? Integer.MIN_VALUE : r.temp)) state = "低温保护";
      else if (r == null || r.level < 0 || r.temp == Integer.MIN_VALUE) state = "等待有效读数";
      else if (BoostPlan.permits(p, r.time, phase, r.level, r.temp, false))
        state = "预约补至 " + BoostPlan.target(p) + "%";
      else if (phase == ChargePhase.WAIT) state = "等待回落";
      else if (phase == ChargePhase.MANUAL) state = "本次提前补电";
      else state = "允许充向上限";
    }
    String fullState =
        (r == null ? "电池读数未知" : r.state()) + " · " + state + " · " + lo + "–" + hi + "%";
    return new Content(level + "   " + temp, fullState, level, state);
  }

  @Override Intent open(Context c) {
    return new Intent(c, MainActivity.class).setAction(OPEN);
  }
}
