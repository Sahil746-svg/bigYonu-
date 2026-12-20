package com.bigyonu.agent;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.net.*;
import android.os.*;
import android.provider.Settings;
import android.speech.*;
import android.speech.tts.*;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.net.*;
import java.util.*;

public class YonuService extends Service {
    private SpeechRecognizer sr;
    private TextToSpeech tts;
    private Handler h = new Handler(Looper.getMainLooper());
    private Handler watchdogHandler = new Handler(Looper.getMainLooper());
    private boolean isSpeaking = false;
    private boolean isListening = false;
    private boolean manualSleep = false;
    private long lastInteractionTime = 0;
    private SharedPreferences memoryPrefs;
    private BroadcastReceiver batteryReceiver;
    private boolean lowBatteryWarned = false;

    private WindowManager wm;
    private TextView floatingMic;
    private GradientDrawable micBg;

    @Override
    public void onCreate() {
        super.onCreate();
        memoryPrefs = getSharedPreferences("YonuLongTermMemory", MODE_PRIVATE);

        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("y", "Big Yonu JARVIS", NotificationManager.IMPORTANCE_LOW));
            Notification notif = new Notification.Builder(this, "y")
                .setContentTitle("Big Yonu Active")
                .setContentText("Ji Sahil, Yonu haazir hai")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now).build();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(1, notif);
            }
        }

        createFloatingMic();

        batteryReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                boolean isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING;
                if (level > 0 && level <= 15 && !isCharging && !lowBatteryWarned) {
                    lowBatteryWarned = true;
                    say("Khabardar Sahil! Battery sirf " + level + " feesad reh gayi hai, foran charger lagao.");
                } else if (level > 20) {
                    lowBatteryWarned = false;
                }
            }
        };
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED), Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        }

        watchdogHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
                boolean mediaPlaying = (am != null && am.isMusicActive());
                if (mediaPlaying || manualSleep) {
                    if (isListening && sr != null) {
                        try { sr.cancel(); } catch (Exception ignored) {}
                        isListening = false;
                    }
                    updateMicColor(Color.DKGRAY, "💤");
                } else if (!isSpeaking && !isListening) {
                    listen();
                }
                watchdogHandler.postDelayed(this, 3000);
            }
        }, 3000);        tts = new TextToSpeech(this, s -> {
            if (s == TextToSpeech.SUCCESS) {
                int res = tts.setLanguage(new Locale("ur", "PK"));
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(new Locale("hi", "IN"));
                }
                tts.setPitch(0.80f);
                tts.setSpeechRate(0.95f);
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) {
                        isSpeaking = true;
                        updateMicColor(Color.parseColor("#1E88E5"), "🔊");
                    }
                    @Override public void onDone(String id) {
                        isSpeaking = false;
                        lastInteractionTime = System.currentTimeMillis();
                        h.removeCallbacksAndMessages(null);
                        h.postDelayed(() -> listen(), 600);
                    }
                    @Override public void onError(String id) {
                        isSpeaking = false;
                        h.removeCallbacksAndMessages(null);
                        h.postDelayed(() -> listen(), 600);
                    }
                });
                setupSpeechRecognizer();
                lastInteractionTime = System.currentTimeMillis();
                say("Ji Sahil, Yonu haazir hai.");
            }
        });
    }

    private void createFloatingMic() {
        try {
            if (!Settings.canDrawOverlays(this)) return;
            wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            floatingMic = new TextView(this);
            floatingMic.setText("🎙️");
            floatingMic.setTextSize(22f);
            floatingMic.setGravity(Gravity.CENTER);
            floatingMic.setTextColor(Color.WHITE);

            micBg = new GradientDrawable();
            micBg.setShape(GradientDrawable.OVAL);
            micBg.setColor(Color.DKGRAY);
            micBg.setStroke(4, Color.WHITE);
            floatingMic.setBackground(micBg);

            int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                130, 130, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.TOP | Gravity.END;
            params.x = 30;
            params.y = 180;

            floatingMic.setOnClickListener(v -> {
                manualSleep = false;
                lastInteractionTime = System.currentTimeMillis();
                if (isSpeaking && tts != null) {
                    tts.stop();
                    isSpeaking = false;
                }
                listen();
            });

            wm.addView(floatingMic, params);
        } catch (Exception ignored) {}
    }

    private void updateMicColor(int color, String icon) {
        h.post(() -> {
            if (floatingMic != null && micBg != null) {
                micBg.setColor(color);
                floatingMic.setText(icon);
            }
        });
    }

    private void setupSpeechRecognizer() {
        try {
            if (sr != null) {
                try { sr.destroy(); } catch (Exception ignored) {}
                sr = null;
            }
            sr = SpeechRecognizer.createSpeechRecognizer(this);
            sr.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle b) {
                    isListening = true;
                    updateMicColor(Color.parseColor("#00C853"), "🎙️");
                }
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float v) {}
                @Override public void onBufferReceived(byte[] b) {}
                @Override public void onEndOfSpeech() {
                    isListening = false;
                    updateMicColor(Color.parseColor("#FFA000"), "⏳");
                }
                @Override public void onPartialResults(Bundle b) {}
                @Override public void onEvent(int i, Bundle b) {}

                @Override public void onError(int e) {
                    isListening = false;
                    updateMicColor(Color.DKGRAY, "🎙️");
                    AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
                    boolean mediaPlaying = (am != null && am.isMusicActive());
                    if (!isSpeaking && !mediaPlaying && !manualSleep) {
                        h.removeCallbacksAndMessages(null);
                        h.postDelayed(() -> listen(), 1200);
                    }
                }

                @Override
                public void onResults(Bundle r) {
                    isListening = false;
                    ArrayList<String> m = r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (m != null && !m.isEmpty()) {
                        String txt = m.get(0).toLowerCase().trim();
                        boolean hasWake = hasWakeWord(txt);
                        boolean inConversation = (System.currentTimeMillis() - lastInteractionTime) < 25000;

                        if (!hasWake && !inConversation) {
                            h.postDelayed(() -> listen(), 800);
                            return;
                        }

                        lastInteractionTime = System.currentTimeMillis();
                        String clean = removeWakeWord(txt);
                        if (clean.isEmpty()) {
                            say("Ji Sahil, Yonu haazir hai.");
                        } else {
                            toast("Suna: " + clean);
                            handleCommand(clean);
                        }
                    } else {
                        h.postDelayed(() -> listen(), 800);
                    }
                }
            });
        } catch (Exception ignored) { isListening = false; }
    }

    private boolean hasWakeWord(String t) {
        return t.contains("yonu") || t.contains("you know") || t.contains("younus") || t.contains("jarvis") || t.contains("یونو");
    }

    private String removeWakeWord(String t) {
        return t.replace("big yonu", "").replace("yonu", "").replace("you know", "")
                .replace("younus", "").replace("jarvis", "").replace("یونو", "").trim();
    }

    private void listen() {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        boolean mediaPlaying = (am != null && am.isMusicActive());
        if (isSpeaking || mediaPlaying || manualSleep) return;

        h.post(() -> {
            try {
                if (sr == null) setupSpeechRecognizer();
                Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ur-PK");
                i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
                sr.startListening(i);
                isListening = true;
            } catch (Exception e) {
                isListening = false;
                setupSpeechRecognizer();
                h.postDelayed(this::listen, 1500);
            }
        });
    }
    private void handleCommand(String g) {
        if (g.contains("so jao") || g.contains("khamosh ho jao") || g.contains("chup ho jao")) {
            manualSleep = true;
            updateMicColor(Color.DKGRAY, "💤");
            say("Theek hai Sahil, main khamosh ho raha hoon.");
            return;
        }

        if (g.contains("back") || g.contains("peeche") || g.contains("wapas")) {
            if (YonuAcc.instance != null) {
                YonuAcc.instance.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);
                say("Back kar diya hai.");
            } else {
                say("Sahil pehle Accessibility settings mein Yonu ko on karein.");
            }
            return;
        }

        if (g.contains("torch") || g.contains("light") || g.contains("flash")) {
            boolean turnOn = !(g.contains("off") || g.contains("band") || g.contains("bujha"));
            toggleTorch(turnOn);
            say(turnOn ? "Torch roshan kar di hai Sahil." : "Torch band kar di hai.");
            return;
        }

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

        if (g.equals("play") || g.contains("gaana chalao") || g.contains("band karo")) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
            say("Media command chala di hai.");
            return;
        }

        if (g.contains("screen par kya hai") || g.contains("live dekho") || g.contains("screen dekho") || g.contains("parh kar batao")) {
            String screenText = readCurrentScreenText();
            if (screenText.isEmpty()) {
                say("Sahil screen khali hai ya Accessibility ijazat band hai.");
            } else {
                askGemini("Mere mobile ki screen par abhi yeh likha aa raha hai, isay dekh kar samjhao: " + screenText);
            }
            return;
        }

        if (g.contains("scroll") || g.contains("neeche") || g.contains("upar")) {
            if (YonuAcc.instance != null) {
                YonuAcc.instance.scroll();
                say("Screen aage barha di hai.");
            } else {
                say("Sahil pehle Accessibility settings mein Yonu ko on karein.");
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
                say("Likh diya hai Sahil.");
            } else {
                say("Likhne ke liye koi box khula nahi hai.");
            }
            return;
        }
        if (g.contains("home")) {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            home.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(home);
            say("Home screen par wapas aa gaye hain.");
            return;
        }

        if (g.startsWith("macro") || g.contains("agent chalao")) {
            String macroName = g.replace("macro", "").replace("agent chalao", "").replace("chalao", "").trim();
            Intent macroIntent = new Intent("com.bigyonu.RUN_MACRO");
            macroIntent.putExtra("macro_name", macroName);
            sendBroadcast(macroIntent);
            say(macroName + " ka signal MacroDroid ko bhej diya hai.");
            return;
        }

        if (g.startsWith("yaad rakh") || g.startsWith("save karo")) {
            String fact = g.replace("yaad rakhna", "").replace("yaad rakho", "").replace("save karo", "").trim();
            String oldMem = memoryPrefs.getString("notes", "");
            memoryPrefs.edit().putString("notes", oldMem + " | " + fact).apply();
            say("Yeh baat maine apne dimagh mein hamesha ke liye mehfooz kar li hai.");
            return;
        }

        if (g.startsWith("open") || g.contains("kholo") || g.endsWith("chalao")) {
            String appName = g.replace("open", "").replace("kholo", "").replace("chalao", "").replace("app", "").trim();
            if (!appName.isEmpty() && openApp(appName)) {
                say(appName + " khol raha hoon Sahil.");
                return;
            }
        }

        askGemini(g);
    }
    private void askGemini(String userQuery) {
        String apiKey = getSharedPreferences("yonu", MODE_PRIVATE).getString("key", "").trim();
        if (apiKey.isEmpty()) {
            say("Sahil pehle app khol kar apni Gemini API key save karein, tabhi mera online dimagh kaam karega.");
            return;
        }

        if (!isInternetAvailable()) {
            say("Sahil abhi Wi-Fi aur Hotspot dono band hain, main offline hoon. Offline mein aap mujhse torch, apps, volume, settings ya click karwa sakte hain.");
            return;
        }

        new Thread(() -> {
            try {
                String savedMemory = memoryPrefs.getString("notes", "Abhi koi khas note save nahi hai.");
                String systemInstruction =
                    "Tumhara naam Yonu hai aur tum Sahil (Jani) ke sabse qabil aur samajhdar dost ho. " +
                    "Sakht Rules: " +
                    "1) Kabhi bhi Assalam o Alaikum, Salam, ya Mastermind mat bolna. Hamesha khud ko sirf Yonu bolna aur seedhi baat shuru karna. " +
                    "2) Apna jawab hamesha aam bol-chaal wali saaf Pakistani Urdu (Urdu script) mein do taake voice bilkul Pakistani lehje mein bole. " +
                    "3) Tumhara andaz ek sanjeeda, ba-waqar ustaad (teacher) aur commander jaisa hai. Tumhein sahi aur ghalat ka poora farq maloom hai—agar Sahil koi ghalat ya nuqsan-deh baat kare toh ustaad ki tarah pyar aur daleel se samjhao ke sahi rasta kya hai. " +
                    "4) Agar Sahil ka sawal adhoora ho ya samajh na aaye, toh andaza lagane ke bajaye unse wazahat ke liye sawal poochho. " +
                    "5) Har jawab 2 se 3 mukhtasar, asar-daar jumlon mein do. " +
                    "6) Purani yaad-dasht: " + savedMemory;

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

                String endpoint = "https://generativelanguage." + "googleapis.com" + "/v1beta/models/gemini-2.5-flash:generateContent?key=" + apiKey;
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
                    h.post(() -> say("Sahil API key mein koi masla hai, code " + code + " aa raha hai. Zara key check karein."));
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
                h.post(() -> say("Sahil internet ki raftar kamzor hai ya dimagh se rabta toot gaya hai, dobara bolein."));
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
            String[] ids = cm.getCameraIdList();
            if (ids.length > 0) cm.setTorchMode(ids[0], on);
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
        isListening = false;
        toast(m);
        h.removeCallbacksAndMessages(null);
        try {
            if (sr != null) {
                sr.cancel();
            }
        } catch (Exception ignored) {}

        Bundle params = new Bundle();
        tts.speak(m, TextToSpeech.QUEUE_FLUSH, params, "YONUID");

        h.postDelayed(() -> {
            if (isSpeaking) {
                isSpeaking = false;
                listen();
            }
        }, 4000);
    }

    @Override
    public void onDestroy() {
        watchdogHandler.removeCallbacksAndMessages(null);
        if (batteryReceiver != null) unregisterReceiver(batteryReceiver);
        if (wm != null && floatingMic != null) {
            try { wm.removeView(floatingMic); } catch (Exception ignored) {}
        }
        if (sr != null) sr.destroy();
        if (tts != null) tts.shutdown();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}

