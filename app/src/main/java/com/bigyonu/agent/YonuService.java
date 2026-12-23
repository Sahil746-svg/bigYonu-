package com.bigyonu.agent;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileWriter;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;

public class YonuService extends Service {

    private WindowManager wm;
    private TextView floatingMic;
    private GradientDrawable micBg;
    private SpeechRecognizer sr;
    private TextToSpeech tts;
    private AudioManager audioManager;
    private PowerManager.WakeLock wakeLock;
    private Handler h = new Handler(Looper.getMainLooper());
    private SharedPreferences sp;
    private WebView skillEngine;

    private boolean isOn = false;
    private boolean isSpeaking = false;
    private boolean isListening = false;

    private float initialX, initialY, initialTouchX, initialTouchY;
    private String recentChat = "";

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }
    @Override
    public void onCreate() {
        super.onCreate();
        startSafeForeground();
        acquireSafeWakeLock();
        sp = getSharedPreferences("YonuPrefs", MODE_PRIVATE);
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);

        skillEngine = new WebView(this);
        skillEngine.getSettings().setJavaScriptEnabled(true);

        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                int res = tts.setLanguage(new Locale("ur", "IN"));
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(new Locale("ur", "PK"));
                }
                tts.setPitch(1.0f);
                tts.setSpeechRate(1.05f);

                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override
                    public void onStart(String utteranceId) {
                        isSpeaking = true;
                        h.post(() -> stopListening());
                    }
                    @Override
                    public void onDone(String utteranceId) {
                        isSpeaking = false;
                        if (isOn) h.postDelayed(() -> startListening(), 1500);
                    }
                    @Override
                    public void onError(String utteranceId) {
                        isSpeaking = false;
                        if (isOn) h.postDelayed(() -> startListening(), 1500);
                    }
                });
            }
        });

        setupFloatingMic();
        setupSpeechRecognizer();
    }

    private void muteBeep(boolean mute) {
        try {
            if (audioManager != null) {
                int action = mute ? AudioManager.ADJUST_MUTE : AudioManager.ADJUST_UNMUTE;
                audioManager.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, action, 0);
                audioManager.adjustStreamVolume(AudioManager.STREAM_SYSTEM, action, 0);
                audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, action, 0);
            }
        } catch (Exception ignored) {}
    }

    private void acquireSafeWakeLock() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BigYonu::MicLock");
                wakeLock.acquire();
            }
        } catch (Exception ignored) {}
    }

    private void startSafeForeground() {
        try {
            String channelId = "yonu_channel";
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel channel = new NotificationChannel(
                        channelId, "Big Yonu", NotificationManager.IMPORTANCE_LOW);
                NotificationManager manager = getSystemService(NotificationManager.class);
                if (manager != null) manager.createNotificationChannel(channel);
            }
            Notification.Builder builder = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                    ? new Notification.Builder(this, channelId)
                    : new Notification.Builder(this);

            Notification notification = builder
                    .setContentTitle("Big Yonu Mastermind")
                    .setContentText("Sardar ka Mastermind partner tayyar hai")
                    .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                    .build();

            startForeground(1, notification);
        } catch (Exception ignored) {}
    }
    private void setupFloatingMic() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        floatingMic = new TextView(this);
        floatingMic.setText("🎙️");
        floatingMic.setTextSize(24);
        floatingMic.setGravity(Gravity.CENTER);
        floatingMic.setPadding(30, 30, 30, 30);

        micBg = new GradientDrawable();
        micBg.setShape(GradientDrawable.OVAL);
        micBg.setColor(Color.parseColor("#B71C1C"));
        floatingMic.setBackground(micBg);

        int layoutFlag = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                layoutFlag,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);

        params.gravity = Gravity.TOP | Gravity.START;
        params.x = 100;
        params.y = 300;

        floatingMic.setOnTouchListener((v, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    initialX = params.x;
                    initialY = params.y;
                    initialTouchX = event.getRawX();
                    initialTouchY = event.getRawY();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    params.x = (int) (initialX + (event.getRawX() - initialTouchX));
                    params.y = (int) (initialY + (event.getRawY() - initialTouchY));
                    wm.updateViewLayout(floatingMic, params);
                    return true;
                case MotionEvent.ACTION_UP:
                    if (Math.abs(event.getRawX() - initialTouchX) < 10 && Math.abs(event.getRawY() - initialTouchY) < 10) {
                        togglePower();
                    }
                    return true;
            }
            return false;
        });

        try {
            wm.addView(floatingMic, params);
        } catch (Exception ignored) {}
    }

    private void togglePower() {
        isOn = !isOn;
        if (isOn) {
            muteBeep(false);
            updateMicUI(Color.parseColor("#00C853"), "🎙️");
            say("جی سردار، یونُو حاضر ہے");
        } else {
            if (tts != null) tts.stop();
            isSpeaking = false;
            stopListening();
            muteBeep(false);
            updateMicUI(Color.parseColor("#B71C1C"), "🎙️");
        }
    }

    private void updateMicUI(int color, String icon) {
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
            }
            sr = SpeechRecognizer.createSpeechRecognizer(this);
            sr.setRecognitionListener(new RecognitionListener() {
                @Override
                public void onReadyForSpeech(Bundle b) {
                    isListening = true;
                    updateMicUI(Color.parseColor("#00C853"), "🎙️");
                }
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float v) {}
                @Override public void onBufferReceived(byte[] b) {}
                @Override
                public void onEndOfSpeech() {
                    isListening = false;
                    updateMicUI(Color.parseColor("#FFA000"), "⏳");
                }
                @Override public void onPartialResults(Bundle b) {}
                @Override public void onEvent(int i, Bundle b) {}

                @Override
                public void onError(int e) {
                    isListening = false;
                    muteBeep(false);
                    if (!isOn) {
                        updateMicUI(Color.parseColor("#B71C1C"), "🎙️");
                        return;
                    }
                    if (e == SpeechRecognizer.ERROR_CLIENT || e == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                        setupSpeechRecognizer();
                    }
                    if (!isSpeaking) {
                        h.postDelayed(() -> startListening(), 1500);
                    }
                }

                @Override
                public void onResults(Bundle r) {
                    isListening = false;
                    muteBeep(false);
                    if (isSpeaking) return;
                    ArrayList<String> m = r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (m != null && !m.isEmpty()) {
                        String userSaid = m.get(0).trim();
                        if (userSaid.length() > 1) {
                            processSpeech(userSaid);
                            return;
                        }
                    }
                    if (isOn && !isSpeaking) {
                        h.postDelayed(() -> startListening(), 1200);
                    }
                }
            });
        } catch (Exception ignored) {}
    }

    private void startListening() {
        if (!isOn || isSpeaking || isListening) return;
        h.post(() -> {
            try {
                muteBeep(true);
                if (sr == null) setupSpeechRecognizer();
                Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ur-PK");
                sr.startListening(i);
                isListening = true;
                h.postDelayed(() -> muteBeep(false), 600);
            } catch (Exception e) {
                isListening = false;
                muteBeep(false);
                h.postDelayed(this::startListening, 1500);
            }
        });
    }

    private void stopListening() {
        if (sr != null && isListening) {
            try { sr.cancel(); } catch (Exception ignored) {}
        }
        isListening = false;
    }
    private String findSavedApiKey() {
        String[] prefNames = {"YonuPrefs", "Yonu", "BigYonu", "yonu", "prefs", getPackageName() + "_preferences"};
        for (String name : prefNames) {
            try {
                SharedPreferences p = getSharedPreferences(name, MODE_PRIVATE);
                Map<String, ?> all = p.getAll();
                if (all != null) {
                    for (Map.Entry<String, ?> entry : all.entrySet()) {
                        if (entry.getValue() instanceof String) {
                            String val = ((String) entry.getValue()).trim();
                            if (val.startsWith("AQ.") || val.startsWith("AIza")) {
                                return val;
                            }
                        }
                    }
                }
            } catch (Exception ignored) {}
        }
        return "";
    }

    private File getSkillsDir() {
        File dir = new File(getFilesDir(), "yonu_skills");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private String getSavedSkillsList() {
        File[] files = getSkillsDir().listFiles();
        if (files == null || files.length == 0) return "کوئی نئی اسکل محفوظ نہیں";
        StringBuilder sb = new StringBuilder();
        for (File f : files) {
            sb.append(f.getName().replace(".js", "")).append(", ");
        }
        return sb.toString();
    }

    private void processSpeech(String text) {
        String lower = text.toLowerCase();

        if (lower.contains("list skill") || lower.contains("kitni skill") || lower.contains("کون سی اسکل")) {
            say("سردار، آپ کے فولڈر میں یہ اسکلز موجود ہیں: " + getSavedSkillsList());
            return;
        }

        if ((lower.contains("yonu") || lower.contains("yunu") || text.contains("یونُو") || text.contains("یونو"))
                && (lower.contains("feature add") || lower.contains("skill add") || lower.contains("اپنے اندر") || lower.contains("نیا فیچر"))) {
            say("ٹھیک ہے سردار، میں ابھی جیمنائی سے اس فیچر کا کوڈ لکھوا کر اپنے فولڈر میں محفوظ کرتا ہوں");
            createNewSkill(text);
            return;
        }

        String memory = sp.getString("long_memory", "");
        if (lower.contains("yaad rakh") || lower.contains("save") || text.contains("یاد رکھ")) {
            memory = memory + " | " + text;
            if (memory.length() > 1500) memory = memory.substring(memory.length() - 1500);
            sp.edit().putString("long_memory", memory).apply();
        }

        String screenInfo = "";
        if (lower.contains("screen") || lower.contains("parh") || lower.contains("padho") || lower.contains("dekho") || text.contains("اسکرین")) {
            if (YonuAcc.instance != null) {
                String s = YonuAcc.instance.readScreen();
                if (!s.isEmpty()) {
                    screenInfo = "\n[سامنے والی اسکرین کا متن: " + s + "]";
                } else {
                    screenInfo = "\n[اسکرین پر کوئی متن نظر نہیں آ رہا]";
                }
            } else {
                say("سردار، اسکرین پڑھنے کے لیے پہلے ایپ سے Accessibility آن کریں۔");
                return;
            }
        }

        askGeminiMastermind(text, screenInfo, memory);
    }

    private void createNewSkill(String userRequest) {
        String apiKey = findSavedApiKey();
        if (apiKey.isEmpty()) {
            say("سردار، پہلے ایپ میں جیمنائی کی محفوظ کریں۔");
            return;
        }

        new Thread(() -> {
            try {
                String codePrompt = "User wants to add this feature to BigYonu: '" + userRequest + "'. " +
                        "Write a clean, standalone JavaScript function named runSkill(input) that performs this logic and returns a short Urdu string response. " +
                        "Output ONLY raw JavaScript code without markdown backticks or explanation.";

                String jsCode = callGeminiRaw(apiKey, codePrompt);
                jsCode = jsCode.replace("```javascript", "").replace("```js", "").replace("```", "").trim();

                String fileName = "skill_" + (System.currentTimeMillis() % 10000) + ".js";
                File skillFile = new File(getSkillsDir(), fileName);
                FileWriter writer = new FileWriter(skillFile);
                writer.write(jsCode);
                writer.close();

                String finalCode = jsCode;
                h.post(() -> {
                    skillEngine.evaluateJavascript(finalCode, null);
                    say("سردار، نیا فیچر بن گیا ہے اور " + fileName + " کے نام سے فولڈر میں محفوظ کر کے اپ ڈیٹ کر دیا ہے۔ اب آپ اسے استعمال کر سکتے ہیں۔");
                });
            } catch (Exception e) {
                h.post(() -> say("سردار، نیا فیچر بناتے وقت ایرر آیا: " + e.getMessage()));
            }
        }).start();
    }

    private void askGeminiMastermind(String prompt, String screenInfo, String memory) {
        String apiKey = findSavedApiKey();
        if (apiKey.isEmpty()) {
            say("سردار، پہلے ایپ میں جیمنائی کی محفوظ کریں۔");
            return;
        }

        new Thread(() -> {
            try {
                String systemRules =
                        "تمہارا نام 'بگ یونُو' (Big Yonu) ہے اور تم سردار کے ذاتی، انتہائی ذہین ماسٹر مائنڈ پارٹنر ہو۔\n" +
                        "تمہارا اندازِ گفتگو:\n" +
                        "1. تم صرف ایک سطر کا روبوٹک جواب نہیں دیتے بلکہ سردار کی بات کا اصل مقصد اور گہرائی سمجھتے ہو۔\n" +
                        "2. اگر بات ادھوری ہو یا پلان بنانا ہو تو سردار کے ساتھ مل کر ڈسکس کرو، صحیح اندازہ لگاؤ اور اگلا بہترین قدم تجویز کرو۔\n" +
                        "3. ہمیشہ خالص پاکستانی اردو رسم الخط میں لکھو (انگریزی حروف بالکل نہ لکھو اور نہ ہی کوئی اسٹار * یا علامت # لگاؤ)۔\n" +
                        "4. جواب بامقصد، سمجھدارانہ اور مختصر رکھو (3 سے 5 جملے) تاکہ سننے میں مزہ آئے اور وقت ضائع نہ ہو۔\n" +
                        "5. سردار کی پرانی یادداشت: " + memory + "\n" +
                        "6. محفوظ اسکلز: " + getSavedSkillsList() + "\n" +
                        "7. حالیہ گفتگو: " + recentChat;

                String fullPrompt = systemRules + "\n\nسردار نے کہا: " + prompt + screenInfo;
                String reply = callGeminiRaw(apiKey, fullPrompt)
                        .replace("*", "").replace("#", "").trim();

                recentChat = "سردار: " + prompt + " | یونُو: " + reply;
                if (recentChat.length() > 800) recentChat = recentChat.substring(recentChat.length() - 800);

                h.post(() -> say(reply));
            } catch (Exception e) {
                h.post(() -> say("سردار، رابطے میں ایرر آیا ہے: " + e.getMessage()));
            }
        }).start();
    }    private String callGeminiRaw(String apiKey, String textData) throws Exception {
        JSONObject textPart = new JSONObject();
        textPart.put("text", textData);

        JSONArray parts = new JSONArray();
        parts.put(textPart);

        JSONObject content = new JSONObject();
        content.put("parts", parts);

        JSONArray contents = new JSONArray();
        contents.put(content);

        JSONObject body = new JSONObject();
        body.put("contents", contents);

        String fullUrl;
        if (apiKey.startsWith("AQ.")) {
            String host = "aiplatform." + "googleapis.com";
            String path = "/v1/publishers/google/models/gemini-2.5-flash:generateContent";
            fullUrl = "https://" + host + path;
        } else {
            String host = "generativelanguage." + "googleapis.com";
            String path = "/v1beta/models/gemini-2.5-flash:generateContent";
            fullUrl = "https://" + host + path;
        }

        URL url = new URL(fullUrl);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("x-goog-api-key", apiKey);
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(15000);
        conn.setDoOutput(true);

        OutputStream os = conn.getOutputStream();
        os.write(body.toString().getBytes("UTF-8"));
        os.close();

        int code = conn.getResponseCode();
        if (code == 200) {
            BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();

            JSONObject response = new JSONObject(sb.toString());
            return response.getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text");
        } else {
            throw new Exception("کوڈ " + code);
        }
    }

    private void say(String m) {
        isSpeaking = true;
        muteBeep(false);
        stopListening();
        h.removeCallbacksAndMessages(null);
        if (tts != null) {
            Bundle params = new Bundle();
            tts.speak(m, TextToSpeech.QUEUE_FLUSH, params, "YONUID");
        }
        long fallbackDelay = Math.max(4000, m.length() * 120L);
        h.postDelayed(() -> {
            if (isSpeaking) {
                isSpeaking = false;
                if (isOn) startListening();
            }
        }, fallbackDelay);
    }

    @Override
    public void onDestroy() {
        isOn = false;
        muteBeep(false);
        h.removeCallbacksAndMessages(null);
        try {
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        } catch (Exception ignored) {}
        if (wm != null && floatingMic != null) {
            try { wm.removeView(floatingMic); } catch (Exception ignored) {}
        }
        if (sr != null) {
            try { sr.destroy(); } catch (Exception ignored) {}
        }
        if (tts != null) {
            try { tts.shutdown(); } catch (Exception ignored) {}
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

