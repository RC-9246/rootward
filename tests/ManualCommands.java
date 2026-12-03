package io.local.accpanel;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** Generate the real installer commands for tests in an isolated toybox directory. */
public class ManualCommands {
    private static String pluginBody;

    public static void main(String[] args) throws Exception {
        String plugin = new String(Files.readAllBytes(Paths.get(args[0])), StandardCharsets.UTF_8);
        pluginBody = plugin.replace("'", "'\\''");
        Path target = Paths.get(args[1]);
        save(target.resolve("enable"), StrictHold.command(true, plugin, true));
        save(target.resolve("resume"), StrictHold.manualCommand(true, plugin));
        save(target.resolve("cancel"), StrictHold.manualCommand(false, null));
        save(target.resolve("schedule"), StrictHold.scheduleCommand(System.currentTimeMillis()/1000 + 1800, plugin));
        save(target.resolve("cancelSchedule"), StrictHold.scheduleCommand(0, null));
        save(target.resolve("trip"), StrictHold.tripCommand(90, 30, plugin));
        save(target.resolve("tripBase"), StrictHold.tripCommand(75, 10, plugin));
        save(target.resolve("tripFull"), StrictHold.tripCommand(100, 360, plugin));
        save(target.resolve("tripLow"), StrictHold.tripCommand(74, 10, plugin));
        save(target.resolve("cancelTrip"), StrictHold.tripCommand(0, 0, null));
        for (int[] bounds : new int[][] {{101, 30}, {0, 10}, {90, 9}, {90, 361}}) {
            try {
                StrictHold.tripCommand(bounds[0], bounds[1], plugin);
                throw new AssertionError("unexpected grant for invalid target/minutes");
            } catch (java.io.IOException expected) { }
        }
        Files.write(target.resolve("freezer-runtime"), StrictHold.RUNTIME.getBytes(StandardCharsets.UTF_8));
        save(target.resolve("snapshot"), StrictHold.SNAPSHOT);
    }
    private static void save(Path target, String s) throws Exception {
        // Redirect installer paths without modifying the signed payload it verifies.
        s = s.replace(pluginBody, "__TEST_SIGNED_BODY__");
        s = s.replace("/data/adb/vr25/acc-data", "$fixture/data")
                .replace("/dev/.vr25/acc/", "$fixture/runtime/")
                .replace("/dev/.vr25", "$fixture/vr25")
                .replace("/sys/class/power_supply/", "$fixture/hardware/")
                .replace("/proc/\"$daemon_pid\"/cmdline", "\"$fixture/cmdline\"");
        Files.write(target, s.replace("__TEST_SIGNED_BODY__", pluginBody).getBytes(StandardCharsets.UTF_8));
    }
}
