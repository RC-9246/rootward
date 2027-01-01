package io.local.rootward.analysis;

import android.os.BatteryManager;

public final class BatteryProperties {
  private BatteryProperties() {}

  /** Older Android versions can return zero for an unsupported getIntProperty(). */
  public static int read(BatteryManager battery, int property) {
    if (battery == null) return Integer.MIN_VALUE;
    try {
      long value = battery.getLongProperty(property);
      // A failed binder call or a sentinel must not become a real capacity or a power spike.
      if (value <= Integer.MIN_VALUE || value >= Integer.MAX_VALUE) return Integer.MIN_VALUE;
      return (int) value;
    } catch (RuntimeException unavailable) {
      return Integer.MIN_VALUE;
    }
  }
}
