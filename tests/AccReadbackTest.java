package io.local.accpanel;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** Exercises production reads and daemon recovery via the isolated shell fixture. */
public final class AccReadbackTest {
    private static final Path fixture = Paths.get(System.getenv("ROOTWARD_FIXTURE"));

    public static void main(String[] args) throws Exception {
        Path iface = fixture.resolve("runtime/.batt-interface.sh");
        Files.write(iface, "battCapacity=gauge/capacity\nbattStatus=gauge/status\ntemp=gauge/temp\n".getBytes(StandardCharsets.UTF_8));
        Path gauge = fixture.resolve("supplies/gauge");
        Files.write(gauge.resolve("type"), "Battery\n".getBytes(StandardCharsets.US_ASCII));
        Files.write(gauge.resolve("charge_full"), "3600000\n".getBytes(StandardCharsets.US_ASCII));
        Files.write(gauge.resolve("charge_full_design"), "4000000\n".getBytes(StandardCharsets.US_ASCII));
        AccBackend.State first = AccBackend.read();
        require(first.fullUah == 3600000 && first.designUah == 4000000);
        Files.write(gauge.resolve("scope"), "Device\n".getBytes(StandardCharsets.US_ASCII));
        require(AccBackend.read().fullUah == -1);
        Files.delete(gauge.resolve("scope"));
        Files.delete(gauge.resolve("charge_full_design"));
        AccBackend.State partial = AccBackend.read();
        require(partial.fullUah == 3600000 && partial.designUah == -1);
        require(first.tripTarget == 0 && first.tripUntil == 0);
        String trip = "__VERSION__\nv2023.10.16 (202310160)\n__DAEMON__\n0\n__SETTINGS__\n"
                + "resume_capacity=50\npause_capacity=75\nmax_temp=50\nresume_temp=45\n"
                + "@hold_setting=true\n@hold_phase=true\n@hold_loaded=true\n@trip_lo=50\n@trip_hi=75\n"
                + "@trip_target=90\n@trip_until=1900001800\n";
        AccBackend.State granted = new AccBackend.State(trip);
        require(granted.tripTarget == 90 && granted.tripUntil == 1900001800L && granted.holdLoaded);
        require(!granted.holdUpdate && granted.coldWarm == 0);
        AccBackend.State previous = new AccBackend.State(trip + "@hold_update=true\n@cold_limits=5 8\n");
        require(previous.holdLoaded && previous.holdUpdate && previous.coldWarm == 8);
        for (String bad : new String[]{"invalid", "12 12", "0 26", "11 10", "1 02", "-1 8"})
            require(new AccBackend.State(trip + "@cold_limits=" + bad + "\n").coldWarm == -1);
        for (String invalidTrip : new String[]{
                trip.replace("@trip_lo=50", "@trip_lo=49"), trip.replace("@trip_hi=75", "@trip_hi=80"),
                trip.replace("@trip_target=90", "@trip_target=101"), trip.replace("@trip_until=1900001800", "@trip_until=?"),
                trip.replace("resume_temp=45", "resume_temp=45r"), trip.replace("v2023.10.16", "other")}) {
            AccBackend.State ignored = new AccBackend.State(invalidTrip);
            require(ignored.tripTarget == 0 && ignored.tripUntil == 0);
        }
        require(first.driverLevel == 61 && first.driverTempTenths == 376 && "未充电".equals(first.driverStatus));
        require("已停止".equals(first.daemon) && !Files.exists(fixture.resolve("started")));
        try {
            AccBackend.apply(50, 80);
            throw new AssertionError("Stopped daemon accepted a configuration change");
        } catch (IOException expected) { require(expected.getMessage().contains("未运行")); }
        require(!Files.exists(fixture.resolve("settings-written")));

        Files.write(iface, "battCapacity=gauge/capacity\nbattCapacity=gauge/capacity\n".getBytes(StandardCharsets.UTF_8));
        require(AccBackend.read().driverLevel == null);
        Files.write(iface, "battCapacity=../unexpected/capacity\nbattStatus=/absolute/status\ntemp=/dev/.dummy-temp\n".getBytes(StandardCharsets.UTF_8));
        AccBackend.State invalid = AccBackend.read();
        require(invalid.driverLevel == null && invalid.driverTempTenths == null && invalid.driverStatus == null);
        Files.delete(iface);
        require(AccBackend.read().lower == 50);

        require("运行中".equals(AccBackend.startDaemon().daemon));
        require("运行中".equals(AccBackend.startDaemon().daemon));
        require(Files.readAllLines(fixture.resolve("started")).size() == 1);
        CareProfile daily = new CareProfile(50, 75, 35, 40);
        require(daily.encode().equals(CareProfile.decode(daily.encode()).encode()));
        require(CareProfile.decode("75,50,35,40") == null);
        require(CareProfile.decode("50,75,40,40") == null);
        require(CareProfile.decode("0,99,10,88") == null);
        require("%".equals(AccBackend.State.capacityUnit(100)));
        require(AccBackend.State.capacityUnit(101).startsWith("%"));
        require(AccBackend.State.capacityUnit(3000).startsWith("%"));
        require(" mV".equals(AccBackend.State.capacityUnit(3001)));
        String report = AccBackend.read().advancedReport();
        for (String expected : new String[]{"1250 mA", "4100 mV", "4050 mV", "55 秒", "优先非空闲开关", "未设置", "未上报"})
            require(report.contains(expected));
        Path cfg = fixture.resolve("configuration");
        String data = new String(Files.readAllBytes(cfg), StandardCharsets.UTF_8).replace("resume_temp=40", "resume_temp=40r");
        Files.write(cfg, data.getBytes(StandardCharsets.UTF_8));
        AccBackend.State saved = AccBackend.applyProfile(daily);
        require(saved.lower == 50 && saved.upper == 75 && saved.resumeTemp == 35 && saved.maxTemp == 40 && saved.resumeOverridesCapacity);
        Path writes = fixture.resolve("settings-written");
        require(Files.readAllLines(writes).size() == 1);
        AccBackend.applyProfile(daily);
        AccBackend.apply(50,75);
        AccBackend.applyTemperature(35,40);
        require(Files.readAllLines(writes).size() == 1);
        Path version = fixture.resolve("version");
        Files.write(version, "other-acc\n".getBytes(StandardCharsets.UTF_8));
        require("other-acc".equals(AccBackend.read().version));
        try {
            AccBackend.apply(51,76);
            throw new AssertionError("Unknown ACC accepted a change");
        } catch (IOException expected) { require(expected.getMessage().contains("版本")); }
        Files.delete(version);
        Path wall = fixture.resolve("wall");
        for (String value : new String[]{"unknown", "1000000000", "2100000000"}) {
            Files.write(wall, value.getBytes(StandardCharsets.US_ASCII));
            try {
                AccBackend.apply(51,76);
                throw new AssertionError("Untrusted time accepted " + value);
            } catch (IOException expected) { require(expected.getMessage().contains("时限")); }
        }
        Files.delete(wall);
        require(Files.readAllLines(writes).size() == 1);
        System.out.println("PASS: skipped 3 duplicate settings writes and refused unknown version, bad clock, rollback, timeout");
        try {
            AccBackend.applyProfile(new CareProfile(5, 75, 35, 40));
            throw new AssertionError("Accepted overlap with shutdown capacity");
        } catch (IOException expected) { require(expected.getMessage().contains("关机阈值")); }
        require(Files.readAllLines(writes).size() == 1);
        Files.write(cfg, (data + "@cold_limits=5 8\n").getBytes(StandardCharsets.UTF_8));
        try {
            AccBackend.applyTemperature(7, 41);
            throw new AssertionError("Accepted a hot resume temperature below the cold recovery line");
        } catch (IOException expected) { require(expected.getMessage().contains("回温线")); }
        try {
            AccBackend.applyProfile(new CareProfile(50, 75, 7, 41));
            throw new AssertionError("Profile left no common recovery temperature");
        } catch (IOException expected) { require(expected.getMessage().contains("回温线")); }
        require(Files.readAllLines(writes).size() == 1);
        require(AccBackend.applyTemperature(8, 41).resumeTemp == 8);
        require(Files.readAllLines(writes).size() == 2);
        Files.createFile(fixture.resolve("mismatch"));
        try {
            AccBackend.applyProfile(new CareProfile(45, 55, 35, 38));
            throw new AssertionError("Accepted unconfirmed values");
        } catch (IOException expected) { require(expected.getMessage().contains("回读值")); }
        require(Files.readAllLines(writes).size() == 3);
        System.out.println("PASS: cold/warm and hot boundary interaction, advanced readout, profile validation, single ACC write, four-field readback, thermal suffix and mismatch");
        Files.write(fixture.resolve("daemon"), "11\n".getBytes(StandardCharsets.UTF_8));
        try {
            AccBackend.startDaemon();
            throw new AssertionError("Unknown daemon status should not start ACC");
        } catch (IOException expected) { require(expected.getMessage().contains("11")); }
        require(Files.readAllLines(fixture.resolve("started")).size() == 1);
        System.out.println("PASS: ACC control-sensor readback and explicit daemon recovery");
    }

    private static void require(boolean value) {
        if (!value) throw new AssertionError("Unexpected ACC readback");
    }
}
