package com.bigyonu.agent;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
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
import android.view.animation.LinearInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.app.NotificationCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class YonuService extends Service {

    private WindowManager wm;
    private ImageView jerryView;
    private GradientDrawable jerryRing;
    private WindowManager.LayoutParams jerryParams;

    private LinearLayout orbsContainer;
    private WindowManager.LayoutParams orbsParams;

    private SpeechRecognizer recognizer;
    private Intent speechIntent;
    private TextToSpeech tts;
    private Handler mainHandler;
    private ExecutorService brainPool;
    private PowerManager.WakeLock wakeLock;
    private SharedPreferences prefs;

    private boolean isActive = true;
    private boolean isSpeaking = false;
    private String pendingPermissionAction = "";
    private String pendingPermissionTarget = "";
    private String pendingFileToOpen = "";
    private String chatHistory = "";
    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences("YonuBrainVault", MODE_PRIVATE);
        mainHandler = new Handler(Looper.getMainLooper());
        brainPool = Executors.newCachedThreadPool();

        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BigYoonu::MasterBrain");
            wakeLock.acquire(10 * 60 * 60 * 1000L);
        }

        startForegroundNotification();
        setupFloatingUI();
        setupTTS();
        setupSpeechRecognizer();
    }

    private void startForegroundNotification() {
        String channelId = "big_yoonu_channel";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(channelId, "Big Yoonu Active", NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
        Notification notif = new NotificationCompat.Builder(this, channelId)
                .setContentTitle("Big Yoonu Masterbrain")
                .setContentText("Sardar ke hukm ka muntazir...")
                .setSmallIcon(R.drawable.image_39086718)
                .build();
        startForeground(1, notif);
    }

    private void setupFloatingUI() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        jerryView = new ImageView(this);
        jerryView.setImageResource(R.drawable.image_39086718);
        jerryView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        jerryView.setPadding(12, 12, 12, 12);

        jerryRing = new GradientDrawable();
        jerryRing.setShape(GradientDrawable.OVAL);
        jerryRing.setColor(Color.parseColor("#CC0F172A"));
        jerryRing.setStroke(8, Color.parseColor("#3B82F6"));
        jerryView.setBackground(jerryRing);
        jerryView.setClipToOutline(true);

        int size = 165;
        jerryParams = new WindowManager.LayoutParams(size, size, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        jerryParams.gravity = Gravity.TOP | Gravity.START;
        jerryParams.x = 24;
        jerryParams.y = 450;

        jerryView.setOnTouchListener(new View.OnTouchListener() {
            private int initX, initY;
            private float touchX, touchY;
            private long downTime;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        initX = jerryParams.x;
                        initY = jerryParams.y;
                        touchX = event.getRawX();
                        touchY = event.getRawY();
                        downTime = System.currentTimeMillis();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        jerryParams.x = initX + (int) (event.getRawX() - touchX);
                        jerryParams.y = initY + (int) (event.getRawY() - touchY);
                        wm.updateViewLayout(jerryView, jerryParams);
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (System.currentTimeMillis() - downTime < 220) {
                            toggleYonuPower();
                        }
                        return true;
                }
                return false;
            }
        });

        wm.addView(jerryView, jerryParams);

        orbsContainer = new LinearLayout(this);
        orbsContainer.setOrientation(LinearLayout.VERTICAL);
        orbsContainer.setGravity(Gravity.CENTER);

        orbsParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        orbsParams.gravity = Gravity.TOP | Gravity.END;
        orbsParams.x = 24;
        orbsParams.y = 320;
        wm.addView(orbsContainer, orbsParams);
    }

    private void setRingColor(String hexColor) {
        mainHandler.post(() -> {
            if (jerryRing != null) {
                jerryRing.setStroke(9, Color.parseColor(hexColor));
            }
        });
    }

    private void toggleYonuPower() {
        isActive = !isActive;
        if (isActive) {
            setRingColor("#3B82F6");
            speakWithAttitude("Ji Sahil, Yonu haazir hai! Hukm karein Sardar.");
        } else {
            setRingColor("#EF4444");
            if (recognizer != null) recognizer.cancel();
            if (tts != null) tts.stop();
            isSpeaking = false;
        }
    }
    private View addSpinningOrb(String typeTag, String colorHex) {
        TextView orb = new TextView(this);
        orb.setText(typeTag);
        orb.setTextColor(Color.WHITE);
        orb.setTextSize(13);
        orb.setTypeface(null, Typeface.BOLD);
        orb.setGravity(Gravity.CENTER);

        GradientDrawable shape = new GradientDrawable();
        shape.setShape(typeTag.equals("WEB") ? GradientDrawable.OVAL : GradientDrawable.RECTANGLE);
        if (!typeTag.equals("WEB")) shape.setCornerRadius(typeTag.equals("APP") ? 28f : 12f);
        shape.setColor(Color.parseColor("#DD0F172A"));
        shape.setStroke(6, Color.parseColor(colorHex));
        orb.setBackground(shape);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(110, 110);
        lp.setMargins(0, 12, 0, 12);
        orb.setLayoutParams(lp);

        ObjectAnimator spin = ObjectAnimator.ofFloat(orb, "rotation", 0f, 360f);
        spin.setDuration(2200);
        spin.setRepeatCount(ValueAnimator.INFINITE);
        spin.setInterpolator(new LinearInterpolator());
        spin.start();
        orb.setTag(spin);

        mainHandler.post(() -> orbsContainer.addView(orb));
        return orb;
    }

    private void completeSpinningOrb(View orbView, String doneLabel, Runnable onClickAction) {
        mainHandler.post(() -> {
            if (orbView == null) return;
            Object tag = orbView.getTag();
            if (tag instanceof ObjectAnimator) ((ObjectAnimator) tag).cancel();
            orbView.setRotation(0f);
            if (orbView instanceof TextView) ((TextView) orbView).setText(doneLabel);
            GradientDrawable glow = new GradientDrawable();
            glow.setShape(GradientDrawable.OVAL);
            glow.setColor(Color.parseColor("#16A34A"));
            glow.setStroke(6, Color.WHITE);
            orbView.setBackground(glow);
            orbView.setOnClickListener(v -> {
                orbsContainer.removeView(orbView);
                if (onClickAction != null) onClickAction.run();
            });
        });
    }

    private void setupTTS() {
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                int res = tts.setLanguage(new Locale("ur", "PK"));
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(new Locale("hi", "IN"));
                }
                tts.setPitch(0.82f);
                tts.setSpeechRate(1.08f);
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override
                    public void onStart(String utteranceId) {
                        isSpeaking = true;
                        setRingColor("#22C55E");
                    }

                    @Override
                    public void onDone(String utteranceId) {
                        isSpeaking = false;
                        if (isActive) {
                            setRingColor("#3B82F6");
                            mainHandler.postDelayed(() -> startListeningSafe(), 250);
                        } else {
                            setRingColor("#EF4444");
                        }
                    }

                    @Override
                    public void onError(String utteranceId) {
                        isSpeaking = false;
                        if (isActive) mainHandler.postDelayed(() -> startListeningSafe(), 300);
                    }
                });
                speakWithAttitude("Ji Sahil, Yonu haazir hai! Hukm karein Sardar.");
            }
        });
    }

    private void speakWithAttitude(String text) {
        if (tts == null || text == null || text.trim().isEmpty()) return;
        mainHandler.post(() -> {
            if (recognizer != null) recognizer.cancel();
            setRingColor("#22C55E");
            Bundle params = new Bundle();
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, "YONUID_" + System.currentTimeMillis());
        });
    }
    private void setupSpeechRecognizer() {
        mainHandler.post(() -> {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            speechIntent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            speechIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            speechIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ur-PK");
            speechIntent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);

            recognizer.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle params) { if (isActive) setRingColor("#3B82F6"); }
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float rmsdB) {}
                @Override public void onBufferReceived(byte[] buffer) {}
                @Override public void onEndOfSpeech() { if (isActive) setRingColor("#22C55E"); }

                @Override
                public void onError(int error) {
                    if (isActive && !isSpeaking) {
                        mainHandler.postDelayed(() -> startListeningSafe(), 450);
                    }
                }

                @Override
                public void onResults(Bundle results) {
                    ArrayList<String> matches = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (matches != null && !matches.isEmpty()) {
                        String command = matches.get(0).trim();
                        handleUserCommand(command);
                    } else if (isActive && !isSpeaking) {
                        startListeningSafe();
                    }
                }

                @Override public void onPartialResults(Bundle partialResults) {}
                @Override public void onEvent(int eventType, Bundle params) {}
            });
        });
    }

    private void startListeningSafe() {
        if (!isActive || isSpeaking) return;
        try {
            if (recognizer != null) {
                recognizer.cancel();
                recognizer.startListening(speechIntent);
            }
        } catch (Exception ignored) {}
    }

    private void handleUserCommand(String cmd) {
        setRingColor("#22C55E");
        String lower = cmd.toLowerCase();

        if (!pendingPermissionAction.isEmpty()) {
            if (lower.contains("haan") || lower.contains("kar do") || lower.contains("bhej") || lower.contains("install") || lower.contains("khol") || lower.contains("yes") || lower.contains("ok")) {
                String act = pendingPermissionAction;
                String tgt = pendingPermissionTarget;
                String file = pendingFileToOpen;
                pendingPermissionAction = "";
                pendingPermissionTarget = "";
                pendingFileToOpen = "";

                executeFinalApprovedAction(act, tgt, file);
                return;
            } else if (lower.contains("nahi") || lower.contains("ruk") || lower.contains("cancel") || lower.contains("mat")) {
                pendingPermissionAction = "";
                pendingPermissionTarget = "";
                pendingFileToOpen = "";
                speakWithAttitude("Theek hai Sardar, rok diya hai! Ab agla hukm dein.");
                return;
            }
        }

        brainPool.execute(() -> processMastermindBrain(cmd));
    }

    private void executeFinalApprovedAction(String action, String target, String filePath) {
        if ("OPEN_FILE".equals(action) && !filePath.isEmpty()) {
            openGeneratedFile(new File(filePath));
            speakWithAttitude("Khol diya hai Sardar! Ab agla order dein.");
            return;
        }
        if (YonuAcc.instance != null) {
            if ("CLICK_TEXT".equals(action)) YonuAcc.instance.clickByText(target);
            else if ("CALL".equals(action)) {
                Intent callIntent = new Intent(Intent.ACTION_CALL, Uri.parse("tel:" + target));
                callIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(callIntent);
            }
        }
        speakWithAttitude("Ho gaya Sardar! Ab agla hukm dein?");
    }
    private void processMastermindBrain(String userCmd) {
        String apiKey = prefs.getString("gemini_key", "");
        if (apiKey.isEmpty()) {
            speakWithAttitude("Sardar, pehle app mein Gemini API key save karein!");
            return;
        }

        String screenContext = (YonuAcc.instance != null) ? YonuAcc.instance.dumpScreenDetails() : "Accessibility OFF";
        String memory = prefs.getString("permanent_memory", "");

        String systemPrompt = "Tum Big Yoonu ho—Sardar (Sahil) ke supreme commander, loyal mastermind, aur khaas teacher. "
                + "Hamesha Urdu/Roman Urdu mein bhari, be-khauf, aur tez-tarar attitude ke saath mukhtasir bolo (commas aur dashes lagao taake awaaz mein dum aaye). "
                + "Agar kaam koi Web App, Software, ya Android APK banana hai to mode='BUILD' rakho taake side par ghoomta Orb lage aur tum foran agla order poochho. "
                + "Agar mobile chalana hai (WhatsApp, Call, Click, Type, Settings) to mode='MOBILE' rakho aur step-by-step actions chala kar aakhri button (Send, Call, Pay, Delete) se pehle ask_permission=true karke Sardar se poochho. "
                + "Sirf valid JSON return karo is format mein: "
                + "{\"mode\":\"CHAT|MOBILE|BUILD\", \"orb_type\":\"WEB|APP|SOFT|MOB\", \"reply\":\"Urdu jawab\", "
                + "\"actions\":[{\"type\":\"OPEN_APP|CLICK|TYPE|SCROLL_DOWN|SCROLL_UP|BACK|HOME\", \"value\":\"...\"}], "
                + "\"ask_permission\":false, \"perm_action\":\"CLICK_TEXT|CALL\", \"perm_target\":\"Send\", "
                + "\"build_filename\":\"app.html\", \"build_code\":\"...\", \"save_memory\":\"\"}";

        String fullInput = systemPrompt + "\nMemory: " + memory + "\nRecent: " + chatHistory
                + "\nScreen Elements:\n" + screenContext + "\nSardar Order: " + userCmd;

        String rawResponse = callGeminiAPI(apiKey, fullInput);
        if (rawResponse == null || rawResponse.isEmpty()) {
            speakWithAttitude("Sardar, network ya API mein rukawat hai—dobara hukm dein.");
            return;
        }

        try {
            String cleanJson = rawResponse.replace("```json", "").replace("```", "").trim();
            JSONObject obj = new JSONObject(cleanJson);
            String mode = obj.optString("mode", "CHAT");
            String orbType = obj.optString("orb_type", "MOB");
            String reply = obj.optString("reply", "Hukm Sardar!");
            String saveMem = obj.optString("save_memory", "");

            if (!saveMem.isEmpty()) {
                prefs.edit().putString("permanent_memory", memory + " | " + saveMem).apply();
            }

            chatHistory = (chatHistory + "\nSardar: " + userCmd + "\nYonu: " + reply);
            if (chatHistory.length() > 1000) chatHistory = chatHistory.substring(chatHistory.length() - 1000);

            if ("BUILD".equalsIgnoreCase(mode)) {
                String color = orbType.equals("WEB") ? "#3B82F6" : (orbType.equals("APP") ? "#22C55E" : "#EAB308");
                View orb = addSpinningOrb(orbType, color);
                speakWithAttitude(reply);

                String fileName = obj.optString("build_filename", "yonu_app.html");
                String code = obj.optString("build_code", "");
                if (!code.isEmpty()) {
                    File saved = saveToDownloads(fileName, code);
                    if (saved != null) {
                        completeSpinningOrb(orb, "DONE", () -> openGeneratedFile(saved));
                        pendingPermissionAction = "OPEN_FILE";
                        pendingFileToOpen = saved.getAbsolutePath();
                        speakWithAttitude("Sardar, aapka " + fileName + " ban gaya hai! Khol kar install kar doon?");
                    }
                }
            } else if ("MOBILE".equalsIgnoreCase(mode)) {
                View orb = addSpinningOrb("MOB", "#06B6D4");
                speakWithAttitude(reply);

                JSONArray actions = obj.optJSONArray("actions");
                if (actions != null && YonuAcc.instance != null) {
                    for (int i = 0; i < actions.length(); i++) {
                        JSONObject act = actions.getJSONObject(i);
                        String type = act.optString("type", "");
                        String val = act.optString("value", "");
                        if ("OPEN_APP".equals(type)) YonuAcc.instance.openAppByName(val);
                        else if ("CLICK".equals(type)) YonuAcc.instance.clickByText(val);
                        else if ("TYPE".equals(type)) YonuAcc.instance.typeFast(val);
                        else if ("SCROLL_DOWN".equals(type)) YonuAcc.instance.scrollDown();
                        else if ("SCROLL_UP".equals(type)) YonuAcc.instance.scrollUp();
                        else if ("BACK".equals(type)) YonuAcc.instance.goBack();
                        else if ("HOME".equals(type)) YonuAcc.instance.goHome();
                        Thread.sleep(950);
                    }
                }

                completeSpinningOrb(orb, "READY", null);
                if (obj.optBoolean("ask_permission", false)) {
                    pendingPermissionAction = obj.optString("perm_action", "CLICK_TEXT");
                    pendingPermissionTarget = obj.optString("perm_target", "Send");
                    speakWithAttitude("Sardar, kaam tayyar hai—aakhri button daba doon?");
                } else {
                    speakWithAttitude("Mukammal ho gaya Sardar! Agla order dein?");
                }
            } else {
                speakWithAttitude(reply);
            }

        } catch (Exception e) {
            speakWithAttitude(rawResponse.length() > 180 ? rawResponse.substring(0, 180) : rawResponse);
        }
    }

    private File saveToDownloads(String fileName, String content) {
        try {
            File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            if (!dir.exists()) dir.mkdirs();
            File file = new File(dir, fileName);
            FileOutputStream fos = new FileOutputStream(file);
            fos.write(content.getBytes(StandardCharsets.UTF_8));
            fos.close();
            return file;
        } catch (Exception e) {
            return null;
        }
    }

    private void openGeneratedFile(File file) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            Uri uri = Uri.fromFile(file);
            String mime = file.getName().endsWith(".apk") ? "application/vnd.android.package-archive" : "text/html";
            intent.setDataAndType(uri, mime);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(intent);
        } catch (Exception ignored) {}
    }

    private String callGeminiAPI(String apiKey, String promptText) {
        try 
            String host = new StringBuilder().append("https").append("://").append("generativelanguage.").append("googleapis.com").toString();
            String path = "/v1beta/models/gemini-2.5-flash:generateContent?key=" + apiKey;
            URL url = new URL(host + path);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setDoOutput(true);

            JSONObject part = new JSONObject().put("text", promptText);
            JSONObject content = new JSONObject().put("parts", new JSONArray().put(part));
            JSONObject body = new JSONObject().put("contents", new JSONArray().put(content));

            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }

            BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();

            JSONObject respJson = new JSONObject(sb.toString());
            return respJson.getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text");
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        if (wm != null && jerryView != null) wm.removeView(jerryView);
        if (wm != null && orbsContainer != null) wm.removeView(orbsContainer);
        if (recognizer != null) recognizer.destroy();
        if (tts != null) tts.shutdown();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
