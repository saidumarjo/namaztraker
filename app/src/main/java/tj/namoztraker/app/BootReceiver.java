package tj.namoztraker.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent in) {
        Notif.schedule(c);
        Widgets.updateAll(c);
        Block.scheduleSleep(c);
        Hadith.schedule(c);
        Salavot.schedule(c);
    }
}
