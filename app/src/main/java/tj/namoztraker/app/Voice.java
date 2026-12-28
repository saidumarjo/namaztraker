package tj.namoztraker.app;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Speech to text for the search in the Quran, and the translation read aloud by a Tajik voice of the phone. */
final class Voice {

    interface Out {
        void js(String function, String json);
    }

    private final Activity act;
    private final Out out;
    private final Handler h = new Handler(Looper.getMainLooper());

    Voice(Activity a, Out o) {
        act = a;
        out = o;
    }

    /* ---------- listening (main thread) ---------- */

    private SpeechRecognizer rec;
    /** null = not asked yet; the recogniser itself says whether it knows Tajik. */
    private Boolean tajik;
    private int turn;

    void listen(String lang) {
        stopListening();
        final int my = ++turn;
        if (!SpeechRecognizer.isRecognitionAvailable(act)) {
            error("none");
            return;
        }
        if ("en".equals(lang)) start(my, "en-US");
        else if ("ru".equals(lang)) start(my, "ru-RU");
        else if ("ar".equals(lang)) start(my, "ar-SA");
        else if (tajik != null) start(my, tajik ? "tg-TJ" : "fa-IR");
        else askLanguages(my);
    }

    private void askLanguages(int my) {
        final boolean[] done = {false};
        final Runnable go = () -> {
            if (done[0]) return;
            done[0] = true;
            if (my == turn) start(my, Boolean.TRUE.equals(tajik) ? "tg-TJ" : "fa-IR");
        };
        h.postDelayed(go, 700L);
        try {
            Intent q = RecognizerIntent.getVoiceDetailsIntent(act);
            if (q == null) return;
            act.sendOrderedBroadcast(q, null, new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent i) {
                    Bundle b = getResultExtras(false);
                    List<String> l = b == null ? null : b.getStringArrayList(RecognizerIntent.EXTRA_SUPPORTED_LANGUAGES);
                    if (l != null && !l.isEmpty()) {
                        boolean t = false;
                        for (String s : l) t |= s != null && s.toLowerCase(Locale.ROOT).startsWith("tg");
                        tajik = t;
                    }
                    go.run();
                }
            }, h, Activity.RESULT_OK, null, null);
        } catch (Exception ignored) { }
    }

    private void start(final int my, final String tag) {
        try {
            rec = SpeechRecognizer.createSpeechRecognizer(act);
            rec.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle b) { }
                @Override public void onBeginningOfSpeech() { }
                @Override public void onRmsChanged(float v) { }
                @Override public void onBufferReceived(byte[] b) { }
                @Override public void onEndOfSpeech() { }
                @Override public void onEvent(int t, Bundle b) { }

                @Override
                public void onPartialResults(Bundle b) {
                    if (my == turn) text("part", b);
                }

                @Override
                public void onResults(Bundle b) {
                    if (my != turn) return;
                    turn++;
                    if (!text("text", b)) error("no");
                    free();
                }

                @Override
                public void onError(int e) {
                    if (my != turn) return;
                    free();
                    // 12 and 13: the language is not supported or not available now
                    if ((e == 12 || e == 13) && tag.startsWith("tg")) {
                        tajik = false;
                        start(my, "fa-IR");
                        return;
                    }
                    turn++;
                    error(e == SpeechRecognizer.ERROR_NETWORK || e == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                            || e == SpeechRecognizer.ERROR_SERVER ? "net"
                            : e == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ? "perm"
                            : e == 12 || e == 13 ? "lang" : "no");
                }
            });
            rec.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, tag)
                    .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, act.getPackageName())
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5));
        } catch (Exception e) {
            free();
            error("none");
        }
    }

    private boolean text(String st, Bundle b) {
        ArrayList<String> l = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (l == null || l.isEmpty() || l.get(0) == null || l.get(0).trim().isEmpty()) return false;
        try {
            out.js("ntVoice", new JSONObject().put("st", st).put("t", new JSONArray(l)).toString());
        } catch (Exception ignored) { }
        return true;
    }

    void error(String e) {
        out.js("ntVoice", "{\"st\":\"err\",\"e\":\"" + e + "\"}");
    }

    void stopListening() {
        turn++;
        free();
    }

    private void free() {
        if (rec == null) return;
        try { rec.destroy(); } catch (Exception ignored) { }
        rec = null;
    }

    /* ---------- reading aloud ---------- */

    private TextToSpeech tts;
    private boolean ready;
    private volatile String now = "";
    private int count;

    void say(String text) {
        final String id = "say" + (++count);
        now = id;
        if (ready) speak(id, text);
        else open(id, text, null, new ArrayList<>());
    }

    /** Looks for a speech engine that has a Tajik voice: the chosen one first, then the others in the phone. */
    private void open(String id, String text, String engine, List<String> tried) {
        final TextToSpeech[] t = new TextToSpeech[1];
        t[0] = new TextToSpeech(act.getApplicationContext(), st -> h.post(() -> {
            final TextToSpeech e = t[0];
            if (e == null) return;
            // the voice of the language that is chosen in the app
            Locale tg = L.en() ? Locale.US : new Locale("tg", "TJ");
            boolean ok = false;
            try {
                ok = st == TextToSpeech.SUCCESS && e.isLanguageAvailable(tg) >= TextToSpeech.LANG_AVAILABLE
                        && e.setLanguage(tg) >= TextToSpeech.LANG_AVAILABLE;
            } catch (Exception ignored) { }
            if (ok) {
                if (tts != null) tts.shutdown();
                tts = e;
                ready = true;
                e.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String u) { }
                    @Override public void onDone(String u) { end(u, "{}"); }
                    @Override public void onError(String u) { end(u, "{\"e\":\"fail\"}"); }
                });
                if (id.equals(now)) speak(id, text);
                return;
            }
            tried.add(engine == null ? String.valueOf(def(e)) : engine);
            String next = null;
            try {
                for (TextToSpeech.EngineInfo i : e.getEngines()) if (!tried.contains(i.name)) next = i.name;
            } catch (Exception ignored) { }
            try { e.shutdown(); } catch (Exception ignored) { }
            if (next != null && tried.size() < 6) open(id, text, next, tried);
            else end(id, "{\"e\":\"voice\"}");
        }), engine);
    }

    private static String def(TextToSpeech e) {
        try { return e.getDefaultEngine(); } catch (Exception x) { return null; }
    }

    private void speak(String id, String text) {
        int max = TextToSpeech.getMaxSpeechInputLength() - 1;
        String s = text.length() > max ? text.substring(0, max) : text;
        if (tts.speak(s, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS) end(id, "{\"e\":\"fail\"}");
    }

    private void end(String id, String json) {
        if (!id.equals(now)) return;
        now = "";
        out.js("ntSay", json);
    }

    void stopSaying() {
        now = "";
        if (tts != null) try { tts.stop(); } catch (Exception ignored) { }
    }

    void close() {
        stopListening();
        now = "";
        if (tts != null) try { tts.shutdown(); } catch (Exception ignored) { }
        tts = null;
        ready = false;
    }
}
