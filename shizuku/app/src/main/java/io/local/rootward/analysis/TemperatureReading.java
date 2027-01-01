package io.local.rootward.analysis;

/** BatteryManager reports tenths of a degree Celsius. Keep missing values distinct from 0 °C. */
public final class TemperatureReading {
  private TemperatureReading() {}

  public static boolean valid(int tenths) { return tenths >= -600 && tenths <= 1500; }
}
