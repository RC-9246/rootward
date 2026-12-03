package io.local.rootward.shizuku;

import java.io.IOException;

interface OutletClient {
  HaSwitch.State read() throws IOException;

  void set(boolean on) throws IOException;

  default boolean confirms(HaSwitch.State before, HaSwitch.State after, boolean on) {
    return after.mode.equals(on ? "on" : "off")
        && (on || !after.changed.isEmpty() && !before.changed.equals(after.changed));
  }
}
