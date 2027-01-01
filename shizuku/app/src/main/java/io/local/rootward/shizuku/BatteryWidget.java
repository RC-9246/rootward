package io.local.rootward.shizuku;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.text.format.DateUtils;
import android.util.SizeF;
import android.util.TypedValue;
import android.widget.RemoteViews;
import io.github.rootleaf.ui.CareLanguage;
import io.github.rootleaf.ui.ThemePack;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** The desktop reads Android's battery report and local state. Changes require opening the app. */
public abstract class BatteryWidget extends AppWidgetProvider {
  public static final String ANALYSIS = "io.local.rootward.widget.ANALYSIS";
  private static final String REFRESH = "io.local.rootward.widget.REFRESH";
  private static final int FLAGS = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
  private final int largeLayout, smallLayout, open, background, level, state, note, refresh, health, trends;

  protected BatteryWidget(int largeLayout, int smallLayout, int open, int background, int level,
      int state, int note, int refresh, int health, int trends) {
    this.largeLayout = largeLayout;
    this.smallLayout = smallLayout;
    this.open = open;
    this.background = background;
    this.level = level;
    this.state = state;
    this.note = note;
    this.refresh = refresh;
    this.health = health;
    this.trends = trends;
  }

  static final class Content {
    final String headline, detail, note, shortHeadline, shortDetail;
    Content(String headline, String detail, String note, String shortHeadline, String shortDetail) {
      this.headline = headline;
      this.detail = detail;
      this.note = note;
      this.shortHeadline = shortHeadline;
      this.shortDetail = shortDetail;
    }
  }

  abstract Content content(Context c, Reading r);
  abstract Intent open(Context c);

  static String clock(long at) {
    String pattern = DateUtils.isToday(at) ? "HH:mm" : "MM/dd HH:mm";
    return new SimpleDateFormat(pattern, Locale.ROOT).format(new Date(at));
  }

  static String systemFault(Reading r, boolean en) {
    if (r == null) return "";
    switch (r.health) {
      case BatteryManager.BATTERY_HEALTH_OVERHEAT: return en ? "Overheating" : "过热";
      case BatteryManager.BATTERY_HEALTH_COLD: return en ? "Too cold" : "低温";
      case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE: return en ? "Overvoltage" : "过压";
      case BatteryManager.BATTERY_HEALTH_DEAD: return en ? "Battery failure" : "电池失效";
      case BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE: return en ? "Battery fault" : "电池故障";
      default: return "";
    }
  }

  static String systemLine(Reading r, boolean en) {
    if (r == null) return en ? "Android · No reading" : "Android · 暂无读数";
    String fault = systemFault(r, en);
    if (!fault.isEmpty()) return "Android · " + fault;
    if (!en) return "Android · " + r.state() + " · " + r.source();
    String status, source;
    switch (r.status) {
      case BatteryManager.BATTERY_STATUS_CHARGING: status = "Charging"; break;
      case BatteryManager.BATTERY_STATUS_DISCHARGING: status = "Discharging"; break;
      case BatteryManager.BATTERY_STATUS_NOT_CHARGING: status = "Not charging"; break;
      case BatteryManager.BATTERY_STATUS_FULL: status = "Full"; break;
      default: status = "Unknown";
    }
    switch (r.plug) {
      case 0: source = "Battery"; break;
      case BatteryManager.BATTERY_PLUGGED_AC: source = "AC"; break;
      case BatteryManager.BATTERY_PLUGGED_USB: source = "USB"; break;
      case BatteryManager.BATTERY_PLUGGED_WIRELESS: source = "Wireless"; break;
      case BatteryManager.BATTERY_PLUGGED_DOCK: source = "Dock"; break;
      default: source = "—";
    }
    return "Android · " + status + " · " + source;
  }

  static Content power(Context c, Reading r) {
    boolean en = CareLanguage.english(c);
    String watts = r == null ? "—" : r.power();
    String amps = r == null ? "—" : r.currentText();
    String volts = r != null && r.mv > 0 ? r.mv + " mV" : "—";
    String temp = r == null ? "—" : r.temperature();
    String shortDetail = systemFault(r, en);
    if (shortDetail.isEmpty()) shortDetail = (en ? "Battery net · " : "电池净功率 · ") + amps;
    return new Content(watts + (en ? "   Battery net" : "   电池净功率"), systemLine(r, en),
        amps + " · " + volts + " · " + temp, watts, shortDetail);
  }

  @Override public void onReceive(Context c, Intent i) {
    if (REFRESH.equals(i.getAction()) || ThemePack.APPEARANCE_CHANGED.equals(i.getAction())) refreshInstalled(c);
    else super.onReceive(c, i);
  }

