package com.bigyonu.agent;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.os.*;
import android.speech.*;
import android.speech.tts.*;
import android.view.KeyEvent;
import android.widget.Toast;
import java.util.*;

public class YonuService extends Service {
    private SpeechRecognizer sr;
    private TextToSpeech tts;
    private Handler h = new Handler(Looper.getMainLooper());
    private boolean isAwake = false;
    private boolean isSpeaking = false;

    @Override
    public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("y", "Big Yonu", NotificationManager.IMPORTANCE_LOW));
            startForeground(1, new Notification.Builder(this, "y")
                .setContentTitle("Big Yonu (Offline Jarvis)")
                .setContentText("'Yonu' bol kar bulayein")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now).build());
        }

        tts = new TextToSpeech(this, s -> {
            if (s == TextToSpeech.SUCCESS) {
                int res = tts.setLanguage(new Locale("hi", "IN"));
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(Locale.US);
                }
                tts.setPitch(0.95f);
                tts.setSpeechRate(0.95f);
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) { isSpeaking = true; }
                    @Override public void onDone(String id) {
                        isSpeaking = false;
                        h.postDelayed(() -> listen(), 300);
                    }
                    @Override public void onError(String id) {
                        isSpeaking = false;
                        h.postDelayed(() -> listen(), 300);
                    }
                });
                say("Hi jani!");
            }
        });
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
                    h.postDelayed(() -> {
                        try { sr.cancel(); } catch (Exception ignored) {}
                        listen();
                    }, 500);
                }
            }
            @Override public void onResults(Bundle r) {
                ArrayList<String> m = r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (m != null && !m.isEmpty()) {
                    String txt = m.get(0).toLowerCase().trim();
                    toast("Suna: " + txt);
                    if (!isAwake) {
                        if (hasWakeWord(txt)) {
                            String clean = removeWakeWord(txt);
                            if (clean.length() > 2) {
                                handleCommand(clean);
                            } else {
                                isAwake = true;
                                say("Ji jani, hukum karein?");
                            }
                        } else {
                            listen();
                        }
                    } else {
                        isAwake = false;
                        handleCommand(txt);
                    }
                } else {
                    listen();
                }
            }
        });
    }

    private boolean hasWakeWord(String t) {
        return t.contains("yonu") || t.contains("you know") || t.contains("younus")
            || t.contains("jarvis") || t.contains("sahil") || t.contains("یونو") || t.contains("یونس");
    }

    private String removeWakeWord(String t) {
        return t.replace("big yonu", "").replace("yonu", "").replace("you know", "")
                .replace("younus", "").replace("jarvis", "").replace("sahil", "")
                .replace("یونو", "").replace("یونس", "").trim();
    }

    private void listen() {
        if (isSpeaking) return;
        try {
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN");
            i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
            sr.startListening(i);
        } catch (Exception e) {
            h.postDelayed(this::listen, 800);
        }
    }

    private void handleCommand(String g) {
        if (g.contains("kaise ho") || g.contains("haal") || g.contains("kya haal")) {
            say("Main bilkul theek hun jani, aap sunayein tabiyat kaisi hai?");
            return;
        }

        if (g.contains("torch") || g.contains("light") || g.contains("flash")) {
            boolean turnOn = !(g.contains("off") || g.contains("band") || g.contains("bujha"));
            toggleTorch(turnOn);
            say(turnOn ? "Jani torch jala di hai." : "Jani torch band kar di hai.");
            return;
        }

        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (g.contains("volume") || g.contains("awaaz") || g.contains("awaz")) {
            if (g.contains("up") || g.contains("barha") || g.contains("zyada") || g.contains("tez")) {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI);
                say("Awaaz barha di jani.");
            } else {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
                say("Awaaz kam kar di jani.");
            }
            return;
        }

        if (g.contains("next") || g.contains("agla") || g.contains("badlo")) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT); say("Jani gaana badal diya hai."); return;
        }
        if (g.contains("stop") || g.contains("pause") || g.contains("roko")) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE); say("Gaana rok diya jani."); return;
        }
        if (g.contains("play") || g.contains("chalao")) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY); say("Gaana chala diya jani."); return;
        }

        if (g.contains("scroll") || g.contains("neeche") || g.contains("upar")) {
            if (YonuAcc.instance != null) {
                YonuAcc.instance.scroll();
                say("Screen scroll kar di jani.");
            } else {
                say("Jani pehle Screen Control on karein.");
            }
            return;
        }
        if (g.startsWith("click ") || g.startsWith("dabao ") || g.contains(" par click")) {
            String target = g.replace("click", "").replace("dabao", "").replace("par", "").trim();
            if (YonuAcc.instance != null && YonuAcc.instance.click(target)) {
                say(target + " par click kar diya jani.");
            } else {
                say("Jani screen par " + target + " nahi mila.");
            }
            return;
        }
        if (g.startsWith("type ") || g.startsWith("likho ")) {
            String text = g.replace("type", "").replace("likho", "").trim();
            if (YonuAcc.instance != null && YonuAcc.instance.type(text)) {
                say("Likh diya jani.");
            } else {
                say("Jani likhne ki jagah nahi mili.");
            }
            return;
        }
        if (g.contains("home")) {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            home.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(home);
            say("Home screen par aa gaye jani.");
            return;
        }

        String appName = g.replace("open", "").replace("kholo", "").replace("chalao", "").replace("app", "").trim();
        if (!appName.isEmpty() && openApp(appName)) {
            say(appName + " khol raha hun jani.");
        } else {
            say("Jani samajh nahi aaya, dobara bolein.");
        }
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
        Bundle params = new Bundle();
        tts.speak(m, TextToSpeech.QUEUE_FLUSH, params, "YONUID");
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
