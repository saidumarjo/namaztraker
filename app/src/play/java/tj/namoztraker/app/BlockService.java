package tj.namoztraker.app;

import android.content.Context;

/** This edition has no accessibility service and closes no other apps. */
final class BlockService {
    private BlockService() { }

    static boolean isOn(Context c) {
        return false;
    }
}
