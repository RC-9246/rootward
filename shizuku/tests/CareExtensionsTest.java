package io.local.rootward.shizuku;

import io.local.rootward.analysis.CycleReport;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

public final class CareExtensionsTest {
  static void check(boolean ok) {
    if (!ok) throw new AssertionError();
  }

  static final class Fake implements OemPolicy.Settings {
    final Map<String, String> values = new HashMap<>();
    String fail = "";

    public String get(String ns, String key) {
      return values.getOrDefault(key, "null");
    }

    public void put(String ns, String key, String value) throws IOException {
      if (key.equals(fail)) throw new IOException("simulated failure");
      values.put(key, value);
    }
  }

  public static void main(String[] args) throws Exception {
    String upper = "1900000000 75 1 Idle -30 wait 50 75 gap\n";
    String cable =
        "1900000100 65 0 Discharging -500000 wait 50 75 ok\n1900000120 62 1 Idle 0 wait 50 75 ok\n";
    String stable = "1900000220 62 1 Idle 0 wait 50 75 ok\n";
    String low = "1900000330 50 1 Charging 100000 fill 50 75 ok\n";
    String all = upper + cable + stable + low, passed = "已观测到一次完整";
    check(CycleReport.describe(all, "USB").contains(passed));
    for (String incomplete :
        new String[] {
          upper + cable + low,
          upper + stable + low,
          all.replace("50 1 Charging", "50 0 Discharging"),
          all.replace("Idle 0 wait", "Charging 10000 wait"),
          all.replace("62 1 Idle 0 wait 50 75 ok", "62 1 Idle 0 wait 50 75 gap"),
          all.replace("50 1 Charging", "53 1 Charging"),
          all.replace("65 0 Discharging -500000 wait", "65 0 Discharging -500000 override")
        }) check(!CycleReport.describe(incomplete, "USB").contains(passed));
    Fake f = new Fake();
    OemPolicy o = new OemPolicy("ColorOS / OxygenOS 15", f);
    f.values.put(OemPolicy.REGULAR, "0");
    f.values.put(OemPolicy.SMART, "1");
    f.fail = OemPolicy.REGULAR;
    try {
      o.apply("0/1", "1/0");
      throw new AssertionError();
    } catch (IOException expected) {
    }
    check(o.read().equals("0/1"));
    f.fail = "";
    o.apply("0/1", "1/0");
    check(o.read().equals("1/0"));
    o.apply("1/0", "0/1");
    try {
      o.apply("1/0", "0/0");
      throw new AssertionError();
    } catch (IOException expected) {
    }
    check(OemPolicy.identify("OnePlus", "KB2000", 30, "", "V11").isEmpty());
    check(OemPolicy.identify("OnePlus", "Nord", 35, "", "V15.0").equals(o.kind));
    OemPolicy sam = new OemPolicy("One UI 8", f);
    f.values.put(OemPolicy.SAM, "3");
    f.values.put(OemPolicy.LIMIT, "90");
    sam.apply("3/90", "1/90");
    check(sam.describe(sam.read()).contains("90%"));
    sam.apply("1/90", "3/90");
    check(!sam.recognized("2/90"));
    System.out.println(
        "PASS cruise evidence coverage, OEM readback, undo, partial rollback and firmware gates");
  }
}
