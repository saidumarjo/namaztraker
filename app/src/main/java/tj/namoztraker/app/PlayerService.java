package tj.namoztraker.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Plays a sura ayah by ayah, also with the screen off. Two kinds of source: one file per ayah
 * (kept in the cache after the first time), or one file per sura with the start time of every ayah.
 */
public class PlayerService extends Service {

    interface Listener {
        void on(String json);
    }

    static final String ACTION_PLAY = "tj.namoztraker.app.QURAN_PLAY";
    private static final String ACTION_CMD = "tj.namoztraker.app.QURAN_CMD";
    private static final String CH = "namoz_quran";
    private static final int NOTE_ID = 84;
    private static final long CACHE_MAX = 300L * 1024 * 1024;
    private static final long IDLE = 15 * 60_000L;

    static volatile Listener listener;
    private static volatile PlayerService me;
    private static volatile String last = "{\"on\":false}";

    static boolean playing() {
        final PlayerService p = me;
        return p != null && p.active && p.want;
    }

    /** The player is on the screen or in the notifications, playing or paused. */
    static boolean isOpen() {
        final PlayerService p = me;
        return p != null && p.active;
    }

    static String state() {
        return last;
    }

    private static float vol = 1f;
    /** How fast the recitation goes, 0.5..2; the voice keeps its height. */
    private float speed = 1f, speedSet = 1f;

    /** Loudness of the recitation alone, 0..1; main thread only. */
    static void volume(float v) {
        if (Math.abs(v - vol) < .001f) return;
        vol = v;
        final PlayerService p = me;
        if (p != null && p.mp != null) p.mp.setVolume(v, v);
    }

    /** Starts a sura; only addresses of the two known sources are accepted. */
    static void play(Context c, String json) {
        try {
            JSONObject o = new JSONObject(json);
            if (!known(o.getString("u"))) return;
            Intent i = new Intent(c, PlayerService.class).setAction(ACTION_PLAY).putExtra("j", json);
            c.startForegroundService(i);
        } catch (Exception ignored) { }
    }

    static void cmd(String what) {
        final PlayerService p = me;
        if (p != null) p.h.post(() -> p.run(what));
    }

    private static boolean known(String u) {
        return (u.startsWith("https://everyayah.com/data/") || u.startsWith("https://cdn.mp3quran.net/audio/"))
                && !u.contains("..") && u.endsWith("/");
    }

    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ExecutorService ahead = Executors.newSingleThreadExecutor();
    private MediaSession session;
    private MediaPlayer mp;
    private AudioManager am;
    private AudioFocusRequest focus;
    private PowerManager.WakeLock wake;

