package tj.namoztraker.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.hardware.GeomagneticField;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.content.SharedPreferences;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.webkit.WebViewAssetLoader;

public class MainActivity extends Activity implements SensorEventListener {

    private static final String HOST = "appassets.androidplatform.net";
    private static final int REQ_LOCATION = 11;
    private static final int REQ_NOTIFY = 12;
    private static final int REQ_FILE = 13;
    private static final int REQ_AUDIO = 14;
    private static final int REQ_MIC = 15;
    private static final int REQ_SALAVOT = 16;
    private static final int REQ_VOICE = 17;
    private static final int REQ_ACCOUNT = 18;
    private Voice voice;
    private String listenLang = "";
    private android.webkit.PermissionRequest micRequest;
    private android.webkit.ValueCallback<Uri[]> fileCallback;

    private WebView web;
    private SensorManager sensors;
    private Sensor rotation;
    private long lastSent = 0;
    /** This screen is in front of the person. */
    private boolean front;
    private static long pageLost = -60_000L;
    private VoiceService.Page voicePage;
    private float lastHeading = -999f;
    private volatile float declination = 0f;

    private GeolocationPermissions.Callback geoCallback;
    private String geoOrigin;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Notif.createChannels(this);

        web = new WebView(this);
        web.setBackgroundColor(Color.TRANSPARENT);
        setContentView(Edge.fit(this, web, getColor(R.color.bg)));

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setGeolocationEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setTextZoom(100);

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .setDomain(HOST)
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return loader.shouldInterceptRequest(request.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                if (HOST.equals(u.getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
                return true;
            }

            /** The phone took back the page's memory: the page starts again instead of the program closing with an error. */
            @Override
            public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
                if (view != web) return true;
                dropPage();
                long now = android.os.SystemClock.elapsedRealtime();
                boolean again = front && now - pageLost > 20_000L;
                pageLost = now;
                if (again) recreate(); else finish();
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, android.webkit.ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                // a picture for a reciter, or a saved copy of the marks
                String[] types = params == null ? null : params.getAcceptTypes();
                String all = types == null ? "" : android.text.TextUtils.join(",", types);
                boolean image = all.startsWith("image/"), media = all.contains("audio/") && all.contains("video/");
                Intent pick = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType(image ? "image/*" : "*/*");
                if (media) pick.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"audio/*", "video/*"});
                try {
                    startActivityForResult(Intent.createChooser(pick, image ? L.t("Аксро интихоб кунед", "Choose a picture") : media ? L.t("Садо ё видеоро интихоб кунед", "Choose a sound or a video") : L.t("Файли нусхаро интихоб кунед", "Choose the backup file")), REQ_FILE);
                } catch (Exception e) {
                    fileCallback = null;
                    callback.onReceiveValue(null);
                    return false;
                }
                return true;
            }

            /** The microphone, for the recitation check of this app's own page only. */
            @Override
            public void onPermissionRequest(android.webkit.PermissionRequest request) {
                runOnUiThread(() -> {
                    boolean mic = false;
                    for (String r : request.getResources())
                        mic |= android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r);
                    if (!mic || !HOST.equals(request.getOrigin().getHost())) {
                        request.deny();
                    } else if (hasMic()) {
                        grantMic(request);
                    } else {
                        if (micRequest != null) micRequest.deny();
                        micRequest = request;
                        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
                    }
                });
            }

            @Override
            public void onPermissionRequestCanceled(android.webkit.PermissionRequest request) {
                if (micRequest == request) micRequest = null;
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
                if (hasLocation()) {
                    callback.invoke(origin, true, false);
                } else {
                    geoCallback = callback;
                    geoOrigin = origin;
                    requestPermissions(new String[]{
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
                }
            }
        });

        web.addJavascriptInterface(new Bridge(), "NT");
        voice = new Voice(this, (f, j) -> runOnUiThread(() -> {
            if (web != null) web.evaluateJavascript("window." + f + "&&window." + f + "(" + j + ")", null);
        }));
        Salavot.changed = () -> runOnUiThread(() -> {
            if (web != null) web.evaluateJavascript("window.ntSalavot&&window.ntSalavot()", null);
        });
        PlayerService.listener = j -> runOnUiThread(() -> {
            if (web != null) web.evaluateJavascript("window.ntPl&&window.ntPl(" + j + ")", null);
        });
        voicePage = c -> runOnUiThread(() -> {
            if (web == null || c == null) return;
            if ("idle".equals(c)) {
                if (!front) web.onPause();
            } else if (c.matches("[a-z]+(:[0-9]+)?")) {
                web.evaluateJavascript("window.ntHv&&window.ntHv('" + c + "')", null);
            }
        });
        VoiceService.page = voicePage;
        web.loadUrl("https://" + HOST + "/assets/index.html");

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFY);
        }

        handleWuduIntent(getIntent());
        handleUrgentIntent(getIntent());
        handleGoIntent(getIntent());

        sensors = (SensorManager) getSystemService(SENSOR_SERVICE);
        if (sensors != null) rotation = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
    }

    private boolean hasLocation() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_LOCATION && geoCallback != null) {
            geoCallback.invoke(geoOrigin, hasLocation(), false);
            geoCallback = null;
        }
        if (requestCode == REQ_VOICE && voice != null) {
            if (hasMic()) voice.listen(listenLang); else voice.error("perm");
        }
        if (requestCode == REQ_MIC && micRequest != null) {
            if (hasMic()) grantMic(micRequest); else micRequest.deny();
            micRequest = null;
        }
    }

    private boolean hasMic() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private static void grantMic(android.webkit.PermissionRequest r) {
        r.grant(new String[]{android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE});
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_ACCOUNT) {
            String mail = resultCode == RESULT_OK && data != null ? data.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_NAME) : null;
            accountPicked(mail);
            return;
        }
        if (requestCode == REQ_SALAVOT) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null)
                Salavot.setFile(this, data.getData(), fileName(data.getData(), L.t("овоз", "voice")));
            return;
        }
        if (requestCode == REQ_AUDIO) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                Uri u = data.getData();
                try { getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception ignored) { }
                String name = L.t("Азон", "Adhan");
                try (android.database.Cursor cur = getContentResolver().query(u, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                    if (cur != null && cur.moveToFirst()) name = cur.getString(0);
                } catch (Exception ignored) { }
                ntPrefs().edit().putString("adhan_uri", u.toString()).putString("adhan_name", name).apply();
                if (web != null) web.evaluateJavascript("window.ntAdhanPicked&&window.ntAdhanPicked()", null);
            }
            return;
        }
        if (requestCode == REQ_FILE && fileCallback != null) {
            Uri[] r = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null) r = new Uri[]{data.getData()};
            fileCallback.onReceiveValue(r);
            fileCallback = null;
        }
    }

    /** The address chosen in the phone's own account list ("" when nothing was chosen) goes to the page. */
    private void accountPicked(String mail) {
        if (web != null) web.evaluateJavascript("window.ntAcc&&window.ntAcc(" + org.json.JSONObject.quote(mail == null ? "" : mail) + ")", null);
    }

    /** Writes the backup into Downloads; returns a human-readable place or "" on failure. */
    private String writeBackup(String name, String text) {
        byte[] bytes = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                android.content.ContentValues v = new android.content.ContentValues();
                v.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name);
                v.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/json");
                v.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/Namozkhon");
                Uri u = getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (u == null) return "";
                try (java.io.OutputStream o = getContentResolver().openOutputStream(u)) {
                    if (o == null) return "";
                    o.write(bytes);
                }
                return "Download/Namozkhon/" + name;
            }
            java.io.File dir = getExternalFilesDir(android.os.Environment.DIRECTORY_DOCUMENTS);
            if (dir == null) return "";
            java.io.File f = new java.io.File(dir, name);
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) { o.write(bytes); }
            return f.getAbsolutePath();
        } catch (Exception e) {
            return "";
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleWuduIntent(intent);
        handleUrgentIntent(intent);
        handleGoIntent(intent);
    }

    /* ---------- a reminder that opens a screen (the Quran reader) ---------- */
    private volatile String pendingGo = null;

    private void handleGoIntent(Intent in) {
        if (in == null || !Notif.ACTION_GO.equals(in.getAction())) return;
        in.setAction(null);
        final String go = in.getStringExtra("go");
        if (!"read".equals(go) && !"sura".equals(go)) return;
        pendingGo = go;
        final String f = "read".equals(go) ? "ntRead" : "ntSura";
        if (web != null) web.evaluateJavascript("(function(){if(window." + f + "){window." + f + "();return 1}return 0})()",
                v -> { if ("1".equals(v)) pendingGo = null; });
    }

    /* ---------- "prayer is becoming qaza" full-screen alert ---------- */
    private volatile String pendingUrgent = null;

    private void handleUrgentIntent(Intent in) {
        if (in == null || !Notif.ACTION_URGENT.equals(in.getAction())) return;
        String key = in.getStringExtra("key");
        in.setAction(null);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        Notif.cancelUrgent(getApplicationContext());
        if (key == null || key.isEmpty()) return;
        pendingUrgent = key;
        if (web != null) {
            String k = key.replace("'", "");
            web.evaluateJavascript("(function(){if(window.ntUrgent){window.ntUrgent('" + k + "');return 1}return 0})()",
                    v -> { if ("1".equals(v)) pendingUrgent = null; });
        }
    }

    /* ---------- 5-minute focus lock after "no wudu" ---------- */
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable unlockRun = this::endLock;

    private SharedPreferences ntPrefs() {
        return getSharedPreferences("nt", MODE_PRIVATE);
    }

    private void handleWuduIntent(Intent in) {
        if (in == null || !Notif.ACTION_WUDU_LOCK.equals(in.getAction())) return;
        Notif.onWudu(getApplicationContext(), in);
        in.setAction(null);
        startLock(5);
    }

    private void startLock(int minutes) {
        long until = System.currentTimeMillis() + minutes * 60_000L;
        ntPrefs().edit().putLong("lock_until", until).apply();
        try { startLockTask(); } catch (Exception ignored) { }
        ui.removeCallbacks(unlockRun);
        ui.postDelayed(unlockRun, until - System.currentTimeMillis());
        if (web != null) web.evaluateJavascript("window.ntLockSync&&window.ntLockSync()", null);
    }

    private void endLock() {
        ntPrefs().edit().putLong("lock_until", 0L).apply();
        ui.removeCallbacks(unlockRun);
        try { stopLockTask(); } catch (Exception ignored) { }
        if (web != null) web.evaluateJavascript("window.ntLockSync&&window.ntLockSync()", null);
    }

    private void checkLock() {
        long until = ntPrefs().getLong("lock_until", 0L);
        long now = System.currentTimeMillis();
        if (until > now) {
            ui.removeCallbacks(unlockRun);
            ui.postDelayed(unlockRun, until - now);
        } else if (until != 0L) {
            endLock();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        checkLock();
        front = true;
        if (web != null) web.onResume();
        Ambient.visible(true);
        if (rotation != null) sensors.registerListener(this, rotation, SensorManager.SENSOR_DELAY_UI);
        if (web != null) web.evaluateJavascript("window.dispatchEvent&&window.dispatchEvent(new Event('focus'))", null);
    }

    @Override
    protected void onPause() {
        if (sensors != null) sensors.unregisterListener(this);
        front = false;
        // the person's own recording goes on with the screen off; the page itself plays it
        if (web != null && !VoiceService.playing()) web.onPause();
        Ambient.visible(false);
        super.onPause();
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        float[] r = new float[9];
        float[] o = new float[3];
        SensorManager.getRotationMatrixFromVector(r, e.values);
        SensorManager.getOrientation(r, o);
        float heading = (float) ((Math.toDegrees(o[0]) + declination + 720) % 360);
        long now = System.currentTimeMillis();
        float diff = Math.abs(((heading - lastHeading + 540) % 360) - 180);
        if (web == null || now - lastSent < 80 || diff < 0.8f) return;
        lastSent = now;
        lastHeading = heading;
        web.evaluateJavascript("window.ntHeading&&window.ntHeading(" + heading + ")", null);
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) { }

    @Override
    public void onBackPressed() {
        if (web == null) {
            finish();
            return;
        }
        web.evaluateJavascript("(function(){if(window.ntBack&&window.ntBack())return 1;if(location.hash&&location.hash!=='#today'){location.hash='today';return 1}return 0})()",
                v -> {
                    if ("1".equals(v)) return;
                    // a recording that sounds goes on, as with the Home button
                    if (VoiceService.playing()) moveTaskToBack(true);
                    else finish();
                });
    }

    @Override
    protected void onDestroy() {
        // the recitation itself goes on; only this screen stops listening to it
        if (isFinishing()) {
            PlayerService.listener = null;
            Salavot.changed = null;
        }
        if (VoiceService.page == voicePage) {
            VoiceService.page = null;
            VoiceService.gone();
        }
        // nothing of a closed page may go on sounding without a button to stop it
        dropPage();
        if (voice != null) voice.close();
        super.onDestroy();
    }

    private void dropPage() {
        final WebView old = web;
        web = null;
        if (old == null) return;
        if (old.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup) old.getParent()).removeView(old);
        old.destroy();
    }

    private String fileName(Uri u, String or) {
        try (android.database.Cursor cur = getContentResolver().query(u, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cur != null && cur.moveToFirst() && cur.getString(0) != null) return cur.getString(0);
        } catch (Exception ignored) { }
        return or;
    }

    private class Bridge {
        /** Listens to a few words for the search in the Quran; the answer comes through window.ntVoice. */
        @JavascriptInterface
        public void listen(String lang) {
            runOnUiThread(() -> {
                listenLang = lang == null ? "" : lang;
                if (hasMic()) voice.listen(listenLang);
                else requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_VOICE);
            });
        }

        /** "tg" or "en": notifications, widgets and windows speak the same language as the page. */
        @JavascriptInterface
        public void setLang(String lang) {
            if (!L.set(getApplicationContext(), lang)) return;
            runOnUiThread(() -> voice.close());
            Notif.createChannels(getApplicationContext());
            Widgets.updateAll(getApplicationContext());
        }

        @JavascriptInterface
        public void listenStop() {
            runOnUiThread(() -> voice.stopListening());
        }

        /** Reads a translation aloud; the end comes through window.ntSay. */
        @JavascriptInterface
        public void say(String text) {
            runOnUiThread(() -> voice.say(text == null ? "" : text));
        }

        @JavascriptInterface
        public void sayStop() {
            runOnUiThread(() -> voice.stopSaying());
        }

        /** What the page plays of the person's own recordings. */
        @JavascriptInterface
        public void hv(String json) {
            VoiceService.set(getApplicationContext(), json);
        }

        @JavascriptInterface
        public void hvPic(String data) {
            VoiceService.picture(data);
        }

        @JavascriptInterface
        public void setSalavot(String json) {
            Salavot.save(getApplicationContext(), json);
        }

        @JavascriptInterface
        public String salavotInfo() {
            return Salavot.info(getApplicationContext());
        }

        @JavascriptInterface
        public void testSalavot() {
            Salavot.play(getApplicationContext(), null);
        }

        @JavascriptInterface
        public void pickSalavot() {
            runOnUiThread(() -> {
                try {
                    startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*"), REQ_SALAVOT);
                } catch (Exception ignored) { }
            });
        }

        @JavascriptInterface
        public void clearSalavot() {
            Salavot.clearFile(getApplicationContext());
        }

        /** The sound under the recitation, both volumes and the sleep timer. */
        @JavascriptInterface
        public void amb(String json) {
            Ambient.apply(getApplicationContext(), json);
        }

        /** Plays the Quran from the given ayah; the state comes back through window.ntPl. */
        @JavascriptInterface
        public void qPlay(String json) {
            runOnUiThread(() -> PlayerService.play(getApplicationContext(), json));
        }

        @JavascriptInterface
        public void qCmd(String what) {
            PlayerService.cmd(what);
        }

        /** An ayah as plain text, to any app the person picks. */
        @JavascriptInterface
        public void share(String text) {
            if (text == null || text.isEmpty() || text.length() > 20000) return;
            runOnUiThread(() -> {
                try {
                    startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, text), L.t("Фиристодани оят", "Share the ayah")));
                } catch (Exception ignored) { }
            });
        }

        @JavascriptInterface
        public String qState() {
            return PlayerService.state();
        }

        /** Opens the phone's own list of Google accounts; only the chosen address comes back, never a password. */
        @JavascriptInterface
        public void pickAccount() {
            runOnUiThread(() -> {
                try {
                    startActivityForResult(android.accounts.AccountManager.newChooseAccountIntent(
                            null, null, new String[]{"com.google"}, null, null, null, null), REQ_ACCOUNT);
                } catch (Exception e) {
                    accountPicked(null);
                }
            });
        }

        /** The phone's model and a number only this app can make for this phone (it stays after a new installation). */
        @JavascriptInterface
        public String device() {
            org.json.JSONObject o = new org.json.JSONObject();
            try {
                String a = android.provider.Settings.Secure.getString(getContentResolver(), android.provider.Settings.Secure.ANDROID_ID);
                if (a != null && !a.isEmpty()) {
                    byte[] h = java.security.MessageDigest.getInstance("SHA-256")
                            .digest(("namozkhon:" + a).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    StringBuilder b = new StringBuilder();
                    for (int i = 0; i < 16; i++) b.append(String.format(java.util.Locale.US, "%02x", h[i] & 0xff));
                    o.put("id", b.toString());
                }
                String m = String.valueOf(Build.MODEL), k = String.valueOf(Build.MANUFACTURER);
                o.put("phone", m.toLowerCase(java.util.Locale.US).startsWith(k.toLowerCase(java.util.Locale.US)) ? m : k + " " + m);
            } catch (Exception ignored) { }
            return o.toString();
        }

        /** The edition from Google Play: updates come from there and it closes no other apps. */
        @JavascriptInterface
        public boolean store() {
            return Shop.PLAY;
        }

        /** Whether the adhan may ring at the exact minute. */
        @JavascriptInterface
        public boolean exactReady() {
            if (Build.VERSION.SDK_INT < 31) return true;
            android.app.AlarmManager am = getSystemService(android.app.AlarmManager.class);
            return am == null || am.canScheduleExactAlarms();
        }

        @JavascriptInterface
        public void openExactSettings() {
            if (Build.VERSION.SDK_INT < 31) return;
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:" + getPackageName())));
                } catch (Exception e) {
                    try {
                        startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + getPackageName())));
                    } catch (Exception ignored) { }
                }
            });
        }

        @JavascriptInterface
        public int versionCode() {
            return Updater.versionCode(MainActivity.this);
        }

        /** Downloads the release and opens the system install window; progress goes to window.ntUpd. */
        @JavascriptInterface
        public void update(String url, int code) {
            Updater.start(MainActivity.this, url, code, (state, percent) -> runOnUiThread(() -> {
                if (web != null) web.evaluateJavascript("window.ntUpd&&window.ntUpd('" + state + "'," + percent + ")", null);
            }));
        }

        @JavascriptInterface
        public void schedule(String json) {
            Notif.saveAndSchedule(getApplicationContext(), json);
        }

        @JavascriptInterface
        public void setLocation(double lat, double lng) {
            try {
                GeomagneticField f = new GeomagneticField((float) lat, (float) lng, 0f, System.currentTimeMillis());
                declination = f.getDeclination();
            } catch (Exception ignored) { }
        }

        @JavascriptInterface
        public boolean hasCompass() {
            return rotation != null;
        }

        @JavascriptInterface
        public void widget(String json) {
            Widgets.save(getApplicationContext(), json);
        }

        @JavascriptInterface
        public void lockFor(int minutes) {
            runOnUiThread(() -> startLock(Math.max(1, Math.min(minutes, 15))));
        }

        @JavascriptInterface
        public void unlock() {
            runOnUiThread(MainActivity.this::endLock);
        }

        @JavascriptInterface
        public long lockUntil() {
            return ntPrefs().getLong("lock_until", 0L);
        }

        @JavascriptInterface
        public void setWuduLock(boolean on) {
            ntPrefs().edit().putBoolean("wudu_lock", on).apply();
        }

        @JavascriptInterface
        public String wuduAnswers() {
            return Notif.answers(getApplicationContext());
        }

        @JavascriptInterface
        public void setWudu(String key, String ans) {
            Notif.setAnswer(getApplicationContext(), key, ans);
        }

        @JavascriptInterface
        public void setBlock(String json) {
            Block.save(getApplicationContext(), json);
        }

        @JavascriptInterface
        public String saveBackup(String name, String text) {
            String safe = name == null ? "namozkhon.json" : name.replaceAll("[^A-Za-z0-9._-]", "_");
            return writeBackup(safe, text == null ? "" : text);
        }

        @JavascriptInterface
        public void setHadith(String json) {
            String old = ntPrefs().getString("hadith", "");
            if (json != null && json.equals(old)) {
                // same settings: keep the running schedule, only make sure an alarm exists
                android.app.PendingIntent pi = android.app.PendingIntent.getBroadcast(getApplicationContext(), 903,
                        new Intent(getApplicationContext(), AlarmReceiver.class).setAction(Hadith.ACTION),
                        android.app.PendingIntent.FLAG_NO_CREATE | android.app.PendingIntent.FLAG_IMMUTABLE);
                if (pi != null) return;
            }
            Hadith.save(getApplicationContext(), json);
        }

        @JavascriptInterface
        public void testHadith(String title, String text) {
            testHadith2(title, text, "");
        }

        @JavascriptInterface
        public void testHadith2(String title, String text, String src) {
            if (!OverlayService.showHadith(getApplicationContext(), title, text, src))
                Hadith.show(getApplicationContext(), title, src == null || src.isEmpty() ? text : text + "\n— " + src);
        }

        @JavascriptInterface
        public void setAdhan(String json) {
            try {
                org.json.JSONObject o = new org.json.JSONObject(json);
                ntPrefs().edit().putBoolean("adhan_on", o.optBoolean("on", true)).putBoolean("adhan_loud", o.optBoolean("loud", true)).apply();
            } catch (Exception ignored) { }
        }

        @JavascriptInterface
        public String adhanName() {
            return ntPrefs().getString("adhan_uri", "").isEmpty() ? "" : ntPrefs().getString("adhan_name", L.t("Азон", "Adhan"));
        }

        @JavascriptInterface
        public void pickAdhan() {
            runOnUiThread(() -> {
                try {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*");
                    startActivityForResult(i, REQ_AUDIO);
                } catch (Exception e) {
                    try { startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("audio/*"), REQ_AUDIO); } catch (Exception ignored) { }
                }
            });
        }

        @JavascriptInterface
        public void clearAdhan() {
            ntPrefs().edit().remove("adhan_uri").remove("adhan_name").apply();
        }

        @JavascriptInterface
        public void testAdhan() {
            boolean was = ntPrefs().getBoolean("adhan_on", true);
            ntPrefs().edit().putBoolean("adhan_on", true).apply();
            OverlayService.playAdhan(getApplicationContext(), L.t("Санҷиш", "Test"));
            if (!was) ui.postDelayed(() -> ntPrefs().edit().putBoolean("adhan_on", false).apply(), 1500);
        }

        @JavascriptInterface
        public void stopAdhan() {
            OverlayService.stopAdhan(getApplicationContext());
        }

        @JavascriptInterface
        public boolean overlayReady() {
            return OverlayService.canDraw(getApplicationContext());
        }

        @JavascriptInterface
        public void setOverlay(boolean on) {
            ntPrefs().edit().putBoolean("overlay_on", on).apply();
        }

        @JavascriptInterface
        public void openOverlaySettings() {
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception e) {
                    try { startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION)); } catch (Exception ignored) { }
                }
            });
        }

        @JavascriptInterface
        public void overlayTest() {
            OverlayService.showIqama(getApplicationContext(), L.t("Пешин", "Dhuhr"), System.currentTimeMillis() + 60_000L);
        }

        @JavascriptInterface
        public void previewSleep() {
            long now = System.currentTimeMillis();
            long[] w = Block.sleep(getApplicationContext(), now);
            Intent in = new Intent(MainActivity.this, SleepActivity.class)
                    .putExtra("preview", true)
                    .putExtra("start", w == null ? now : w[0])
                    .putExtra("until", w == null ? now + 4 * 3600_000L : w[1]);
            runOnUiThread(() -> startActivity(in));
        }

        @JavascriptInterface
        public boolean blockReady() {
            return BlockService.isOn(getApplicationContext());
        }

        @JavascriptInterface
        public void openBlockSettings() {
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception ignored) { }
            });
        }

        @JavascriptInterface
        public String takeDMarks() {
            android.content.SharedPreferences p = ntPrefs();
            String s = p.getString("dmarks", "{}");
            p.edit().remove("dmarks").apply();
            return s;
        }

        @JavascriptInterface
        public String takeMarks() {
            return Widgets.takeMarks(getApplicationContext());
        }

        @JavascriptInterface
        public String takeGo() {
            String g = pendingGo;
            pendingGo = null;
            return g == null ? "" : g;
        }

        /** Keeps the screen on while the Quran is open. */
        @JavascriptInterface
        public void keepOn(boolean on) {
            runOnUiThread(() -> {
                int f = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
                if (on) getWindow().addFlags(f); else getWindow().clearFlags(f);
            });
        }

        @JavascriptInterface
        public String takeUrgent() {
            String k = pendingUrgent;
            pendingUrgent = null;
            return k == null ? "" : k;
        }

        @JavascriptInterface
        public void urgentDone() {
            Notif.cancelUrgent(getApplicationContext());
            if (Build.VERSION.SDK_INT >= 27) runOnUiThread(() -> { setShowWhenLocked(false); setTurnScreenOn(false); });
        }

        @JavascriptInterface
        public void testNotify() {
            Notif.show(getApplicationContext(), L.t("НАМОЗХОН TJ", "NAMOZKHON TJ"), L.t("Огоҳӣ кор мекунад.", "Notifications work."), 999);
        }
    }
}
