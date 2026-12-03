package io.local.rootward.shizuku;

import java.io.IOException;

/** Uses the authenticated local fixture in shelly-fixture.py from an Android emulator. */
public final class ShellyDeviceTest {
  private static void check(boolean ok) {
    if (!ok) throw new AssertionError();
  }

  public static void main(String[] args) throws Exception {
    String device = "shellyplugsg3-123456789abc";
    String endpoint = args[0];
    ShellyPlug plug = new ShellyPlug(endpoint, "", "fixture-pass");
    check(plug.verify().equals(device));
    HaSwitch.State before = plug.read();
    check(
        before.mode.equals("on")
            && before.meter.contains("4.50 W")
            && before.meter.contains("64.25 Wh"));
    plug.set(false);
    HaSwitch.State off = plug.read();
    check(plug.confirms(before, off, false));
    check(OutletPolicy.decide("allow", off.mode, off.changed, off.changed) == OutletPolicy.Step.ON);
    HaSwitch.State manual = plug.read();
    check(!plug.confirms(before, manual, false));
    check(
        OutletPolicy.decide("allow", manual.mode, manual.changed, off.changed)
            == OutletPolicy.Step.CLEAR);
    check(OutletPolicy.decide("allow", manual.mode, manual.changed, "") == OutletPolicy.Step.NONE);
    try {
      plug.read();
      throw new AssertionError("unexpected source accepted");
    } catch (IOException expected) {
      check(expected.getMessage().contains("身份"));
    }
    for (String invalid :
        new String[] {"127.0.0.1", "192.168.0.256", "1.1.1.1", "172.15.0.1", "192.168.001.1"}) {
      check(!ShellyPlug.localHost(invalid));
    }
    try {
      new ShellyPlug(endpoint, device, "wrong").read();
      throw new AssertionError("password accepted");
    } catch (IOException expected) {
      check(expected.getMessage().contains("401"));
    }
    System.out.println(
        "PASS Shelly digest, meter, command acknowledgement, external switch, pinned identity,"
            + " local address");
  }
}