    private String rk = "", rn = "", base = "", err = "";
    private String[] names = new String[114], words = {"Сураи", "ояти", "Бисмиллоҳ"};
    private final int[] len = new int[114];
    private boolean perAyah = true;
    private int read, s = 1, a = 1;
    /** Start of every ayah in the sura file, index = ayah; null while unknown. */
    private long[] marks;
    private int marksOf;
    private boolean active, want, ready, loading, resumeOnGain;
    /** Every new load gets a number, so a late answer of an old one is dropped. */
    private volatile int gen;

    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            pause(false);
        }
    };
    private final Runnable idle = () -> {
        Ambient.hush();
        quit();
    };
    private final Runnable follow = new Runnable() {
        @Override
        public void run() {
            if (!perAyah && ready && mp != null && marks != null && marksOf == s) {
                int n = at(mp.getCurrentPosition());
                if (n != a) {
                    a = n;
                    show();
                }
            }
            if (want && !perAyah) h.postDelayed(this, 300L);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        me = this;
        am = getSystemService(AudioManager.class);
        PowerManager pm = getSystemService(PowerManager.class);
        if (pm != null) {
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "namoz:quran");
            wake.setReferenceCounted(false);
        }
        session = new MediaSession(this, "namozkhon");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { PlayerService.this.run("play"); }
            @Override public void onPause() { PlayerService.this.run("pause"); }
            @Override public void onStop() { PlayerService.this.run("stop"); }
            @Override public void onSkipToNext() { PlayerService.this.run("next"); }
            @Override public void onSkipToPrevious() { PlayerService.this.run("prev"); }
            @Override public void onSeekTo(long pos) {
                seek(pos);
            }
            @Override public void onCustomAction(String action, Bundle extras) { PlayerService.this.run(action); }
        }, h);
        IntentFilter f = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(noisy, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(noisy, f);
        io.execute(this::trim);
    }

    @Override
    public int onStartCommand(Intent in, int flags, int startId) {
        String act = in == null ? null : in.getAction();
        boolean play = ACTION_PLAY.equals(act) && read(in.getStringExtra("j"));
        if (play) {
            active = true;
            want = true;
            loading = true;
        }
        // startForegroundService always requires startForeground
        if (active || ACTION_PLAY.equals(act)) {
            try {
                Notification n = note();
                if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
                else startForeground(NOTE_ID, n);
            } catch (Exception e) {
                quit();
                return START_NOT_STICKY;
            }
        }
        if (play) load();
        else if (ACTION_CMD.equals(act)) run(in.getStringExtra("c"));
        if (!active) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private boolean read(String j) {
        try {
            JSONObject o = new JSONObject(j);
            String u = o.getString("u");
            if (!known(u)) return false;
            JSONArray sn = o.getJSONArray("sn"), ln = o.getJSONArray("ln");
            for (int i = 0; i < 114; i++) {
                names[i] = sn.getString(i);
                len[i] = ln.getInt(i);
            }
            JSONArray w = o.optJSONArray("w");
            if (w != null && w.length() == 3) words = new String[]{w.getString(0), w.getString(1), w.getString(2)};
            if (!u.equals(base)) marks = null;
            base = u;
            rk = o.getString("rk").replaceAll("[^a-z]", "");
            rn = o.getString("rn");
            perAyah = "a".equals(o.getString("t"));
            read = o.optInt("rd", 0);
            speed = pace((float) o.optDouble("sp", 1));
            s = Math.max(1, Math.min(114, o.getInt("s")));
            a = Math.max(1, Math.min(len[s - 1], o.getInt("a")));
            if (a == 1) a = first();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Ayah files have no basmala in front of the first ayah, so it is played as step 0. */
    private int first() {
        return perAyah && s != 1 && s != 9 ? 0 : 1;
    }

    private void run(String c) {
        if (c == null || !active) return;
        try {
            if (c.startsWith("speed:")) {
                speed = pace(Float.parseFloat(c.substring(6)));
                pace();
                show();
                return;
            }
            if (c.startsWith("seek:")) {
                seek(Long.parseLong(c.substring(5)));
                return;
            }
        } catch (NumberFormatException x) {
            return;
        }
        switch (c) {
            case "play": resume(); break;
            case "pause": pause(false); break;
            case "next": step(1); break;
            case "prev": step(-1); break;
            case "stop": quit(); break;
            default: break;
        }
    }

    private static float pace(float f) {
        return f >= .5f && f <= 2f ? f : 1f;
    }

    /** Only while it plays: setting a speed would start a paused player. */
    private void pace() {
        if (mp == null || !ready || !want || speed == speedSet) return;
        try {
            if (!mp.isPlaying()) return;
            mp.setPlaybackParams(new PlaybackParams().setPitch(1f).setSpeed(speed));
            speedSet = speed;
        } catch (Exception ignored) { }
    }

    private void seek(long pos) {
        if (mp == null || !ready) return;
        pos = Math.max(0, Math.min(pos, Math.max(0, mp.getDuration() - 300)));
        mp.seekTo((int) pos);
        if (!perAyah && marks != null && marksOf == s) a = at(pos);
        h.postDelayed(this::show, 150L);
    }

    private void step(int d) {
        want = true;
        if (!perAyah && ready && mp != null && marks != null && marksOf == s) {
            int n = a + d;
            if (n >= 1 && n <= len[s - 1]) {
                a = n;
                mp.seekTo((int) marks[a]);
                begin();
                return;
            }
        }
        if (perAyah && d > 0 && a < len[s - 1]) a++;
        else if (perAyah && d < 0 && a > first()) a--;
        else if (d > 0) {
            if (s == 114) {
                quit();
                return;
            }
            s++;
            a = first();
        } else if (s > 1) {
            s--;
            a = perAyah ? len[s - 1] : 1;
        } else a = first();
        load();
    }

    /* ---------- loading ---------- */

    private void load() {
        final int g = ++gen;
        drop();
        ready = false;
        loading = true;
        err = "";
        hold(true);
        show();
        final int ls = s, la = a;
        // fixed here: the threads must never mix two reciters
        final String lb = base, lk = rk;
        if (perAyah) {
            io.execute(() -> {
                if (g != gen) return;
                File f = null;
                String e = "net";
                try {
                    f = fetch(lb, lk, ls, la);
                } catch (Missing m) {
                    e = "miss";
                } catch (Exception ignored) { }
                final File file = f;
                final String er = e;
                h.post(() -> {
                    if (g != gen) return;
                    if (file == null) fail(er);
                    else open(g, file.getPath());
                });
            });
            ahead.execute(() -> {
                for (int i = la + 1; i <= Math.min(len[ls - 1], la + 2) && g == gen; i++) {
                    try {
                        fetch(lb, lk, ls, i);
                    } catch (Exception e) {
                        return;
                    }
                }
            });
            return;
        }
        final boolean need = marks == null || marksOf != ls;
        final int id = read;
        io.execute(() -> {
            if (g != gen) return;
            final long[] m = need ? timings(id, ls) : null;
            h.post(() -> {
                if (g != gen) return;
                if (need) {
                    marks = m;
                    marksOf = ls;
                }
                open(g, base + three(ls) + ".mp3");
            });
        });
    }

    private void open(int g, String src) {
        try {
            mp = new MediaPlayer();
            speedSet = 1f;
            mp.setAudioAttributes(attrs());
            mp.setVolume(vol, vol);
            mp.setWakeMode(getApplicationContext(), PowerManager.PARTIAL_WAKE_LOCK);
            mp.setOnPreparedListener(p -> {
                if (g != gen) return;
                ready = true;
                loading = false;
                if (!perAyah && marks != null && a > 1) p.seekTo((int) marks[a]);
                if (want) begin(); else show();
            });
            mp.setOnCompletionListener(p -> {
                if (g == gen) ended();
            });
            mp.setOnErrorListener((p, w, x) -> {
                if (g == gen) {
                    if (perAyah) file(rk, s, a).delete();
                    fail("net");
                }
                return true;
            });
            mp.setDataSource(src);
            mp.prepareAsync();
        } catch (Exception e) {
            fail("net");
        }
    }

    /** The end of the sura is the end of the playing: the next sura starts only when asked for. */
    private void ended() {
        if (perAyah && a < len[s - 1]) {
            a++;
            load();
        } else quit();
    }

    private void fail(String e) {
        drop();
        want = false;
        loading = false;
        err = e;
        hold(false);
        h.removeCallbacks(idle);
        h.postDelayed(idle, IDLE);
        show();
    }

    private void drop() {
        h.removeCallbacks(follow);
        if (mp != null) {
            try { mp.release(); } catch (Exception ignored) { }
            mp = null;
        }
        ready = false;
    }

    /* ---------- play, pause ---------- */

    private void begin() {
        if (mp == null || !ready) return;
        // an adhan is never covered by the recitation
        if (OverlayService.adhanPlaying() || !focused()) {
            pause(false);
            return;
        }
        err = "";
        h.removeCallbacks(idle);
        hold(true);
        mp.start();
        pace();
        h.removeCallbacks(follow);
        h.post(follow);
        show();
    }

    private void resume() {
        want = true;
        resumeOnGain = false;
        if (ready) begin();
        else if (!loading) load();
    }

    private void pause(boolean forNow) {
        if (!active) return;
        resumeOnGain = forNow && want;
        want = false;
        if (mp != null && ready && mp.isPlaying()) mp.pause();
        h.removeCallbacks(follow);
        hold(false);
        h.removeCallbacks(idle);
        h.postDelayed(idle, IDLE);
        show();
    }

    private void quit() {
        gen++;
        active = false;
        want = false;
        loading = false;
        resumeOnGain = false;
        drop();
        h.removeCallbacks(idle);
        if (focus != null && am != null) am.abandonAudioFocusRequest(focus);
        focus = null;
        hold(false);
        if (session != null) session.setActive(false);
        tell();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private static AudioAttributes attrs() {
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    }

    private boolean focused() {
        if (am == null) return true;
        if (focus == null) {
            focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attrs())
                    .setWillPauseWhenDucked(true)
                    .setOnAudioFocusChangeListener(c -> {
                        if (c == AudioManager.AUDIOFOCUS_GAIN) {
                            if (resumeOnGain) resume();
                        } else if (c == AudioManager.AUDIOFOCUS_LOSS) {
                            focus = null;
                            pause(false);
                        } else pause(true);
                    }, h).build();
        }
        return am.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    private void hold(boolean on) {
        if (wake == null) return;
        if (on) wake.acquire(60 * 60_000L);
        else if (wake.isHeld()) wake.release();
    }

    /* ---------- files ---------- */

    private static final class Missing extends Exception { }

    private static String three(int n) {
        return String.format(java.util.Locale.ROOT, "%03d", n);
    }

    private File file(String k, int fs, int fa) {
        // the basmala is the first ayah of al-Fatiha
        String n = fa == 0 ? "001001" : three(fs) + three(fa);
        return new File(new File(new File(getCacheDir(), "quran"), k), n + ".mp3");
    }

    private File fetch(String from, String k, int fs, int fa) throws Exception {
        File f = file(k, fs, fa);
        String url = from + f.getName();
        synchronized (PlayerService.class) {
            if (f.length() > 0) {
                f.setLastModified(System.currentTimeMillis());
                return f;
            }
            File dir = f.getParentFile();
            if (dir != null) dir.mkdirs();
            File t = new File(f.getPath() + ".part");
            try (OutputStream out = new FileOutputStream(t)) {
                get(url, out);
            } catch (Exception e) {
                t.delete();
                throw e;
            }
            if (t.length() == 0 || !t.renameTo(f)) throw new java.io.IOException("not saved");
            return f;
        }
    }

    private static void get(String url, OutputStream out) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(12000);
        c.setReadTimeout(20000);
        try {
            int code = c.getResponseCode();
            if (code == 404 || code == 403 || code == 410) throw new Missing();
            if (code != 200) throw new java.io.IOException("HTTP " + code);
            long all = c.getContentLengthLong(), got = 0;
            byte[] b = new byte[16384];
            try (InputStream in = c.getInputStream()) {
                for (int n; (n = in.read(b)) > 0; ) {
                    out.write(b, 0, n);
                    got += n;
                }
            }
            if (all > 0 && all != got) throw new java.io.IOException("cut off");
        } finally {
            c.disconnect();
        }
    }

    /** Start times of the ayahs, or null: then the sura still plays, only without its ayahs. */
    private long[] timings(int id, int fs) {
        try {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            get("https://www.mp3quran.net/api/v3/ayat_timing?surah=" + fs + "&read=" + id, o);
            JSONArray l = new JSONArray(o.toString("UTF-8"));
            long[] m = new long[len[fs - 1] + 1];
            Arrays.fill(m, -1);
            for (int i = 0; i < l.length(); i++) {
                JSONObject x = l.getJSONObject(i);
                int n = x.getInt("ayah");
                if (n >= 1 && n < m.length) m[n] = x.getLong("start_time");
            }
            m[0] = 0;
            for (int i = 1; i < m.length; i++) if (m[i] < 0 || m[i] < m[i - 1]) return null;
            return m;
        } catch (Exception e) {
            return null;
        }
    }

    private int at(long pos) {
        int n = 1;
        while (n < marks.length - 1 && marks[n + 1] <= pos + 60) n++;
        return n;
    }

    /** Oldest files go first when the cache grows too large. */
    private void trim() {
        File[] dirs = new File(getCacheDir(), "quran").listFiles();
        if (dirs == null) return;
        java.util.ArrayList<File> all = new java.util.ArrayList<>();
        long size = 0;
        for (File d : dirs) {
            File[] l = d.listFiles();
            if (l != null) for (File f : l) {
                all.add(f);
                size += f.length();
            }
        }
        if (size <= CACHE_MAX) return;
        final java.util.HashMap<File, Long> t = new java.util.HashMap<>();
        for (File f : all) t.put(f, f.lastModified());
        all.sort((x, y) -> Long.compare(t.get(x), t.get(y)));
        for (File f : all) {
            if (size <= CACHE_MAX * 2 / 3) return;
            size -= f.length();
            f.delete();
        }
    }

    /* ---------- what the phone and the app show ---------- */

    private String title() {
        return words[0] + " " + names[s - 1] + ", " + (a == 0 ? words[2] : words[1] + " " + a);
    }

    private void show() {
        if (!active) return;
        long pos = 0, dur = -1;
        if (mp != null && ready) {
            pos = mp.getCurrentPosition();
            dur = mp.getDuration();
        }
        int st = !err.isEmpty() ? PlaybackState.STATE_PAUSED : loading && want ? PlaybackState.STATE_BUFFERING
                : want ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED;
        session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title())
                .putString(MediaMetadata.METADATA_KEY_ARTIST, rn)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, dur).build());
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_STOP | PlaybackState.ACTION_SKIP_TO_NEXT
                        | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO)
                .addCustomAction("stop", L.t("Қатъ", "Stop"), R.drawable.p_stop)
                .setState(st, pos, st == PlaybackState.STATE_PLAYING ? speed : 0f).build());
        session.setActive(true);
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(NOTE_ID, note());
        tell();
    }

    private void tell() {
        int pos = 0, dur = 0;
        if (mp != null && ready) {
            pos = mp.getCurrentPosition();
            dur = Math.max(0, mp.getDuration());
        }
        try {
            last = new JSONObject().put("on", active).put("pl", want).put("ld", loading && want).put("s", s)
                    .put("a", a).put("rk", rk).put("err", err).put("p", pos).put("d", dur).toString();
        } catch (Exception ignored) { }
        Listener l = listener;
        if (l != null) l.on(last);
        Ambient.poke();
    }

    private Notification.Action act(int icon, String label, String c, int code) {
        PendingIntent p = PendingIntent.getService(this, code,
                new Intent(this, PlayerService.class).setAction(ACTION_CMD).setData(android.net.Uri.parse("nt://quran/" + c)).putExtra("c", c),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(Icon.createWithResource(this, icon), label, p).build();
    }

    private Notification note() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            NotificationChannel ch = new NotificationChannel(CH, L.t("Қироати Қуръон", "Quran recitation"), NotificationManager.IMPORTANCE_LOW);
            ch.setSound(null, null);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, MainActivity.class).setAction(Notif.ACTION_GO).putExtra("go", "sura")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return new Notification.Builder(this, CH)
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(0xFF1B352A)
                .setContentTitle(title())
                .setContentText(rn)
                .setContentIntent(PendingIntent.getActivity(this, 950, open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(Notification.CATEGORY_TRANSPORT)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setOngoing(want)
                .addAction(act(R.drawable.p_stop, L.t("Қатъ", "Stop"), "stop", 951))
                .addAction(act(R.drawable.p_prev, L.t("Қаблӣ", "Previous"), "prev", 952))
                .addAction(want ? act(R.drawable.p_pause, L.t("Ист", "Pause"), "pause", 953) : act(R.drawable.p_play, L.t("Давом", "Continue"), "play", 954))
                .addAction(act(R.drawable.p_next, L.t("Баъдӣ", "Next"), "next", 955))
                .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken())
                        .setShowActionsInCompactView(1, 2, 3))
                .build();
    }

    @Override
    public void onDestroy() {
        gen++;
        me = null;
        active = false;
        drop();
        h.removeCallbacksAndMessages(null);
        try { unregisterReceiver(noisy); } catch (Exception ignored) { }
        if (focus != null && am != null) am.abandonAudioFocusRequest(focus);
        if (session != null) session.release();
        if (wake != null && wake.isHeld()) wake.release();
        io.shutdownNow();
        ahead.shutdownNow();
        tell();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }
}
