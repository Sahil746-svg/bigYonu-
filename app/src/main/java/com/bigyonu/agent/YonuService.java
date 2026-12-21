package com.bigyonu.agent;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.provider.Settings;
import android.speech.*;
import android.speech.tts.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.net.*;
import java.util.*;

public class YonuService extends Service {
    private SpeechRecognizer sr;
    private TextToSpeech tts;
    private SharedPreferences sp;
    private final Handler h = new Handler(Looper.getMainLooper());

    private boolean isSpeaking = false;
    private boolean isListening = false;
    private boolean isOn = true;

    private WindowManager wm;
    private TextView floatingMic;
    private GradientDrawable micBg;

    @Override
    public void onCreate() {
        super.onCreate();
        sp = getSharedPreferences("yonu", MODE_PRIVATE);

        try {
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel("y", "Big Yonu", NotificationManager.IMPORTANCE_LOW);
                getSystemService(NotificationManager.class).createNotificationChannel(ch);
            }
            Notification notif = new Notification.Builder(this, "y")
                    .setContentTitle("Big Yonu")
                    .setContentText("جی سردار")
                    .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                    .build();

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(1, notif);
            }
        } catch (Exception e) {
            stopSelf();
            return;
        }

        createFloatingMic();

        tts = new TextToSpeech(this, s -> {
            if (s == TextToSpeech.SUCCESS) {
                int res = tts.setLanguage(new Locale("ur", "PK"));
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(new Locale("hi", "IN"));
                }
                tts.setPitch(0.82f);
                tts.setSpeechRate(1.0f);
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) {
                        isSpeaking = true;
                        updateMicUI(Color.parseColor("#1E88E5"), "🗣️");
                    }
                    @Override public void onDone(String id) {
                        isSpeaking = false;
                        if (isOn) {
                            h.postDelayed(() -> startListening(), 400);
                        } else {
                            updateMicUI(Color.parseColor("#B71C1C"), "🔴");
                        }
                    }
                    @Override public void onError(String id) {
                        isSpeaking = false;
                        if (isOn) {
                            h.postDelayed(() -> startListening(), 500);
                        }
                    }
                });
                setupSpeechRecognizer();
                say("جی سردار");
            }
        });
    }
    private void createFloatingMic() {
        try {
            if (!Settings.canDrawOverlays(this)) return;
            wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            floatingMic = new TextView(this);
            floatingMic.setText("🎙️");
            floatingMic.setTextSize(18f);
            floatingMic.setGravity(Gravity.CENTER);
            floatingMic.setTextColor(Color.WHITE);

            micBg = new GradientDrawable();
            micBg.setShape(GradientDrawable.OVAL);
            micBg.setColor(Color.parseColor("#00C853"));
            micBg.setStroke(3, Color.WHITE);
            floatingMic.setBackground(micBg);

            int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;

            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    110, 110, type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.TOP | Gravity.END;
            params.x = 30;
            params.y = 200;

            floatingMic.setOnTouchListener(new View.OnTouchListener() {
                private int initialX, initialY;
                private float initialTouchX, initialTouchY;
                private long downTime;

                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    switch (event.getAction()) {
                        case MotionEvent.ACTION_DOWN:
                            initialX = params.x;
                            initialY = params.y;
                            initialTouchX = event.getRawX();
                            initialTouchY = event.getRawY();
                            downTime = System.currentTimeMillis();
                            return true;
                        case MotionEvent.ACTION_MOVE:
                            params.x = initialX - (int) (event.getRawX() - initialTouchX);
                            params.y = initialY + (int) (event.getRawY() - initialTouchY);
                            wm.updateViewLayout(floatingMic, params);
                            return true;
                        case MotionEvent.ACTION_UP:
                            if (System.currentTimeMillis() - downTime < 220) {
                                togglePower();
                            }
                            return true;
                    }
                    return false;
                }
            });

            wm.addView(floatingMic, params);
        } catch (Exception ignored) {}
    }

    private void togglePower() {
        isOn = !isOn;
        if (isOn) {
            updateMicUI(Color.parseColor("#00C853"), "🎙️");
            say("جی سردار");
        } else {
            if (tts != null) tts.stop();
            isSpeaking = false;
            stopListening();
            updateMicUI(Color.parseColor("#B71C1C"), "🔴");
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
                @Override public void onReadyForSpeech(Bundle b) {
                    isListening = true;
                    updateMicUI(Color.parseColor("#00C853"), "🎙️");
                }
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float v) {}
                @Override public void onBufferReceived(byte[] b) {}
                @Override public void onEndOfSpeech() {
                    isListening = false;
                    updateMicUI(Color.parseColor("#FFA000"), "⏳");
                }
                @Override public void onPartialResults(Bundle b) {}
                @Override public void onEvent(int i, Bundle b) {}

                @Override public void onError(int e) {
                    isListening = false;
                    if (!isOn) {
                        updateMicUI(Color.parseColor("#B71C1C"), "🔴");
                        return;
                    }
                    if (e == SpeechRecognizer.ERROR_CLIENT || e == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                        setupSpeechRecognizer();
                    }
                    if (!isSpeaking) {
                        h.postDelayed(() -> startListening(), 600);
                    }
                }

                @Override public void onResults(Bundle r) {
                    isListening = false;
                    ArrayList<String> m = r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (m != null && !m.isEmpty()) {
                        String userSaid = m.get(0).trim();
                        if (!userSaid.isEmpty()) {
                            processSpeech(userSaid);
                            return;
                        }
                    }
                    if (isOn && !isSpeaking) {
                        h.postDelayed(() -> startListening(), 400);
                    }
                }
            });
        } catch (Exception ignored) {}
    }

    private void startListening() {
        if (!isOn || isSpeaking || isListening) return;
        h.post(() -> {
            try {
                if (sr == null) setupSpeechRecognizer();
                Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ur-PK");
                sr.startListening(i);
                isListening = true;
            } catch (Exception e) {
                isListening = false;
                h.postDelayed(this::startListening, 1000);
            }
        });
    }

    private void stopListening() {
        if (sr != null && isListening) {
            try { sr.cancel(); } catch (Exception ignored) {}
        }
        isListening = false;
    }    private void processSpeech(String text) {
        String lower = text.toLowerCase();

        String memory = sp.getString("long_memory", "");
        if (lower.contains("yaad rakh") || lower.contains("save") || text.contains("یاد رکھ")) {
            memory = memory + " | " + text;
            if (memory.length() > 1500) memory = memory.substring(memory.length() - 1500);
            sp.edit().putString("long_memory", memory).apply();
        }

        String screenInfo = "";
        if (lower.contains("screen") || lower.contains("parh") || lower.contains("padho") || lower.contains("dekho") || lower.contains("likha") || text.contains("اسکرین") || text.contains("پڑھو") || text.contains("دیکھو")) {
            if (YonuAcc.instance != null) {
                String s = YonuAcc.instance.readScreen();
                if (!s.isEmpty()) {
                    screenInfo = "\n[اسکرین پر یہ لکھا ہے: " + s + "]";
                } else {
                    screenInfo = "\n[اسکرین خالی ہے]";
                }
            } else {
                say("سردار، اسکرین پڑھنے کے لیے پہلے ایپ سے تین نمبر بٹن آن کریں۔");
                return;
            }
        }

        askGemini(text + screenInfo, memory);
    }

    private void askGemini(String prompt, String memory) {
        String apiKey = sp.getString("key", "").trim();
        if (apiKey.isEmpty()) {
            say("سردار، پہلے ایپ میں جیمنی اے پی آئی کی محفوظ کریں۔");
            return;
        }

        new Thread(() -> {
            try {
                String systemRules = "تمہارا نام بگ یونو (نک نیم یونو) ہے اور تم سردار کے ذاتی اے آئی ساتھی ہو۔ "
                        + "تمہارا کردار بالکل اصلی جاروس جیسا باادب، سمجھدار، سردار کی فکر کرنے والا، اور گپ شپ میں ہلکا سا ہنسنے اور خوش طبعی کرنے والا ہے۔ "
                        + "سخت اصول: "
                        + "1) ہمیشہ خالص پاکستانی اردو رسم الخط (Urdu Script) میں جواب دو، رومن یا انگریزی حروف بالکل نہ لکھو تاکہ آواز بالکل اصلی پاکستانی نکلے۔ "
                        + "2) سلام نہیں کرنا۔ جواب مختصر، تیز اور عام بول چال کی زبان میں دو (1 سے 3 جملے)۔ "
                        + "3) جب کوئی بات سمجھانی ہو تو 'جی سردار' کے باادب اور پر اعتماد انداز میں بتاؤ۔ کوئی اسٹار یا علامتیں نہ لگاؤ۔ "
                        + "تمہاری پرانی یادداشت: " + memory;

                JSONObject textPart = new JSONObject();
                textPart.put("text", systemRules + "\n\nسردار: " + prompt);

                JSONArray parts = new JSONArray();
                parts.put(textPart);

                JSONObject content = new JSONObject();
                content.put("parts", parts);

                JSONArray contents = new JSONArray();
                contents.put(content);

                JSONObject body = new JSONObject();
                body.put("contents", contents);

                String host = "generativelanguage." + "googleapis.com";
                String path = "/v1beta/models/gemini-2.5-flash:generateContent?key=";
                URL url = new URL("https://" + host + path + apiKey);

                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(12000);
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
                    String reply = response.getJSONArray("candidates")
                            .getJSONObject(0)
                            .getJSONObject("content")
                            .getJSONArray("parts")
                            .getJSONObject(0)
                            .getString("text")
                            .replace("*", "").replace("#", "").trim();

                    h.post(() -> say(reply));
                } else {
                    h.post(() -> say("سردار، اے پی آئی کی چیک کریں، کوڈ " + code + " آ رہا ہے۔"));
                }
            } catch (Exception e) {
                h.post(() -> say("سردار، انٹرنیٹ سے رابطہ نہیں ہو پا رہا۔"));
            }
        }).start();
    }

    private void say(String m) {
        isSpeaking = true;
        stopListening();
        h.removeCallbacksAndMessages(null);
        if (tts != null) {
            Bundle params = new Bundle();
            tts.speak(m, TextToSpeech.QUEUE_FLUSH, params, "YONUID");
        }
        h.postDelayed(() -> {
            if (isSpeaking) {
                isSpeaking = false;
                if (isOn) startListening();
            }
        }, 7000);
    }

    @Override
    public void onDestroy() {
        isOn = false;
        h.removeCallbacksAndMessages(null);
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
    public IBinder onBind(Intent i) {
        return null;
    }
}

