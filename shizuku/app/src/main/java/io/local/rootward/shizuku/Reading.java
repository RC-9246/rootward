package io.local.rootward.shizuku;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.os.Build;
import io.local.rootward.analysis.BatteryProperties;
import io.local.rootward.analysis.TemperatureReading;
import java.util.Locale;

final class Reading {
  static final String HEALTH_HOLD = "systemBatteryFault";
  final long time;
  final int level, temp, mv, plug, status, cycles, chargeUah, health;
  final Integer current;
  final boolean interactive, interactiveKnown;
  final long fullMs;

  private Reading(Context c, Intent i) {
    time = System.currentTimeMillis();
    int screen = screenState(c);
    interactiveKnown = screen >= 0;
    interactive = screen == 1;
    int raw = i.getIntExtra("level", -1), scale = i.getIntExtra("scale", 0);
    level = (raw >= 0 && raw <= scale && scale > 0) ? Math.round(raw * 100f / scale) : -1;
    int temperature = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
    // Broken sensor sentinels must never count as a battery that has cooled down.
    temp = TemperatureReading.valid(temperature) ? temperature : Integer.MIN_VALUE;
    int voltage = i.getIntExtra("voltage", 0);
    // EXTRA_VOLTAGE uses mV. Never infer a conversion for a µV value in this field.
    mv = voltage > 0 && voltage <= 100_000 ? voltage : 0;
    plug = i.getIntExtra("plugged", -1);
    status = i.getIntExtra("status", 0);
    BatteryManager m = manager(c);
    health = i.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN);
    cycles = Build.VERSION.SDK_INT >= 34 ? i.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1) : -1;
    chargeUah = BatteryProperties.read(m, BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
    int ua = BatteryProperties.read(m, BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
    current = ua == Integer.MIN_VALUE ? null : ua;
    fullMs = remaining(m);
  }

  private static int screenState(Context c) {
    try {
      android.os.PowerManager power = c.getSystemService(android.os.PowerManager.class);
      return power == null ? -1 : power.isInteractive() ? 1 : 0;
    } catch (RuntimeException unavailable) {
      return -1;
    }
  }

  private static BatteryManager manager(Context c) {
    try {
      return (BatteryManager) c.getSystemService(Context.BATTERY_SERVICE);
    } catch (RuntimeException unavailable) {
      return null;
    }
  }

  private static long remaining(BatteryManager manager) {
    if (Build.VERSION.SDK_INT < 28 || manager == null) return -1;
    try {
      long estimate = manager.computeChargeTimeRemaining();
      return estimate > 0 && estimate < Long.MAX_VALUE ? estimate : -1;
    } catch (RuntimeException unavailable) {
      return -1;
    }
  }

  static Reading now(Context c) {
    try {
      Intent i = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
      return fromBatteryIntent(c, i);
    } catch (RuntimeException unavailable) {
      return null;
    }
  }

  static Reading fromBatteryIntent(Context c, Intent i) {
    return i == null || !i.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true)
        ? null : new Reading(c, i);
  }

  boolean healthHold(SharedPreferences prefs) {
    switch (health) {
      case BatteryManager.BATTERY_HEALTH_COLD:
      case BatteryManager.BATTERY_HEALTH_OVERHEAT:
      case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE:
      case BatteryManager.BATTERY_HEALTH_DEAD:
      case BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE:
        return true;
      case BatteryManager.BATTERY_HEALTH_GOOD:
        return false;
      default:
        return prefs.getBoolean(HEALTH_HOLD, false);
    }
  }

  String currentText() {
    return current == null ? "—" : Math.round(current / 1000d) + " mA";
  }

  String power() {
    return mv > 0 && current != null ? String.format(Locale.CHINA, "%.2f W", mv * current.doubleValue() / 1e9) : "—";
  }

  String temperature() {
    return temp == Integer.MIN_VALUE ? "—" : String.format(Locale.CHINA, "%.1f °C", temp / 10d);
  }

  String healthLabel() { return healthLabel(false); }

  String healthLabel(boolean english) {
    switch (health) {
      case BatteryManager.BATTERY_HEALTH_GOOD:
        return english ? "Good" : "正常";
      case BatteryManager.BATTERY_HEALTH_OVERHEAT:
        return english ? "Overheating" : "过热";
      case BatteryManager.BATTERY_HEALTH_COLD:
        return english ? "Cold" : "低温";
      case BatteryManager.BATTERY_HEALTH_DEAD:
        return english ? "Dead" : "失效";
      case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE:
        return english ? "Overvoltage" : "过压";
      case BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE:
        return english ? "Failure" : "故障";
      default:
        return english ? "Unknown" : "未知";
    }
  }

  String state() { return state(false); }

  String state(boolean english) {
    switch (status) {
      case 2:
        return english ? "Charging" : "正在充电";
      case 3:
        return english ? "Discharging" : "正在放电";
      case 4:
        return english ? "Not charging" : "未充电";
      case 5:
        return english ? "Full" : "已充满";
      default:
        return english ? "Status unknown" : "状态未知";
    }
  }

  String source() { return source(false); }

  String source(boolean english) {
    switch (plug) {
      case 0:
        return english ? "On battery" : "使用电池";
      case 1:
        return english ? "AC adapter" : "适配器";
      case 2:
        return "USB";
      case 4:
        return english ? "Wireless" : "无线";
      case 8:
        return english ? "Dock" : "底座";
      default:
        return english ? "Power source unknown" : "电源未知";
    }
  }
}
