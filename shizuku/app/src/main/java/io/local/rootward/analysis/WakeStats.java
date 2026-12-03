package io.local.rootward.analysis;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Accept only current-user UID aggregate partial-wakelock and alarm counts, and stats epoch. */
public final class WakeStats {
  public static String read(InputStream input, int callerUid) throws Exception {
    Map<Integer, long[]> metrics = new TreeMap<>();
    long epoch = -1;
    try (BufferedReader reader =
        new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
      int chars = 0;
      for (String line; (line = reader.readLine()) != null; ) {
        chars += line.length() + 1;
        if (chars > 8 * 1024 * 1024 || line.length() > 65536 || metrics.size() > 2000) return "";
        String[] f = line.split(",", 11);
        if (f.length < 5 || !"l".equals(f[2])) continue;
        try {
          if ("bt".equals(f[3]) && "0".equals(f[1]) && f.length >= 10) {
            epoch = Long.parseLong(f[9]);
            continue;
          }
          boolean lock = "awl".equals(f[3]), alarm = "wua".equals(f[3]);
          if (!lock && !alarm || f.length < 6) continue;
          int uid = Integer.parseInt(f[1]), app = uid % 100000;
          if (uid / 100000 != callerUid / 100000 || app < 10000 || app > 19999) continue;
          long value = Long.parseLong(f[lock ? 4 : 5]);
          if (value < 0 || value > Long.MAX_VALUE / 65536) continue;
          long[] row = metrics.get(uid);
          if (row == null) {
            row = new long[] {-1, -1};
            metrics.put(uid, row);
          }
          if (lock) row[0] = value;
          else {
            if (row[1] > Long.MAX_VALUE - value) return "";
            row[1] = Math.max(0, row[1]) + value;
          }
        } catch (NumberFormatException ignored) {
        }
      }
    }
    if (epoch <= 0) return "";
    JSONObject data = new JSONObject(), entries = new JSONObject();
    data.put("epoch", epoch).put("uids", entries);
    for (Map.Entry<Integer, long[]> e : metrics.entrySet()) {
      entries.put(e.getKey().toString(), new JSONArray().put(e.getValue()[0]).put(e.getValue()[1]));
    }
    return data.toString();
  }

  static String compare(android.content.Context context, String first, String last) {
    try {
      JSONObject a = new JSONObject(first), b = new JSONObject(last);
      if (a.getLong("epoch") != b.getLong("epoch")) return "系统统计周期已变化，应用增量不可比。";
      JSONObject from = a.getJSONObject("uids"), to = b.getJSONObject("uids");
      List<long[]> changed = new ArrayList<>();
      int comparable = 0;
      for (Iterator<String> keys = from.keys(); keys.hasNext(); ) {
        String uid = keys.next();
        JSONArray left = from.getJSONArray(uid), right = to.optJSONArray(uid);
        if (right == null) continue;
        long lock = delta(left, right, 0), alarms = delta(left, right, 1);
        if (lock >= 0 || alarms >= 0) comparable++;
        if (lock > 0 || alarms > 0) changed.add(new long[] {Long.parseLong(uid), lock, alarms});
      }
      Collections.sort(
          changed, (x, y) -> x[1] == y[1] ? Long.compare(y[2], x[2]) : Long.compare(y[1], x[1]));
      if (comparable == 0) return "两次快照缺少同一应用的可比统计。";
      if (changed.isEmpty()) return "两端均有可比读数的应用 UID 没有观测到增长，缺报项不计。";
      StringBuilder s = new StringBuilder("当前用户 UID，按局部唤醒锁时长排序，最多列十项。");
      for (int i = 0; i < Math.min(10, changed.size()); i++) {
        long[] v = changed.get(i);
        String[] packages = null;
        try {
          packages = context.getPackageManager().getPackagesForUid((int) v[0]);
        } catch (RuntimeException unavailable) {
        }
        s.append("\n");
        if (packages != null && packages.length > 0) {
          s.append(packages[0]).append(packages.length > 1 ? " 等共享 " : " · ");
        }
        s.append("UID ")
            .append(v[0])
            .append(" · 持锁 ")
            .append(v[1] < 0 ? "—" : v[1] / 1000 + " 秒")
            .append(" · 唤醒闹钟 ")
            .append(v[2] < 0 ? "—" : v[2] + " 次");
      }
      return s.toString();
    } catch (Exception missing) {
      return "应用统计缺测。两次快照均需已连接的诊断服务。";
    }
  }

  private static long delta(JSONArray a, JSONArray b, int index) throws JSONException {
    long first = a.getLong(index), last = b.getLong(index);
    return first >= 0 && last >= first ? last - first : -1;
  }
}
