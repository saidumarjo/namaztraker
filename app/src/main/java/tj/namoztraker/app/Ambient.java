package tj.namoztraker.app;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONObject;

import java.util.Arrays;
import java.util.List;

/**
 * Rain, wind and other sounds under the recitation, or alone while a Quran page is open on the screen.
 * Also keeps the volume of the recitation and the sleep timer, which quietly ends both.
 * Everything here runs on the main thread.
 */
final class Ambient {

    private static final List<String> IDS = Arrays.asList("boron", "shamol", "mavj", "otash", "daryo", "rad", "chirchirak");
    private static final long STEP = 50L, SLOW = 500L, OVERLAP = 1500L, FADE = 900L, LAST = 12_000L;

    private static final Handler H = new Handler(Looper.getMainLooper());
    private static final Runnable TICK = Ambient::tick;

    private static Context app;
    private static String id = "", open = "";
    private static float under = .3f, quran = 1f, level;
    private static boolean reading, visible, hush, lost;
    /** When the sleep timer ends, on the clock that also runs while the phone sleeps; 0 = not set. */
    private static long until, triedAt = -10_000L;
    private static MediaPlayer now, next;
    private static AudioFocusRequest focus;

    private Ambient() { }

    /** id = the sound or empty, va and vq = volumes 0..100, rd = a Quran page is open, left = ms to the end or 0. */
    static void apply(Context c, String json) {
        final Context ac = c.getApplicationContext();
        H.post(() -> {
            try {
                JSONObject o = new JSONObject(json);
                String n = o.optString("id", "");
                app = ac;
                if (!n.equals(id)) lost = false;
                id = IDS.contains(n) ? n : "";
                under = curve(o.optInt("va", 45));
                quran = curve(o.optInt("vq", 100));
                reading = o.optBoolean("rd", false);
                long left = Math.max(0L, Math.min(12 * 3600_000L, o.optLong("left", 0L)));
                until = left == 0 ? 0 : SystemClock.elapsedRealtime() + left;
                hush = false;
            } catch (Exception ignored) { }
            wake();
        });
    }

    /** The app came to the front or left it. */
    static void visible(boolean v) {
        H.post(() -> {
            visible = v;
            if (v) lost = false;
            wake();
        });
    }

    /** The recitation started, stopped or changed. */
    static void poke() {
        H.post(Ambient::wake);
    }

    /** Stays silent until the page asks again: after a long pause nothing may start by itself. */
    static void hush() {
        H.post(() -> hush = true);
    }

    /** What the ear hears as an even step. */
    private static float curve(int p) {
        return (float) Math.pow(Math.max(0, Math.min(100, p)) / 100.0, 1.8);
    }

    private static void wake() {
        H.removeCallbacks(TICK);
        H.post(TICK);
    }

    private static void tick() {
        H.removeCallbacks(TICK);
        final long t = SystemClock.elapsedRealtime();
        float sleep = 1f;
        if (until > 0) {
            if (t >= until) {
                until = 0;
                id = "";
                level = 0;
                PlayerService.cmd("pause");
                VoiceService.cmd("pause");
                sleep = 0;
            } else sleep = Math.min(1f, (until - t) / (float) LAST);
        }
        PlayerService.volume(quran * sleep);

        final boolean want = wanted(t);
        if (want && !open.equals(id) && level <= 0) start();
        final float to = want && open.equals(id) ? 1f : 0f;
        final float by = STEP / (float) FADE;
        level = level < to ? Math.min(to, level + by) : Math.max(to, level - by);
        if (level <= 0 && to == 0) {
            free();
            if (!want) letFocus();
        } else mix(level * under * sleep);

        if (level > 0 || until > 0 && until - t < LAST + 1000) H.postDelayed(TICK, STEP);
        else if (want || until > 0 || !id.isEmpty() && (PlayerService.playing() || VoiceService.playing() || visible && reading)) H.postDelayed(TICK, SLOW);
        else if (sleep == 0) H.postDelayed(TICK, SLOW); // gives the recitation its volume back
    }

    /** With the player open the sound follows it; without it, it belongs to the open Quran page. */
    private static boolean wanted(long t) {
        if (id.isEmpty() || app == null || OverlayService.adhanPlaying()) return false;
        if (VoiceService.playing()) {
            // the page holds the audio focus for its own recording; asking for it here would pause that
            lost = false;
            letFocus();
            return true;
        }
        if (PlayerService.isOpen()) {
            if (!PlayerService.playing()) return false;
            letFocus();
            return true;
        }
        return visible && reading && !hush && !lost && focused(t);
    }

    private static boolean focused(long t) {
        if (focus != null) return true;
        if (t - triedAt < 2000L) return false;
        triedAt = t;
        AudioManager am = app.getSystemService(AudioManager.class);
        if (am == null) return true;
        AudioFocusRequest f = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attrs())
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(c -> {
                    if (c == AudioManager.AUDIOFOCUS_GAIN) lost = false;
                    else if (!PlayerService.isOpen() && !VoiceService.isOpen()) {
                        lost = true;
                        if (c == AudioManager.AUDIOFOCUS_LOSS) focus = null;
                    }
                    wake();
                }, H).build();
        if (am.requestAudioFocus(f) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false;
        focus = f;
        return true;
    }

    private static void letFocus() {
        // kept after a call or a short sound of another app, so that the sound comes back by itself
        if (focus == null || lost && visible && reading && !PlayerService.isOpen()) return;
        AudioManager am = app == null ? null : app.getSystemService(AudioManager.class);
        if (am != null) am.abandonAudioFocusRequest(focus);
        focus = null;
        triedAt = -10_000L;
    }

    private static AudioAttributes attrs() {
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
    }

    /* ---------- the endless sound: before the file ends, its beginning already sounds under it ---------- */

    private static void start() {
        free();
        now = load(id);
        if (now == null) {
            id = "";
            return;
        }
        open = id;
        now.setVolume(0, 0);
        now.start();
    }

    private static MediaPlayer load(String n) {
        MediaPlayer p = new MediaPlayer();
        try (AssetFileDescriptor d = app.getAssets().openFd("snd/" + n + ".ogg")) {
            p.setAudioAttributes(attrs());
            p.setDataSource(d.getFileDescriptor(), d.getStartOffset(), d.getLength());
            p.prepare();
            return p;
        } catch (Exception e) {
            p.release();
            return null;
        }
    }

    private static void mix(float v) {
        if (now == null) return;
        try {
            final long left = now.getDuration() - now.getCurrentPosition();
            if (next == null && left < OVERLAP + 2500) next = load(open);
            if (next != null && left <= OVERLAP) {
                double x = Math.max(0, Math.min(1, left / (double) OVERLAP));
                if (!next.isPlaying()) {
                    next.setVolume(0, 0);
                    next.start();
                }
                now.setVolume(v * (float) Math.sin(x * Math.PI / 2), v * (float) Math.sin(x * Math.PI / 2));
                next.setVolume(v * (float) Math.cos(x * Math.PI / 2), v * (float) Math.cos(x * Math.PI / 2));
                if (left <= STEP * 2 || !now.isPlaying()) {
                    now.release();
                    now = next;
                    next = null;
                }
            } else {
                now.setVolume(v, v);
                if (!now.isPlaying()) now.start();
            }
        } catch (Exception e) {
            free();
            level = 0;
        }
    }

    private static void free() {
        if (now != null) now.release();
        if (next != null) next.release();
        now = null;
        next = null;
        open = "";
    }
}
