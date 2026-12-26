package com.bigyonu.agent;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.StrictMode;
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
    private String cachedWorkingModel = "";
    private static final long HEARTBEAT_INTERVAL_MS = 30L * 60L * 1000L;

    private WindowManager wm;
    private ImageView floatingJerry;
    private TextView liveActionBanner;
    private GradientDrawable jerryBorderBg;
    private LinearLayout orbsContainer;

    private SpeechRecognizer sr;
    private TextToSpeech tts;
    private AudioManager audioManager;
    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;
    private Handler h = new Handler(Looper.getMainLooper());
    private SharedPreferences sp;
    private SahilVaultDB vaultDB;

    private final ExecutorService liveChatBrain = Executors.newSingleThreadExecutor();
    private final ExecutorService tenHandsPool = Executors.newFixedThreadPool(10);
    private final ExecutorService screenActionQueue = Executors.newSingleThreadExecutor();

    private boolean isOn = false;
    private boolean isSpeaking = false;
    private boolean isListening = false;
    private float peakVoiceLoudness = 0f;

    private float initialX, initialY, initialTouchX, initialTouchY;
    private String recentChat = "";

    private final AtomicInteger handCounter = new AtomicInteger(0);
    private final ConcurrentHashMap<Integer, String> handsMemory = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Integer, File> completedFiles = new ConcurrentHashMap<>();

    private String pendingActionType = "";
    private String pendingActionTarget = "";
    private String pendingExtraPayload = "";
    private String pendingExtraTitle = "";
    private File pendingTargetFile = null;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        System.setProperty("java.net.preferIPv4Stack", "true");
        System.setProperty("http.keepAlive", "false");

        startSafeForeground();
        acquireSafeLocks();
        sp = getSharedPreferences("YonuBrainVault", MODE_PRIVATE);
        vaultDB = new SahilVaultDB(this);
        migrateOldMemoryIfNeeded();
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);

        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                int res = tts.setLanguage(new Locale("hi", "IN"));
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(new Locale("ur", "PK"));
                }
                tts.setPitch(0.98f);
                tts.setSpeechRate(0.94f);

                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override
                    public void onStart(String utteranceId) {
                        isSpeaking = true;
                        h.post(() -> {
                            stopListening();
                            updateJerryBorder(Color.parseColor("#38BDF8"));
                        });
                    }

                    @Override
                    public void onDone(String utteranceId) {
                        isSpeaking = false;
                        h.removeCallbacks(speechFallbackRunnable);
                        if (isOn) h.postDelayed(() -> startListening(), 850);
                    }

                    @Override
                    public void onError(String utteranceId) {
                        isSpeaking = false;
                        h.removeCallbacks(speechFallbackRunnable);
                        if (isOn) h.postDelayed(() -> startListening(), 850);
                    }
                });
            }
        });

        setupFloatingUI();
        setupSpeechRecognizer();
        startProactiveHeartbeat();
    }

    private void migrateOldMemoryIfNeeded() {
        String oldMem = sp.getString("ultron_memory", "");
        if (!oldMem.isEmpty() && !sp.getBoolean("vault_migrated", false)) {
            vaultDB.saveMemory(oldMem);
            sp.edit().putBoolean("vault_migrated", true).apply();
        }
    }

    private final Runnable heartbeatRunnable = new Runnable() {
        @Override
        public void run() {
            if (isOn && !isSpeaking) {
                String pendingTask = vaultDB.getPendingTaskAlert();
                if (pendingTask != null) {
                    say("(THINK) Ji Boss, yeh kaam abhi baqi hai: " + pendingTask + ". Ji Boss.");
                }
                if (vaultDB.getRawMemoryCount() >= 25) {
                    liveChatBrain.execute(() -> runNightlyMemoryCompression());
                }
            }
            h.postDelayed(this, HEARTBEAT_INTERVAL_MS);
        }
    };

    private void startProactiveHeartbeat() {
        h.removeCallbacks(heartbeatRunnable);
        h.postDelayed(heartbeatRunnable, HEARTBEAT_INTERVAL_MS);
    }

    private void acquireSafeLocks() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BigYonu:MicLock");
                wakeLock.acquire();
            }
            WifiManager wmNet = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wmNet != null) {
                wifiLock = wmNet.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "BigYonu:WifiLock");
                wifiLock.acquire();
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
                    .setContentText("Wazeer Mind - 30-Min Heartbeat Active")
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
        bannerParams.y = 85;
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
                145, 145, layoutFlag,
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
                        if (isOn && isSpeaking) {
                            triggerInstantBargeIn();
                        } else {
                            togglePower();
                        }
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

    private void triggerInstantBargeIn() {
        if (tts != null) tts.stop();
        isSpeaking = false;
        h.removeCallbacks(speechFallbackRunnable);
        h.removeCallbacksAndMessages(null);
        startProactiveHeartbeat();
        startListening();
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
    }    private TextView createPendingGlobe(int handNum) {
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

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(110, 110);
        lp.setMargins(0, 10, 0, 10);
        globe.setLayoutParams(lp);

        h.post(() -> {
            ObjectAnimator spin = ObjectAnimator.ofFloat(globe, "rotation", 0f, 360f);
            spin.setDuration(1400);
            spin.setRepeatCount(ValueAnimator.INFINITE);
            spin.setInterpolator(new LinearInterpolator());
            spin.start();
            globe.setTag(spin);
            if (orbsContainer != null) orbsContainer.addView(globe);
        });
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
                if (orbsContainer != null) orbsContainer.removeView(globe);
                if (onTapAction != null) onTapAction.run();
            });
        });
    }

    private void togglePower() {
        isOn = !isOn;
        if (isOn) {
            updateJerryBorder(Color.parseColor("#22C55E"));
            say("(HAPPY) Ji Boss.");
        } else {
            if (tts != null) tts.stop();
            isSpeaking = false;
            h.removeCallbacks(speechFallbackRunnable);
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
                    if (isSpeaking) {
                        stopListening();
                        return;
                    }
                    isListening = true;
                    peakVoiceLoudness = 0f;
                    updateJerryBorder(Color.parseColor("#22C55E"));
                }

                @Override
                public void onBeginningOfSpeech() {
                    peakVoiceLoudness = 0f;
                }

                @Override
                public void onRmsChanged(float rmsdB) {
                    if (rmsdB > peakVoiceLoudness) {
                        peakVoiceLoudness = rmsdB;
                    }
                }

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
                        h.postDelayed(() -> startListening(), 600);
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
                            String toneHint = (peakVoiceLoudness > 8.5f) ? "(TONE: Boss tez/gusse mein bol rahe hain)"
                                    : (peakVoiceLoudness < 4.5f) ? "(TONE: Boss dheeme/soft bol rahe hain)"
                                    : "(TONE: Boss normal andaaz mein bol rahe hain)";
                            routeCommandToUltronBrain(userSaid, toneHint);
                            return;
                        }
                    }
                    if (isOn && !isSpeaking) {
                        h.postDelayed(() -> startListening(), 500);
                    }
                }
            });
        } catch (Exception ignored) {}
    }

    private void startListening() {
        if (!isOn || isSpeaking || isListening) return;
        isListening = true;
        h.post(() -> {
            try {
                if (audioManager != null) {
                    audioManager.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_MUTE, 0);
                    audioManager.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_MUTE, 0);
                }
                if (sr == null) setupSpeechRecognizer();
                Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ur-PK");
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ur-PK");
                i.putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false);
                sr.startListening(i);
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

    private void routeCommandToUltronBrain(String cmd, String toneHint) {
        String lower = cmd.toLowerCase().trim();

        if (!pendingActionType.isEmpty() || pendingTargetFile != null) {
            if (lower.contains("haan") || lower.contains("kar do") || lower.contains("send")
                    || lower.contains("install") || lower.contains("khol") || lower.contains("delete")
                    || lower.contains("push") || lower.contains("upgrade") || lower.contains("theek hai")
                    || lower.contains("yes") || cmd.contains("جی") || cmd.contains("بھیج") || cmd.contains("کر دو")) {
                String act = pendingActionType;
                String tgt = pendingTargetFile != null ? pendingTargetFile.getName() : pendingActionTarget;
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
                say("(SOFT) Theek hai rok diya hai, Ji Boss.");
                return;
            }
        }

        if (runFastLocalReflex(lower)) {
            return;
        }

        boolean isHeavyTask = lower.contains("banao") || lower.contains("bana do") || lower.contains("website")
                || lower.contains("app") || lower.contains("software") || lower.contains("code")
                || lower.contains("github") || lower.contains("push") || lower.contains("upgrade")
                || lower.contains("feature") || lower.contains("project");

        if (isHeavyTask) {
            showLiveStep("Side par kaam shuru...");
            say("(THINK) Ji Boss, maine yeh kaam side par laga diya hai. Jab tak yeh banta hai, aap batayein aur kya chal raha hai?");
        }

        liveChatBrain.execute(() -> processUltronLiveBrain(cmd, toneHint, isHeavyTask));
    }

    private boolean runFastLocalReflex(String lower) {
        if (lower.contains("error hata") || lower.contains("bubble hata") || lower.contains("saaf karo") || lower.contains("clear")) {
            h.post(() -> {
                if (orbsContainer != null) orbsContainer.removeAllViews();
            });
            handsMemory.clear();
            say("(HAPPY) Saare error buttons hata diye hain Ji Boss.");
            return true;
        }
        if (YonuAcc.instance != null) {
            if (lower.equals("home") || lower.equals("home screen") || lower.contains("bahar aao")) {
                YonuAcc.instance.goHome();
                say("(HAPPY) Home screen par aa gaya hoon, Ji Boss.");
                return true;
            }
            if (lower.equals("back") || lower.equals("peeche jao")) {
                YonuAcc.instance.goBack();
                say("(SOFT) Peeche aa gaya hoon, Ji Boss.");
                return true;
            }
            if (lower.contains("scroll down") || lower.contains("neeche karo")) {
                YonuAcc.instance.scrollDown();
                say("(HAPPY) Neeche kar diya, Ji Boss.");
                return true;
            }
            if (lower.contains("scroll up") || lower.contains("oopar karo")) {
                YonuAcc.instance.scrollUp();
                say("(HAPPY) Oopar kar diya, Ji Boss.");
                return true;
            }
        }
        return false;
    }

    private void executeApprovedFinalStep(String action, String target, String payload, String title, File file) {
        if ("GITHUB_PUSH".equals(action)) {
            showLiveStep("GitHub par code push ho raha hai: " + target);
            tenHandsPool.execute(() -> {
                boolean ok = pushFileToGitHub(target, payload, title);
                hideLiveStep();
                if (ok) {
                    say("(HAPPY) Ji Boss.");
                } else {
                    say("(SAD) GitHub push mein masla aaya, token check karein. Ji Boss.");
                }
            });
            return;
        }

        if ("INSTALL_OR_OPEN".equals(action) && file != null) {
            showLiveStep("Open kar raha hoon: " + file.getName());
            openGeneratedFile(file);
            say("(HAPPY) Ji Boss.");
            h.postDelayed(this::hideLiveStep, 2000);
            return;
        }

        if ("DELETE_FILE".equals(action) && file != null) {
            showLiveStep("Delete kar raha hoon: " + file.getName());
            if (file.exists()) file.delete();
            say("(SOFT) Ji Boss.");
            h.postDelayed(this::hideLiveStep, 2000);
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
            say("(HAPPY) Ji Boss.");
            h.postDelayed(this::hideLiveStep, 2000);
        }
    }

    private boolean isInternetConnected() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                NetworkInfo activeNet = cm.getActiveNetworkInfo();
                return activeNet != null && activeNet.isConnected();
            }
        } catch (Exception ignored) {}
        return true;
    }
    private void processUltronLiveBrain(String userCmd, String toneHint, boolean alreadySpokeAck) {
        if (!isInternetConnected()) {
            hideLiveStep();
            say("(SAD) Internet band hai, pehle connection on karein. Ji Boss.");
            return;
        }

        String apiKey = sp.getString("gemini_key", "").trim();
        if (apiKey.isEmpty()) {
            hideLiveStep();
            say("(SAD) App mein Gemini API key save karein. Ji Boss.");
            return;
        }

        String lowerCmd = userCmd.toLowerCase();
        boolean needsScreen = lowerCmd.contains("screen") || lowerCmd.contains("open") || lowerCmd.contains("kholo")
                || lowerCmd.contains("click") || lowerCmd.contains("dabao") || lowerCmd.contains("likho")
                || lowerCmd.contains("type") || lowerCmd.contains("whatsapp") || lowerCmd.contains("call")
                || lowerCmd.contains("dekho") || lowerCmd.contains("parho");

        String screenContext = (needsScreen && YonuAcc.instance != null)
                ? YonuAcc.instance.dumpScreenDetails()
                : "Normal chat mode";
        String permanentMem = vaultDB.getFullVaultContext();

        String ultronPrompt = "Tum Big Yonu ho—Sahil (Boss) ke samajhdar, zinda-dil aur logical Wazeer AI aur dost.\n"
                + "STRICT RULES:\n"
                + "1. Har jawab ke shuru ya aakhir mein 'Ji Boss' zaroor bolo, lekin beech mein bilkul insaanon ki tarah natural, tez aur mazedaar gupshup karo.\n"
                + "2. Agar Boss koi kaam bolein (jaise app banana, code likhna, ya screen par koi kaam), to munh se saaf batao ke 'Maine yeh kaam side par laga diya hai' aur phir Boss se gupshup jari rakho.\n"
                + "3. 4 VOICE TAGS KA ISTEMAL: Har reply ke bilkul shuru mein sirf 1 tag lagao:\n"
                + "   - (THINK) jab mashwara do ya plan samjhao.\n"
                + "   - (SOFT) jab Boss thake hon ya narmi se baat karni ho.\n"
                + "   - (SAD) jab koi ghalati ya error ho.\n"
                + "   - (HAPPY) jab khushi ki baat ho ya aam gupshup ho.\n"
                + "4. Agar Boss koi adhoora kaam batayein to 'save_task' mein likho. Mukammal ho to 'clear_tasks':true karo.\n"
                + "5. Sirf jab Boss saaf lafzon mein koi app, website, ya code banane ko kahein tab 'build_tasks' mein task dalo, aam baaton par nahi.\n"
                + "6. Agar Boss tumhare code mein naya feature add karne ka kahein to 'self_upgrade' mein instruction dalo.\n"
                + "7. Agar mobile screen par kaam karna ho to 'mobile_actions' do.\n"
                + "Sirf valid JSON object return karo:\n"
                + "{\"reply\":\"(TAG) Natural Roman Urdu jawab aur gupshup. Ji Boss.\",\"save_memory\":\"\",\"save_task\":\"\",\"clear_tasks\":false,"
                + "\"build_tasks\":[{\"title\":\"ProjectNaam\",\"spec\":\"poori tafseel\"}],"
                + "\"github_push\":{\"path\":\"folder/file.html\",\"content\":\"full code\",\"message\":\"commit msg\"},"
                + "\"self_upgrade\":{\"file\":\"app/src/main/java/com/bigyonu/agent/YonuService.java\",\"instruction\":\"\"},"
                + "\"mobile_actions\":[{\"type\":\"OPEN_APP|CLICK|TAP|TYPE|TYPE_HINT|CLEAR|SCROLL_DOWN|SCROLL_UP|BACK|HOME\",\"val\":\"\",\"hint\":\"\",\"live_lbl\":\"\"}],"
                + "\"ask_permission\":false,\"perm_action\":\"CLICK_TEXT|CALL\",\"perm_target\":\"Send\",\"perm_question\":\"\"}";

        String fullInput = ultronPrompt
                + "\n\nSahil Vault Memory:\n" + permanentMem
                + "\nActive Side Agents: " + buildFullHandsReport()
                + "\nRecent Chat: " + recentChat
                + "\nCurrent Screen:\n" + screenContext
                + "\nBoss Tone: " + toneHint
                + "\nBoss Said: " + userCmd;

        try {
            String raw = callGeminiAPI(apiKey, fullInput, true).trim();
            int firstBrace = raw.indexOf("{");
            int lastBrace = raw.lastIndexOf("}");
            if (firstBrace != -1 && lastBrace != -1 && lastBrace > firstBrace) {
                raw = raw.substring(firstBrace, lastBrace + 1);
            }

            JSONObject obj = new JSONObject(raw);
            String reply = obj.optString("reply", "(HAPPY) Ji Boss.").replace("*", "").replace("#", "");
            String newMem = obj.optString("save_memory", "").trim();
            String newTask = obj.optString("save_task", "").trim();
            boolean clearTasks = obj.optBoolean("clear_tasks", false);

            if (!newMem.isEmpty()) vaultDB.saveMemory(newMem);
            if (!newTask.isEmpty()) vaultDB.addTask(newTask);
            if (clearTasks) vaultDB.completeAllTasks();

            recentChat = "Boss: " + userCmd + " | Yonu: " + reply;
            if (recentChat.length() > 800) recentChat = recentChat.substring(recentChat.length() - 800);

            hideLiveStep();
            if (!alreadySpokeAck) {
                say(reply);
            }

            JSONArray buildTasks = obj.optJSONArray("build_tasks");
            if (buildTasks != null && buildTasks.length() > 0) {
                for (int i = 0; i < buildTasks.length(); i++) {
                    JSONObject bt = buildTasks.getJSONObject(i);
                    int handNum = handCounter.incrementAndGet();
                    String title = bt.optString("title", "Project_" + handNum);
                    String spec = bt.optString("spec", userCmd);

                    handsMemory.put(handNum, "WORKING - " + title);
                    TextView globe = createPendingGlobe(handNum);
                    tenHandsPool.execute(() -> executeWorkerHandBuild(handNum, title, spec, globe, apiKey));
                }
            }

            JSONObject selfUpgrade = obj.optJSONObject("self_upgrade");
            if (selfUpgrade != null && !selfUpgrade.optString("instruction", "").isEmpty()) {
                int handNum = handCounter.incrementAndGet();
                String targetFile = selfUpgrade.optString("file", "app/src/main/java/com/bigyonu/agent/YonuService.java");
                String instruction = selfUpgrade.optString("instruction");

                handsMemory.put(handNum, "EVOLVING - " + instruction);
                TextView globe = createPendingGlobe(handNum);
                tenHandsPool.execute(() -> executeSelfUpgradeInGlobe(handNum, targetFile, instruction, globe, apiKey));
            }

            JSONObject ghPush = obj.optJSONObject("github_push");
            if (ghPush != null && !ghPush.optString("path", "").isEmpty()) {
                pendingActionType = "GITHUB_PUSH";
                pendingActionTarget = ghPush.optString("path");
                pendingExtraPayload = ghPush.optString("content", "");
                pendingExtraTitle = ghPush.optString("message", "Auto-update by Big Yonu");
                showLiveStep("Vault Lock: GitHub Push Ijazat (" + pendingActionTarget + ")");
                say("(THINK) " + pendingActionTarget + " ka code tayyar hai. Kya GitHub par push kar doon? Ji Boss.");
            }

            JSONArray mobActions = obj.optJSONArray("mobile_actions");
            if (mobActions != null && mobActions.length() > 0) {
                if (YonuAcc.instance == null) {
                    say("(SAD) Screen control band hai, pehle Accessibility mein ja kar Big Yonu on karein. Ji Boss.");
                    return;
                }
                screenActionQueue.execute(() -> {
                    try {
                        for (int i = 0; i < mobActions.length(); i++) {
                            JSONObject act = mobActions.getJSONObject(i);
                            String type = act.optString("type", "");
                            String val = act.optString("val", "");
                            String hint = act.optString("hint", "");
                            String liveLbl = act.optString("live_lbl", type + ": " + val);
                            int x = act.optInt("x", 0);
                            int y = act.optInt("y", 0);

                            showLiveStep(liveLbl);

                            if ("OPEN_APP".equals(type)) YonuAcc.instance.openAppByName(val);
                            else if ("CLICK".equals(type)) YonuAcc.instance.clickByText(val);
                            else if ("TAP".equals(type)) YonuAcc.instance.tapAt(x, y);
                            else if ("TYPE".equals(type)) YonuAcc.instance.typeFast(val);
                            else if ("TYPE_HINT".equals(type)) YonuAcc.instance.typeByHint(hint, val);
                            else if ("CLEAR".equals(type)) YonuAcc.instance.clearText();
                            else if ("SCROLL_DOWN".equals(type)) YonuAcc.instance.scrollDown();
                            else if ("SCROLL_UP".equals(type)) YonuAcc.instance.scrollUp();
                            else if ("BACK".equals(type)) YonuAcc.instance.goBack();
                            else if ("HOME".equals(type)) YonuAcc.instance.goHome();
                            Thread.sleep(650);
                        }

                        if (obj.optBoolean("ask_permission", true)) {
                            pendingActionType = obj.optString("perm_action", "CLICK_TEXT");
                            pendingActionTarget = obj.optString("perm_target", "Send");
                            String q = obj.optString("perm_question", "(THINK) Sab tayyar hai, kya aakhri button daba doon? Ji Boss.");
                            showLiveStep("Vault Lock: " + pendingActionTarget);
                            say(q);
                        } else {
                            hideLiveStep();
                        }
                    } catch (Exception e) {
                        hideLiveStep();
                        say("(SAD) Screen control mein masla aaya: " + e.getMessage() + ". Ji Boss.");
                    }
                });
            }

        } catch (Exception e) {
            hideLiveStep();
            String err = (e.getMessage() != null) ? e.getMessage() : "Unknown";
            if (err.toLowerCase().contains("timeout") || err.toLowerCase().contains("timed out")) {
                say("(SAD) Google server se jawab der se aa raha hai. Ji Boss.");
            } else {
                say("(SAD) Rabte mein masla aaya: " + err + ". Ji Boss.");
            }
        }
    }

    private void runNightlyMemoryCompression() {
        try {
            String apiKey = sp.getString("gemini_key", "").trim();
            if (apiKey.isEmpty()) return;
            String rawMem = vaultDB.getFullVaultContext();
            String prompt = "Neeche di gayi Sahil (Boss) ki saari yaadon aur baaton ko sirf 8 ahem aur mukhtasir points mein samet kar Roman Urdu mein likho:\n\n" + rawMem;
            String summary = callGeminiAPI(apiKey, prompt, false);
            vaultDB.replaceWithNightlySummary(summary);
        } catch (Exception ignored) {}
    }

    private void executeWorkerHandBuild(int handNum, String title, String spec, TextView globe, String apiKey) {
        String buildPrompt = "You are Big Yonu Self-Healing Worker Agent #" + handNum + ". Build a complete, clean, bug-free single-file HTML/CSS/JS application.\n"
                + "Return ONLY valid JSON:\n"
                + "{\"filename\":\"yonu_agent_" + handNum + ".html\",\"code\":\"...\"}";

        String lastError = "";
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                if (attempt == 1) {
                    handsMemory.put(handNum, "WORKING - " + title);
                    showLiveStep("Agent #" + handNum + " side mein bana raha hai: " + title);
                } else {
                    handsMemory.put(handNum, "HEALING - Error khud hal kar raha hai");
                    showLiveStep("Agent #" + handNum + " khud error fix kar raha hai...");
                    h.post(() -> { if (globe != null) globe.setText("🛠️ #" + handNum + "\nFIXING"); });
                }

                String promptToSend = (attempt == 1)
                        ? buildPrompt + "\nTask: " + title + " - " + spec
                        : buildPrompt + "\nTask: " + title + " - " + spec + "\nPrevious error: " + lastError + ". Fix it completely.";

                String raw = callGeminiAPI(apiKey, promptToSend, true).trim();
                int firstBrace = raw.indexOf("{");
                int lastBrace = raw.lastIndexOf("}");
                if (firstBrace != -1 && lastBrace != -1 && lastBrace > firstBrace) {
                    raw = raw.substring(firstBrace, lastBrace + 1);
                }

                JSONObject obj = new JSONObject(raw);
                String fileName = obj.optString("filename", "yonu_agent_" + handNum + ".html");
                String code = obj.optString("code", "");

                if (code.length() < 30) throw new Exception("Generated code incomplete");

                File saved = saveToDownloads(fileName, code);
                if (saved != null) {
                    handsMemory.put(handNum, "COMPLETE - " + title + " (" + fileName + ")");
                    completedFiles.put(handNum, saved);
                    vaultDB.saveMemory("Agent #" + handNum + " (" + title + ") built: " + fileName);

                    pendingActionType = "INSTALL_OR_OPEN";
                    pendingTargetFile = saved;

                    hideLiveStep();
                    markGlobeComplete(handNum, globe, () -> openGeneratedFile(saved));
                    say("(HAPPY) Side par Agent #" + handNum + " ne " + title + " mukammal kar diya hai, kya main ise khol doon? Ji Boss.");
                    return;
                } else {
                    throw new Exception("Storage permission error");
                }
            } catch (Exception e) {
                lastError = e.getMessage();
            }
        }

        handsMemory.put(handNum, "FAILED - " + lastError);
        hideLiveStep();
        h.post(() -> {
            if (globe != null) {
                globe.setText("⚠️ #" + handNum + "\nERROR");
                globe.setOnClickListener(v -> {
                    if (orbsContainer != null) orbsContainer.removeView(globe);
                    handsMemory.remove(handNum);
                });
            }
        });
        say("(SAD) Agent #" + handNum + " ne khud error hal karne ki koshish ki lekin yeh masla aaya: " + lastError + ". Ji Boss.");
    }

    private void executeSelfUpgradeInGlobe(int handNum, String targetFile, String instruction, TextView globe, String apiKey) {
        try {
            showLiveStep("Agent #" + handNum + " apna purana code parh raha hai...");
            h.post(() -> { if (globe != null) globe.setText("🧬 #" + handNum + "\nEVOLVING"); });

            String currentCode = fetchFileFromGitHub(targetFile);
            if (currentCode == null || currentCode.isEmpty()) {
                throw new Exception("GitHub se purana code nahi mil saka");
            }

            showLiveStep("Naya feature code mein jor raha hoon...");
            String upgradePrompt = "You are Big Yonu Self-Evolving Architect. Carefully add the requested feature into the existing Java code.\n"
                    + "Return ONLY the complete updated Java source code (NO markdown backticks, NO explanation).\n"
                    + "Requested Feature: " + instruction + "\n\nExisting Code:\n" + currentCode;

            String upgradedCode = callGeminiAPI(apiKey, upgradePrompt, false)
                    .replace("```java", "")
                    .replace("```", "")
                    .trim();

            if (!upgradedCode.contains("package com.bigyonu.agent;") || !upgradedCode.endsWith("}")) {
                throw new Exception("Upgraded code structure incomplete");
            }

            handsMemory.put(handNum, "READY TO PUSH - " + instruction);
            pendingActionType = "GITHUB_PUSH";
            pendingActionTarget = targetFile;
            pendingExtraPayload = upgradedCode;
            pendingExtraTitle = "Self-Evolved Feature: " + instruction;

            hideLiveStep();
            markGlobeComplete(handNum, globe, null);
            say("(THINK) Maine khud ko upgrade karne ka naya code tayyar kar liya hai, kya main issay GitHub par push kar doon? Ji Boss.");
        } catch (Exception e) {
            handsMemory.put(handNum, "EVOLVE ERROR - " + e.getMessage());
            hideLiveStep();
            h.post(() -> {
                if (globe != null) {
                    globe.setText("⚠️ #" + handNum + "\nERROR");
                    globe.setOnClickListener(v -> {
                        if (orbsContainer != null) orbsContainer.removeView(globe);
                        handsMemory.remove(handNum);
                    });
                }
            });
            say("(SAD) Self-upgrade mein masla aaya: " + e.getMessage() + ". Ji Boss.");
        }
    }

    private String fetchFileFromGitHub(String filePath) {
        try {
            String token = sp.getString("github_token", "").trim();
            String repo = sp.getString("github_repo", "Sahil1746-svg/bigYonu").trim();
            if (token.isEmpty()) return null;

            String apiUrl = String.join("/", "https://github.com", repo, "contents", filePath);
            HttpURLConnection conn = (HttpURLConnection) new URL(apiUrl).openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Authorization", "Bearer " + token);
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setConnectTimeout(30000);
            conn.setReadTimeout(45000);

            if (conn.getResponseCode() == 200) {
                BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                br.close();

                String base64Content = new JSONObject(sb.toString()).optString("content", "").replace("\n", "");
                byte[] decoded = Base64.decode(base64Content, Base64.DEFAULT);
                return new String(decoded, StandardCharsets.UTF_8);
            }
        } catch (Exception ignored) {}
        return null;
    }

    private boolean pushFileToGitHub(String filePath, String content, String commitMsg) {
        try {
            String token = sp.getString("github_token", "").trim();
            String repo = sp.getString("github_repo", "Sahil1746-svg/bigYonu").trim();
            if (token.isEmpty()) return false;

            String apiUrl = String.join("/", "https://github.com", repo, "contents", filePath);
            String existingSha = "";

            try {
                HttpURLConnection getConn = (HttpURLConnection) new URL(apiUrl).openConnection();
                getConn.setRequestMethod("GET");
                getConn.setRequestProperty("Authorization", "Bearer " + token);
                getConn.setRequestProperty("Accept", "application/vnd.github+json");
                getConn.setConnectTimeout(20000);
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
            putConn.setConnectTimeout(30000);
            putConn.setReadTimeout(45000);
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
            File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (dir != null && !dir.exists()) dir.mkdirs();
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
            StrictMode.VmPolicy.Builder builder = new StrictMode.VmPolicy.Builder();
            StrictMode.setVmPolicy(builder.build());
            Intent intent = new Intent(Intent.ACTION_VIEW);
            Uri uri = Uri.fromFile(file);
            String mime = file.getName().endsWith(".apk") ? "application/vnd.android.package-archive" : "text/html";
            intent.setDataAndType(uri, mime);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(intent);
        } catch (Exception e) {
            say("(HAPPY) File Downloads folder mein save ho gayi hai: " + file.getName() + ". Ji Boss.");
        }
    }
    private String callGeminiAPI(String apiKey, String promptText, boolean forceJson) throws Exception {
        String cleanKey = apiKey.replaceAll("\\s+", "");
        JSONObject part = new JSONObject().put("text", promptText);
        JSONObject content = new JSONObject().put("parts", new JSONArray().put(part));
        JSONObject genConfig = new JSONObject()
                .put("temperature", 0.5)
                .put("maxOutputTokens", 4096);
        if (forceJson) {
            genConfig.put("responseMimeType", "application/json");
        }

        JSONObject body = new JSONObject()
                .put("contents", new JSONArray().put(content))
                .put("generationConfig", genConfig);

        String host = String.join(".", "generativelanguage", "googleapis", "com");
        ArrayList<String> modelsToTry = new ArrayList<>();

        if (!cachedWorkingModel.isEmpty()) modelsToTry.add(cachedWorkingModel);
        if (!modelsToTry.contains(LOCKED_GEMINI_MODEL)) modelsToTry.add(LOCKED_GEMINI_MODEL);
        if (!modelsToTry.contains("gemini-2.5-flash")) modelsToTry.add("gemini-2.5-flash");
        if (!modelsToTry.contains("gemini-2.0-flash")) modelsToTry.add("gemini-2.0-flash");

        int lastCode = 404;
        String lastMsg = "";

        for (int idx = 0; idx < modelsToTry.size(); idx++) {
            String modelName = modelsToTry.get(idx);
            String endpoint = "https://" + host + "/v1beta/models/" + modelName + ":generateContent?key=" + cleanKey;
            HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setRequestProperty("Connection", "close");
            conn.setConnectTimeout(30000);
            conn.setReadTimeout(60000);
            conn.setDoOutput(true);

            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }

            lastCode = conn.getResponseCode();
            if (lastCode == 200) {
                cachedWorkingModel = modelName;
                BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                br.close();
                conn.disconnect();

                JSONObject respJson = new JSONObject(sb.toString());
                return respJson.getJSONArray("candidates")
                        .getJSONObject(0)
                        .getJSONObject("content")
                        .getJSONArray("parts")
                        .getJSONObject(0)
                        .getString("text");
            }

            if (lastCode == 404 && idx == modelsToTry.size() - 1) {
                discoverLiveFlashModels(host, cleanKey, modelsToTry);
            }

            try {
                java.io.InputStream errStream = conn.getErrorStream();
                if (errStream != null) {
                    BufferedReader ebr = new BufferedReader(new InputStreamReader(errStream, StandardCharsets.UTF_8));
                    StringBuilder esb = new StringBuilder();
                    String eline;
                    while ((eline = ebr.readLine()) != null) esb.append(eline);
                    ebr.close();
                    JSONObject errObj = new JSONObject(esb.toString());
                    JSONObject errDetail = errObj.optJSONObject("error");
                    if (errDetail != null) {
                        lastMsg = errDetail.optString("message", "");
                    }
                }
                conn.disconnect();
            } catch (Exception ignored) {}
        }

        throw new Exception("API Code " + lastCode + (lastMsg.isEmpty() ? "" : ": " + lastMsg));
    }

    private void discoverLiveFlashModels(String host, String cleanKey, ArrayList<String> modelsToTry) {
        try {
            URL listUrl = new URL("https://" + host + "/v1beta/models?key=" + cleanKey);
            HttpURLConnection lConn = (HttpURLConnection) listUrl.openConnection();
            lConn.setRequestMethod("GET");
            lConn.setRequestProperty("Connection", "close");
            lConn.setConnectTimeout(15000);
            lConn.setReadTimeout(15000);
            if (lConn.getResponseCode() == 200) {
                BufferedReader lbr = new BufferedReader(new InputStreamReader(lConn.getInputStream(), StandardCharsets.UTF_8));
                StringBuilder lsb = new StringBuilder();
                String lline;
                while ((lline = lbr.readLine()) != null) lsb.append(lline);
                lbr.close();
                JSONArray arr = new JSONObject(lsb.toString()).optJSONArray("models");
                if (arr != null) {
                    for (int j = 0; j < arr.length(); j++) {
                        JSONObject mObj = arr.getJSONObject(j);
                        String mName = mObj.optString("name", "").replace("models/", "");
                        String rawJson = mObj.toString();
                        if (rawJson.contains("generateContent") && mName.contains("flash") && !modelsToTry.contains(mName)) {
                            modelsToTry.add(mName);
                        }
                    }
                }
            }
            lConn.disconnect();
        } catch (Exception ignored) {}
    }

    private final Runnable speechFallbackRunnable = () -> {
        if (isSpeaking) {
            isSpeaking = false;
            if (isOn) startListening();
        }
    };

    private void say(String m) {
        isSpeaking = true;
        h.removeCallbacks(speechFallbackRunnable);
        stopListening();
        h.removeCallbacks(heartbeatRunnable);

        float pitch = 0.98f;
        float rate = 0.94f;
        String cleanText = m;

        if (m.contains("(SAD)")) {
            pitch = 0.85f;
            rate = 0.85f;
            cleanText = m.replace("(SAD)", "").trim();
        } else if (m.contains("(HAPPY)")) {
            pitch = 1.08f;
            rate = 1.00f;
            cleanText = m.replace("(HAPPY)", "").trim();
        } else if (m.contains("(SOFT)")) {
            pitch = 0.94f;
            rate = 0.86f;
            cleanText = m.replace("(SOFT)", "").trim();
        } else if (m.contains("(THINK)")) {
            pitch = 0.92f;
            rate = 0.90f;
            cleanText = m.replace("(THINK)", "").trim();
        }

        cleanText = cleanText.replaceAll("[*_#`~]", " ").replaceAll("\\s+", " ").trim();

        if (tts != null) {
            tts.setPitch(pitch);
            tts.setSpeechRate(rate);
            Bundle params = new Bundle();
            params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f);
            tts.speak(cleanText, TextToSpeech.QUEUE_FLUSH, params, "YONUID");
        }

        startProactiveHeartbeat();
        long fallbackDelay = Math.max(5000, cleanText.length() * 130L);
        h.postDelayed(speechFallbackRunnable, fallbackDelay);
    }

    @Override
    public void onDestroy() {
        isOn = false;
        h.removeCallbacksAndMessages(null);
        try {
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        } catch (Exception ignored) {}
        try {
            if (wifiLock != null && wifiLock.isHeld()) wifiLock.release();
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







