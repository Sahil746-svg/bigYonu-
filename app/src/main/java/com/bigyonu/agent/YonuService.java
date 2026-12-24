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
import android.media.AudioManager;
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
import android.widget.LinearLayout;
import android.widget.TextView;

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
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public class YonuService extends Service {

    private WindowManager wm;
    private TextView floatingMic;
    private TextView liveActionBanner;
    private GradientDrawable micBg;
    private LinearLayout orbsContainer;

    private SpeechRecognizer sr;
    private TextToSpeech tts;
    private AudioManager audioManager;
    private PowerManager.WakeLock wakeLock;
    private Handler h = new Handler(Looper.getMainLooper());
    private SharedPreferences sp;

    private ExecutorService liveChatBrain = Executors.newSingleThreadExecutor();
    private ExecutorService fiveHandsPool = Executors.newFixedThreadPool(5);

    private boolean isOn = false;
    private boolean isSpeaking = false;
    private boolean isListening = false;

    private float initialX, initialY, initialTouchX, initialTouchY;
    private String recentChat = "";

    private AtomicInteger handCounter = new AtomicInteger(0);
    private ConcurrentHashMap<Integer, String> handsMemory = new ConcurrentHashMap<>();
    private ConcurrentHashMap<Integer, File> completedFiles = new ConcurrentHashMap<>();

    private String pendingActionType = "";
    private String pendingActionTarget = "";
    private File pendingTargetFile = null;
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

        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                int res = tts.setLanguage(new Locale("ur", "IN"));
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(new Locale("ur", "PK"));
                }
                tts.setPitch(0.88f);
                tts.setSpeechRate(1.10f);

                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override
                    public void onStart(String utteranceId) {
                        isSpeaking = true;
                        h.post(() -> stopListening());
                    }

                    @Override
                    public void onDone(String utteranceId) {
                        isSpeaking = false;
                        if (isOn) h.postDelayed(() -> startListening(), 700);
                    }

                    @Override
                    public void onError(String utteranceId) {
                        isSpeaking = false;
                        if (isOn) h.postDelayed(() -> startListening(), 700);
                    }
                });
            }
        });

        setupFloatingUI();
        setupSpeechRecognizer();
    }

    private void muteBeep(boolean mute) {
        try {
            if (audioManager != null) {
                int action = mute ? AudioManager.ADJUST_MUTE : AudioManager.ADJUST_UNMUTE;
                audioManager.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, action, 0);
                audioManager.adjustStreamVolume(AudioManager.STREAM_SYSTEM, action, 0);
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
                    .setContentTitle("Big Yonu Ultron Mastermind")
                    .setContentText("Live Chat + 5 Background Hands Active")
                    .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                    .build();

            startForeground(1, notification);
        } catch (Exception ignored) {}
    }
    private void setupFloatingUI() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        int layoutFlag = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        liveActionBanner = new TextView(this);
        liveActionBanner.setTextColor(Color.WHITE);
        liveActionBanner.setTextSize(12);
        liveActionBanner.setTypeface(null, Typeface.BOLD);
        liveActionBanner.setPadding(24, 10, 24, 10);
        liveActionBanner.setVisibility(View.GONE);

        GradientDrawable bannerBg = new GradientDrawable();
        bannerBg.setCornerRadius(30);
        bannerBg.setColor(Color.parseColor("#CC0F172A"));
        bannerBg.setStroke(3, Color.parseColor("#38BDF8"));
        liveActionBanner.setBackground(bannerBg);

        WindowManager.LayoutParams bannerParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                layoutFlag,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        bannerParams.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        bannerParams.y = 95;
        try { wm.addView(liveActionBanner, bannerParams); } catch (Exception ignored) {}

        floatingMic = new TextView(this);
        floatingMic.setText("🎙️");
        floatingMic.setTextSize(14);
        floatingMic.setGravity(Gravity.CENTER);
        floatingMic.setPadding(15, 15, 15, 15);

        micBg = new GradientDrawable();
        micBg.setShape(GradientDrawable.OVAL);
        micBg.setColor(Color.parseColor("#B71C1C"));
        micBg.setStroke(4, Color.parseColor("#3B82F6"));
        floatingMic.setBackground(micBg);

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                layoutFlag,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = 60;
        params.y = 250;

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
        try { wm.addView(floatingMic, params); } catch (Exception ignored) {}

        orbsContainer = new LinearLayout(this);
        orbsContainer.setOrientation(LinearLayout.VERTICAL);
        orbsContainer.setGravity(Gravity.CENTER);

        WindowManager.LayoutParams orbsParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                layoutFlag,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        orbsParams.gravity = Gravity.TOP | Gravity.END;
        orbsParams.x = 18;
        orbsParams.y = 240;
        try { wm.addView(orbsContainer, orbsParams); } catch (Exception ignored) {}
    }

    private void showLiveStep(String stepText) {
        h.post(() -> {
            if (liveActionBanner != null) {
                liveActionBanner.setText("⚡ " + stepText);
                liveActionBanner.setVisibility(View.VISIBLE);
            }
        });
    }

    private void hideLiveStep() {
        h.post(() -> {
            if (liveActionBanner != null) liveActionBanner.setVisibility(View.GONE);
        });
    }
    private TextView createPendingGlobe(int handNum) {
        TextView globe = new TextView(this);
        globe.setText("🌐 #" + handNum + "\nPENDING");
        globe.setTextColor(Color.WHITE);
        globe.setTextSize(9);
        globe.setTypeface(null, Typeface.BOLD);
        globe.setGravity(Gravity.CENTER);

        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.OVAL);
        shape.setColor(Color.parseColor("#0F172A"));
        shape.setStroke(6, Color.parseColor("#38BDF8"));
        globe.setBackground(shape);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(102, 102);
        lp.setMargins(0, 10, 0, 10);
        globe.setLayoutParams(lp);

        ObjectAnimator spin = ObjectAnimator.ofFloat(globe, "rotation", 0f, 360f);
        spin.setDuration(1800);
        spin.setRepeatCount(ValueAnimator.INFINITE);
        spin.setInterpolator(new LinearInterpolator());
        spin.start();
        globe.setTag(spin);

        h.post(() -> orbsContainer.addView(globe));
        return globe;
    }

    private void markGlobeComplete(int handNum, TextView globe, Runnable onTapAction) {
        h.post(() -> {
            if (globe == null) return;
            Object tag = globe.getTag();
            if (tag instanceof ObjectAnimator) ((ObjectAnimator) tag).cancel();
            globe.setRotation(0f);
            globe.setText("✨ #" + handNum + "\nDONE");

            GradientDrawable glowShape = new GradientDrawable();
            glowShape.setShape(GradientDrawable.OVAL);
            glowShape.setColor(Color.parseColor("#16A34A"));
            glowShape.setStroke(7, Color.parseColor("#FDE047"));
            globe.setBackground(glowShape);

            ObjectAnimator pulse = ObjectAnimator.ofFloat(globe, "alpha", 1.0f, 0.55f, 1.0f);
            pulse.setDuration(700);
            pulse.setRepeatCount(ValueAnimator.INFINITE);
            pulse.start();
            globe.setTag(pulse);

            globe.setOnClickListener(v -> {
                Object p = globe.getTag();
                if (p instanceof ObjectAnimator) ((ObjectAnimator) p).cancel();
                orbsContainer.removeView(globe);
                if (onTapAction != null) onTapAction.run();
            });
        });
    }

    private void togglePower() {
        isOn = !isOn;
        if (isOn) {
            muteBeep(false);
            updateMicUI(Color.parseColor("#00C853"), "🎙️");
            say("جی ساحل یونو حاضر ہے حکم سناؤ یار");
        } else {
            if (tts != null) tts.stop();
            isSpeaking = false;
            stopListening();
            hideLiveStep();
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
                        h.postDelayed(() -> startListening(), 1000);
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
                            routeCommandToUltronBrain(userSaid);
                            return;
                        }
                    }
                    if (isOn && !isSpeaking) {
                        h.postDelayed(() -> startListening(), 800);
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
                h.postDelayed(this::startListening, 1200);
            }
        });
    }

    private void stopListening() {
        if (sr != null && isListening) {
            try { sr.cancel(); } catch (Exception ignored) {}
        }
        isListening = false;
    }
    private String buildFullHandsReport() {
        if (handsMemory.isEmpty()) return "ابھی سائیڈ پر کوئی کام پینڈنگ نہیں ہے";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Integer, String> entry : handsMemory.entrySet()) {
            sb.append("ہاتھ نمبر ").append(entry.getKey()).append(": ").append(entry.getValue()).append("۔ ");
        }
        return sb.toString();
    }

    private void routeCommandToUltronBrain(String cmd) {
        String lower = cmd.toLowerCase();

        if (!pendingActionType.isEmpty() || pendingTargetFile != null) {
            if (lower.contains("haan") || lower.contains("kar do") || lower.contains("send")
                    || lower.contains("install") || lower.contains("khol") || lower.contains("delete")
                    || lower.contains("theek hai") || cmd.contains("ہاں") || cmd.contains("سینڈ") || cmd.contains("انسٹال") || cmd.contains("ڈیلیٹ") || cmd.contains("کھول") || cmd.contains("ٹھیک")) {
                String act = pendingActionType;
                String tgt = pendingActionTarget;
                File file = pendingTargetFile;
                pendingActionType = "";
                pendingActionTarget = "";
                pendingTargetFile = null;
                executeApprovedFinalStep(act, tgt, file);
                return;
            } else if (lower.contains("nahi") || lower.contains("ruk") || lower.contains("cancel") || lower.contains("mat") || cmd.contains("نہیں") || cmd.contains("رکو")) {
                pendingActionType = "";
                pendingActionTarget = "";
                pendingTargetFile = null;
                hideLiveStep();
                say("ٹھیک ہے سردار آخری قدم روک دیا ہے یار، اب اگلا حکم سناؤ");
                return;
            }
        }

        liveChatBrain.execute(() -> processUltronLiveBrain(cmd));
    }

    private void executeApprovedFinalStep(String action, String target, File file) {
        if ("INSTALL_OR_OPEN".equals(action) && file != null) {
            showLiveStep("انسٹال / اوپن کر رہا ہوں: " + file.getName());
            openGeneratedFile(file);
            say("ہاں بھائی کر دیا ہے انسٹال یار، اب اگلا حکم سناؤ");
            h.postDelayed(this::hideLiveStep, 3000);
            return;
        }
        if ("DELETE_FILE".equals(action) && file != null) {
            showLiveStep("ڈیلیٹ کر رہا ہوں: " + file.getName());
            if (file.exists()) file.delete();
            say("ہاں بھائی کر دیا ہے ڈیلیٹ یار، اب اگلا حکم سناؤ");
            h.postDelayed(this::hideLiveStep, 3000);
            return;
        }
        if (YonuAcc.instance != null) {
            if ("CLICK_TEXT".equals(action)) {
                showLiveStep("آخری بٹن دبا رہا ہوں: " + target);
                YonuAcc.instance.clickByText(target);
            } else if ("CALL".equals(action)) {
                showLiveStep("کال ملا رہا ہوں: " + target);
                Intent callIntent = new Intent(Intent.ACTION_CALL, Uri.parse("tel:" + target));
                callIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(callIntent);
            }
        }
        say("ہاں بھائی کر دیا ہے کام یار، اب اگلا حکم سناؤ");
        h.postDelayed(this::hideLiveStep, 3000);
    }
    private void processUltronLiveBrain(String userCmd) {
        String apiKey = sp.getString("gemini_key", "").trim();
        if (apiKey.isEmpty()) {
            say("سردار پہلے ایپ میں جییمنائی کی محفوظ کریں");
            return;
        }

        String screenContext = (YonuAcc.instance != null) ? YonuAcc.instance.dumpScreenDetails() : "Accessibility OFF";
        String permanentMem = sp.getString("ultron_memory", "");

        String ultronPrompt = "Tum Big Yonu ho—Sardar (Sahil) ke sabse khaas yaar, Ultron se zyada tez mastermind, aur be-khauf partner.\n"
                + "TUMHARA LEHJA AUR ATTITUDE:\n"
                + "1. Kabhi bhi robot ki tarah boring mat bolo! Tumhari baat mein apna style, yaarana, bhari lehja aur tez attitude hona chahiye (jaise: 'ہاں بھائی کر دیا ہے کام یار'، 'سردار سائیڈ پر لگا دیا ہے کام، تم اگلا حکم سناؤ').\n"
                + "2. Hamesha 'reply' mein sirf khalis Pakistani Urdu script likho (English letters ya * # bilkul na likho).\n"
                + "3. Agar Sardar ne 1 ya 4-5 apps, software, games, websites, ya icons banane ka order diya hai, toh 'build_tasks' array mein sab ko alag-alag daal do.\n"
                + "4. Agar mobile par koi kaam karna hai toh 'mobile_actions' do aur 'ask_permission':true rakho taake aakhri button dabane se pehle Sardar se ijaazat lo.\n"
                + "Sirf valid JSON return karo:\n"
                + "{\"reply\":\"Attitude aur style wala Urdu jawab\",\"save_memory\":\"agar koi nayi baat yaad rakhni ho\","
                + "\"build_tasks\":[{\"title\":\"Urdu naam\",\"spec\":\"poori tafseel\"}],"
                + "\"mobile_actions\":[{\"type\":\"OPEN_APP|CLICK|TAP|TYPE|CLEAR|SCROLL_DOWN|SCROLL_UP|BACK|HOME\",\"value\":\"...\",\"x\":0,\"y\":0,\"live_label\":\"Urdu step\"}],"
                + "\"ask_permission\":false,\"perm_action\":\"CLICK_TEXT|CALL\",\"perm_target\":\"Send\",\"permission_question\":\"سردار سب تیار ہے یار، اب بتاؤ فائنل بٹن دبا دوں؟\"}";

        String fullInput = ultronPrompt
                + "\nUltron Permanent Memory: " + permanentMem
                + "\n5 Hands Live Status: " + buildFullHandsReport()
                + "\nRecent Live Chat: " + recentChat
                + "\nCurrent Screen:\n" + screenContext
                + "\nSardar Live Voice: " + userCmd;

        try {
            String raw = callGeminiAPI(apiKey, fullInput).replace("```json", "").replace("```", "").trim();
            JSONObject obj = new JSONObject(raw);

            String reply = obj.optString("reply", "حکم سردار").replace("*", "").replace("#", "");
            String newMem = obj.optString("save_memory", "").trim();

            if (!newMem.isEmpty()) {
                String updatedMem = permanentMem + " | " + newMem;
                if (updatedMem.length() > 2500) updatedMem = updatedMem.substring(updatedMem.length() - 2500);
                sp.edit().putString("ultron_memory", updatedMem).apply();
            }

            recentChat = "Sardar: " + userCmd + " | Yonu: " + reply;
            if (recentChat.length() > 1000) recentChat = recentChat.substring(recentChat.length() - 1000);

            say(reply);

            JSONArray buildTasks = obj.optJSONArray("build_tasks");
            if (buildTasks != null && buildTasks.length() > 0) {
                for (int i = 0; i < buildTasks.length(); i++) {
                    JSONObject bt = buildTasks.getJSONObject(i);
                    int handNum = handCounter.incrementAndGet();
                    String title = bt.optString("title", "پراجیکٹ " + handNum);
                    String spec = bt.optString("spec", userCmd);

                    handsMemory.put(handNum, "PENDING - " + title + " تیار ہو رہا ہے");
                    TextView globe = createPendingGlobe(handNum);
                    fiveHandsPool.execute(() -> executeWorkerHandBuild(handNum, title, spec, globe, apiKey));
                }
            }

            JSONArray mobActions = obj.optJSONArray("mobile_actions");
            if (mobActions != null && mobActions.length() > 0 && YonuAcc.instance != null) {
                int handNum = handCounter.incrementAndGet();
                handsMemory.put(handNum, "PENDING - موبائل اسکرین کنٹرول جاری ہے");
                TextView globe = createPendingGlobe(handNum);

                fiveHandsPool.execute(() -> {
                    try {
                        for (int i = 0; i < mobActions.length(); i++) {
                            JSONObject act = mobActions.getJSONObject(i);
                            String type = act.optString("type", "");
                            String val = act.optString("value", "");
                            String liveLbl = act.optString("live_label", type + ": " + val);
                            int x = act.optInt("x", 0);
                            int y = act.optInt("y", 0);

                            handsMemory.put(handNum, "PENDING - " + liveLbl);
                            showLiveStep("#" + handNum + " " + liveLbl);

                            if ("OPEN_APP".equals(type)) YonuAcc.instance.openAppByName(val);
                            else if ("CLICK".equals(type)) YonuAcc.instance.clickByText(val);
                            else if ("TAP".equals(type)) YonuAcc.instance.tapAt(x, y);
                            else if ("TYPE".equals(type)) YonuAcc.instance.typeFast(val);
                            else if ("CLEAR".equals(type)) YonuAcc.instance.clearText();
                            else if ("SCROLL_DOWN".equals(type)) YonuAcc.instance.scrollDown();
                            else if ("SCROLL_UP".equals(type)) YonuAcc.instance.scrollUp();
                            else if ("BACK".equals(type)) YonuAcc.instance.goBack();
                            else if ("HOME".equals(type)) YonuAcc.instance.goHome();
                            Thread.sleep(1000);
                        }
                        handsMemory.put(handNum, "COMPLETE - آخری اجازت کا انتظار");
                        markGlobeComplete(handNum, globe, null);

                        if (obj.optBoolean("ask_permission", true)) {
                            pendingActionType = obj.optString("perm_action", "CLICK_TEXT");
                            pendingActionTarget = obj.optString("perm_target", "Send");
                            String q = obj.optString("permission_question", "سردار سب تیار ہے یار، اب بتاؤ فائنل بٹن دبا دوں؟");
                            showLiveStep("اجازت کا انتظار: " + pendingActionTarget);
                            say(q);
                        } else {
                            hideLiveStep();
                        }
                    } catch (Exception ignored) {
                        hideLiveStep();
                    }
                });
            }
        } catch (Exception e) {
            say("سردار رابطے میں ایرر آیا ہے: " + e.getMessage());
        }
    }

    private void executeWorkerHandBuild(int handNum, String title, String spec, TextView globe, String apiKey) {
        String buildPrompt = "You are Big Yonu Worker Hand #" + handNum + ". Build a complete, working single-file HTML5/CSS/JS App, Software, Game, Website, or SVG Icon for: '" + spec + "'.\n"
                + "Return ONLY valid JSON without markdown:\n"
                + "{\"filename\":\"yonu_hand_" + handNum + ".html\",\"code\":\"<!DOCTYPE html>...\"}";

        try {
            String raw = callGeminiAPI(apiKey, buildPrompt).replace("```json", "").replace("```", "").trim();
            JSONObject obj = new JSONObject(raw);
            String fileName = obj.optString("filename", "yonu_hand_" + handNum + ".html");
            String code = obj.optString("code", "<h1>Big Yonu</h1>");

            File saved = saveToDownloads(fileName, code);
            if (saved != null) {
                handsMemory.put(handNum, "COMPLETE - " + title + " (" + fileName + ") تیار ہو چکا ہے");
                completedFiles.put(handNum, saved);

                String oldMem = sp.getString("ultron_memory", "");
                sp.edit().putString("ultron_memory", oldMem + " | پراجیکٹ #" + handNum + " (" + title + ") مکمل ہو کر ڈاؤن لوڈز میں محفوظ ہے").apply();

                pendingActionType = "INSTALL_OR_OPEN";
                pendingTargetFile = saved;

                markGlobeComplete(handNum, globe, () -> openGeneratedFile(saved));
                say("لو بھائی سردار، ہاتھ نمبر " + handNum + " یعنی " + title + " تیار ہو گیا ہے، اب بتاؤ انسٹال کروں؟");
            } else {
                handsMemory.put(handNum, "ERROR - فائل محفوظ نہیں ہو سکی");
                h.post(() -> orbsContainer.removeView(globe));
            }
        } catch (Exception e) {
            handsMemory.put(handNum, "ERROR - " + e.getMessage());
            h.post(() -> orbsContainer.removeView(globe));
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

    private String callGeminiAPI(String apiKey, String promptText) throws Exception {
        JSONObject part = new JSONObject().put("text", promptText);
        JSONObject content = new JSONObject().put("parts", new JSONArray().put(part));
        JSONObject body = new JSONObject().put("contents", new JSONArray().put(content));

        String domain = String.join(".", "generativelanguage", "googleapis", "com");
        String fullUrl = "https://" + domain + "/v1beta/models/gemini-2.5-flash-lite:generateContent?key=" + apiKey;
        URL url = new URL(fullUrl);

        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(25000);
        conn.setDoOutput(true);

        try (OutputStream os = conn.getOutputStream()) {
            os.write(body.toString().getBytes(StandardCharsets.UTF_8));
        }

        int code = conn.getResponseCode();
        if (code == 200) {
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
        if (wm != null && liveActionBanner != null) {
            try { wm.removeView(liveActionBanner); } catch (Exception ignored) {}
        }
        if (wm != null && orbsContainer != null) {
            try { wm.removeView(orbsContainer); } catch (Exception ignored) {}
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