  @Override public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle o) {
    onUpdate(c, m, new int[] {id});
  }

  final void refreshInstalled(Context c) {
    AppWidgetManager m = AppWidgetManager.getInstance(c);
    if (m != null) onUpdate(c, m, m.getAppWidgetIds(new ComponentName(c, getClass())));
  }

  @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
    if (ids.length == 0) return;
    render(c, m, ids, Reading.now(c));
  }

  final void refreshSample(Context c, Reading sample) {
    AppWidgetManager m = AppWidgetManager.getInstance(c);
    if (m == null) return;
    int[] ids = m.getAppWidgetIds(new ComponentName(c, getClass()));
    if (ids.length != 0) render(c, m, ids, sample);
  }

  private void render(Context c, AppWidgetManager m, int[] ids, Reading sample) {
    Content data = content(c, sample);
    String time = clock(sample == null ? System.currentTimeMillis() : sample.time);
    ThemePack day = ThemePack.load(c, true), night = day;
    Configuration config = c.getResources().getConfiguration();
    if (Build.VERSION.SDK_INT >= 31) {
      // The launcher may change modes while the app and its sampling service are stopped.
      boolean dark = (config.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
      Configuration other = new Configuration();
      other.uiMode = dark ? Configuration.UI_MODE_NIGHT_NO : Configuration.UI_MODE_NIGHT_YES;
      ThemePack alternate = ThemePack.load(c.createConfigurationContext(other), true);
      if (dark) day = alternate;
      else night = alternate;
    }
    RemoteViews compact = layout(c, data, time, true, day, night);
    RemoteViews full = layout(c, data, time, false, day, night);
    float scale = Math.max(1f, config.fontScale);
    float width = 24 + 196 * scale, height = 60 + 60 * scale;
    if (Build.VERSION.SDK_INT >= 31) {
      Map<SizeF, RemoteViews> layouts = new LinkedHashMap<>();
      layouts.put(new SizeF(1, 1), compact);
      layouts.put(new SizeF(width, height), full);
      m.updateAppWidget(ids, new RemoteViews(layouts));
      return;
    }
    for (int id : ids) {
      Bundle o = m.getAppWidgetOptions(id);
      RemoteViews portrait = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) >= width
          && o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) >= height ? full : compact;
      RemoteViews landscape = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH) >= width
          && o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT) >= height ? full : compact;
      m.updateAppWidget(id, new RemoteViews(landscape, portrait));
    }
  }

  private static void color(RemoteViews v, int id, String method, int day, int night) {
    if (Build.VERSION.SDK_INT >= 31) v.setColorInt(id, method, day, night);
    else v.setInt(id, method, day);
  }

  private RemoteViews layout(Context c, Content data, String time, boolean compact, ThemePack day, ThemePack night) {
    boolean en = CareLanguage.english(c);
    RemoteViews v = new RemoteViews(c.getPackageName(), compact ? smallLayout : largeLayout);
    color(v, background, "setColorFilter", day.surface, night.surface);
    color(v, level, "setTextColor", day.ink, night.ink);
    color(v, state, "setTextColor", day.muted, night.muted);
    color(v, refresh, "setTextColor", day.accent, night.accent);
    v.setTextViewText(level, compact ? data.shortHeadline : data.headline);
    v.setTextViewText(state, compact ? data.shortDetail : data.detail);
    if (compact) {
      // Framework auto-sizing for long signed wattages starts with Android 8.
      if (Build.VERSION.SDK_INT < 26 && data.shortHeadline.length() > 6)
        v.setTextViewTextSize(level, TypedValue.COMPLEX_UNIT_SP, 14);
    } else {
      color(v, note, "setTextColor", day.muted, night.muted);
      v.setTextViewText(note, data.note);
      v.setTextViewText(refresh, "↻ " + time);
      shortcut(c, v, health, en ? "Health" : "健康", BatteryHealthActivity.class, day, night);
      shortcut(c, v, trends, en ? "Trends" : "趋势", CareTrendsActivity.class, day, night);
    }
    v.setContentDescription(open, data.headline + ". " + data.detail + ". " + data.note
        + (en ? ". Open Rootward" : "。打开归根"));
    v.setContentDescription(refresh, (en ? "Refresh battery reading. Last checked " : "刷新电池读数，上次检查 ") + time);
    v.setOnClickPendingIntent(refresh, PendingIntent.getBroadcast(c, 0,
        new Intent(c, getClass()).setAction(REFRESH), FLAGS));
    v.setOnClickPendingIntent(open, PendingIntent.getActivity(c, 0, open(c)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP), FLAGS));
    return v;
  }

  private static void shortcut(Context c, RemoteViews v, int id, String label, Class<?> target,
      ThemePack day, ThemePack night) {
    color(v, id, "setTextColor", day.accent, night.accent);
    v.setTextViewText(id, label);
    Intent intent = new Intent(c, target).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
    v.setOnClickPendingIntent(id, PendingIntent.getActivity(c, id, intent, FLAGS));
  }

  public static void choose(Activity a, String[] labels, Class<?>... providers) {
    boolean en = CareLanguage.english(a);
    String[] names = labels.clone();
    if (en) {
      for (int index = 0; index < names.length; index++) {
        switch (names[index]) {
          case "ACC 充电控制": names[index] = "ACC charging controls"; break;
          case "电池养护": names[index] = "Battery care"; break;
          case "电池端功率": names[index] = "Battery power"; break;
        }
      }
    }
    new AlertDialog.Builder(a).setTitle(en ? "Add a home screen widget" : "添加桌面小组件").setItems(names, (d, which) -> {
      AppWidgetManager m = AppWidgetManager.getInstance(a);
      if (Build.VERSION.SDK_INT >= 26 && m != null && m.isRequestPinAppWidgetSupported()
          && m.requestPinAppWidget(new ComponentName(a, providers[which]), null, null)) return;
      CharSequence app = a.getApplicationInfo().loadLabel(a.getPackageManager());
      String hint = en ? "Touch and hold an empty area of the home screen. Open Widgets and choose "
          + names[which] + " under " + app + "."
          : "长按桌面空白处，打开小组件列表，在「" + app + "」中选择「" + names[which] + "」。";
      new AlertDialog.Builder(a).setMessage(hint).setPositiveButton(en ? "OK" : "知道了", null).show();
    }).show();
  }
}
