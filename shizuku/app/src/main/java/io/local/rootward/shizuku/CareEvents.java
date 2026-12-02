package io.local.rootward.shizuku;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.database.sqlite.SQLiteException;
import android.os.Handler;
import android.os.Looper;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Local observations share a serial writer. The charging controller never waits on event storage.
 */
final class CareEvents {
  private static final ThreadPoolExecutor io =
      new ThreadPoolExecutor(
          1,
          1,
          0,
          TimeUnit.SECONDS,
          new ArrayBlockingQueue<>(128),
          runnable -> new Thread(runnable, "care-history"));
  private static boolean overflow;
  private static final Map<String, String> pending = new HashMap<>();
  private static Archive archive;

  private static Archive database(Context c) {
    // Called only on io. Only a process-lifetime application context is retained.
    if (archive == null) archive = new Archive(c.getApplicationContext());
    return archive;
  }

  static synchronized void record(Context c, String source, CareEvent event) {
    if (event.key.equals(pending.get(source))) return;
    pending.put(source, event.key);
    long now = System.currentTimeMillis();
    Context app = c.getApplicationContext();
    boolean gap = overflow;
    try {
      io.execute(
          () -> {
            try {
              Archive db = database(app);
              if (gap) db.appendEvent(now, "记录服务", new CareEvent("队列繁忙/" + now, "写入繁忙，部分事件未记录。"));
              db.appendEvent(now, source, event);
            } catch (SQLiteException ignored) {
              synchronized (CareEvents.class) {
                if (event.key.equals(pending.get(source))) pending.remove(source);
              }
            }
          });
      overflow = false;
    } catch (RejectedExecutionException busy) {
      pending.remove(source);
      overflow = true;
    }
  }

  static void action(Context c, String source, String message) {
    record(c, source, new CareEvent(message, message));
  }

  static void system(Context c, long segment, Reading r) {
    if (r == null) {
      record(c, "Android 上报", new CareEvent(segment + "/missing", "未取得 Android 电池读数。"));
      return;
    }
    String key = segment + "/" + r.plug + "/" + r.status + "/" + r.health;
    String detail =
        r.source()
            + " · "
            + r.state()
            + " · 健康状态"
            + r.healthLabel()
            + "。"
            + CareEvent.readings(r.level, r.temp);
    if (r.current != null) detail += " 上报电池端电流 " + Math.round(r.current / 1000.0) + " mA。";
    if (r.mv > 0) detail += " 上报电池电压 " + r.mv + " mV。";
    record(c, "Android 上报", new CareEvent(key, detail));
  }

  static void show(Activity activity, long beforeId) {
    Context app = activity.getApplicationContext();
    try {
      io.execute(
          () -> {
            Archive.EventPage page;
            try {
              page = database(app).eventPage(System.currentTimeMillis(), beforeId);
            } catch (SQLiteException e) {
              page = new Archive.EventPage("暂时无法读取本机事件。", 0);
            }
            Archive.EventPage result = page;
            new Handler(Looper.getMainLooper())
                .post(
                    () -> {
                      if (activity.isDestroyed() || activity.isFinishing()) return;
                      AlertDialog.Builder dialog =
                          new AlertDialog.Builder(activity)
                              .setTitle("策略与执行记录")
                              .setMessage(result.message)
                              .setPositiveButton("关闭", null);
                      if (result.olderThan > 0)
                        dialog.setNeutralButton("更早记录", (d, w) -> show(activity, result.olderThan));
                      dialog.show();
                    });
          });
    } catch (RejectedExecutionException busy) {
      android.widget.Toast.makeText(activity, "正在处理记录，请稍后重试。", android.widget.Toast.LENGTH_SHORT)
          .show();
    }
  }

  private CareEvents() {}
}
