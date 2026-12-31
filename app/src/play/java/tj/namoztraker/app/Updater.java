package tj.namoztraker.app;

import android.app.Activity;
import android.content.Context;

/** Google Play updates the program itself, so this edition can only say its version. */
final class Updater {

    interface Progress {
        void on(String state, int percent);
    }

    private Updater() { }

    static int versionCode(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    static void start(Activity a, String url, int code, Progress p) {
        p.on("err", 0);
    }
}
