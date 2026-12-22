package tj.namoztraker.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.provider.Settings;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.atomic.AtomicBoolean;

/** In-app update from this project's GitHub releases. Android itself asks the user before installing. */
final class Updater {

    interface Progress {
        /** state: load, perm, ready or err */
        void on(String state, int percent);
    }

    private static final String SOURCE = "https://github.com/saidumarjo/namaztraker/releases/download/";
    private static final long MAX = 100L * 1024 * 1024;
    private static final AtomicBoolean busy = new AtomicBoolean();

    private Updater() { }

    static int versionCode(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    static void start(Activity a, String url, int code, Progress p) {
        if (url == null || !url.startsWith(SOURCE) || url.contains("..") || code <= versionCode(a)) {
            p.on("err", 0);
            return;
        }
        if (!busy.compareAndSet(false, true)) return;
        new Thread(() -> {
            try {
                File dir = new File(a.getCacheDir(), "update");
                File apk = new File(dir, "namozkhon-" + code + ".apk");
                if (!valid(a, apk, code)) {
                    File[] old = dir.listFiles();
                    if (old != null) for (File f : old) f.delete();
                    dir.mkdirs();
                    download(url, apk, p);
                }
                if (!valid(a, apk, code)) throw new IllegalStateException("not this app");
                if (!a.getPackageManager().canRequestPackageInstalls()) {
                    p.on("perm", 0);
                    a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + a.getPackageName())));
                    return;
                }
                Uri u = FileProvider.getUriForFile(a, "tj.namoztraker.app.files", apk);
                a.startActivity(new Intent(Intent.ACTION_VIEW)
                        .setDataAndType(u, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                p.on("ready", 100);
            } catch (Exception e) {
                p.on("err", 0);
            } finally {
                busy.set(false);
            }
        }, "update").start();
    }

    private static boolean valid(Context c, File apk, int code) {
        if (!apk.isFile()) return false;
        PackageInfo i = c.getPackageManager().getPackageArchiveInfo(apk.getPath(), 0);
        return i != null && c.getPackageName().equals(i.packageName) && i.versionCode == code;
    }

    private static void download(String url, File to, Progress p) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(15000);
        h.setReadTimeout(30000);
        try {
            if (h.getResponseCode() != 200) throw new IllegalStateException("HTTP " + h.getResponseCode());
            long all = h.getContentLengthLong(), got = 0;
            int last = -1;
            byte[] b = new byte[32768];
            try (InputStream in = h.getInputStream(); OutputStream out = new FileOutputStream(to)) {
                for (int n; (n = in.read(b)) > 0; ) {
                    out.write(b, 0, n);
                    got += n;
                    if (got > MAX) throw new IllegalStateException("too large");
                    int pc = all > 0 ? (int) (got * 100 / all) : 0;
                    if (pc != last) p.on("load", last = pc);
                }
            }
            if (all > 0 && got != all) throw new IllegalStateException("cut off");
        } finally {
            h.disconnect();
        }
    }
}
