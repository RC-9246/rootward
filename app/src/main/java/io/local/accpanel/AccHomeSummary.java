package io.local.accpanel;

import android.os.BatteryManager;

/** Combines Android's live observations with a separately timestamped ACC snapshot. */
final class AccHomeSummary {
    final String status, detail;

    private AccHomeSummary(String status, String detail) {
        this.status = status;
        this.detail = detail;
    }

    static boolean batteryFault(int health) {
        switch (health) {
            case BatteryManager.BATTERY_HEALTH_OVERHEAT:
            case BatteryManager.BATTERY_HEALTH_COLD:
            case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE:
            case BatteryManager.BATTERY_HEALTH_DEAD:
            case BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE:
                return true;
            default:
                return false;
        }
    }

    static boolean highTemperature(AccBackend.State state, float temperature) {
        return state != null && state.maxTemp > 0 && (temperature >= state.maxTemp
                || state.driverTempTenths != null && state.driverTempTenths >= state.maxTemp * 10);
    }

    private static boolean invalidThermalLimits(AccBackend.State state) {
        return state != null && (state.resumeTemp < 1 || state.resumeTemp >= state.maxTemp
                || state.maxTemp < 35 || state.maxTemp > 50);
    }

    private static boolean belowWarmLimit(AccBackend.State state, float temperature) {
        return state != null && state.coldWarm > 0 && (temperature < state.coldWarm
                || state.driverTempTenths != null && state.driverTempTenths < state.coldWarm * 10);
    }

    static boolean protectionActive(AccBackend.State state, int health, float temperature) {
        return health != BatteryManager.BATTERY_HEALTH_GOOD || Float.isNaN(temperature)
                || temperature <= 0 || invalidThermalLimits(state) || highTemperature(state, temperature)
                || belowWarmLimit(state, temperature)
                || state != null && (state.coldHeld || state.coldWarm < 0 || state.coldWarm > state.resumeTemp
                || state.driverTempTenths == null || state.driverTempTenths <= 0);
    }

    static boolean mayTopUp(AccBackend.State state, int health, float temperature) {
        return state != null && state.tripTarget == 0 && state.scheduledAt == 0 && state.holdLoaded && !state.holdUpdate
                && !"frozen".equals(state.freezer) && state.lower >= 0 && state.upper <= 100
                && state.holding && !state.resumeOverridesCapacity && state.driverLevel != null
                && state.driverLevel > state.lower && state.driverLevel < state.upper
                && state.driverTempTenths != null && !protectionActive(state, health, temperature);
    }

    static String protection(AccBackend.State state, int health, float temperature, boolean en) {
        if (health == BatteryManager.BATTERY_HEALTH_OVERHEAT)
            return en ? "Android reports overheating. Wait for the battery to cool and check again."
                    : "Android 报告电池过热，请等待降温后再核对。";
        if (batteryFault(health))
            return en ? "Android reports a battery fault. Check battery health before topping up."
                    : "Android 报告电池异常，请先查看电池健康详情。";
        if (invalidThermalLimits(state))
            return en ? "Temperature limits could not be verified. Review them before topping up."
                    : "温控区间无法核对，暂缓补电。请检查暂停和恢复温度。";
        if (highTemperature(state, temperature)) {
            boolean live = temperature >= state.maxTemp;
            if (en) return (live ? "Android temperature" : "Last driver temperature")
                    + " reached the " + state.maxTemp + " °C pause limit. Resume threshold: "
                    + state.resumeTemp + " °C.";
            return (live ? "Android 当前电池温度" : "上次驱动回读温度") + "已达到 " + state.maxTemp
                    + " °C 暂停线。恢复温度为 " + state.resumeTemp + " °C。";
        }
        if (state != null && (state.coldWarm < 0 || state.coldWarm > state.resumeTemp))
            return en ? "Check the cold-protection limits before topping up."
                    : "低温保护设置无法核对，请先检查回温线。";
        if (state != null && state.coldHeld)
            return en ? "ACC reported a cold hold. Wait until the battery warms up."
                    : "上次回读显示低温保护生效，等待电池回温。";
        if (health != BatteryManager.BATTERY_HEALTH_GOOD)
            return en ? "Battery health unknown. Top-ups are on hold." : "电池健康状态未知，暂缓补电。";
        if (Float.isNaN(temperature) || state != null && state.driverTempTenths == null)
            return en ? "Temperature unavailable. Top-ups are on hold." : "温度缺测，暂缓补电。";
        if (temperature <= 0 || state != null && state.driverTempTenths <= 0)
            return en ? "Low temperature. Top-ups are on hold." : "温度过低，暂缓补电。";
        if (belowWarmLimit(state, temperature))
            return en ? "Below the " + state.coldWarm + " °C warm-up limit. Wait before topping up."
                    : "温度低于 " + state.coldWarm + " °C 回温线，暂缓补电。";
        return "";
    }

