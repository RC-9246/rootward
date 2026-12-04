package io.local.rootward.shizuku;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.util.SizeF;
import android.widget.RemoteViews;
import io.github.rootleaf.ui.ThemePack;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

/** The desktop reads Android's broadcast and verified local state. All controls open in the app. */
public abstract class BatteryWidget extends AppWidgetProvider {
  public static final String ANALYSIS = "io.local.rootward.widget.ANALYSIS";
  private static final String REFRESH = "io.local.rootward.widget.REFRESH";
  private final int largeLayout, smallLayout, open, background, level, state, refresh;

  protected BatteryWidget(int largeLayout, int smallLayout, int open, int background, int level, int state, int refresh) {
    this.largeLayout = largeLayout;
    this.smallLayout = smallLayout;
    this.open = open;
    this.background = background;
    this.level = level;
    this.state = state;
    this.refresh = refresh;
  }

  static final class Content {
    final String headline, detail, shortHeadline, shortDetail;
    Content(String headline, String detail, String shortHeadline, String shortDetail) {
      this.headline = headline;
      this.detail = detail;
      this.shortHeadline = shortHeadline;
      this.shortDetail = shortDetail;
    }
  }

  abstract Content content(Context c, Reading r);
  abstract Intent open(Context c);

  static Content power(Reading r) {
    String watts = r == null ? "—" : r.power();
    String amps = r == null ? "—" : r.currentText();
    String volts = r != null && r.mv > 0 ? r.mv + " mV" : "—";
    String source = r == null ? "电源未知" : r.source() + " · " + r.state();
    return new Content("电池端 " + watts, amps + " · " + volts + "\n" + source, watts, "电池端 · " + amps);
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
    String time = DateFormat.getTimeFormat(c).format(new Date());
    ThemePack palette = ThemePack.load(c, true);
    RemoteViews compact = layout(c, data, time, true, palette);
    RemoteViews full = layout(c, data, time, false, palette);
    float scale = c.getResources().getConfiguration().fontScale;
    float width = 190 * scale, height = 60 + 61 * scale;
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

  private RemoteViews layout(Context c, Content data, String time, boolean compact, ThemePack palette) {
    RemoteViews v = new RemoteViews(c.getPackageName(), compact ? smallLayout : largeLayout);
    v.setInt(background, "setColorFilter", palette.surface);
    v.setTextColor(level, palette.ink);
    v.setTextColor(state, palette.muted);
    v.setTextColor(refresh, palette.accent);
    v.setTextViewText(level, compact ? data.shortHeadline : data.headline);
    v.setTextViewText(state, compact ? data.shortDetail : data.detail);
    if (!compact) v.setTextViewText(refresh, time + "  刷新");
    v.setContentDescription(open, data.headline + "，" + data.detail);
    v.setContentDescription(refresh, time + "，刷新电池读数");
    int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
    v.setOnClickPendingIntent(refresh, PendingIntent.getBroadcast(c, 0,
        new Intent(c, getClass()).setAction(REFRESH), flags));
    v.setOnClickPendingIntent(open, PendingIntent.getActivity(c, 0, open(c)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP), flags));
    return v;
  }

  public static void choose(Activity a, String[] labels, Class<?>... providers) {
    new AlertDialog.Builder(a).setTitle("添加桌面小组件").setItems(labels, (d, which) -> {
      AppWidgetManager m = AppWidgetManager.getInstance(a);
      if (Build.VERSION.SDK_INT >= 26 && m != null && m.isRequestPinAppWidgetSupported()
          && m.requestPinAppWidget(new ComponentName(a, providers[which]), null, null)) return;
      CharSequence app = a.getApplicationInfo().loadLabel(a.getPackageManager());
      new AlertDialog.Builder(a).setMessage("长按桌面空白处，打开小组件列表，在「" + app
          + "」中选择「" + labels[which] + "」。").setPositiveButton("知道了", null).show();
    }).show();
  }
}
