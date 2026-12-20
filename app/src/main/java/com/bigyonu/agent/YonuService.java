package com.bigyonu.agent;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.*;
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
    private AudioManager audioManager;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Handler watchdog = new Handler(Looper.getMainLooper());

    private boolean isSpeaking = false;
    private boolean isListening = false;
    private boolean manualSleep = false;
    private long lastInteractionTime = 0;

    private WindowManager wm;
    private TextView floatingMic;
    private GradientDrawable micBg;

    @Override
    public void onCreate() {
        super.onCreate();
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);

        try {
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel("y", "Big Yonu", NotificationManager.IMPORTANCE_LOW);
                getSystemService(NotificationManager.class).createNotificationChannel(ch);
            }
            Notification notif = new Notification.Builder(this, "y")
                    .setContentTitle("Big Yonu Active")
                    .setContentText("Ji Sahil, Yonu haazir hai")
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
                tts.setPitch(0.72f);
                tts.setSpeechRate(0.95f);
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) {
                        isSpeaking = true;
                        updateMicColor(Color.parseColor("#1E88E5"), "🗣️");
                    }
                    @Override public void onDone(String id) {
                        isSpeaking = false;
                        lastInteractionTime = System.currentTimeMillis();
                        h.removeCallbacksAndMessages(null);
                        h.postDelayed(() -> listen(), 450);
                    }
                    @Override public void onError(String id) {
                        isSpeaking = false;
                        h.removeCallbacksAndMessages(null);
                        h.postDelayed(() -> listen(), 450);
                    }
                });
                setupSpeechRecognizer();
                lastInteractionTime = System.currentTimeMillis();
                say("Ji Sahil, Yonu haazir hai.");
            }
        });
        watchdog.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    boolean mediaPlaying = (audioManager != null && audioManager.isMusicActive());
                    if (mediaPlaying || manualSleep) {
                        if (isListening && sr != null) {
                            try { sr.cancel(); } catch (Exception ignored) {}
                            isListening = false;
                        }
                        updateMicColor(Color.DKGRAY, "💤");
                    } else if (!isSpeaking && !isListening) {
                        listen();
                    }
                } catch (Exception ignored) {}
                watchdog.postDelayed(this, 2500);
            }
        }, 2500);
    }

    private void routeAudio() {
        try {
            if (audioManager == null) return;
            boolean btConnected = false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                AudioDeviceInfo[] devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
                for (AudioDeviceInfo d : devices) {
                    int type = d.getType();
                    if (type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) {
                        btConnected = true;
                        break;
                    }
                }
            }
            if (btConnected) {
                audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
                audioManager.startBluetoothSco();
                audioManager.setBluetoothScoOn(true);
            } else {
                audioManager.stopBluetoothSco();
                audioManager.setBluetoothScoOn(false);
                audioManager.setMode(AudioManager.MODE_NORMAL);
            }
        } catch (Exception ignored) {}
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
            try {
                if (floatingMic != null && micBg != null) {
                    micBg.setColor(color);
                    floatingMic.setText(icon);
                }
            } catch (Exception ignored) {}
        });
    }
    private void setupSpeechRecognizer() {
        try {
            if (sr != null) {
                try { sr.destroy(); } catch (Exception ignored) {}
                sr = null;
            }
            if (!SpeechRecognizer.isRecognitionAvailable(this)) return;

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
                    if (e == SpeechRecognizer.ERROR_CLIENT || e == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                        setupSpeechRecognizer();
                    }
                    boolean mediaPlaying = (audioManager != null && audioManager.isMusicActive());
                    if (!isSpeaking && !mediaPlaying && !manualSleep) {
                        h.removeCallbacksAndMessages(null);
                        h.postDelayed(() -> listen(), 850);
                    }
                }

                @Override public void onResults(Bundle r) {
                    isListening = false;
                    try {
                        ArrayList<String> m = r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                        if (m != null && !m.isEmpty()) {
                            String txt = m.get(0).toLowerCase().trim();
                            boolean hasWake = hasWakeWord(txt);
                            boolean inConversation = (System.currentTimeMillis() - lastInteractionTime) < 35000;

                            if (!hasWake && !inConversation) {
                                h.postDelayed(() -> listen(), 500);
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
                            h.postDelayed(() -> listen(), 500);
                        }
                    } catch (Exception ignored) {
                        h.postDelayed(() -> listen(), 500);
                    }
                }
            });
        } catch (Exception ignored) {
            isListening = false;
        }
    }

    private boolean hasWakeWord(String t) {
        return t.contains("yonu") || t.contains("you know") || t.contains("younus") || t.contains("jarvis") || t.contains("یونو");
    }

    private String removeWakeWord(String t) {
        return t.replace("big yonu", "").replace("yonu", "").replace("you know", "")
                .replace("younus", "").replace("jarvis", "").replace("یونو", "").trim();
    }

    private void listen() {
        boolean mediaPlaying = (audioManager != null && audioManager.isMusicActive());
        if (isSpeaking || mediaPlaying || manualSleep) return;

        h.post(() -> {
            try {
                routeAudio();
                if (sr == null) setupSpeechRecognizer();
                if (sr == null) return;
                Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ur-PK");
                i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
                sr.startListening(i);
                isListening = true;
            } catch (Exception e) {
                isListening = false;
                setupSpeechRecognizer();
                h.postDelayed(this::listen, 1200);
            }
        });
    }
    private void handleCommand(String g) {
        if (g.contains("so jao") || g.contains("khamosh ho jao") || g.contains("chup ho jao")) {
            manualSleep = true;
            updateMicColor(Color.DKGRAY, "💤");
            say("Theak hai Sahil, jab zaroorat ho mic daba dena.");
            return;
        }

        if (g.contains("screen") || g.contains("kya likha") || g.contains("padho") || g.contains("dekho") || g.contains("samjhao") || g.contains("kya karna") || g.contains("kya karun")) {
            if (YonuAcc.instance == null) {
                say("Sahil pehle 3 number button daba kar Accessibility mein Big Yonu on karo, tabhi screen dikhegi.");
                return;
            }
            String screenText = YonuAcc.instance.readScreen();
            if (screenText.isEmpty()) {
                say("Sahil abhi screen par kuch likha hua nazar nahi aa raha.");
            } else {
                askGemini("Sahil abhi mobile ki is screen par hai aur poochh raha hai: '" + g + "'. Screen par yeh likha hai: [" + screenText + "]. Isay dekh kar Sahil ko ustaadon wale bharosemand andaaz mein samjhao ke yahan kya likha hai aur ab agla step kya lena hai.");
            }
            return;
        }

        askGemini(g);
    }

    private void askGemini(String userQuery) {
        String apiKey = getSharedPreferences("yonu", MODE_PRIVATE).getString("key", "").trim();
        if (apiKey.isEmpty()) {
            say("Sahil pehle app khol kar apni Gemini API key save karo.");
            return;
        }

        new Thread(() -> {
            try {
                String systemInstruction = "Tumhara naam Yonu hai aur tum Sahil (Jani) ke sabse qabil, tajarbakar aur bharosemand ustaad dost ho. "
                        + "Sakht Rules: 1) Kabhi bhi Assalam o Alaikum, Salam, ya Mastermind mat bolna. Hamesha khud ko sirf Yonu bolna. "
                        + "2) Tumhara andaaz bilkul asli Jarvis aur ustaadon jaisa pur-aitmad, seedha aur madadgar hona chahiye. "
                        + "3) Apna jawab hamesha aam bol-chaal wali saaf Pakistani Urdu (Roman Urdu) mein do aur 2 se 3 mukhtasar jumlon mein fori hal batao.";

                JSONObject textPart = new JSONObject();
                textPart.put("text", systemInstruction + "\n\nSahil ka sawal: " + userQuery);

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
                conn.setConnectTimeout(12000);
                conn.setReadTimeout(12000);
                conn.setDoOutput(true);

                OutputStream os = conn.getOutputStream();
                os.write(body.toString().getBytes("UTF-8"));
                os.close();

                int code = conn.getResponseCode();
                if (code != 200) {
                    h.post(() -> say("Sahil API key mein masla hai, code " + code + " aa raha hai."));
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
                h.post(() -> say("Sahil rabta nahi ho pa raha, dobara bolo."));
            }
        }).start();
    }

    private void toast(String m) {
        h.post(() -> Toast.makeText(getApplicationContext(), m, Toast.LENGTH_SHORT).show());
    }

    private void say(String m) {
        isSpeaking = true;
        isListening = false;
        routeAudio();
        toast(m);
        h.removeCallbacksAndMessages(null);
        try { if (sr != null) sr.cancel(); } catch (Exception ignored) {}
        if (tts != null) {
            Bundle params = new Bundle();
            tts.speak(m, TextToSpeech.QUEUE_FLUSH, params, "YONUID");
        }
        h.postDelayed(() -> {
            if (isSpeaking) {
                isSpeaking = false;
                listen();
            }
        }, 6000);
    }

    @Override
    public void onDestroy() {
        watchdog.removeCallbacksAndMessages(null);
        try {
            if (audioManager != null) {
                audioManager.stopBluetoothSco();
                audioManager.setBluetoothScoOn(false);
                audioManager.setMode(AudioManager.MODE_NORMAL);
            }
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
    public IBinder onBind(Intent i) {
        return null;
    }
}
