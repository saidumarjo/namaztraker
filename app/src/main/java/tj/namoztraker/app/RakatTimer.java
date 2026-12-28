package tj.namoztraker.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

/**
 * Prayer timer started from the big widget. Each prayer is a list of parts; a very quiet
 * tone marks the end of every part and two tones mark the end of the last one.
 */
public class RakatTimer extends Service {

    static final String ACTION_TOGGLE = "tj.namoztraker.app.RAKAT_TOGGLE";
    static final String ACTION_STOP = "tj.namoztraker.app.RAKAT_STOP";
    private static final String CH = "namoz_rakat";
    private static final int NOTE_ID = 83;
    private static final long MIN = 60_000L;

    private static final String[] NAMES = {"Бомдод", "Пешин", "Аср", "Шом", "Хуфтан", "Витр"};
    private static final String[] NAMES_EN = {"Fajr", "Dhuhr", "Asr", "Maghrib", "Isha", "Witr"};

    static String name(int prayer) {
        return (L.en() ? NAMES_EN : NAMES)[prayer];
    }
    /** {rakats, minutes} of every part. */
    private static final int[][][] PARTS = {
            {{2, 2}, {2, 2}},
            {{4, 4}, {4, 4}, {2, 2}},
            {{4, 4}},
            {{3, 3}, {2, 2}},
            {{4, 4}, {2, 2}},
            {{3, 5}},
    };

    /** The running part, or null when no timer runs. Computed from the saved start time only. */
    static final class State {
        int prayer, part, parts, rakats;
        long partEnd;
    }

    static State state(Context c) {
        SharedPreferences p = prefs(c);
        int k = p.getInt("rt_k", -1);
        long now = System.currentTimeMillis(), end = p.getLong("rt_at", 0L);
        if (k < 0 || k >= PARTS.length || now < end) return null;
        for (int i = 0; i < PARTS[k].length; i++) {
            end += PARTS[k][i][1] * MIN;
            if (now < end) {
                State s = new State();
                s.prayer = k;
                s.part = i;
                s.parts = PARTS[k].length;
                s.rakats = PARTS[k][i][0];
                s.partEnd = end;
                return s;
            }
        }
        return null;
    }

    static PendingIntent toggleIntent(Context c, int k) {
        Intent i = new Intent(c, RakatTimer.class).setAction(ACTION_TOGGLE)
                .setData(Uri.parse("nt://rakat/" + k)).putExtra("k", k);
        return PendingIntent.getForegroundService(c, 930 + k, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("nt", MODE_PRIVATE);
    }

    private final Handler h = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock wake;
    private final Runnable partDone = () -> {
        State s = state(this);
        if (s == null) {
            tone(2);
            finish();
        } else {
            tone(1);
            follow(s);
        }
    };

    @Override
    public int onStartCommand(Intent in, int flags, int startId) {
        String a = in == null ? null : in.getAction();
        State was = state(this);
        if (ACTION_TOGGLE.equals(a)) {
            int k = in.getIntExtra("k", -1);
            boolean same = was != null && was.prayer == k;
            prefs(this).edit().putInt("rt_k", same ? -1 : k).putLong("rt_at", System.currentTimeMillis()).commit();
        } else if (ACTION_STOP.equals(a)) {
            prefs(this).edit().putInt("rt_k", -1).commit();
        }
        State s = state(this);
        // startForegroundService always requires startForeground, also when the tap stops the timer
        try {
            Notification n = note(s);
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(NOTE_ID, n);
        } catch (Exception e) {
            finish();
            return START_NOT_STICKY;
        }
        if (s == null) {
            finish();
            return START_NOT_STICKY;
        }
        hold();
        follow(s);
        return START_STICKY;
    }

    /** Shows the part and waits for its end. */
    private void follow(State s) {
        h.removeCallbacks(partDone);
        h.postDelayed(partDone, Math.max(0L, s.partEnd - System.currentTimeMillis()) + 20L);
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(NOTE_ID, note(s));
        Widgets.updateAll(this);
    }

    private void finish() {
        h.removeCallbacks(partDone);
        prefs(this).edit().putInt("rt_k", -1).commit();
        Widgets.updateAll(this);
        stopForeground(STOP_FOREGROUND_REMOVE);
        // let the last tone end before the process may be frozen
        h.postDelayed(partStop, 1500L);
    }

    private final Runnable partStop = () -> {
        if (state(this) == null) stopSelf();
    };

    private void hold() {
        if (wake == null) {
            PowerManager pm = getSystemService(PowerManager.class);
            if (pm == null) return;
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "namoz:rakat");
            wake.setReferenceCounted(false);
        }
        wake.acquire(15 * MIN);
    }

    private Notification note(State s) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            NotificationChannel ch = new NotificationChannel(CH, L.t("Таймери ракъатҳо", "Rakah timer"), NotificationManager.IMPORTANCE_LOW);
            ch.setSound(null, null);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Notification.Builder b = new Notification.Builder(this, CH)
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(0xFF93D45C)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentTitle(s == null ? L.t("Таймери намоз", "Prayer timer") : name(s.prayer));
        if (s != null) {
            PendingIntent stop = PendingIntent.getService(this, 939,
                    new Intent(this, RakatTimer.class).setAction(ACTION_STOP),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            b.setContentText(label(s))
                    .setWhen(s.partEnd).setShowWhen(true)
                    .setUsesChronometer(true).setChronometerCountDown(true)
                    .addAction(new Notification.Action.Builder(null, L.t("Қатъ кардан", "Stop"), stop).build());
        }
        return b.build();
    }

    static String label(State s) {
        return s.rakats + L.t(" ракъат", " rakahs") + (s.parts > 1 ? L.t(" · қисми ", " · part ") + (s.part + 1) + L.t(" аз ", " of ") + s.parts : "");
    }

    /** Very quiet soft tones on the alarm stream, so they are heard in silent mode too. */
    private void tone(int times) {
        try {
            final int rate = 44100, lead = rate / 10, len = rate / 5, gap = rate / 6;
            short[] d = new short[lead + times * (len + gap)];
            for (int t = 0; t < times; t++) {
                int o = lead + t * (len + gap);
                for (int i = 0; i < len; i++) {
                    double env = Math.min(1.0, i / 400.0) * Math.pow(1.0 - (double) i / len, 2);
                    d[o + i] = (short) (Math.sin(2 * Math.PI * 784 * i / rate) * env * 0.2 * Short.MAX_VALUE);
                }
            }
            final AudioTrack at = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(rate)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(d.length * 2)
                    .build();
            at.write(d, 0, d.length);
            at.play();
            h.postDelayed(at::release, 1400L);
        } catch (Exception ignored) { }
    }

    @Override
    public void onDestroy() {
        h.removeCallbacks(partDone);
        if (wake != null && wake.isHeld()) wake.release();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }
}
