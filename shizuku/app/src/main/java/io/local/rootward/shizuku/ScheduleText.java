package io.local.rootward.shizuku;

import static io.github.rootleaf.ui.CareLanguage.english;
import static io.github.rootleaf.ui.CareLanguage.text;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Presentation only. Weekday bit zero continues to mean Monday in both languages. */
final class ScheduleText {
  private static final String[] DAYS = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
  private static final DateTimeFormatter ENGLISH_TIME =
      DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.ENGLISH);

  static String[] days(Context c) {
    return english(c) ? DAYS : WeeklyPlan.LABELS;
  }

  static String weekly(Context c, SharedPreferences p) {
    if (!english(c)) return WeeklyPlan.describe(p);
    int mask = WeeklyPlan.days(p);
    return mask == 0 ? "Weekly top-up"
        : summary(c, mask, WeeklyPlan.minutes(p), p.getString("weeklyZone", ""));
  }

  static String summary(Context c, int mask, int minutes, String zone) {
    StringBuilder result = new StringBuilder();
    String[] names = days(c);
    for (int i = 0; i < names.length; i++) {
      if ((mask & (1 << i)) == 0) continue;
      if (result.length() > 0) result.append(text(c, "、", ", "));
      result.append(names[i]);
    }
    return String.format(Locale.ROOT, text(c, "%s %02d:%02d（%s）", "%s %02d:%02d (%s)"),
        result, minutes / 60, minutes % 60, zone);
  }

  static String window(Context c, SharedPreferences p) {
    return english(c) ? englishWindow(BoostPlan.start(p), BoostPlan.end(p)) : BoostPlan.window(p);
  }

  static String window(Context c, long start) {
    return english(c) ? englishWindow(start, start + BoostWindow.HOUR) : BoostPlan.window(start);
  }

  private static String englishWindow(long start, long end) {
    ZoneId zone = ZoneId.systemDefault();
    return ENGLISH_TIME.format(Instant.ofEpochMilli(start).atZone(zone)) + " – "
        + ENGLISH_TIME.format(Instant.ofEpochMilli(end).atZone(zone));
  }

  static String englishTime(long when, String zone) {
    Instant instant = Instant.ofEpochMilli(when);
    try {
      return ENGLISH_TIME.format(instant.atZone(ZoneId.of(zone)));
    } catch (java.time.DateTimeException unavailable) {
      return instant.toString();
    }
  }

  // Android's built-in alert rows can truncate a target, zone or custom name at large font sizes.
  static ArrayAdapter<String> rows(Context c, String[] labels) {
    return new ArrayAdapter<String>(c, android.R.layout.simple_list_item_1, labels) {
      @Override public View getView(int position, View recycled, ViewGroup parent) {
        TextView row = (TextView) super.getView(position, recycled, parent);
        float density = c.getResources().getDisplayMetrics().density;
        int side = Math.round(20 * density), vertical = Math.round(10 * density);
        row.setLayoutParams(new AbsListView.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.setPaddingRelative(side, vertical, side, vertical);
        row.setMinHeight(Math.round(48 * density));
        row.setSingleLine(false);
        row.setEllipsize(null);
        return row;
      }
    };
  }

  private ScheduleText() {}
}
