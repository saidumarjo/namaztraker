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
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Icon;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Base64;

import org.json.JSONObject;

/**
 * The person's own recordings ("Хушовозон") are played by the page itself. This service keeps the app alive
 * while one sounds with the screen off, and shows it in the notifications, on the lock screen and to headphones.
 * It plays nothing and asks for no audio focus: the page does both.
 */
public class VoiceService extends Service {

    interface Page {
        /** play, pause, stop, next, prev, seek:ms, or idle = nothing sounds any more. */
        void on(String c);
    }

    private static final String ACTION_SHOW = "tj.namoztraker.app.VOICE_SHOW";
    private static final String ACTION_CMD = "tj.namoztraker.app.VOICE_CMD";
    private static final String CH = "namoz_quran";
    private static final int NOTE_ID = 86;
    private static final long IDLE = 10 * 60_000L;

    static volatile Page page;
    private static volatile VoiceService me;
    private static volatile boolean on, going;
    private static final Handler H = new Handler(Looper.getMainLooper());

    /* what the page said last; main thread only */
    private static String title = "", name = "";
    private static long pos, dur, at;
    private static float speed = 1f;
    private static Bitmap pic;

    static boolean playing() {
        return on && going;
    }

    /** One of the recordings is in the player, sounding or paused. */
    static boolean isOpen() {
        return on;
    }

    /** {on, pl, t: title, n: reciter, p, d: ms, sp: speed} from the page. */
    static void set(Context c, String json) {
        final Context ac = c.getApplicationContext();
        H.post(() -> {
            try {
                JSONObject o = new JSONObject(json);
                boolean open = o.optBoolean("on", false);
                title = cut(o.optString("t", ""));
                name = cut(o.optString("n", ""));
                pos = Math.max(0, o.optLong("p", 0));
                dur = Math.max(0, o.optLong("d", 0));
                float s = (float) o.optDouble("sp", 1);
                speed = s >= .5f && s <= 2f ? s : 1f;
                at = SystemClock.elapsedRealtime();
                going = open && o.optBoolean("pl", false);
                on = open;
            } catch (Exception e) {
                return;
            }
            if (!on) pic = null;
            final VoiceService s = me;
            if (s != null) {
                if (on) s.show();
                else s.end();
            } else if (going) {
                try {
                    ac.startForegroundService(new Intent(ac, VoiceService.class).setAction(ACTION_SHOW));
                } catch (Exception ignored) { }
            }
            Ambient.poke();
        });
    }

    /** A small picture of the reciter as data:image/jpeg;base64, or nothing. */
    static void picture(String data) {
        Bitmap b = null;
        try {
            int i = data == null ? -1 : data.indexOf("base64,");
            if (i > 0 && data.length() < 400_000) {
                byte[] d = Base64.decode(data.substring(i + 7), Base64.DEFAULT);
                b = BitmapFactory.decodeByteArray(d, 0, d.length);
            }
        } catch (Exception ignored) { }
        final Bitmap r = b;
        H.post(() -> {
            pic = r;
            if (me != null && on) me.show();
        });
    }

    /** From an adhan, the sleep timer and the like. */
    static void cmd(String c) {
        if (on) tell(c);
    }

    /** The page is gone, and its sound with it. */
    static void gone() {
        H.post(() -> {
            on = false;
            going = false;
            pic = null;
            if (me != null) me.end();
            Ambient.poke();
        });
    }

    private static void tell(String c) {
        Page p = page;
        if (p != null) p.on(c);
    }

    private static String cut(String s) {
        return s.length() > 120 ? s.substring(0, 120) : s;
    }

