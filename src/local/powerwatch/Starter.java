package local.powerwatch;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class Starter extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) { WatchService.start(c); }
}
