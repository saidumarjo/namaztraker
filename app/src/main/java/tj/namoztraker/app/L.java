package tj.namoztraker.app;

import android.content.Context;

/** The language of the app: Tajik, or English when it is chosen in the settings. */
final class L {
    private static volatile boolean en;

    private L() { }

    static void load(Context c) {
        en = "en".equals(c.getSharedPreferences("nt", Context.MODE_PRIVATE).getString("lang", "tg"));
    }

    /** True if the language has changed. */
    static boolean set(Context c, String lang) {
        boolean was = en;
        en = "en".equals(lang);
        c.getSharedPreferences("nt", Context.MODE_PRIVATE).edit().putString("lang", en ? "en" : "tg").apply();
        return was != en;
    }

    static boolean en() {
        return en;
    }

    static String t(String tajik, String english) {
        return en ? english : tajik;
    }
}
