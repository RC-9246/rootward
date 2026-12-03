package io.local.rootward.shizuku;

import java.io.IOException;

/** Only existing, enumerated firmware states can be written and restored. */
final class OemPolicy {
  interface Settings {
    String get(String ns, String key) throws IOException;

    void put(String ns, String key, String value) throws IOException;
  }

  static final String SAM = "protect_battery", LIMIT = "battery_protection_threshold";
  static final String REGULAR = "regular_charge_protection_switch_state",
      SMART = "smart_charge_protection_switch_state";
  final String kind;
  private final Settings db;

  OemPolicy(String kind, Settings db) {
    this.kind = kind;
    this.db = db;
  }

  static String identify(String maker, String model, int api, String oneUi, String oplus) {
    if ("samsung".equalsIgnoreCase(maker) && oneUi.matches("[0-9]{5}")) {
      int ui = Integer.parseInt(oneUi);
      if (ui >= 40000 && ui <= 59999) return "One UI 4–5";
      if (ui >= 80000 && ui <= 89999) return "One UI 8";
    }
    if (("oneplus".equalsIgnoreCase(maker)
            || "oppo".equalsIgnoreCase(maker)
            || "realme".equalsIgnoreCase(maker))
        && oplus.matches("(?i)V?15(?:[._-].*)?")) return "ColorOS / OxygenOS 15";
    if ("google".equalsIgnoreCase(maker)
        && model.matches("Pixel (6a|7[a-zA-Z ]*|8[a-zA-Z ]*|9[a-zA-Z ]*)")
        && api >= 35) return "Pixel（只读）";
    return "";
  }

  String read() throws IOException {
    if (kind.startsWith("One UI")) {
      String mode = db.get("global", SAM);
      if (kind.endsWith("8")) return mode + "/" + db.get("global", LIMIT);
      return mode;
    }
    if (kind.startsWith("ColorOS"))
      return db.get("system", REGULAR) + "/" + db.get("system", SMART);
    if (kind.startsWith("Pixel"))
      return db.get("secure", "charge_optimization_mode")
          + "/"
          + db.get("secure", "adaptive_charging_enabled");
    return "";
  }

  boolean recognized(String value) {
    if (kind.equals("One UI 4–5")) return value.matches("[01]");
    if (kind.equals("One UI 8")) return value.matches("[013]/(80|85|90|95)");
    return kind.startsWith("ColorOS") && value.matches("0/0|0/1|1/0");
  }

  String protectedValue(String current) {
    if (!recognized(current)) return "";
    if (kind.equals("One UI 8")) return "1/" + current.substring(2);
    return kind.startsWith("ColorOS") ? "1/0" : "1";
  }

  String describe(String value) {
    if (kind.startsWith("Pixel"))
      return value.equals("1/0")
          ? "固定 80%"
          : value.equals("0/1") ? "自适应" : value.equals("0/0") ? "未启用保护" : "状态未识别";
    if (kind.equals("One UI 8") && value.startsWith("2/")) return "系统已启动长期接电保护";
    if (!recognized(value)) return "缺少已知的设置读数";
    switch (value.charAt(0)) {
      case '1':
        return "限充 "
            + (kind.endsWith("8") ? value.substring(2) : kind.startsWith("ColorOS") ? "80" : "85")
            + "%";
      case '3':
        return "标准保护";
      default:
        return value.equals("0/1") ? "智能充电" : "固定限充关闭";
    }
  }

  void apply(String expected, String target) throws IOException {
    if (!recognized(expected) || !recognized(target) || !expected.equals(read()))
      throw new IOException("原厂设置已变化或型号不支持。");
    if (expected.equals(target)) return;
    if (kind.startsWith("One UI")) {
      if (kind.endsWith("8") && !expected.substring(2).equals(target.substring(2)))
        throw new IOException("原厂百分比档位已变化。");
      db.put("global", SAM, target.substring(0, 1));
    } else {
      // Never enable both mutually exclusive switches. Keep enough information to roll back a
      // partial transition.
      boolean neutralized = false;
      try {
        if (expected.equals("1/0")) {
          db.put("system", REGULAR, "0");
          neutralized = true;
        } else if (expected.equals("0/1")) {
          db.put("system", SMART, "0");
          neutralized = true;
        }
        if (!read().equals("0/0")) throw new IOException("原厂设置已变化。");
        if (!target.equals("0/0")) db.put("system", target.equals("1/0") ? REGULAR : SMART, "1");
        if (!target.equals(read())) throw new IOException("固件未确认目标。");
      } catch (IOException e) {
        if (neutralized && !expected.equals("0/0") && read().equals("0/0"))
          db.put("system", expected.equals("1/0") ? REGULAR : SMART, "1");
        throw e;
      }
    }
    if (!target.equals(read())) throw new IOException("固件未确认新设置。");
  }
}