    private MediaSession session;
    private AudioManager am;
    private PowerManager.WakeLock wake;

    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (going) tell("pause");
        }
    };
    private final Runnable idle = this::end;
    /** A call or an adhan is never covered. */
    private final Runnable watch = new Runnable() {
        @Override
        public void run() {
            if (!going) return;
            if (OverlayService.adhanPlaying() || am != null && am.getMode() > AudioManager.MODE_NORMAL) tell("pause");
            H.postDelayed(this, 1000L);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        me = this;
        am = getSystemService(AudioManager.class);
        PowerManager pm = getSystemService(PowerManager.class);
        if (pm != null) {
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "namoz:voice");
            wake.setReferenceCounted(false);
        }
        session = new MediaSession(this, "xushovozon");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { tell("play"); }
            @Override public void onPause() { tell("pause"); }
            @Override public void onStop() { tell("stop"); }
            @Override public void onSkipToNext() { tell("next"); }
            @Override public void onSkipToPrevious() { tell("prev"); }
            @Override public void onSeekTo(long p) { tell("seek:" + Math.max(0, p)); }
        }, H);
        IntentFilter f = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(noisy, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(noisy, f);
    }

    @Override
    public int onStartCommand(Intent in, int flags, int startId) {
        me = this;
        // startForegroundService always requires startForeground
        try {
            Notification n = note();
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            else startForeground(NOTE_ID, n);
        } catch (Exception e) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!on) {
            end();
            return START_NOT_STICKY;
        }
        if (in != null && ACTION_CMD.equals(in.getAction())) tell(in.getStringExtra("c"));
        show();
        return START_NOT_STICKY;
    }

    private void show() {
        if (session == null) return;
        H.removeCallbacks(idle);
        H.removeCallbacks(watch);
        if (going) {
            H.post(watch);
            if (wake != null) wake.acquire(3 * 60 * 60_000L);
        } else {
            H.postDelayed(idle, IDLE);
            if (wake != null && wake.isHeld()) wake.release();
        }
        MediaMetadata.Builder m = new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, name)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, dur > 0 ? dur : -1);
        if (pic != null) m.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, pic);
        session.setMetadata(m.build());
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_STOP | PlaybackState.ACTION_SKIP_TO_NEXT
                        | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO)
                .setState(going ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, pos, going ? speed : 0f, at).build());
        session.setActive(true);
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(NOTE_ID, note());
    }

    private void end() {
        going = false;
        H.removeCallbacks(idle);
        H.removeCallbacks(watch);
        if (wake != null && wake.isHeld()) wake.release();
        if (session != null) session.setActive(false);
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
        me = null;
        tell("idle");
    }

    private Notification.Action act(int icon, String label, String c, int code) {
        PendingIntent p = PendingIntent.getService(this, code,
                new Intent(this, VoiceService.class).setAction(ACTION_CMD).setData(Uri.parse("nt://voice/" + c)).putExtra("c", c),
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
        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        Notification.Builder b = new Notification.Builder(this, CH)
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(0xFF1B352A)
                .setContentTitle(title.isEmpty() ? L.t("Хушовозон", "Beautiful voices") : title)
                .setContentText(name)
                .setContentIntent(PendingIntent.getActivity(this, 960, open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(Notification.CATEGORY_TRANSPORT)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setOngoing(going)
                .addAction(act(R.drawable.p_stop, L.t("Қатъ", "Stop"), "stop", 961))
                .addAction(act(R.drawable.p_prev, L.t("Қаблӣ", "Previous"), "prev", 962))
                .addAction(going ? act(R.drawable.p_pause, L.t("Ист", "Pause"), "pause", 963) : act(R.drawable.p_play, L.t("Давом", "Continue"), "play", 964))
                .addAction(act(R.drawable.p_next, L.t("Баъдӣ", "Next"), "next", 965))
                .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken())
                        .setShowActionsInCompactView(1, 2, 3));
        if (pic != null) b.setLargeIcon(pic);
        return b.build();
    }

    @Override
    public void onDestroy() {
        if (me == this) me = null;
        H.removeCallbacks(idle);
        H.removeCallbacks(watch);
        try { unregisterReceiver(noisy); } catch (Exception ignored) { }
        if (session != null) session.release();
        session = null;
        if (wake != null && wake.isHeld()) wake.release();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }
}
