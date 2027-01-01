package io.local.rootward.shizuku;

import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import io.github.rootleaf.ui.CareLanguage;

/** Resume a previously enabled recorder after the user's data becomes available. */
public final class RestoreWatch extends BroadcastReceiver {
  static final int RECOVERY_NOTICE = 35;

  @Override
  public void onReceive(Context context, Intent intent) {
    String action = intent.getAction();
    if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
        && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) return;
    if (!ObserverApp.prefs(context).getBoolean("watch", false)) return;
    try {
      WatchNotices.start(context, new Intent(context, WatchService.class));
    } catch (RuntimeException restricted) {
      // Keep the user's choice. Opening the activity can retry from the foreground.
      Log.w("Rootward", "Background monitoring restart was restricted", restricted);
      try {
        showRecovery(context);
      } catch (RuntimeException unavailable) {
        // Notifications can be revoked between the enabled check and posting.
        Log.w("Rootward", "Background recovery notice unavailable", unavailable);
      }
    }
  }

  private static void showRecovery(Context context) {
    NotificationManager manager = context.getSystemService(NotificationManager.class);
    if (manager == null) return;
    manager.cancel(32);
    manager.cancel(BoostPlan.NOTICE);
    if (!manager.areNotificationsEnabled()) return;
    WatchNotices.ensureChannels(context);
    boolean en = CareLanguage.english(context);
    PendingIntent open =
        PendingIntent.getActivity(
            context,
            RECOVERY_NOTICE,
            new Intent(context, MainActivity.class),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    manager.notify(
        RECOVERY_NOTICE,
        WatchNotices.builder(context, WatchService.ALERT)
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle(en ? "Battery recording on hold" : "电池记录等待恢复")
            .setContentText(en ? "Android restricted background start. Open Rootward to resume."
                : "系统限制了后台启动，点此打开归根继续记录。")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build());
  }
}
