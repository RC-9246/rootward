package io.local.rootward.shizuku;

final class AccessoryTrialTest {
  private static SessionSeries.Sample point(
      int id, int level, int temp, int ua, int screen, int status) {
    return new SessionSeries.Sample(
        id, id * 60000L, 1, level, temp, ua, 1, status, 1500000, screen, 3800);
  }

  public static void main(String[] args) {
    AccessoryTrial a = new AccessoryTrial(), b = new AccessoryTrial(), hot = new AccessoryTrial();
    for (int i = 0; i < 5; i++) {
      a.interval(point(i, 50, 291, 1000000, 0, 2), point(i + 1, 50, 292, 1000000, 0, 2), true);
      b.interval(point(i, 50, 294, 500000, 0, 2), point(i + 1, 50, 295, 500000, 0, 2), true);
      hot.interval(point(i, 50, 314, 500000, 0, 2), point(i + 1, 50, 315, 500000, 0, 2), true);
    }
    a.interval(point(6, 50, 291, 1000000, 1, 2), point(7, 50, 291, 1000000, 0, 2), true);
    a.interval(point(7, 50, 291, 1000000, 0, 2), point(8, 50, 291, 1000000, 0, 4), true);
    a.interval(point(8, 50, 291, 1000000, 0, 2), point(9, 50, 291, 1000000, 0, 2), false);
    String matched = a.compare(b, "线A", "线B");
    if (!matched.contains("1000 mA")
        || !matched.contains("500 mA")
        || !matched.contains("5.0 分钟")
        || a.rejected != 3) throw new AssertionError(matched);
    if (!a.compare(hot, "a", "b").contains("暂不能比较")) throw new AssertionError();
    System.out.println(
        "Accessory comparison: matching, partial coverage, held and missing windows passed");
  }
}
