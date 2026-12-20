package com.bigyonu.agent;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.*;
import android.net.*;
import android.os.*;
import android.speech.*;
import android.speech.tts.*;
import android.view.*;
import android.view.accessibility.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.net.*;
import java.util.*;

public class YonuAcc extends AccessibilityService {
    public static YonuAcc instance;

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
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        createFloatingMic();

        tts = new TextToSpeech(this, s -> {
            if (s == TextToSpeech.SUCCESS) {
                int res = tts.setLanguage(new Locale("ur", "PK"));
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(new Locale("hi", "IN"));
                }
                tts.setPitch(0.72f);
                tts.setSpeechRate(0.92f);
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) {
                        isSpeaking = true;
                        updateMicColor(Color.parseColor("#1E88E5"), "🗣️");
                    }
                    @Override public void onDone(String id) {
                        isSpeaking = false;
                        lastInteractionTime = System.currentTimeMillis();
                        h.removeCallbacksAndMessages(null);
                        h.postDelayed(() -> listen(), 500);
                    }
                    @Override public void onError(String id) {
                        isSpeaking = false;
                        h.removeCallbacksAndMessages(null);
                        h.postDelayed(() -> listen(), 500);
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
                    if (floatingMic == null) createFloatingMic();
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
            if (floatingMic != null) return;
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

            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    130, 130,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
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
        } catch (Exception ignored) {
            floatingMic = null;
        }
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
                        h.postDelayed(() -> listen(), 900);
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
                                h.postDelayed(() -> listen(), 600);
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
                            h.postDelayed(() -> listen(), 600);
                        }
                    } catch (Exception ignored) {
                        h.postDelayed(() -> listen(), 600);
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
                h.postDelayed(this::listen, 1500);
            }
        });
    }
    private void handleCommand(String g) {
        if (g.contains("so jao") || g.contains("khamosh ho jao") || g.contains("chup ho jao")) {
            manualSleep = true;
            updateMicColor(Color.DKGRAY, "💤");
            say("Theak hai Sahil, main khamosh ho raha hoon.");
            return;
        }

        if (!isInternetAvailable()) {
            say("Sahil internet band hai, pehle Wi-Fi, data ya hotspot on karein.");
            return;
        }

        if (g.contains("screen") || g.contains("kya likha") || g.contains("padho") || g.contains("dekho") || g.contains("samjhao") || g.contains("kya karun")) {
            String screenText = readScreen();
            if (screenText.isEmpty()) {
                say("Sahil screen khali nazar aa rahi hai.");
            } else {
                askGemini("Sahil ka sawal: '" + g + "'. Abhi mobile ki screen par yeh likha hua hai: [" + screenText + "]. Screen ka text dekh kar Sahil ko saaf Urdu mein padh kar batao aur guide karo ke kya karna hai.");
            }
            return;
        }

        askGemini(g);
    }

    private void askGemini(String userQuery) {
        String apiKey = getSharedPreferences("yonu", MODE_PRIVATE).getString("key", "").trim();
        if (apiKey.isEmpty()) {
            say("Sahil pehle app khol kar apni Gemini API key save karein.");
            return;
        }

        new Thread(() -> {
            try {
                String systemInstruction = "Tumhara naam Yonu hai aur tum Sahil ke samajhdar AI assistant ho. "
                        + "Sakht Rules: 1) Kabhi bhi Assalam o Alaikum, Salam, ya Mastermind mat bolna. Hamesha khud ko sirf Yonu bolna. "
                        + "2) Apna jawab hamesha aam bol-chaal wali saaf Pakistani Urdu (Roman Urdu) mein do, bina kisi attitude ke seedha aur madadgar jawab do. "
                        + "3) Har jawab 2 se 3 mukhtasar jumlon mein do taake voice mein sunne mein aasaan ho.";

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
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(15000);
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
                h.post(() -> say("Sahil internet ka rabta kamzor hai, dobara bolein."));
            }
        }).start();
    }

    public String readScreen() {
        AccessibilityNodeInfo r = getRootInActiveWindow();
        if (r == null) return "";
        StringBuilder sb = new StringBuilder();
        walk(r, sb);
        String result = sb.toString().trim();
        return result.length() > 1500 ? result.substring(0, 1500) : result;
    }

    private void walk(AccessibilityNodeInfo n, StringBuilder sb) {
        if (n == null) return;
        if (n.getText() != null) sb.append(n.getText()).append(" ");
        else if (n.getContentDescription() != null) sb.append(n.getContentDescription()).append(" ");
        for (int i = 0; i < n.getChildCount(); i++) walk(n.getChild(i), sb);
    }

    public boolean click(String t) {
        AccessibilityNodeInfo r = getRootInActiveWindow();
        if (r == null) return false;
        for (AccessibilityNodeInfo n : r.findAccessibilityNodeInfosByText(t)) {
            while (n != null) {
                if (n.isClickable()) return n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                n = n.getParent();
            }
        }
        return false;
    }

    public boolean type(String t) {
        AccessibilityNodeInfo r = getRootInActiveWindow();
        if (r == null) return false;
        AccessibilityNodeInfo e = findEdit(r);
        if (e != null) {
            Bundle b = new Bundle();
            b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, t);
            return e.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
        }
        return false;
    }

    private AccessibilityNodeInfo findEdit(AccessibilityNodeInfo n) {
        if (n == null) return null;
        if (n.isEditable()) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo f = findEdit(n.getChild(i));
            if (f != null) return f;
        }
        return null;
    }

    public void scroll() {
        Path p = new Path();
        p.moveTo(500, 1500);
        p.lineTo(500, 500);
        dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0, 300)).build(), null, null);
    }

    private boolean isInternetAvailable() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            Network nw = cm.getActiveNetwork();
            if (nw == null) return false;
            NetworkCapabilities caps = cm.getNetworkCapabilities(nw);
            return caps != null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));
        } catch (Exception e) {
            return false;
        }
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
    public void onAccessibilityEvent(AccessibilityEvent e) {}

    @Override
    public void onInterrupt() {}

    @Override
    public void onDestroy() {
        instance = null;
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
}
