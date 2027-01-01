package io.local.rootward.shizuku;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import io.github.rootleaf.ui.CareLanguage;
import io.github.rootleaf.ui.ThemePack;

/** A passive status tile. Users choose any charging change inside the unlocked activity. */
public final class CareTile extends TileService {
  static final String OPEN = "io.local.rootward.shizuku.OPEN_DEPARTURE";
  private boolean listening;
  private final BroadcastReceiver updates = new BroadcastReceiver() {
    @Override public void onReceive(Context context, Intent intent) { refresh(); }
  };

  @Override public void onStartListening() {
    super.onStartListening();
    if (!listening) {
      IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
      filter.addAction(WatchService.UPDATE);
      filter.addAction(ThemePack.APPEARANCE_CHANGED);
      filter.addAction(android.app.AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED);
      if (Build.VERSION.SDK_INT >= 33) registerReceiver(updates, filter, Context.RECEIVER_NOT_EXPORTED);
      else registerReceiver(updates, filter);
      listening = true;
    }
    refresh();
  }

  @Override public void onStopListening() {
    if (listening) {
      unregisterReceiver(updates);
      listening = false;
    }
    super.onStopListening();
  }

  private void refresh() {
    Tile tile = getQsTile();
    if (tile == null) return;
    SharedPreferences prefs = ObserverApp.prefs(this);
    Reading reading = Reading.now(this);
    boolean monitoring = prefs.getBoolean("watch", false);
    int phase = ChargeSafety.phase(prefs, reading);
    ResumeGuard guard = ChargeSafety.check(prefs, reading);
    boolean en = CareLanguage.english(this);
    String status;
    if (!monitoring) status = en ? "Recording off" : "记录已停";
    else if (!WatchService.running) status = en ? "Service pending" : "等待记录服务";
    else if (!guard.allowed()) status = guard.label(en);
    else if (ClimatePlan.validAlarm(this, prefs)
        && BoostPlan.permits(prefs, reading.time, phase, reading.level, reading.temp, false))
      status = (en ? "Planned " : "预约目标 ") + BoostPlan.target(prefs) + "%";
    else if (phase == ChargePhase.WAIT)
      status = (en ? "Wait for " : "等待回落到 ") + prefs.getInt("low", 50) + "%";
    else status = (en ? "Target " : "目标 ") + prefs.getInt("high", 75) + "%";
    String level = reading != null && reading.level >= 0 ? reading.level + "% · " : "";
    String detail = level + status;
    String name = en ? "Rootward" : "归根";
    tile.setState(monitoring && WatchService.running ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
    tile.setLabel(Build.VERSION.SDK_INT >= 29 ? name : name + " · " + status);
    if (Build.VERSION.SDK_INT >= 29) tile.setSubtitle(detail);
    tile.setContentDescription(name + " · " + detail + (en ? ". Open top-up plan" : "，打开补电计划"));
    tile.updateTile();
  }

  @Override public void onClick() {
    super.onClick();
    if (isLocked()) unlockAndRun(this::open);
    else open();
  }

  private void open() {
    Intent intent = new Intent(this, MainActivity.class).setAction(OPEN)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    if (Build.VERSION.SDK_INT >= 34) {
      startActivityAndCollapse(PendingIntent.getActivity(this, 51, intent,
          PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
    } else startActivityAndCollapse(intent);
  }
}
