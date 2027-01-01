package io.local.rootward.shizuku;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import io.github.rootleaf.ui.CareLanguage;

public final class CareWidget extends BatteryWidget {
  static final String OPEN = "io.local.rootward.shizuku.widget.CARE";

  public CareWidget() {
    super(R.layout.care_widget, R.layout.care_widget_compact, R.id.widget_open, R.id.widget_background, R.id.widget_level,
        R.id.widget_state, R.id.widget_note, R.id.widget_refresh, R.id.widget_health, R.id.widget_trends);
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
    boolean en = CareLanguage.english(c);
    String level = r != null && r.level >= 0 ? r.level + "%" : "—";
    String temp = r == null ? "—" : r.temperature();
    int lo = p.getInt("low", 50), hi = p.getInt("high", 75);
    String status = policy(c, p, r, en);
    String fault = systemFault(r, en);
    return new Content(level + "   " + temp, systemLine(r, en), status + " · " + lo + "–" + hi + "%",
        level, fault.isEmpty() ? status : fault);
  }

  private static String policy(Context c, SharedPreferences p, Reading r, boolean en) {
    if (!p.getBoolean("watch", false)) return en ? "Recording off" : "记录已停";
    if (!WatchService.running) return en ? "Service pending" : "等待记录服务";
    if (r == null || r.level < 0 || r.temp == Integer.MIN_VALUE) return en ? "Awaiting data" : "等待有效读数";
    ResumeGuard guard = ChargeSafety.check(p, r);
    if (!guard.allowed()) return guard.label(en);
    int phase = ChargeSafety.phase(p, r);
    if (BoostPlan.permits(p, System.currentTimeMillis(), phase, r.level, r.temp, false) && ClimatePlan.validAlarm(c, p))
      return (en ? "Plan to " : "预约补至 ") + BoostPlan.target(p) + "%";
    if (phase == ChargePhase.WAIT) return en ? "Wait to resume" : "等待回落";
    if (phase == ChargePhase.MANUAL) return en ? "Early top-up" : "本次提前补电";
    return en ? "Normal cycle" : "常规目标";
  }

  @Override Intent open(Context c) {
    return new Intent(c, MainActivity.class).setAction(OPEN);
  }
}
