package io.local.rootward.shizuku;

import android.content.Context;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Fixed battery operations hosted in a Shizuku UserService. */
public final class BatteryReader extends IBatteryReader.Stub {
  private final Context serviceContext;

  public BatteryReader() {
    this(null);
  }

  // Shizuku 13 supplies the context used by the UserService. Older versions can still report UIDs.
  public BatteryReader(Context context) {
    serviceContext = context;
    if (android.os.Build.VERSION.SDK_INT < 26) {
      SystemBattery.legacyInodeReader = path -> {
        try {
          android.system.StructStat stat = android.system.Os.stat(path.toString());
          return "(dev=" + Long.toHexString(stat.st_dev) + ",ino=" + stat.st_ino + ")";
        } catch (android.system.ErrnoException failure) {
          throw new IOException(failure);
        }
      };
    }
  }

  @Override
  public synchronized String nightWakeStats() { return batteryStats(true); }

  @Override
  public synchronized String appBatteryUsage() { return batteryStats(false); }

  private String batteryStats(boolean night) {
    if (Process.myUid() != 2000) throw new SecurityException("请以 ADB 模式启动 Shizuku");
    int caller = Binder.getCallingUid();
    java.lang.Process process;
    try {
      process =
          new ProcessBuilder("/system/bin/dumpsys", "-t", "6", "batterystats", "-c", "--charged")
              .redirectErrorStream(true)
              .start();
    } catch (IOException | SecurityException e) {
      return "无法启动系统电池统计。";
    }
    FutureTask<String> result =
        new FutureTask<>(
            () -> {
              if (night) {
                String snapshot = io.local.rootward.analysis.WakeStats.read(process.getInputStream(), caller);
                return process.waitFor() == 0 ? snapshot : "";
              }
              AppBatteryUsage ranking = AppBatteryUsage.read(process.getInputStream(), caller);
              if (process.waitFor() != 0) return "系统电池统计命令未成功完成，请稍后重试。";
              return ranking.report(
                  uid ->
                      serviceContext == null
                          ? null
                          : serviceContext.getPackageManager().getPackagesForUid(uid));
            });
    Thread thread = new Thread(result, "battery-usage-reader");
    thread.setDaemon(true);
    try {
      thread.start();
      return result.get(8, TimeUnit.SECONDS);
    } catch (TimeoutException e) {
      return "系统电池统计超时，请稍后重试。";
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return "系统电池统计读取已中断。";
    } catch (ExecutionException e) {
      if (e.getCause() instanceof AppBatteryUsage.Unavailable) return e.getCause().getMessage();
      return "无法读取系统电池统计。";
    } finally {
      if (android.os.Build.VERSION.SDK_INT >= 26) process.destroyForcibly();
      else process.destroy();
      result.cancel(true);
    }
  }

  @Override public android.os.Bundle oemPolicy(String id,String before,String target,long deadline) {
    return OemControl.run(id,before,target,deadline);
  }

  @Override
  public android.os.Bundle nativeLimit(
      String id, int low, int high, int side, int value, long expires) {
    NativeLimits.State s =
        NativeLimits.run(
            Process.myUid(),
            java.nio.file.Paths.get("/sys/class/power_supply"),
            id,
            low,
            high,
            side,
            value,
            (node, level) -> {
              long remaining = expires - android.os.SystemClock.elapsedRealtime();
              if (remaining <= 0 || remaining > 15000) throw new IOException("request expired");
              NativeLimits.submit(node, level);
            });
    android.os.Bundle b = new android.os.Bundle();
    b.putString("id", s.id);
    b.putString("name", s.name);
    b.putInt("start", s.start);
    b.putInt("end", s.end);
    b.putInt("writable", s.writable);
    b.putBoolean("confirmedChange", s.confirmedChange);
    b.putString("note", s.note);
    return b;
  }

  @Override
  public android.os.Bundle chargeMode(String expectedId, int action) {
    ChargeBehaviour.Result r =
        ChargeBehaviour.operate(Process.myUid(), expectedId == null ? "" : expectedId, action);
    android.os.Bundle result = new android.os.Bundle();
    result.putString("id", r.id);
    result.putInt("mode", r.mode);
    return result;
  }

  @Override
  public void destroy() {
    System.exit(0);
  }

  private static void appendBatteryService(StringBuilder report) {
    java.lang.Process process = null;
    try {
      process =
          new ProcessBuilder("/system/bin/dumpsys", "-t", "3", "battery")
              .redirectErrorStream(true)
              .start();
      try (BufferedReader input =
          new BufferedReader(
              new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
        for (int n = 0; n < 120; n++) {
          String line = input.readLine();
          if (line == null) break;
          String[] field = line.trim().split(":\\s*", 2);
          if (field.length != 2 || !field[1].matches("[0-9]{1,12}")) continue;
          String label;
          switch (field[0]) {
            case "Max charging current":
              label = "系统充电电流上限（µA）";
              break;
            case "Max charging voltage":
              label = "系统充电电压上限（µV）";
              break;
            case "Charge counter":
              label = "系统剩余电荷（µAh）";
              break;
            default:
              continue;
          }
          report.append("\n").append(label).append("  ").append(field[1]);
        }
      }
    } catch (IOException | SecurityException ignored) {
    } finally {
      if (process != null) process.destroy();
    }
  }

  @Override
  public String readSnapshot() {
    return readDiagnostics().getString("report");
  }

  @Override
  public Bundle readDiagnostics() {
    if (Process.myUid() != 2000) throw new SecurityException("请以 ADB 模式启动 Shizuku");
    StringBuilder report = new StringBuilder("Shizuku · ADB shell (UID 2000)");
    SupplyReport.Gauge gauge = new SupplyReport.Gauge();
    long readAt = System.currentTimeMillis();
    report.append(SupplyReport.read(java.nio.file.Paths.get("/sys/class/power_supply"), gauge));
    appendBatteryService(report);
    Bundle snapshot = new Bundle();
    snapshot.putString("report", report.toString());
    snapshot.putBundle("gauge", BatteryHealthActivity.driver("Shizuku", readAt, gauge.cycles,
        gauge.fullUah, gauge.designUah));
    return snapshot;
  }
}
