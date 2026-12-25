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
import android.util.Base64;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.LinearInterpolator;
import android.widget.ImageView;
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

    private static final String LOCKED_GEMINI_MODEL = "gemini-2.5-flash-lite";

    private WindowManager wm;
    private ImageView floatingJerry;
    private TextView liveActionBanner;
    private GradientDrawable jerryBorderBg;
    private LinearLayout orbsContainer;

    private SpeechRecognizer sr;
    private TextToSpeech tts;
    private AudioManager audioManager;
    private PowerManager.WakeLock wakeLock;
    private final Handler h = new Handler(Looper.getMainLooper());
    private SharedPreferences sp;

    private final ExecutorService liveChatBrain = Executors.newSingleThreadExecutor();
    private final ExecutorService fiveHandsPool = Executors.newFixedThreadPool(5);

    private boolean isOn = false;
    private boolean isSpeaking = false;
    private boolean isListening = false;

    private float initialX, initialY, initialTouchX, initialTouchY;
    private String recentChat = "";

    private final AtomicInteger handCounter = new AtomicInteger(0);
    private final ConcurrentHashMap<Integer, String> handsMemory = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Integer, File> completedFiles = new ConcurrentHashMap<>();

    private String pendingActionType = "";
    private String pendingActionTarget = "";
    private String pendingExtraPayload = "";
    private String pendingExtraTitle = "";
    private File pendingTargetFile = null;    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        startSafeForeground();
        acquireSafeWakeLock();
        sp = getSharedPreferences("YonuBrainVault", MODE_PRIVATE);
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);

        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                int res = tts.setLanguage(new Locale("ur", "PK"));
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(new Locale("hi", "IN"));
                }
                tts.setPitch(0.95f);
                tts.setSpeechRate(1.12f);

                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override
                    public void onStart(String utteranceId) {
                        isSpeaking = true;
                        h.post(() -> stopListening());
                    }

                    @Override
                    public void onDone(String utteranceId) {
                        isSpeaking = false;
                        if (isOn) h.postDelayed(() -> startListening(), 350);
                    }

                    @Override
                    public void onError(String utteranceId) {
                        isSpeaking = false;
                        if (isOn) h.postDelayed(() -> startListening(), 350);
                    }
                });
            }
        });

        setupFloatingUI();
        setupSpeechRecognizer();
    }

    private void acquireSafeWakeLock() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BigYonu:MicLock");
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
                    .setContentTitle("Big Yonu Universal Mastermind")
                    .setContentText("Fast Gemini 2.5 Flash Lite + 5 Agents Active")
                    .setSmallIcon(R.drawable.image_39086718)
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

        floatingJerry = new ImageView(this);
        floatingJerry.setImageResource(R.drawable.image_39086718);
        floatingJerry.setScaleType(ImageView.ScaleType.CENTER_CROP);
        floatingJerry.setPadding(6, 6, 6, 6);

        jerryBorderBg = new GradientDrawable();
        jerryBorderBg.setShape(GradientDrawable.OVAL);
        jerryBorderBg.setColor(Color.parseColor("#1E293B"));
        jerryBorderBg.setStroke(6, Color.parseColor("#EF4444"));
        floatingJerry.setBackground(jerryBorderBg);
        floatingJerry.setClipToOutline(true);

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                145,
                145,
                layoutFlag,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = 60;
        params.y = 250;

        floatingJerry.setOnTouchListener((v, event) -> {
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
                    wm.updateViewLayout(floatingJerry, params);
                    return true;
                case MotionEvent.ACTION_UP:
                    if (Math.abs(event.getRawX() - initialTouchX) < 12 && Math.abs(event.getRawY() - initialTouchY) < 12) {
                        togglePower();
                    }
                    return true;
            }
            return false;
        });
        try { wm.addView(floatingJerry, params); } catch (Exception ignored) {}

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
        globe.setText("⚙️ #" + handNum + "\nWORKING");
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
        spin.setDuration(1400);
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
            globe.setText("✅ #" + handNum + "\nDONE");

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
            updateJerryBorder(Color.parseColor("#22C55E"));
            say("Ji Sahil, Yonu haazir hai.");
        } else {
            if (tts != null) tts.stop();
            isSpeaking = false;
            stopListening();
            hideLiveStep();
            updateJerryBorder(Color.parseColor("#EF4444"));
        }
    }

    private void updateJerryBorder(int borderColor) {
        h.post(() -> {
            if (floatingJerry != null && jerryBorderBg != null) {
                jerryBorderBg.setStroke(6, borderColor);
                floatingJerry.setBackground(jerryBorderBg);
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
                    updateJerryBorder(Color.parseColor("#22C55E"));
                }

                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float v) {}
                @Override public void onBufferReceived(byte[] b) {}

                @Override
                public void onEndOfSpeech() {
                    isListening = false;
                    updateJerryBorder(Color.parseColor("#F59E0B"));
                }

                @Override public void onPartialResults(Bundle b) {}
                @Override public void onEvent(int i, Bundle b) {}

                @Override
                public void onError(int e) {
                    isListening = false;
                    if (!isOn) {
                        updateJerryBorder(Color.parseColor("#EF4444"));
                        return;
                    }
                    if (e == SpeechRecognizer.ERROR_CLIENT || e == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                        setupSpeechRecognizer();
                    }
                    if (!isSpeaking) {
                        h.postDelayed(() -> startListening(), 500);
                    }
                }

                @Override
                public void onResults(Bundle r) {
                    isListening = false;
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
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ur-PK");
                i.putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false);
                sr.startListening(i);
                isListening = true;
            } catch (Exception e) {
                isListening = false;
                h.postDelayed(this::startListening, 600);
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
        if (handsMemory.isEmpty()) return "Abhi side par koi kaam pending nahi hai";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Integer, String> entry : handsMemory.entrySet()) {
            sb.append("Agent ").append(entry.getKey()).append(": ").append(entry.getValue()).append("; ");
        }
        return sb.toString();
    }

    private void routeCommandToUltronBrain(String cmd) {
        String lower = cmd.toLowerCase();

        if (!pendingActionType.isEmpty() || pendingTargetFile != null) {
            if (lower.contains("haan") || lower.contains("kar do") || lower.contains("send")
                    || lower.contains("install") || lower.contains("khol") || lower.contains("delete")
                    || lower.contains("push") || lower.contains("theek hai") || lower.contains("yes")
                    || cmd.contains("ہاں") || cmd.contains("بھیج") || cmd.contains("انسٹال") || cmd.contains("کر دو")) {
                String act = pendingActionType;
                String tgt = pendingActionTarget;
                String payload = pendingExtraPayload;
                String title = pendingExtraTitle;
                File file = pendingTargetFile;

                pendingActionType = "";
                pendingActionTarget = "";
                pendingExtraPayload = "";
                pendingExtraTitle = "";
                pendingTargetFile = null;

                executeApprovedFinalStep(act, tgt, payload, title, file);
                return;
            } else if (lower.contains("nahi") || lower.contains("ruk") || lower.contains("cancel")
                    || lower.contains("no") || cmd.contains("نہیں")) {
                pendingActionType = "";
                pendingActionTarget = "";
                pendingExtraPayload = "";
                pendingExtraTitle = "";
                pendingTargetFile = null;
                hideLiveStep();
                say("Theek hai Sahil, Master Vault ne aakhri qadam rok diya hai. Agla hukam sunao.");
                return;
            }
        }

        showLiveStep("Soch raha hoon...");
        liveChatBrain.execute(() -> processUltronLiveBrain(cmd));
    }
    private void executeApprovedFinalStep(String action, String target, String payload, String title, File file) {
        if ("GITHUB_PUSH".equals(action)) {
            showLiveStep("GitHub par code push ho raha hai: " + target);
            fiveHandsPool.execute(() -> {
                boolean ok = pushFileToGitHub(target, payload, title);
                hideLiveStep();
                if (ok) {
                    say("Sahil, GitHub par " + target + " kamyabi se push ho gaya hai. Kya agla step shuru karoon?");
                } else {
                    say("Sahil, GitHub push mein masla aaya. Check karein ke app mein GitHub Token mehfooz hai ya nahi.");
                }
            });
            return;
        }
        if ("INSTALL_OR_OPEN".equals(action) && file != null) {
            showLiveStep("Open kar raha hoon: " + file.getName());
            openGeneratedFile(file);
            say("Sahil, file khol di hai. Kya agla kaam shuru karoon?");
            h.postDelayed(this::hideLiveStep, 2500);
            return;
        }
        if ("DELETE_FILE".equals(action) && file != null) {
            showLiveStep("Delete kar raha hoon: " + file.getName());
            if (file.exists()) file.delete();
            say("Sahil, file delete kar di hai. Agla hukam sunao.");
            h.postDelayed(this::hideLiveStep, 2500);
            return;
        }
        if (YonuAcc.instance != null) {
            if ("CLICK_TEXT".equals(action)) {
                showLiveStep("Button daba raha hoon: " + target);
                YonuAcc.instance.clickByText(target);
            } else if ("CALL".equals(action)) {
                showLiveStep("Call mila raha hoon: " + target);
                Intent callIntent = new Intent(Intent.ACTION_CALL, Uri.parse("tel:" + target));
                callIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(callIntent);
            }
            say("Sahil, yeh qadam mukammal ho gaya hai. Agla hukam sunao.");
            h.postDelayed(this::hideLiveStep, 2500);
        }
    }

    private void processUltronLiveBrain(String userCmd) {
        String apiKey = sp.getString("gemini_key", "").trim();
        if (apiKey.isEmpty()) {
            hideLiveStep();
            say("Sahil, pehle app mein apni Gemini API key mehfooz karein.");
            return;
        }

        String screenContext = (YonuAcc.instance != null) ? YonuAcc.instance.dumpScreenDetails() : "Accessibility OFF";
        String permanentMem = sp.getString("ultron_memory", "");

        String ultronPrompt = "Tum Big Yonu ho—Sahil ke wafadar, tez-tareen AI Mastermind aur Universal Factory Master. "
                + "1. Kabhi robot ki tarah boring mat bolo; natural, pur-aitemad aur respectful Roman Urdu mein jawab do taake Urdu awaz bilkul saaf bole. "
                + "2. Har jawab chota, seedha aur tez rakho, aur har kaam ke end par Sahil se aglay step ki confirmation maango. "
                + "3. Agar Sahil koi website, app code, ya project banane ko kahe toh 'build_tasks' mein task daalo. "
                + "4. Agar Sahil GitHub par koi file/code push karne ko kahe toh 'github_push' mein file path, code, aur commit message do. "
                + "5. Agar mobile screen par kaam karna ho toh 'mobile_actions' do aur 'ask_permission':true rakho taake Master Vault pehle Sahil se ijazat le. "
                + "Sirf valid JSON return karo (bina markdown ke):\n"
                + "{\"reply\":\"Roman Urdu jawab\",\"save_memory\":\"agar koi nayi baat yaad rakhni ho warna khali\","
                + "\"build_tasks\":[{\"title\":\"ProjectNaam\",\"spec\":\"poori tafseel\"}],"
                + "\"github_push\":{\"path\":\"folder/file.html\",\"content\":\"full code\",\"message\":\"commit msg\"},"
                + "\"mobile_actions\":[{\"type\":\"OPEN_APP|CLICK|TAP|TYPE|CLEAR|SCROLL_DOWN|SCROLL_UP|BACK|HOME\",\"val\":\"value\",\"x\":0,\"y\":0,\"live_lbl\":\"step\"}],"
                + "\"ask_permission\":false,\"perm_action\":\"CLICK_TEXT|CALL\",\"perm_target\":\"Send\",\"permission_question\":\"Sahil, sab tayyar hai, kya aakhri button daba doon?\"}";

        String fullInput = ultronPrompt
                + "\nMemory: " + permanentMem
                + "\nActive Agents: " + buildFullHandsReport()
                + "\nRecent Chat: " + recentChat
                + "\nCurrent Screen: " + screenContext
                + "\nSahil Said: " + userCmd;
        try {
            String raw = callGeminiAPI(apiKey, fullInput)
                    .replace("```json", "")
                    .replace("```", "")
                    .trim();

            JSONObject obj = new JSONObject(raw);
            String reply = obj.optString("reply", "Ji Sahil, hukam.").replace("*", "").replace("#", "");
            String newMem = obj.optString("save_memory", "").trim();

            if (!newMem.isEmpty()) {
                String updatedMem = permanentMem + " | " + newMem;
                if (updatedMem.length() > 2500) updatedMem = updatedMem.substring(updatedMem.length() - 2500);
                sp.edit().putString("ultron_memory", updatedMem).apply();
            }

            recentChat = "Sahil: " + userCmd + " | Yonu: " + reply;
            if (recentChat.length() > 1000) recentChat = recentChat.substring(recentChat.length() - 1000);

            hideLiveStep();
            say(reply);

            JSONArray buildTasks = obj.optJSONArray("build_tasks");
            if (buildTasks != null && buildTasks.length() > 0) {
                for (int i = 0; i < buildTasks.length(); i++) {
                    JSONObject bt = buildTasks.getJSONObject(i);
                    int handNum = handCounter.incrementAndGet();
                    String title = bt.optString("title", "Project_" + handNum);
                    String spec = bt.optString("spec", userCmd);

                    handsMemory.put(handNum, "WORKING - " + title);
                    TextView globe = createPendingGlobe(handNum);
                    fiveHandsPool.execute(() -> executeWorkerHandBuild(handNum, title, spec, globe, apiKey));
                }
            }

            JSONObject ghPush = obj.optJSONObject("github_push");
            if (ghPush != null && !ghPush.optString("path", "").isEmpty()) {
                pendingActionType = "GITHUB_PUSH";
                pendingActionTarget = ghPush.optString("path");
                pendingExtraPayload = ghPush.optString("content", "");
                pendingExtraTitle = ghPush.optString("message", "Auto-update by Big Yonu");
                showLiveStep("Vault Lock: GitHub Push Ijazat (" + pendingActionTarget + ")");
                say("Sahil, " + pendingActionTarget + " ka code tayyar hai. Kya main isay GitHub par push kar doon?");
            }

            JSONArray mobActions = obj.optJSONArray("mobile_actions");
            if (mobActions != null && mobActions.length() > 0 && YonuAcc.instance != null) {
                int handNum = handCounter.incrementAndGet();
                handsMemory.put(handNum, "WORKING - Screen Autopilot");
                TextView globe = createPendingGlobe(handNum);

                fiveHandsPool.execute(() -> {
                    try {
                        for (int i = 0; i < mobActions.length(); i++) {
                            JSONObject act = mobActions.getJSONObject(i);
                            String type = act.optString("type", "");
                            String val = act.optString("val", "");
                            String liveLbl = act.optString("live_lbl", type + ": " + val);
                            int x = act.optInt("x", 0);
                            int y = act.optInt("y", 0);

                            handsMemory.put(handNum, "WORKING - " + liveLbl);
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
                            Thread.sleep(700);
                        }
                        handsMemory.put(handNum, "COMPLETE - Aakhri Ijazat Ka Intezar");
                        markGlobeComplete(handNum, globe, null);

                        if (obj.optBoolean("ask_permission", true)) {
                            pendingActionType = obj.optString("perm_action", "CLICK_TEXT");
                            pendingActionTarget = obj.optString("perm_target", "Send");
                            String q = obj.optString("permission_question", "Sahil, sab tayyar hai, kya aakhri button daba doon?");
                            showLiveStep("Vault Lock: " + pendingActionTarget);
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
            hideLiveStep();
            say("Sahil, rabte mein masla aaya: " + e.getMessage());
        }
    }
    private void executeWorkerHandBuild(int handNum, String title, String spec, TextView globe, String apiKey) {
        String buildPrompt = "You are Big Yonu Worker Agent #" + handNum + ". Build a complete, clean, working single-file HTML5/JS app or tool. "
                + "Return ONLY valid JSON without markdown:\n"
                + "{\"filename\":\"yonu_agent_" + handNum + ".html\",\"code\":\"...\"}";

        try {
            String raw = callGeminiAPI(apiKey, buildPrompt + "\nTask: " + title + " - " + spec)
                    .replace("```json", "")
                    .replace("```", "")
                    .trim();
            JSONObject obj = new JSONObject(raw);
            String fileName = obj.optString("filename", "yonu_agent_" + handNum + ".html");
            String code = obj.optString("code", "<h1>Big Yonu</h1>");

            File saved = saveToDownloads(fileName, code);
            if (saved != null) {
                handsMemory.put(handNum, "COMPLETE - " + title + " (" + fileName + ")");
                completedFiles.put(handNum, saved);

                String oldMem = sp.getString("ultron_memory", "");
                sp.edit().putString("ultron_memory", oldMem + " | Agent #" + handNum + " (" + title + ") built").apply();

                pendingActionType = "INSTALL_OR_OPEN";
                pendingTargetFile = saved;

                markGlobeComplete(handNum, globe, () -> openGeneratedFile(saved));
                say("Sahil, Agent " + handNum + " ne " + title + " tayyar kar diya hai. Kya main isay khol kar dikhaoon?");
            } else {
                handsMemory.put(handNum, "ERROR - File save nahi ho saki");
                h.post(() -> orbsContainer.removeView(globe));
            }
        } catch (Exception e) {
            handsMemory.put(handNum, "ERROR - " + e.getMessage());
            h.post(() -> orbsContainer.removeView(globe));
        }
    }

    private boolean pushFileToGitHub(String filePath, String content, String commitMsg) {
        try {
            String token = sp.getString("github_token", "").trim();
            String repo = sp.getString("github_repo", "Sahil746-svg/bigYonu-").trim();
            if (token.isEmpty()) return false;

        String apiUrl = "https://" + String.join(".", "api", "github", "com") + "/repos/" + repo + "/contents/" + filePath;
            String existingSha = "";

            try {
                HttpURLConnection getConn = (HttpURLConnection) new URL(apiUrl).openConnection();
                getConn.setRequestMethod("GET");
                getConn.setRequestProperty("Authorization", "Bearer " + token);
                getConn.setRequestProperty("Accept", "application/vnd.github+json");
                if (getConn.getResponseCode() == 200) {
                    BufferedReader br = new BufferedReader(new InputStreamReader(getConn.getInputStream(), StandardCharsets.UTF_8));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                    br.close();
                    existingSha = new JSONObject(sb.toString()).optString("sha", "");
                }
            } catch (Exception ignored) {}

            HttpURLConnection putConn = (HttpURLConnection) new URL(apiUrl).openConnection();
            putConn.setRequestMethod("PUT");
            putConn.setRequestProperty("Authorization", "Bearer " + token);
            putConn.setRequestProperty("Accept", "application/vnd.github+json");
            putConn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            putConn.setDoOutput(true);

            JSONObject body = new JSONObject();
            body.put("message", commitMsg);
            body.put("content", Base64.encodeToString(content.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
            if (!existingSha.isEmpty()) {
                body.put("sha", existingSha);
            }

            try (OutputStream os = putConn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }

            int code = putConn.getResponseCode();
            return (code == 200 || code == 201);
        } catch (Exception e) {
            return false;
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
        JSONObject genConfig = new JSONObject()
                .put("temperature", 0.4)
                .put("maxOutputTokens", 1200);

        JSONObject body = new JSONObject()
                .put("contents", new JSONArray().put(content))
                .put("generationConfig", genConfig);

    String endpoint = "https://" + String.join(".", "generativelanguage", "googleapis", "com") + "/v1beta/models/"
        
          + LOCKED_GEMINI_MODEL + ":generateContent?key=" + apiKey;

        HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(15000);
        conn.setDoOutput(true);

        try (OutputStream os = conn.getOutputStream()) {
            os.write(body.toString().getBytes(StandardCharsets.UTF_8));
        }

        int responseCode = conn.getResponseCode();
        if (responseCode == 200) {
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
            throw new Exception("API Code " + responseCode);
        }
    }

    private void say(String m) {
        isSpeaking = true;
        stopListening();
        h.removeCallbacksAndMessages(null);
        if (tts != null) {
            Bundle params = new Bundle();
            params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f);
            tts.speak(m, TextToSpeech.QUEUE_FLUSH, params, "YONUID");
        }
        long fallbackDelay = Math.max(3000, m.length() * 95L);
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
        h.removeCallbacksAndMessages(null);
        try {
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        } catch (Exception ignored) {}
        if (wm != null && floatingJerry != null) {
            try { wm.removeView(floatingJerry); } catch (Exception ignored) {}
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

