package tj.namoztraker.app;

import android.app.AlarmManager;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/** Salawat said aloud every so often between two hours of the day: the user's own file, or the phone's Arabic voice. */
final class Salavot {
    static final String ACTION = "tj.namoztraker.app.SALAVOT";
    private static final int CODE = 904;
    private static final long MAX_PLAY = 20_000L;
    private static final long MAX_FILE = 5L * 1024 * 1024;
    private static final String TEXT = "اللَّهُمَّ صَلِّ عَلَى مُحَمَّد";

    /** Told when the voice or the file changes, so the open page shows it. */
    static volatile Runnable changed;

    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static MediaPlayer player;
    private static List<Runnable> waiting;

    private Salavot() { }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("nt", Context.MODE_PRIVATE);
    }

    private static JSONObject cfg(Context c) {
        try { return new JSONObject(prefs(c).getString("salavot", "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    private static File own(Context c) {
        return new File(c.getFilesDir(), "salavot_own");
    }

    private static File spoken(Context c) {
        return new File(c.getFilesDir(), "salavot.wav");
    }

    private static PendingIntent alarm(Context c, int flag) {
        return PendingIntent.getBroadcast(c, CODE, new Intent(c, AlarmReceiver.class).setAction(ACTION),
                flag | PendingIntent.FLAG_IMMUTABLE);
    }

    static void save(Context c, String json) {
        if (json == null) return;
        boolean same = json.equals(prefs(c).getString("salavot", ""));
        prefs(c).edit().putString("salavot", json).apply();
        JSONObject k = cfg(c);
        if (k.optBoolean("on", false) && own(c).length() == 0 && spoken(c).length() == 0
                && (!same || !prefs(c).getBoolean("salavot_novoice", false))) ui.post(() -> speak(c, null));
        if (same && (!k.optBoolean("on", false) || alarm(c, PendingIntent.FLAG_NO_CREATE) != null)) return;
        schedule(c);
    }

    /** The times stand on the clock: from 8 every hour means 8:00, 9:00, 10:00. */
    static long next(JSONObject k, long now) {
        int every = Math.max(30, Math.min(180, k.optInt("every", 60)));
        int from = Math.max(0, Math.min(22, k.optInt("from", 8)));
        int to = Math.max(from + 1, Math.min(23, k.optInt("to", 22)));
        Calendar d = Calendar.getInstance();
        d.setTimeInMillis(now);
        d.set(Calendar.SECOND, 0);
        d.set(Calendar.MILLISECOND, 0);
        for (int day = 0; day < 3; day++) {
            for (int m = from * 60; m <= to * 60; m += every) {
                d.set(Calendar.HOUR_OF_DAY, m / 60);
                d.set(Calendar.MINUTE, m % 60);
                if (d.getTimeInMillis() > now + 30_000L) return d.getTimeInMillis();
            }
            d.set(Calendar.HOUR_OF_DAY, 12);
            d.add(Calendar.DAY_OF_MONTH, 1);
        }
        return now + every * 60_000L;
    }

    static void schedule(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        PendingIntent pi = alarm(c, PendingIntent.FLAG_UPDATE_CURRENT);
        am.cancel(pi);
        JSONObject k = cfg(c);
        if (!k.optBoolean("on", false)) {
            pi.cancel();
            return;
        }
        long t = next(k, System.currentTimeMillis());
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi);
            else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi);
        } catch (Exception ignored) { }
    }

    static void fire(Context ctx, BroadcastReceiver.PendingResult pr) {
        final Context c = ctx.getApplicationContext();
        schedule(c);
        final boolean[] over = {false};
        final Runnable end = () -> {
            if (over[0]) return;
            over[0] = true;
            try { pr.finish(); } catch (Exception ignored) { }
        };
        if (!cfg(c).optBoolean("on", false) || !allowed(c)) {
            end.run();
            return;
        }
        PowerManager pm = c.getSystemService(PowerManager.class);
        if (pm != null) pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "namoz:salavot").acquire(MAX_PLAY + 5000L);
        ui.postDelayed(end, 9000L);
        play(c, end);
    }

    /** Never over an adhan, a call, the recitation, a recording, the night lock or a phone that was silenced. */
    private static boolean allowed(Context c) {
        long now = System.currentTimeMillis();
        JSONObject k = cfg(c);
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (h < k.optInt("from", 8) || h > k.optInt("to", 22)) return false;
        if (OverlayService.adhanPlaying() || PlayerService.playing() || VoiceService.playing() || Block.sleep(c, now) != null) return false;
        AudioManager am = c.getSystemService(AudioManager.class);
        if (am == null || am.getMode() != AudioManager.MODE_NORMAL) return false;
        if (!am.getActiveRecordingConfigurations().isEmpty()) return false;
        if (k.optBoolean("mute", false)) return true;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        int f = nm == null ? 0 : nm.getCurrentInterruptionFilter();
        return am.getRingerMode() == AudioManager.RINGER_MODE_NORMAL
                && (f == NotificationManager.INTERRUPTION_FILTER_ALL || f == NotificationManager.INTERRUPTION_FILTER_UNKNOWN);
    }

    static void play(Context ctx, Runnable done) {
        final Context c = ctx.getApplicationContext();
        ui.post(() -> {
            File f = own(c).length() > 0 ? own(c) : spoken(c);
            if (f.length() > 0) start(c, f, done);
            else speak(c, () -> {
                if (spoken(c).length() > 0) start(c, spoken(c), done);
                else if (done != null) done.run();
            });
        });
    }

    private static void start(Context c, File f, Runnable done) {
        stop();
        final AudioManager am = c.getSystemService(AudioManager.class);
        final AudioAttributes at = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
        final AudioFocusRequest fr = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(at).build();
        final boolean[] over = {false};
        final MediaPlayer mp = new MediaPlayer();
        final Runnable end = () -> {
            if (over[0]) return;
            over[0] = true;
            try { mp.release(); } catch (Exception ignored) { }
            if (player == mp) player = null;
            if (am != null) am.abandonAudioFocusRequest(fr);
            if (done != null) done.run();
        };
        try (FileInputStream in = new FileInputStream(f)) {
            mp.setAudioAttributes(at);
            mp.setDataSource(in.getFD());
            mp.prepare();
            float v = Math.max(10, Math.min(100, cfg(c).optInt("vol", 70))) / 100f;
            mp.setVolume(v * v, v * v);
            mp.setOnCompletionListener(m -> end.run());
            mp.setOnErrorListener((m, w, x) -> {
                end.run();
                return true;
            });
            if (am != null) am.requestAudioFocus(fr);
            player = mp;
            mp.start();
            ui.postDelayed(end, MAX_PLAY);
        } catch (Exception e) {
            end.run();
        }
    }

    static void stop() {
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) { }
            try { player.release(); } catch (Exception ignored) { }
            player = null;
        }
    }

    /* ---------- the phone's Arabic voice, written once into a file (main thread) ---------- */

    private static void speak(Context ctx, Runnable then) {
        if (waiting != null) {
            if (then != null) waiting.add(then);
            return;
        }
        waiting = new ArrayList<>();
        if (then != null) waiting.add(then);
        final Context c = ctx.getApplicationContext();
        final File tmp = new File(c.getCacheDir(), "salavot.wav");
        final TextToSpeech[] t = new TextToSpeech[1];
        final boolean[] over = {false};
        final Runnable[] end = new Runnable[1];
        end[0] = () -> {
            if (over[0]) return;
            over[0] = true;
            boolean ok = tmp.length() > 1000 && copy(tmp, spoken(c));
            tmp.delete();
            prefs(c).edit().putBoolean("salavot_novoice", !ok).apply();
            if (t[0] != null) try { t[0].shutdown(); } catch (Exception ignored) { }
            List<Runnable> w = waiting;
            waiting = null;
            if (w != null) for (Runnable r : w) r.run();
            tell();
        };
        ui.postDelayed(() -> {
            if (!over[0]) {
                tmp.delete();
                end[0].run();
            }
        }, 15_000L);
        tmp.delete();
        t[0] = new TextToSpeech(c, st -> ui.post(() -> {
            if (over[0]) return;
            TextToSpeech e = t[0];
            try {
                if (st != TextToSpeech.SUCCESS || e == null || e.setLanguage(new Locale("ar")) < TextToSpeech.LANG_AVAILABLE) {
                    end[0].run();
                    return;
                }
                e.setSpeechRate(0.85f);
                e.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String u) { }
                    @Override public void onDone(String u) { ui.post(end[0]); }
                    @Override public void onError(String u) {
                        ui.post(() -> {
                            tmp.delete();
                            end[0].run();
                        });
                    }
                });
                if (e.synthesizeToFile(TEXT, null, tmp, "salavot") != TextToSpeech.SUCCESS) end[0].run();
            } catch (Exception x) {
                end[0].run();
            }
        }));
    }

    private static boolean copy(File a, File b) {
        try (InputStream in = new FileInputStream(a)) {
            return write(in, b);
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean write(InputStream in, File to) throws Exception {
        File part = new File(to.getPath() + ".part");
        long all = 0;
        try (FileOutputStream o = new FileOutputStream(part)) {
            byte[] b = new byte[16384];
            for (int n; (n = in.read(b)) > 0; ) {
                all += n;
                if (all > MAX_FILE) break;
                o.write(b, 0, n);
            }
        }
        if (all == 0 || all > MAX_FILE) {
            part.delete();
            return false;
        }
        to.delete();
        return part.renameTo(to);
    }

    /* ---------- the user's own file ---------- */

    static void setFile(Context ctx, Uri u, String name) {
        final Context c = ctx.getApplicationContext();
        new Thread(() -> {
            boolean ok = false;
            try (InputStream in = c.getContentResolver().openInputStream(u)) {
                ok = in != null && write(in, own(c));
            } catch (Exception ignored) { }
            if (ok) prefs(c).edit().putString("salavot_name", name).apply();
            final boolean good = ok;
            ui.post(() -> {
                if (!good) android.widget.Toast.makeText(c, L.t("Файл кушода нашуд ё аз 5 МБ калон аст", "The file did not open or is bigger than 5 MB"), android.widget.Toast.LENGTH_LONG).show();
                tell();
            });
        }).start();
    }

    static void clearFile(Context c) {
        own(c).delete();
        prefs(c).edit().remove("salavot_name").apply();
    }

    static String info(Context c) {
        try {
            return new JSONObject().put("file", own(c).length() > 0 ? prefs(c).getString("salavot_name", L.t("овоз", "voice")) : "")
                    .put("tts", spoken(c).length() > 0 ? "ok" : prefs(c).getBoolean("salavot_novoice", false) ? "none" : "wait").toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    private static void tell() {
        Runnable r = changed;
        if (r != null) r.run();
    }
}
