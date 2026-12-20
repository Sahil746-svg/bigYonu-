package com.bigyonu.agent;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.net.*;
import android.os.*;
import android.provider.Settings;
import android.speech.*;
import android.speech.tts.*;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;
import org.json.*;
import java.io.*;
import java.net.*;
import java.util.*;

public class YonuService extends Service {
    private SpeechRecognizer sr;
    private TextToSpeech tts;
    private Handler h = new Handler(Looper.getMainLooper());
    private boolean isSpeaking = false;
    private SharedPreferences memoryPrefs;
    private BroadcastReceiver batteryReceiver;
    private boolean lowBatteryWarned = false;

    @Override
    public void onCreate() {
        super.onCreate();
        memoryPrefs = getSharedPreferences("YonuLongTermMemory", MODE_PRIVATE);

        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("y", "Big Yonu JARVIS", NotificationManager.IMPORTANCE_LOW));
            startForeground(1, new Notification.Builder(this, "y")
                .setContentTitle("Big Yonu Mastermind Active")
                .setContentText("Hukam karein Jani, main sun raha hoon")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now).build());
        }

        // PURANI BAAT: Bina Bataye Khatre Se Alert (Battery Low Warning)
        batteryReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                boolean isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING;
                if (level > 0 && level <= 15 && !isCharging && !lowBatteryWarned) {
                    lowBatteryWarned = true;
                    say("Khabardar Jani! Battery sirf " + level + " feesad reh gayi hai, foran charger lagao.");
                } else if (level > 20) {
                    lowBatteryWarned = false;
                }
            }
        };
        registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        // Original JARVIS Deep Voice + Pure Pakistani Urdu
        tts = new TextToSpeech(this, s -> {
            if (s == TextToSpeech.SUCCESS) {
                int res = tts.setLanguage(new Locale("ur", "PK"));
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(new Locale("hi", "IN"));
                }
                tts.setPitch(0.80f);      // Original JARVIS jaisi bhaari aur sanjeeda awaaz
                tts.setSpeechRate(0.95f); // Saaf aur ustaadana raftaar
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) { isSpeaking = true; }
                    @Override public void onDone(String id) {
                        isSpeaking = false;
                        h.removeCallbacksAndMessages(null);
                        h.postDelayed(() -> listen(), 800);
                    }
                    @Override public void onError(String id) {
                        isSpeaking = false;
                        h.removeCallbacksAndMessages(null);
                        h.postDelayed(() -> listen(), 800);
                    }
                });
                say("Assalam o Alaikum Jani. Yonu Mastermind hazir hai. Batao aaj kya seekhna ya karna hai?");
            }
        });

        setupSpeechRecognizer();
    }

    private void setupSpeechRecognizer() {
        if (sr != null) {
            try { sr.destroy(); } catch (Exception ignored) {}
        }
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
                    h.postDelayed(() -> listen(), 1200);
                }
            }

            @Override
            public void onResults(Bundle r) {
                ArrayList<String> m = r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (m != null && !m.isEmpty()) {
                    String txt = m.get(0).toLowerCase().trim();
                    if (txt.length() < 2) {
                        say("Jani aapki baat saaf samajh nahi aayi, zara dobara wazahat se bolein?");
                        return;
                    }
                    toast("Suna: " + txt);
                    String clean = removeWakeWord(txt);
                    if (!clean.isEmpty()) {
                        handleCommand(clean);
                    } else {
                        say("Ji Jani, poori tawajjo aap par hai, apna hukam batayein.");
                    }
                } else {
                    h.postDelayed(() -> listen(), 800);
                }
            }
        });
    }

    private String removeWakeWord(String t) {
        return t.replace("big yonu", "").replace("yonu", "").replace("you know", "")
                .replace("younus", "").replace("jarvis", "").trim();
    }

    private void listen() {
        if (isSpeaking) return;
        try {
            sr.cancel();
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ur-PK");
            i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L);
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
            sr.startListening(i);
        } catch (Exception e) {
            h.postDelayed(this::listen, 1500);
        }
    }
    private void handleCommand(String g) {
        // 1. TORCH / FLASHLIGHT
        if (g.contains("torch") || g.contains("light") || g.contains("flash")) {
            boolean turnOn = !(g.contains("off") || g.contains("band") || g.contains("bujha"));
            toggleTorch(turnOn);
            say(turnOn ? "Torch roshan kar di hai Jani." : "Torch band kar di hai.");
            return;
        }

        // 2. VOLUME CONTROL
        if (g.contains("volume") || g.contains("awaaz") || g.contains("awaz")) {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (g.contains("up") || g.contains("barha") || g.contains("zyada") || g.contains("tez")) {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI);
                say("Awaaz buland kar di hai.");
            } else {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
                say("Awaaz kam kar di hai.");
            }
            return;
        }

        // 3. WIFI / HOTSPOT / BLUETOOTH
        if (g.contains("wifi") || g.contains("wi-fi")) {
            Intent i = new Intent(Settings.ACTION_WIFI_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            say("Wi-Fi settings khol di hain.");
            return;
        }

        if (g.contains("hotspot")) {
            Intent i = new Intent(Settings.ACTION_WIRELESS_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            say("Hotspot settings khol di hain.");
            return;
        }

        if (g.contains("bluetooth")) {
            Intent i = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            say("Bluetooth settings khol di hain.");
            return;
        }

        // 4. MEDIA PLAY / PAUSE
        if (g.equals("play") || g.contains("gaana chalao") || g.contains("band karo")) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
            say("Media command chala di hai.");
            return;
        }

        // 5. LIVE DEKHNA (Screen par kya likha hai parh kar batana)
        if (g.contains("screen par kya hai") || g.contains("live dekho") || g.contains("screen dekho") || g.contains("parh kar batao")) {
            String screenText = readCurrentScreenText();
            if (screenText.isEmpty()) {
                say("Jani screen khali hai ya Accessibility ijazat band hai.");
            } else {
                askGemini("Mere mobile ki screen par abhi yeh likha aa raha hai, isay dekh kar samjhao: " + screenText);
            }
            return;
        }

        // 6. SCROLL, CLICK, TYPE
        if (g.contains("scroll") || g.contains("neeche") || g.contains("upar")) {
            if (YonuAcc.instance != null) {
                YonuAcc.instance.scroll();
                say("Screen aage barha di hai.");
            } else {
                say("Jani pehle Accessibility settings mein Yonu ko on karein.");
            }
            return;
        }

        if (g.startsWith("click") || g.startsWith("dabao") || g.contains("par click")) {
            String target = g.replace("click", "").replace("dabao", "").replace("par", "").trim();
            if (YonuAcc.instance != null && YonuAcc.instance.click(target)) {
                say(target + " par click kar diya hai.");
            } else {
                say("Screen par " + target + " nazar nahi aa raha, kya aap sahi naam batayenge?");
            }
            return;
        }

        if (g.startsWith("type") || g.startsWith("likho")) {
            String text = g.replace("type", "").replace("likho", "").trim();
            if (YonuAcc.instance != null && YonuAcc.instance.type(text)) {
                say("Likh diya hai Jani.");
            } else {
                say("Likhne ke liye koi box khula nahi hai.");
            }
            return;
        }        // 7. HOME SCREEN
        if (g.contains("home")) {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            home.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(home);
            say("Home screen par wapas aa gaye hain.");
            return;
        }

        // 8. MACRODROID BRIDGE
        if (g.startsWith("macro") || g.contains("agent chalao")) {
            String macroName = g.replace("macro", "").replace("agent chalao", "").replace("chalao", "").trim();
            Intent macroIntent = new Intent("com.bigyonu.RUN_MACRO");
            macroIntent.putExtra("macro_name", macroName);
            sendBroadcast(macroIntent);
            say(macroName + " ka signal MacroDroid ko bhej diya hai.");
            return;
        }

        // 9. LONG-TERM MEMORY (Yaad rakhna aur bhoolna)
        if (g.startsWith("yaad rakh") || g.startsWith("save karo")) {
            String fact = g.replace("yaad rakhna", "").replace("yaad rakho", "").replace("save karo", "").trim();
            String oldMem = memoryPrefs.getString("notes", "");
            memoryPrefs.edit().putString("notes", oldMem + " | " + fact).apply();
            say("Yeh baat maine apne dimagh mein hamesha ke liye mehfooz kar li hai.");
            return;
        }

        // 10. OPEN ANY APP
        if (g.startsWith("open") || g.contains("kholo") || g.endsWith("chalao")) {
            String appName = g.replace("open", "").replace("kholo", "").replace("chalao", "").replace("app", "").trim();
            if (!appName.isEmpty() && openApp(appName)) {
                say(appName + " khol raha hoon Jani.");
                return;
            }
        }

        // 11. COMPUTER MASTERMIND (Har aam baat, samajh aur tahkeek ke liye)
        askGemini(g);
    }
    private void askGemini(String userQuery) {
        String apiKey = getSharedPreferences("yonu", MODE_PRIVATE).getString("key", "").trim();
        if (apiKey.isEmpty()) {
            say("Jani pehle app khol kar apni Gemini API key save karein, tabhi mera online dimagh kaam karega.");
            return;
        }

        if (!isInternetAvailable()) {
            say("Jani abhi Wi-Fi aur Hotspot dono band hain, main offline hoon. Offline mein aap mujhse torch, apps, volume, settings ya click karwa sakte hain.");
            return;
        }

        new Thread(() -> {
            try {
                String savedMemory = memoryPrefs.getString("notes", "Abhi koi khas note save nahi hai.");
                String systemInstruction =
                    "Tumhara naam Yonu (J.A.R.V.I.S.) hai. Tum ek computer mastermind aur Jani ke sabse qabil, samajhdar dost ho. " +
                    "Tumhara andaz ek sanjeeda, ba-waqar ustaad (teacher) aur commander jaisa hai. " +
                    "Rules: " +
                    "1) Apna jawab hamesha aam bol-chaal wali saaf Pakistani Urdu (Urdu script) mein do taake voice bilkul Pakistani lehje mein bole. " +
                    "2) Tumhein sahi aur ghalat ka poora farq maloom hai—agar Jani koi ghalat ya nuqsan-deh baat kare toh ustaad ki tarah pyar aur daleel se samjhao ke sahi rasta kya hai. " +
                    "3) Agar Jani ka sawal adhoora ho ya samajh na aaye, toh andaza lagane ke bajaye unse wazahat ke liye sawal poochho. " +
                    "4) Har jawab 2 se 3 mukhtasar, asar-daar jumlon mein do. " +
                    "5) Purani yaad-dasht: " + savedMemory;

                JSONObject textPart = new JSONObject();
                textPart.put("text", systemInstruction + "\n\nJani ki baat: " + userQuery);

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
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(15000);
                conn.setDoOutput(true);

                OutputStream os = conn.getOutputStream();
                os.write(body.toString().getBytes("UTF-8"));
                os.close();

                int code = conn.getResponseCode();
                if (code != 200) {
                    h.post(() -> say("Jani API key mein koi masla hai, code " + code + " aa raha hai. Zara key check karein."));
                    return;
                }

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
                h.post(() -> say("Jani internet ki raftar kamzor hai ya dimagh se rabta toot gaya hai, dobara bolein."));
            }
        }).start();
    }

    private String readCurrentScreenText() {
        try {
            if (YonuAcc.instance == null) return "";
            AccessibilityNodeInfo root = YonuAcc.instance.getRootInActiveWindow();
            if (root == null) return "";
            StringBuilder sb = new StringBuilder();
            collectText(root, sb);
            return sb.toString().trim();
        } catch (Exception e) {
            return "";
        }
    }

    private void collectText(AccessibilityNodeInfo node, StringBuilder sb) {
        if (node == null) return;
        if (node.getText() != null) sb.append(node.getText()).append(" ");
        for (int i = 0; i < node.getChildCount(); i++) {
            collectText(node.getChild(i), sb);
        }
    }

    private boolean isInternetAvailable() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        Network net = cm.getActiveNetwork();
        if (net == null) return false;
        NetworkCapabilities caps = cm.getNetworkCapabilities(net);
        return caps != null && (
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        );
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
        if (sr != null) {
            try { sr.cancel(); } catch (Exception ignored) {}
        }
        Bundle params = new Bundle();
        tts.speak(m, TextToSpeech.QUEUE_FLUSH, params, "YONUID");
    }

    @Override
    public void onDestroy() {
        if (batteryReceiver != null) unregisterReceiver(batteryReceiver);
        if (sr != null) sr.destroy();
        if (tts != null) tts.shutdown();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}

