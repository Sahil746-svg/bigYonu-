package com.bigyonu.agent;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.net.*;
import android.os.*;
import android.speech.*;
import android.speech.tts.*;
import android.view.KeyEvent;
import android.widget.Toast;
import org.json.*;
import java.io.*;
import java.net.*;
import java.util.*;

public class YonuService extends Service {
    private SpeechRecognizer sr;
    private TextToSpeech tts;
    private Handler h = new Handler(Looper.getMainLooper());
    private boolean isAwake = false;
    private boolean isSpeaking = false;
    private SharedPreferences memoryPrefs;

    @Override
    public void onCreate() {
        super.onCreate();
        memoryPrefs = getSharedPreferences("YonuLongTermMemory", MODE_PRIVATE);

        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("y", "Big Yonu JARVIS", NotificationManager.IMPORTANCE_LOW));
            startForeground(1, new Notification.Builder(this, "y")
                .setContentTitle("Big Yonu (J.A.R.V.I.S. Active)")
                .setContentText("24/7 Jag raha hun Sahil, hukum karein")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now).build());
        }
        tts = new TextToSpeech(this, s -> {
            if (s == TextToSpeech.SUCCESS) {
                int res = tts.setLanguage(new Locale("hi", "IN"));
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(Locale.US);
                }
                tts.setPitch(1.0f);
                tts.setSpeechRate(0.95f);
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) { isSpeaking = true; }
                    @Override public void onDone(String id) {
                        isSpeaking = false;
                        h.removeCallbacksAndMessages(null);
                        h.postDelayed(() -> listen(), 300);
                    }
                    @Override public void onError(String id) {
                        isSpeaking = false;
                        h.removeCallbacksAndMessages(null);
                        h.postDelayed(() -> listen(), 300);
                    }
                });
                say("साहिल, मैं जाग चुका हूँ। बताओ आज तुम्हारा क्या लक्ष्य है?");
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
                if (!isSpeaking) {
                    h.removeCallbacksAndMessages(null);
                    h.postDelayed(() -> listen(), 500);
                }
            }

            @Override
            public void onResults(Bundle r) {
                ArrayList<String> m = r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (m != null && !m.isEmpty()) {
                    String txt = m.get(0).toLowerCase().trim();
                    toast("Suna: " + txt);
                    if (!isAwake) {
                        if (hasWakeWord(txt)) {
                            String clean = removeWakeWord(txt);
                            if (clean.length() > 2) {
                                handleCommand(clean);
                            } else {
                                isAwake = true;
                                say("जी साहिल, हुक्म करो। क्या काम है?");
                            }
                        } else {
                            listen();
                        }
                    } else {
                        isAwake = false;
                        handleCommand(txt);
                    }
                } else {
                    listen();
                }
            }
        });
    }

    private boolean hasWakeWord(String t) {
        return t.contains("yonu") || t.contains("you know") || t.contains("younus") || t.contains("योनू");
    }

    private String removeWakeWord(String t) {
        return t.replace("big yonu", "").replace("yonu", "").replace("you know", "")
                .replace("younus", "").replace("योनू", "").trim();
    }

    private void listen() {
        if (isSpeaking) return;
        try {
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN");
            sr.startListening(i);
        } catch (Exception e) {
            h.postDelayed(this::listen, 800);
        }
    }

    private void handleCommand(String g) {
        if (g.contains("torch") || g.contains("light") || g.contains("flash")) {
            boolean turnOn = !(g.contains("off") || g.contains("band") || g.contains("bujha"));
            toggleTorch(turnOn);
            say(turnOn ? "साहिल टॉर्च जला दी है। अब आगे क्या करना है?" : "साहिल टॉर्च बंद कर दी है। अगला हुक्म क्या है?");
            return;
        }

        if (g.contains("volume") || g.contains("awaaz") || g.contains("awaz")) {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (g.contains("up") || g.contains("barha") || g.contains("zyada") || g.contains("tez")) {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI);
                say("आवाज़ बढ़ा दी साहिल। क्या यह काफी है?");
            } else {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
                say("आवाज़ कम कर दी साहिल। और कोई हुक्म?");
            }
            return;
        }

        if (g.equals("play") || g.contains("gaana chalao")) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY);
            say("गाना चला दिया साहिल। अब किस काम पर ध्यान देना है?");
            return;
        }

        if (g.contains("scroll") || g.contains("neeche") || g.contains("upar")) {
            if (YonuAcc.instance != null) {
                YonuAcc.instance.scroll();
                say("स्क्रीन स्क्रॉल कर दी साहिल। क्या कुछ खास ढूंढ रहे हो?");
            } else {
                say("साहिल पहले एक्सेसिबिलिटी में स्क्रीन कंट्रोल ऑन करो। कब ऑन करोगे?");
            }
            return;
        }

        if (g.startsWith("click") || g.startsWith("dabao") || g.contains("par click")) {
            String target = g.replace("click", "").replace("dabao", "").replace("par", "").trim();
            if (YonuAcc.instance != null && YonuAcc.instance.click(target)) {
                say(target + " पर क्लिक कर दिया साहिल। अब अगला कदम क्या है?");
            } else {
                say("साहिल स्क्रीन पर " + target + " नहीं मिला। सही नाम बताओ?");
            }
            return;
        }

        if (g.startsWith("type") || g.startsWith("likho")) {
            String text = g.replace("type", "").replace("likho", "").trim();
            if (YonuAcc.instance != null && YonuAcc.instance.type(text)) {
                say("लिख दिया साहिल। क्या इसे भेज दूँ?");
            } else {
                say("साहिल लिखने की जगह नहीं मिली। पहले बॉक्स पर क्लिक करो।");
            }
            return;
        }

        if (g.contains("home")) {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            home.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(home);
            say("होम स्क्रीन पर आ गए साहिल। अब कौन सा ऐप खोलना है?");
            return;
        }
        // MACRO BRIDGE
        if (g.startsWith("macro") || g.contains("agent chalao")) {
            String macroName = g.replace("macro", "").replace("agent chalao", "").replace("chalao", "").trim();
            Intent macroIntent = new Intent("com.bigyonu.RUN_MACRO");
            macroIntent.putExtra("macro_name", macroName);
            sendBroadcast(macroIntent);
            say("साहिल " + macroName + " का सिग्नल भेज दिया है। क्या मैक्रोड्रॉइड में यह सेट है?");
            return;
        }

        // LONG-TERM MEMORY SAVE
        if (g.startsWith("yaad rakh") || g.startsWith("save karo")) {
            String fact = g.replace("yaad rakhna", "").replace("yaad rakho", "").replace("save karo", "").trim();
            String oldMem = memoryPrefs.getString("notes", "");
            memoryPrefs.edit().putString("notes", oldMem + " | " + fact).apply();
            say("यह बात मैंने अपनी पक्की याददाश्त में लिख ली है साहिल। और क्या याद रखना है?");
            return;
        }

        // OPEN APPS
        if (g.startsWith("open") || g.contains("kholo") || g.endsWith("chalao")) {
            String appName = g.replace("open", "").replace("kholo", "").replace("chalao", "").replace("app", "").trim();
            if (!appName.isEmpty() && openApp(appName)) {
                say(appName + " खोल रहा हूँ साहिल। वहाँ क्या काम है?");
                return;
            }
        }

        // ONLINE GEMINI BRAIN
        askGemini(g);
    }

    private void askGemini(String userQuery) {
        String apiKey = getSharedPreferences("yonu", MODE_PRIVATE).getString("key", "").trim();
        if (apiKey.isEmpty()) {
            say("साहिल पहले ऐप खोलकर अपनी एपीआई की सेव करो। कब सेव करोगे?");
            return;
        }

        if (!isInternetAvailable()) {
            say("साहिल अभी इंटरनेट बंद है, इसलिए गपशप और तहकीक नहीं हो सकती। मोबाइल के ऑफलाइन काम बताओ?");
            return;
        }

        new Thread(() -> {
            try {
                String savedMemory = memoryPrefs.getString("notes", "Abhi koi khas note save nahi hai.");
                String systemInstruction = "Tumhara naam Yonu (J.A.R.V.I.S.) hai. Tum Sahil ke sakht-geer ustad (Teacher), guide aur wafadar AI ho. " +
                    "Rules: 1) Apna poora jawab SIRF Devanagari Hindi (हिंदी) script mein likho taake TTS bilkul saaf bole, ek bhi English ya Roman Urdu lafz mat likhna. " +
                    "2) Tumhara andaz ek teacher aur commander jaisa hona chahiye jo Sahil ko sahi rasta dikhaye, order de, aur nuksan ya khatre se pehle alert kare. " +
                    "3) Har jawab 2 se 3 chote jumlon mein mukhtasar rakho aur har jawab ke bilkul aakhir mein Sahil se ek teekha ya zaroori sawal zaroor poochho. " +
                    "4) Purani yaad-dasht: " + savedMemory;

                JSONObject textPart = new JSONObject();
                textPart.put("text", systemInstruction + "\n\nSahil ki baat: " + userQuery);

                JSONArray parts = new JSONArray();
                parts.put(textPart);

                JSONObject content = new JSONObject();
                content.put("parts", parts);

                JSONArray contents = new JSONArray();
                contents.put(content);

                JSONObject body = new JSONObject();
                body.put("contents", contents);

                String endpoint = "https://googleapis.com" + apiKey;
                URL url = new URL(endpoint);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setDoOutput(true);

                OutputStream os = conn.getOutputStream();
                os.write(body.toString().getBytes("UTF-8"));
                os.close();

                BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                br.close();

                JSONObject response = new JSONObject(sb.toString());
                String reply = response.getJSONArray("candidates")
                        .getJSONObject(0)
                        .getJSONObject("content")
                        .getJSONArray("parts")
                        .getJSONObject(0)
                        .getString("text")
                        .replace("*", "").trim();

                h.post(() -> say(reply));
            } catch (Exception e) {
                h.post(() -> say("साहिल दिमाग से संपर्क टूट गया है, इंटरनेट या एपीआई की जांच करें। क्या दोबारा कोशिश करूँ?"));
            }
        }).start();
    }
    private boolean isInternetAvailable() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkInfo net = cm.getActiveNetworkInfo();
        return net != null && net.isConnected();
    }

    private void toggleTorch(boolean on) {
        try {
            CameraManager cm = (CameraManager) getSystemService(CAMERA_SERVICE);
            String id = cm.getCameraIdList()[0];
            cm.setTorchMode(id, on);
        } catch (Exception ignored) {}
    }

    private void mediaKey(int code) {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }

    private boolean openApp(String name) {
        PackageManager pm = getPackageManager();
        for (ResolveInfo info : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            if (info.loadLabel(pm).toString().toLowerCase().contains(name.toLowerCase())) {
                Intent i = pm.getLaunchIntentForPackage(info.activityInfo.packageName);
                if (i != null) {
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                    return true;
                }
            }
        }
        return false;
    }

    private void toast(String m) { Toast.makeText(getApplicationContext(), m, Toast.LENGTH_SHORT).show(); }

    private void say(String m) {
        isSpeaking = true;
        toast(m);
        Bundle params = new Bundle();
        tts.speak(m, TextToSpeech.QUEUE_FLUSH, params, "YONUID");
        h.removeCallbacksAndMessages(null);
        h.postDelayed(() -> {
            isSpeaking = false;
            listen();
        }, 4500);
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