    static AccHomeSummary read(AccBackend.State state, int plug, int androidStatus, int level,
                               float temperature, boolean reading, long now, int health, boolean en) {
        String observed = observedStatus(plug, androidStatus, en);
        String protective = protection(state, health, temperature, en);
        if (!protective.isEmpty()) return new AccHomeSummary(observed, protective);
        if (plug == 0) return new AccHomeSummary(observed,
                en ? "External power disconnected. The phone is running on battery." : "当前未接外部电源，手机正在使用电池。");
        if (state == null) return new AccHomeSummary(observed, reading
                ? (en ? "Reading ACC resume conditions…" : "正在读取 ACC 的回充条件。")
                : (en ? "Android readings only. Tap Refresh to read ACC with root." : "当前仅显示系统读数，点「刷新」可通过 root 读取 ACC。"));
        if ("frozen".equals(state.freezer) || !"运行中".equals(state.daemon))
            return new AccHomeSummary(observed, en ? "ACC is unavailable. Saved limits may be inactive."
                    : "ACC " + ("frozen".equals(state.freezer) ? "已冻结" : state.daemon) + "，保存的阈值可能尚未生效。");
        if (state.lower < 0 || state.upper > 100 || state.lower >= state.upper)
            return new AccHomeSummary(observed, en ? "Check the ACC units and limits in Charge controls."
                    : "当前配置为 " + state.capacityRange() + "，请在充电控制中查看。");
        if (state.resumeOverridesCapacity)
            return new AccHomeSummary(observed, en ? "Temperature can trigger a restart above " + state.lower + "%."
                    : "恢复温度带有优先规则，可能在 " + state.lower + "% 之前回充。");
        if (Boolean.TRUE.equals(state.cableHold) && !state.holdLoaded)
            return new AccHomeSummary(observed, en ? "Resume at " + state.lower + "% saved. Waiting for ACC to load the rule."
                    : "已保存回充下限 " + state.lower + "%，等待 ACC 载入巡航规则。");
        if (state.tripTarget > 0) return new AccHomeSummary(observed, now / 1000 >= state.tripUntil
                ? (en ? "Trip window ended. Waiting for a new ACC reading." : "出行目标已到期，等待 ACC 更新阶段。")
                : (en ? "Trip target for this cycle: " + state.tripTarget + "%." : "本轮出行目标为 " + state.tripTarget + "%。"));
        if (state.manualResume)
            return new AccHomeSummary(observed, en ? "One-time top-up to " + state.upper + "%, subject to thermal limits."
                    : "本轮已允许提前补电至 " + state.upper + "%，仍受温控约束。");

        String bounds = en ? "Resume at " + state.lower + "% · Stop at " + state.upper + "%"
                : "回充下限 " + state.lower + "%，停充上限 " + state.upper + "%。";
        if (!state.holdLoaded || !state.holding || plug < 0)
            return new AccHomeSummary(observed, bounds);
        boolean stopped = androidStatus == BatteryManager.BATTERY_STATUS_NOT_CHARGING
                || androidStatus == BatteryManager.BATTERY_STATUS_DISCHARGING;
        if (androidStatus == BatteryManager.BATTERY_STATUS_CHARGING || "充电中".equals(state.driverStatus))
            return new AccHomeSummary(observed, en ? "Charging reported during an ACC hold. Refresh to check."
                    : "ACC 上次读回为等待回充，但仍有充电报告。可刷新核对。");
        String status = stopped ? (en ? "On hold" : "已停充") : observed;
        if (state.scheduledAt > 0)
            return new AccHomeSummary(status, en ? "A top-up is scheduled before the usual " + state.lower + "% threshold."
                    : "已设置预约补电，可在常规下限 " + state.lower + "% 之前回充。");
        int controlLevel = state.driverLevel == null ? level : state.driverLevel;
        if (controlLevel >= 0 && controlLevel <= state.lower)
            return new AccHomeSummary(status, en ? "Reached " + state.lower + "%. Waiting for thermal clearance and driver restart."
                    : "已到 " + state.lower + "% 回充下限，等待温控允许及驱动恢复充电。");
        return new AccHomeSummary(status, en ? "Resume at " + state.lower + "% if temperature permits."
                + (stopped ? "\nThe battery can still power the phone while plugged in." : "")
                : "降到 " + state.lower + "% 回充\n" + (stopped ? "停充时，插着线也可能由电池供电。" : "") + "回充还需温度合适。");
    }

    static String observedStatus(int plug, int status, boolean en) {
        if (plug == 0) return en ? "On battery" : "使用电池";
        switch (status) {
            case BatteryManager.BATTERY_STATUS_CHARGING: return en ? "Charging" : "充电中";
            case BatteryManager.BATTERY_STATUS_DISCHARGING: return en ? "Discharging" : "放电中";
            case BatteryManager.BATTERY_STATUS_NOT_CHARGING: return en ? "Not charging" : "未充电";
            case BatteryManager.BATTERY_STATUS_FULL: return en ? "Full" : "已充满";
            default: return en ? "Unknown" : "状态待确认";
        }
    }
}
