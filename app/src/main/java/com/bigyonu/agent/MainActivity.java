package com.bigyonu.agent;

import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends AppCompatActivity {

    private SharedPreferences prefs;
    private LinearLayout mainContainer;
    private int currentStep = 1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("YonuBrainVault", MODE_PRIVATE);

        ScrollView scrollView = new ScrollView(this);
        scrollView.setBackgroundColor(Color.parseColor("#0B0F19"));
        scrollView.setFillViewport(true);

        mainContainer = new LinearLayout(this);
        mainContainer.setOrientation(LinearLayout.VERTICAL);
        mainContainer.setGravity(Gravity.CENTER_HORIZONTAL);
        mainContainer.setPadding(48, 60, 48, 60);
        scrollView.addView(mainContainer);

        setContentView(scrollView);

        String savedKey = prefs.getString("gemini_key", "");
        if (!savedKey.isEmpty()) {
            currentStep = 4;
        }

        boolean fingerLocked = prefs.getBoolean("finger_lock_enabled", false);
        if (fingerLocked) {
            showLockedScreen();
            authenticateFingerprint(false);
        } else {
            renderCurrentStep();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (currentStep == 3) {
            renderCurrentStep();
        }
    }

    private void renderCurrentStep() {
        switch (currentStep) {
            case 1: showStep1GeminiKey(); break;
            case 2: showStep2GithubToken(); break;
            case 3: showStep3Permissions(); break;
            default: showStep4Launch(); break;
        }
    }

    private void showStep1GeminiKey() {
        mainContainer.removeAllViews();
        mainContainer.addView(createJerryHeader(210));
        addTitle("STEP 1 OF 4: GEMINI API KEY", "#FFFFFF");
        addSubtitle("Apni Gemini AI Key neeche paste karein:");

        EditText etApiKey = createStyledInput("Gemini API Key yahan paste karein...", prefs.getString("gemini_key", ""));
        mainContainer.addView(etApiKey);

        Button btnSaveNext = createStyledButton("SAVE KEY & NEXT ➡️", "#16A34A");
        btnSaveNext.setOnClickListener(v -> {
            String key = etApiKey.getText().toString().trim();
            if (key.isEmpty()) {
                Toast.makeText(this, "Pehle Gemini API Key paste karein Sahil!", Toast.LENGTH_SHORT).show();
                return;
            }
            prefs.edit().putString("gemini_key", key).apply();
            Toast.makeText(this, "✅ Gemini API Key Save Ho Gayi!", Toast.LENGTH_SHORT).show();
            currentStep = 2;
            renderCurrentStep();
        });
        mainContainer.addView(btnSaveNext);
    }    private void showStep2GithubToken() {
        mainContainer.removeAllViews();
        mainContainer.addView(createJerryHeader(210));
        addTitle("STEP 2 OF 4: GITHUB & REPO", "#FFFFFF");
        addSubtitle("GitHub Token aur Target Repo dalein:");

        EditText etGithub = createStyledInput("GitHub Token (ghp_...)", prefs.getString("github_token", ""));
        mainContainer.addView(etGithub);

        EditText etRepo = createStyledInput("Repo (e.g. Sahil746-svg/bigYonu-)", prefs.getString("github_repo", "Sahil746-svg/bigYonu-"));
        mainContainer.addView(etRepo);

        Button btnSaveNext = createStyledButton("SAVE & NEXT ➡️", "#2563EB");
        btnSaveNext.setOnClickListener(v -> {
            String repoVal = etRepo.getText().toString().trim();
            if (repoVal.isEmpty()) repoVal = "Sahil746-svg/bigYonu-";
            prefs.edit()
                    .putString("github_token", etGithub.getText().toString().trim())
                    .putString("github_repo", repoVal)
                    .apply();
            currentStep = 3;
            renderCurrentStep();
        });
        mainContainer.addView(btnSaveNext);

        Button btnSkip = createStyledButton("SKIP THIS STEP ➡️", "#1E293B");
        btnSkip.setOnClickListener(v -> { currentStep = 3; renderCurrentStep(); });
        mainContainer.addView(btnSkip);

        Button btnBack = createStyledButton("⬅️ BACK", "#334155");
        btnBack.setOnClickListener(v -> { currentStep = 1; renderCurrentStep(); });
        mainContainer.addView(btnBack);
    }

    private void showStep3Permissions() {
        mainContainer.removeAllViews();
        mainContainer.addView(createJerryHeader(180));
        addTitle("STEP 3 OF 4: PERMISSIONS", "#FFFFFF");
        addSubtitle("Neeche wali permissions allow karein:");

        boolean micOk = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        Button btnPerms = createStyledButton((micOk ? "✅ " : "❌ ") + "1. MIC & CALL PERMISSIONS", micOk ? "#14532D" : "#1E293B");
        btnPerms.setOnClickListener(v -> requestCorePermissions());
        mainContainer.addView(btnPerms);

        boolean overlayOk = Settings.canDrawOverlays(this);
        Button btnOverlay = createStyledButton((overlayOk ? "✅ " : "❌ ") + "2. OVERLAY (JERRY ON SCREEN)", overlayOk ? "#14532D" : "#1E293B");
        btnOverlay.setOnClickListener(v -> {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            } else {
                Toast.makeText(this, "Overlay pehle se ON hai Sahil!", Toast.LENGTH_SHORT).show();
            }
        });
        mainContainer.addView(btnOverlay);

        Button btnAcc = createStyledButton("3. AUTOPILOT (ACCESSIBILITY)", "#1E293B");
        btnAcc.setOnClickListener(v -> {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            Toast.makeText(this, "Big Yonu Autopilot ko ON karein", Toast.LENGTH_LONG).show();
        });
        mainContainer.addView(btnAcc);

        boolean installOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || getPackageManager().canRequestPackageInstalls();
        Button btnInstallPerm = createStyledButton((installOk ? "✅ " : "❌ ") + "4. ALLOW APP INSTALLS", installOk ? "#14532D" : "#1E293B");
        btnInstallPerm.setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !getPackageManager().canRequestPackageInstalls()) {
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            } else {
                Toast.makeText(this, "App install permission ON hai!", Toast.LENGTH_SHORT).show();
            }
        });
        mainContainer.addView(btnInstallPerm);

        addSpacer(16);
        Button btnNext = createStyledButton("NEXT: LAUNCH PANEL ➡️", "#16A34A");
        btnNext.setOnClickListener(v -> { currentStep = 4; renderCurrentStep(); });
        mainContainer.addView(btnNext);

        Button btnBack = createStyledButton("⬅️ BACK", "#334155");
        btnBack.setOnClickListener(v -> { currentStep = 2; renderCurrentStep(); });
        mainContainer.addView(btnBack);
    }    private void showStep4Launch() {
        mainContainer.removeAllViews();
        mainContainer.addView(createJerryHeader(230));
        addTitle("BIG YONU MASTERMIND", "#FFFFFF");

        boolean keyReady = !prefs.getString("gemini_key", "").isEmpty();
        boolean ghReady = !prefs.getString("github_token", "").isEmpty();

        TextView tvStatus = new TextView(this);
        String statusText = (keyReady ? "✅ GEMINI 2.5 FLASH-LITE READY" : "❌ GEMINI KEY MISSING")
                + "\n" + (ghReady ? "✅ GITHUB AUTO-PUSH READY" : "⚠️ GITHUB TOKEN NOT SET");
        tvStatus.setText(statusText);
        tvStatus.setTextColor(keyReady ? Color.parseColor("#22C55E") : Color.parseColor("#EF4444"));
        tvStatus.setTextSize(13);
        tvStatus.setTypeface(null, Typeface.BOLD);
        tvStatus.setGravity(Gravity.CENTER);
        tvStatus.setPadding(0, 0, 0, 20);
        mainContainer.addView(tvStatus);

        Button btnLaunch = createStyledButton("🚀 LAUNCH JERRY ON SCREEN", "#2563EB");
        btnLaunch.setOnClickListener(v -> launchJerryService());
        mainContainer.addView(btnLaunch);

        addSpacer(12);
        boolean locked = prefs.getBoolean("finger_lock_enabled", false);
        Button btnFinger = createStyledButton(locked ? "🔒 FINGERPRINT LOCK: ON" : "🔓 ENABLE FINGERPRINT LOCK", "#1E293B");
        btnFinger.setOnClickListener(v -> {
            if (locked) {
                prefs.edit().putBoolean("finger_lock_enabled", false).apply();
                renderCurrentStep();
            } else {
                authenticateFingerprint(true);
            }
        });
        mainContainer.addView(btnFinger);

        Button btnEditWizard = createStyledButton("⚙️ EDIT KEYS / GITHUB / PERMS", "#334155");
        btnEditWizard.setOnClickListener(v -> { currentStep = 1; renderCurrentStep(); });
        mainContainer.addView(btnEditWizard);
    }

    private void showLockedScreen() {
        mainContainer.removeAllViews();
        mainContainer.addView(createJerryHeader(260));
        addTitle("BIG YONU LOCKED", "#FF4B4B");
        addSubtitle("Sirf Sahil ki ungli (Fingerprint) se khulega");
        Button btnUnlock = createStyledButton("UNLOCK WITH FINGERPRINT", "#2563EB");
        btnUnlock.setOnClickListener(v -> authenticateFingerprint(false));
        mainContainer.addView(btnUnlock);
    }

    private void authenticateFingerprint(boolean isSettingUp) {
        BiometricManager bm = BiometricManager.from(this);
        if (bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG | BiometricManager.Authenticators.BIOMETRIC_WEAK) != BiometricManager.BIOMETRIC_SUCCESS) {
            if (isSettingUp) Toast.makeText(this, "Phone settings mein pehle Fingerprint lagayein!", Toast.LENGTH_LONG).show();
            else renderCurrentStep();
            return;
        }

        BiometricPrompt prompt = new BiometricPrompt(this, ContextCompat.getMainExecutor(this), new BiometricPrompt.AuthenticationCallback() {
            @Override
            public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                if (isSettingUp) prefs.edit().putBoolean("finger_lock_enabled", true).apply();
                renderCurrentStep();
            }

            @Override
            public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                Toast.makeText(MainActivity.this, "Security Lock: " + errString, Toast.LENGTH_SHORT).show();
            }
        });

        prompt.authenticate(new BiometricPrompt.PromptInfo.Builder()
                .setTitle("Big Yonu Security")
                .setSubtitle(isSettingUp ? "Lock lagane ke liye ungli lagayein" : "App kholne ke liye ungli lagayein")
                .setNegativeButtonText("Cancel").build());
    }
    private void requestCorePermissions() {
        List<String> perms = new ArrayList<>();
        perms.add(Manifest.permission.RECORD_AUDIO);
        perms.add(Manifest.permission.CALL_PHONE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        ActivityCompat.requestPermissions(this, perms.toArray(new String[0]), 101);
    }

    private void launchJerryService() {
        if (prefs.getString("gemini_key", "").isEmpty()) {
            Toast.makeText(this, "Pehle Gemini API Key save karein Sahil!", Toast.LENGTH_SHORT).show();
            currentStep = 1;
            renderCurrentStep();
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Pehle Step 3 mein Overlay ON karein!", Toast.LENGTH_SHORT).show();
            currentStep = 3;
            renderCurrentStep();
            return;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestCorePermissions();
            return;
        }

        Intent serviceIntent = new Intent(this, YonuService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent);
        else startService(serviceIntent);
        Toast.makeText(this, "Jerry Screen Par Aa Gaya Hai Sahil!", Toast.LENGTH_SHORT).show();
        moveTaskToBack(true);
    }

    private ImageView createJerryHeader(int sizePx) {
        ImageView iv = new ImageView(this);
        iv.setImageResource(R.drawable.image_39086718);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sizePx, sizePx);
        lp.gravity = Gravity.CENTER;
        iv.setLayoutParams(lp);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(Color.parseColor("#1E293B"));
        circle.setStroke(6, Color.parseColor("#3B82F6"));
        iv.setBackground(circle);
        iv.setClipToOutline(true);
        return iv;
    }

    private void addTitle(String text, String colorHex) {
        TextView title = new TextView(this);
        title.setText(text);
        title.setTextColor(Color.parseColor(colorHex));
        title.setTextSize(20);
        title.setTypeface(null, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 24, 0, 8);
        mainContainer.addView(title);
    }

    private void addSubtitle(String text) {
        TextView sub = new TextView(this);
        sub.setText(text);
        sub.setTextColor(Color.parseColor("#94A3B8"));
        sub.setTextSize(14);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, 0, 0, 32);
        mainContainer.addView(sub);
    }

    private EditText createStyledInput(String hint, String savedValue) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setText(savedValue);
        et.setHintTextColor(Color.parseColor("#64748B"));
        et.setTextColor(Color.WHITE);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        et.setPadding(36, 32, 36, 32);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#1E293B"));
        bg.setCornerRadius(24);
        bg.setStroke(2, Color.parseColor("#334155"));
        et.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, 24);
        et.setLayoutParams(lp);
        return et;
    }

    private Button createStyledButton(String text, String hexColor) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setTextColor(Color.WHITE);
        btn.setTextSize(14);
        btn.setTypeface(null, Typeface.BOLD);
        btn.setPadding(24, 28, 24, 28);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(hexColor));
        bg.setCornerRadius(24);
        btn.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, 16);
        btn.setLayoutParams(lp);
        return btn;
    }

    private void addSpacer(int heightDp) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, heightDp));
        mainContainer.addView(v);
    }
}


