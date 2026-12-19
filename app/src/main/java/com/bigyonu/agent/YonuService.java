package com.bigyonu.agent;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.os.*;
import android.speech.*;
import android.speech.tts.*;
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

    @Override
    public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("y", "Big Yonu", NotificationManager.IMPORTANCE_LOW));
            startForeground(1, new Notification.Builder(this, "y").setContentTitle("Big Yonu Active")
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
                tts.setPitch(1.08f);
                tts.setSpeechRate(0.96f);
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
            @Override public void onError(int e) { h.postDelayed(() -> listen(), 1000); }
            @Override public void onResults(Bundle r) {
                ArrayList<String> m = r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (m != null && !m.isEmpty()) { goal = m.get(0); steps = 0; toast("Aap: " + goal); nextStep(); }
                else listen();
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
        } catch (Exception e) { h.postDelayed(this::listen, 1500); }
    }

    private void nextStep() {
        if (steps++ >= 6) { say("Kaam mukammal ho gaya jaani."); return; }
        new Thread(() -> {
            try {
                String key = getSharedPreferences("yonu", MODE_PRIVATE).getString("key", "");
                String scr = YonuAcc.instance != null ? YonuAcc.instance.readScreen() : "";
                             URL url = new URL("https://generativelanguage." + "googleapis.com" + "/v1beta/models/gemini-2.5-flash:generateContent?key=" + key);
                HttpURLConnection c = (HttpURLConnection) url.openConnection();
                c.setRequestMethod("POST"); c.setRequestProperty("Content-Type", "application/json"); c.setDoOutput(true);
                String p = "Tum Big Yonu ho, aik pyari aur natural awaz wala dostana Urdu assistant. User ka hukam: " + goal + ". Screen: " + scr +
                    ". Sirf JSON do: {\"a\":\"OPEN|CLICK|TYPE|SCROLL|DONE\",\"t\":\"target\",\"s\":\"pyara mukhtasar Urdu jawab\"}";
                JSONObject body = new JSONObject().put("contents", new JSONArray().put(
                    new JSONObject().put("parts", new JSONArray().put(new JSONObject().put("text", p)))));
                try (OutputStream os = c.getOutputStream()) { os.write(body.toString().getBytes("UTF-8")); }
                String res = new Scanner(c.getInputStream()).useDelimiter("\\A").next();
                String txt = new JSONObject(res).getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
                    .replace("```json", "").replace("```", "").trim();
                JSONObject j = new JSONObject(txt);
                h.post(() -> runAction(j.optString("a"), j.optString("t"), j.optString("s")));
            } catch (Exception e) { h.post(() -> say("Key ya internet check karein jaani.")); }
        }).start();
    }

    private void runAction(String a, String t, String s) {
        if (!s.isEmpty()) toast("Yonu: " + s);
        if ("OPEN".equals(a)) { openApp(t); h.postDelayed(this::nextStep, 2500); }
        else if ("CLICK".equals(a)) { if (YonuAcc.instance != null) YonuAcc.instance.click(t); h.postDelayed(this::nextStep, 2000); }
        else if ("TYPE".equals(a)) { if (YonuAcc.instance != null) YonuAcc.instance.type(t); h.postDelayed(this::nextStep, 1800); }
        else if ("SCROLL".equals(a)) { if (YonuAcc.instance != null) YonuAcc.instance.scroll(); h.postDelayed(this::nextStep, 1800); }
        else say(s.isEmpty() ? "Ji jaani, ho gaya." : s);
    }

    private void openApp(String name) {
        PackageManager pm = getPackageManager();
        for (ResolveInfo info : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            if (info.loadLabel(pm).toString().toLowerCase().contains(name.toLowerCase())) {
                Intent l = pm.getLaunchIntentForPackage(info.activityInfo.packageName);
                if (l != null) { l.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(l); }
                return;
            }
        }
    }

    private void toast(String m) { Toast.makeText(getApplicationContext(), m, Toast.LENGTH_SHORT).show(); }
    private void say(String m) { toast(m); tts.speak(m, TextToSpeech.QUEUE_FLUSH, null, "1"); h.postDelayed(this::listen, 2800); }
    @Override public IBinder onBind(Intent i) { return null; }
}

