package io.local.rootward.shizuku;

import android.os.*;
import java.io.*;
import java.util.concurrent.*;

/** ADB's user service executes only fixed settings commands for the foreground primary user. */
final class OemControl {
  static String command(String... args) throws IOException {
    java.lang.Process proc = new ProcessBuilder(args).redirectErrorStream(true).start();
    FutureTask<String> task =
        new FutureTask<>(
            () -> {
              try (InputStream in = proc.getInputStream();
                  ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] b = new byte[512];
                int n;
                while ((n = in.read(b)) != -1) {
                  if (out.size() + n > 8192) throw new IOException();
                  out.write(b, 0, n);
                }
                if (proc.waitFor() != 0) throw new IOException();
                return out.toString("UTF-8").trim();
              }
            });
    Thread t = new Thread(task, "rootward-oem-read");
    t.setDaemon(true);
    t.start();
    try {
      return task.get(3, TimeUnit.SECONDS);
    } catch (Exception e) {
      throw new IOException("系统未完成原厂设置操作。", e);
    } finally {
      proc.destroy();
      task.cancel(true);
    }
  }

  static synchronized Bundle run(String identity, String expected, String target, long deadline) {
    Bundle result = new Bundle();
    try {
      if (android.os.Process.myUid() != 2000
          || android.os.Binder.getCallingUid() / 100000 != 0
          || !"0".equals(command("/system/bin/am", "get-current-user")))
        throw new IOException("仅支持已授权的 ADB Shizuku 和主用户。");
      String type =
          OemPolicy.identify(
              Build.MANUFACTURER,
              Build.MODEL,
              Build.VERSION.SDK_INT,
              command("/system/bin/getprop", "ro.build.version.oneui"),
              command("/system/bin/getprop", "ro.build.version.oplusrom"));
      if (type.isEmpty()) throw new IOException("此机型和系统版本尚无已知原厂适配，可使用系统电池设置。");
      String id = type + "@" + Build.FINGERPRINT;
      OemPolicy p =
          new OemPolicy(
              type,
              new OemPolicy.Settings() {
                public String get(String ns, String key) throws IOException {
                  return command("/system/bin/settings", "--user", "0", "get", ns, key);
                }

                public void put(String ns, String key, String value) throws IOException {
                  if (SystemClock.elapsedRealtime() > deadline
                      || deadline - SystemClock.elapsedRealtime() > 20000)
                    throw new IOException("本次请求已过期。");
                  String out =
                      command("/system/bin/settings", "--user", "0", "put", ns, key, value);
                  if (!out.isEmpty()) throw new IOException("系统拒绝原厂设置写入。");
                }
              });
      if (!target.isEmpty()) {
        if (!id.equals(identity)) throw new IOException("系统版本或适配器已改变。");
        p.apply(expected, target);
      }
      String value = p.read();
      result.putString("id", id);
      result.putString("kind", type);
      result.putString("value", value);
      result.putString("label", p.describe(value));
      result.putString("goal", p.protectedValue(value));
    } catch (Exception e) {
      result.putString("error", e.getMessage() == null ? "无法核对原厂保护。" : e.getMessage());
    }
    return result;
  }
}
