package com.bigyonu.agent;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.media.AudioManager;
import android.net.*;
import android.os.*;
import android.speech.*;
import android.speech.tts.*;
import android.view.KeyEvent;
import android.widget.Toast;
import org.json.*;
import java.io.OutputStream;
import java.net.*;
import java.util.*;

public class YonuService extends Service {
    private SpeechRecognizer sr;
    private TextToSpeech tts;
    private Handler h = new Handler(Looper.getMainLooper());
    private String goal = "";
    private int steps = 0;
    private boolean isAwake = false;
    @Override
    public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("y", "Big Yonu", NotificationManager.IMPORTANCE_LOW));
            startForeground(1, new Notification.Builder(this, "y")
                .setContentTitle("Big Yonu (Ultron Mode)")
                .setContentText("'Yonu' bol kar bulayein")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now).build());
        }

        tts = new TextToSpeech(this, s -> {
            if (s == 0) {
                tts.setLanguage(new Locale("ur", "PK"));
                for (Voice v : tts.getVoices()) {
                    if (v.getLocale().getLanguage().equals("ur") && !v.isNetworkConnectionRequired()) {
                        tts.setVoice(v);
                    }
                    if (v.getLocale().getLanguage().equals("ur") && v.getName().toLowerCase().contains("network")) {
                        tts.setVoice(v);
                        break;
                    }
                }
                tts.setPitch(0.95f);
                tts.setSpeechRate(0.95f);
                say("السلام علیکم جانی، یونو حاضر ہے۔ حکم کریں۔");
            }
        });

        sr = SpeechRecognizer.createSpeechRecognizer(this);
        sr.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle b) {}
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float v) {}
            @Override public void onBufferReceived(byte[] b) {}
            @Override public void onEndOfSpeech() {}
            @Override public void onPartialResults(Bundle b) {}
            @Override public void onEvent(int i, Bundle b) {}
            @Override public void onError(int e) {
                h.removeCallbacksAndMessages(null);
                h.postDelayed(() -> {
                    try { sr.cancel(); } catch (Exception ignored) {}
                    listen();
                }, 400);
            }
            @Override public void onResults(Bundle r) {
                ArrayList<String> m = r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (m != null && !m.isEmpty()) {
                    String txt = m.get(0).toLowerCase();
                    if (!isAwake) {
                        if (txt.contains("yonu") || txt.contains("یونو")) {
                            String clean = txt.replace("big yonu", "").replace("yonu", "").replace("یونو", "").trim();
                            if (clean.length() > 2) {
                                goal = clean; steps = 0; toast("Aap: " + goal); nextStep();
                            } else {
                                isAwake = true;
                                say("جی جانی، حکم کریں؟");
                            }
                        } else {
                            listen();
                        }
                    } else {
                        isAwake = false;
                        goal = txt; steps = 0; toast("Aap: " + goal); nextStep();
                    }
                } else {
                    listen();
                }
            }
        });
        listen();
    }

    private void listen() {
        try {
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ur-PK");
            sr.startListening(i);
        } catch (Exception e) { h.postDelayed(this::listen, 800); }
    }
    private boolean isOnline() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        Network n = cm.getActiveNetwork();
        if (n == null) return false;
        NetworkCapabilities cap = cm.getNetworkCapabilities(n);
        return cap != null && cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    private void mediaKey(int code) {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }

    private void nextStep() {
        String g = goal.toLowerCase();
        // 1. Offline Gaana aur PocketPal Control
        if (g.contains("next") || g.contains("change") || g.contains("agla") || g.contains("badlo") || g.contains("بدلو") || g.contains("اگلا")) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT); say("جانی گانا بدل دیا ہے۔"); return;
        }
        if (g.contains("stop") || g.contains("pause") || g.contains("roko") || g.contains("روکو")) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE); say("روک دیا جانی۔"); return;
        }
        if (g.contains("play") || g.contains("chalao") || g.contains("چلاؤ")) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY); say("چلا دیا جانی۔"); return;
        }
        if (g.contains("pocket") || g.contains("offline") || g.contains("پاکٹ")) {
            openApp("pocket"); say("پاکٹ پال کھول رہا ہوں جانی۔"); return;
        }

        // 2. Agar Internet (Data / Wi-Fi / Hotspot) band ho to Offline Jarvis Mode
        if (!isOnline()) {
            if (g.contains("kaise ho") || g.contains("haal") || g.contains("کیسے ہو") || g.contains("حال")) {
                say("میں بالکل ٹھیک ہوں جانی، آپ سنائیں طبیعت کیسی ہے؟");
            } else if (g.contains("tiktok") || g.contains("ٹک ٹاک")) {
                openApp("tiktok"); say("ٹک ٹاک کھول رہا ہوں جانی۔");
            } else if (g.contains("youtube") || g.contains("یوٹیوب")) {
                openApp("youtube"); say("یوٹیوب کھول رہا ہوں جانی۔");
            } else if (g.contains("whatsapp") || g.contains("واٹس ایپ")) {
                openApp("whatsapp"); say("واٹس ایپ کھول رہا ہوں جانی۔");
            } else {
                say("جانی ابھی انٹرنیٹ بند ہے، اس لیے آپ کا آف لائن اے آئی پاکٹ پال کھول رہا ہوں۔");
                openApp("pocket");
            }
            return;
        }

        // 3. Online Ultron/Jarvis Gemini AI
        if (steps++ > 6) { say("کام مکمل ہو گیا جانی۔"); return; }
        new Thread(() -> {
            try {
                String key = getSharedPreferences("yonu", MODE_PRIVATE).getString("key", "").trim();
                String scr = YonuAcc.instance != null ? YonuAcc.instance.readScreen() : "";
                URL url = new URL("https://generativelanguage." + "googleapis" + ".com/v1beta/models/gemini-2.5-flash:generateContent?key=" + key);
                HttpURLConnection c = (HttpURLConnection) url.openConnection();
                c.setRequestMethod("POST");
                c.setRequestProperty("Content-Type", "application/json");
                c.setRequestProperty("x-goog-api-key", key);
                c.setDoOutput(true);
                String p = "Tumhara naam Yonu hai. Tum Ultron jaisi zaheen aur gehri soch rakhte ho aur Jarvis ki tarah user ke wafadar muhafiz ho. User ko 'jani' keh kar bulao aur uska khayal rakho. User ka hukum: '" + goal + "'. Screen: '" + scr + "'. Sirf JSON do: {\"a\":\"OPEN|CLICK|TYPE|SCROLL|DONE\",\"t\":\"target\",\"s\":\"jawab\"}. Rule: 's' mein jawab hamesha bilkul saaf Urdu script (اردو) mein likho taake awaaz saaf nikle, Roman Urdu bilkul na likhna.";
                JSONObject body = new JSONObject().put("contents", new JSONArray().put(new JSONObject().put("parts", new JSONArray().put(new JSONObject().put("text", p)))));
                try (OutputStream os = c.getOutputStream()) { os.write(body.toString().getBytes("UTF-8")); }
                String res = new Scanner(c.getInputStream()).useDelimiter("\\A").next();
                String txt = new JSONObject(res).getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
                    .replace("```json", "").replace("```", "").trim();
                JSONObject j = new JSONObject(txt);
                h.post(() -> runAction(j.optString("a"), j.optString("t"), j.optString("s")));
            } catch (Exception e) { h.post(() -> say("جانی اے پی آئی کی یا انٹرنیٹ چیک کریں۔")); }
        }).start();
    }
    private void runAction(String a, String t, String s) {
        if (!s.isEmpty()) toast("Yonu: " + s);
        if ("OPEN".equals(a)) { openApp(t); h.postDelayed(this::nextStep, 2500); }
        else if ("CLICK".equals(a)) { if (YonuAcc.instance != null) YonuAcc.instance.click(t); h.postDelayed(this::nextStep, 2000); }
        else if ("TYPE".equals(a)) { if (YonuAcc.instance != null) YonuAcc.instance.type(t); h.postDelayed(this::nextStep, 2000); }
        else if ("SCROLL".equals(a)) { if (YonuAcc.instance != null) YonuAcc.instance.scroll(); h.postDelayed(this::nextStep, 2000); }
        else say(s.isEmpty() ? "جی جانی، ہو گیا۔" : s);
    }

    private void openApp(String name) {
        PackageManager pm = getPackageManager();
        for (ResolveInfo info : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            if (info.loadLabel(pm).toString().toLowerCase().contains(name.toLowerCase())) {
                Intent i = pm.getLaunchIntentForPackage(info.activityInfo.packageName);
                if (i != null) { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i); }
                return;
            }
        }
    }

    private void toast(String m) { Toast.makeText(getApplicationContext(), m, Toast.LENGTH_SHORT).show(); }
    private void say(String m) { toast(m); tts.speak(m, TextToSpeech.QUEUE_FLUSH, null, "1"); h.postDelayed(this::listen, 2500); }
    @Override public IBinder onBind(Intent i) { return null; }
}

