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
    int phase = prefs.getInt("phase", ChargePhase.FILL);
    String status;
    if (!monitoring) status = "记录已停";
    else if (reading == null || reading.level < 0) status = "等待电池读数";
    else if (reading.healthHold(prefs)) status = "电池健康保护";
    else if (HardwareCruise.hot(prefs.getBoolean("thermal", false), reading.temp, prefs.getInt("heat", 40))) status = "高温保护";
    else if (reading.temp == Integer.MIN_VALUE) status = "等待温度读数";
    else if (BoostPlan.permits(prefs, reading.time, phase, reading.level, reading.temp, false))
      status = "预约目标 " + BoostPlan.target(prefs) + "%";
    else if (phase == ChargePhase.WAIT) status = "等待回落到 " + prefs.getInt("low", 50) + "%";
    else status = "目标 " + prefs.getInt("high", 75) + "%";
    String level = reading != null && reading.level >= 0 ? reading.level + "% · " : "";
    String detail = level + status;
    tile.setState(monitoring ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
    tile.setLabel(Build.VERSION.SDK_INT >= 29 ? "归根" : "归根 · " + status);
    if (Build.VERSION.SDK_INT >= 29) tile.setSubtitle(detail);
    tile.setContentDescription("归根 · " + detail + "，打开补电计划");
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
