package io.local.rootward.shizuku;

public class SessionSeriesTest {
  private static SessionSeries.Sample point(long id, long time, long session, int plug, int temp) {
    return new SessionSeries.Sample(id, time, session, 65, temp, -300500,
        plug, 3, SessionSeries.UNKNOWN, SessionSeries.UNKNOWN, SessionSeries.UNKNOWN);
  }
  private static void check(boolean ok, String detail) { if (!ok) throw new AssertionError(detail); }
  public static void main(String[] args) {
    SessionSeries.Page page = new SessionSeries.Page(SessionSeries.Filter.ALL, 5);
    page.addDescending(point(10, 1000000, 4, 1, 350));
    page.addDescending(point(9, 1000000 - UsageWindow.MAX_GAP, 4, 1, 375));
    check(page.spans.size() == 1 && page.spans.get(0).count == 2 && page.spans.get(0).peak == 375, "inclusive gap");
    page.addDescending(point(8, 450000, 4, 1, 350));
    page.addDescending(point(7, 460000, 4, 1, 350));
    page.addDescending(point(6, 455000, 3, 1, 350));
    page.addDescending(point(5, 453000, 3, 0, 350));
    check(page.spans.size() == 5, "large gap, rollback, service restart, unplug split");
    check(!page.addDescending(point(4, 453000, 3, 0, 350)) && page.hasOlder, "duplicate timestamp is a new span beyond page");
    SessionSeries.Page onlyBattery = new SessionSeries.Page(SessionSeries.Filter.BATTERY, 1);
    onlyBattery.addDescending(point(5, 5000, 2, -1, 340));
    onlyBattery.addDescending(point(4, 4000, 2, 0, 330));
    onlyBattery.addDescending(point(3, 3000, 2, 0, SessionSeries.UNKNOWN));
    onlyBattery.addDescending(point(2, 2000, 2, 2, 320));
    check(!onlyBattery.addDescending(point(1, 1000, 2, 0, 340)) && onlyBattery.spans.get(0).first.id == 3, "filter paginates complete spans");
    SessionSeries.Sample a = point(3, 3000, 2, 2, SessionSeries.UNKNOWN);
    check(!a.follows(point(1, 1000, 2, 2, 320)), "pruned id gap");
    check(Double.isNaN(SessionSeries.Metric.TEMP.value(a)), "missing temp");
    check(SessionSeries.Metric.CURRENT.value(a) == -300.5, "signed battery mA");
    check(point(1, 1000, 2, 2, -10).temp == -10 && a.charge == SessionSeries.UNKNOWN, "legacy null fields, subzero temperature");
    check(!SessionSeries.Filter.CONNECTED.accepts(-1) && !SessionSeries.Filter.BATTERY.accepts(-1), "unknown supply");
    System.out.println("Session history grouping, boundaries, filtered paging, missing readings and signed current passed");
  }
}
