package io.local.rootward.analysis;

import android.os.BatteryManager;

public final class BatteryProperties {
  private BatteryProperties() {}

  /** Older Android versions can return zero for an unsupported getIntProperty(). */
  public static int read(BatteryManager battery, int property) {
    if (battery == null) return Integer.MIN_VALUE;
    long value = battery.getLongProperty(property);
    return value > Integer.MIN_VALUE && value <= Integer.MAX_VALUE ? (int) value : Integer.MIN_VALUE;
  }
}
