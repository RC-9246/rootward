package io.local.rootward.shizuku;

import android.content.Context;
import android.content.Intent;
import io.local.accpanel.MainActivity;
import io.local.accpanel.R;

public final class AccPowerWidget extends BatteryWidget {
  public AccPowerWidget() {
    super(R.layout.care_widget, R.layout.care_widget_compact, R.id.widget_open, R.id.widget_background, R.id.widget_level,
        R.id.widget_state, R.id.widget_note, R.id.widget_refresh, R.id.widget_health, R.id.widget_trends);
  }

  @Override Content content(Context c, Reading r) {
    return power(c, r);
  }

  @Override Intent open(Context c) {
    return new Intent(c, MainActivity.class).setAction(ANALYSIS);
  }
}
