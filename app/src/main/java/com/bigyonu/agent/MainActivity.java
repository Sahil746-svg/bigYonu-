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
import java.util.concurrent.Executor;

public class MainActivity extends AppCompatActivity {

    private SharedPreferences prefs;
    private LinearLayout mainContainer;
    private EditText etApiKey, etGithubToken;
    private TextView tvLockStatus;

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

        boolean fingerLocked = prefs.getBoolean("finger_lock_enabled", false);
        if (fingerLocked) {
            showLockedScreen();
            authenticateFingerprint(false);
        } else {
            buildControlPanel();
        }
    }

    private void showLockedScreen() {
        mainContainer.removeAllViews();

        ImageView jerryLogo = createJerryHeader(260);
        mainContainer.addView(jerryLogo);

        TextView title = new TextView(this);
        title.setText("BIG YOONU LOCKED");
        title.setTextColor(Color.parseColor("#FF4B4B"));
        title.setTextSize(22);
        title.setTypeface(null, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 30, 0, 12);
        mainContainer.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Sirf Sardar ki ungli (Fingerprint) se khulega");
        sub.setTextColor(Color.parseColor("#94A3B8"));
        sub.setTextSize(14);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, 0, 0, 40);
        mainContainer.addView(sub);

        Button btnUnlock = createStyledButton("UNLOCK WITH FINGERPRINT", "#2563EB");
        btnUnlock.setOnClickListener(v -> authenticateFingerprint(false));
        mainContainer.addView(btnUnlock);
    }

    private void authenticateFingerprint(boolean isSettingUp) {
        BiometricManager bm = BiometricManager.from(this);
        int canAuth = bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG
                | BiometricManager.Authenticators.BIOMETRIC_WEAK);

        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
            if (isSettingUp) {
                Toast.makeText(this, "Phone settings mein pehle Fingerprint lagayein!", Toast.LENGTH_LONG).show();
            } else {
                buildControlPanel();
            }
            return;
        }

        Executor executor = ContextCompat.getMainExecutor(this);
        BiometricPrompt prompt = new BiometricPrompt(this, executor, new BiometricPrompt.AuthenticationCallback() {
            @Override
            public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                super.onAuthenticationSucceeded(result);
                if (isSettingUp) {
                    saveKeysAndLock();
                } else {
                    buildControlPanel();
                    Toast.makeText(MainActivity.this, "Khush Amdeed Sardar!", Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                super.onAuthenticationError(errorCode, errString);
                Toast.makeText(MainActivity.this, "Security Lock: " + errString, Toast.LENGTH_SHORT).show();
            }
        });

        BiometricPrompt.PromptInfo info = new BiometricPrompt.PromptInfo.Builder()
                .setTitle("Big Yoonu Security")
                .setSubtitle(isSettingUp ? "Keys lock karne ke liye ungli lagayein" : "App kholne ke liye ungli lagayein")
                .setNegativeButtonText("Cancel")
                .build();

        prompt.authenticate(info);
    }
    private void buildControlPanel() {
        mainContainer.removeAllViews();

        ImageView jerryLogo = createJerryHeader(230);
        mainContainer.addView(jerryLogo);

        TextView title = new TextView(this);
        title.setText("BIG YOONU MASTERBRAIN");
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        title.setTypeface(null, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 24, 0, 8);
        mainContainer.addView(title);

        tvLockStatus = new TextView(this);
        boolean locked = prefs.getBoolean("finger_lock_enabled", false);
        tvLockStatus.setText(locked ? "FINGERPRINT SECURITY: ACTIVE" : "SECURITY: UNLOCKED (SET FINGERPRINT)");
        tvLockStatus.setTextColor(locked ? Color.parseColor("#22C55E") : Color.parseColor("#F59E0B"));
        tvLockStatus.setTextSize(13);
        tvLockStatus.setTypeface(null, Typeface.BOLD);
        tvLockStatus.setGravity(Gravity.CENTER);
        tvLockStatus.setPadding(0, 0, 0, 32);
        mainContainer.addView(tvLockStatus);

        etApiKey = createStyledInput("Gemini API Key yahan paste karein", prefs.getString("gemini_key", ""));
        mainContainer.addView(etApiKey);

        etGithubToken = createStyledInput("GitHub Token (Optional - APK Builder ke liye)", prefs.getString("github_token", ""));
        mainContainer.addView(etGithubToken);

        Button btnSaveLock = createStyledButton("SAVE KEYS & LOCK WITH FINGERPRINT", "#16A34A");
        btnSaveLock.setOnClickListener(v -> authenticateFingerprint(true));
        mainContainer.addView(btnSaveLock);

        addSpacer(24);

        Button btnPerms = createStyledButton("1. GRANT MIC & NOTIFICATIONS", "#1E293B");
        btnPerms.setOnClickListener(v -> requestCorePermissions());
        mainContainer.addView(btnPerms);

        Button btnOverlay = createStyledButton("2. ENABLE OVERLAY (JERRY ON SCREEN)", "#1E293B");
        btnOverlay.setOnClickListener(v -> {
            if (!Settings.canDrawOverlays(this)) {
                Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            } else {
                Toast.makeText(this, "Overlay pehle se ON hai Sardar!", Toast.LENGTH_SHORT).show();
            }
        });
        mainContainer.addView(btnOverlay);

        Button btnAcc = createStyledButton("3. ENABLE AUTOPILOT (ACCESSIBILITY)", "#1E293B");
        btnAcc.setOnClickListener(v -> {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            Toast.makeText(this, "Big Yoonu Autopilot ko ON karein", Toast.LENGTH_LONG).show();
        });
        mainContainer.addView(btnAcc);

        Button btnInstallPerm = createStyledButton("4. ALLOW APP INSTALLS", "#1E293B");
        btnInstallPerm.setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (!getPackageManager().canRequestPackageInstalls()) {
                    startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + getPackageName())));
                } else {
                    Toast.makeText(this, "App Install permission ON hai!", Toast.LENGTH_SHORT).show();
                }
            }
        });
        mainContainer.addView(btnInstallPerm);

        addSpacer(28);

        Button btnLaunch = createStyledButton("LAUNCH JERRY ON SCREEN", "#2563EB");
        btnLaunch.setOnClickListener(v -> launchJerryService());
        mainContainer.addView(btnLaunch);
    }

    private void saveKeysAndLock() {
        String key = etApiKey.getText().toString().trim();
        String gh = etGithubToken.getText().toString().trim();
        if (key.isEmpty()) {
            Toast.makeText(this, "Pehle Gemini API Key dalein Sardar!", Toast.LENGTH_SHORT).show();
            return;
        }
        prefs.edit()
                .putString("gemini_key", key)
                .putString("github_token", gh)
                .putBoolean("finger_lock_enabled", true)
                .apply();
        tvLockStatus.setText("FINGERPRINT SECURITY: ACTIVE");
        tvLockStatus.setTextColor(Color.parseColor("#22C55E"));
        Toast.makeText(this, "Keys Save aur Fingerprint Lock Set Ho Gaya!", Toast.LENGTH_LONG).show();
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
        String key = prefs.getString("gemini_key", "");
        if (key.isEmpty()) {
            Toast.makeText(this, "Pehle Gemini API Key save karein Sardar!", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Pehle Step 2 (Overlay) ON karein!", Toast.LENGTH_SHORT).show();
            return;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestCorePermissions();
            return;
        }
        Intent serviceIntent = new Intent(this, YonuService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
        Toast.makeText(this, "Jerry Screen Par Aa Gaya Hai Sardar!", Toast.LENGTH_SHORT).show();
        moveTaskToBack(true);
    }

    private ImageView createJerryHeader(int sizePx) {
        ImageView iv = new ImageView(this);
        iv.setImageResource(R.drawable.image_39086718);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sizePx, sizePx);
        lp.gravity = Gravity.CENTER;
        iv.setLayoutParams(lp);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setPadding(14, 14, 14, 14);

        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(Color.parseColor("#1E293B"));
        circle.setStroke(6, Color.parseColor("#3B82F6"));
        iv.setBackground(circle);
        iv.setClipToOutline(true);
        return iv;
    }

    private EditText createStyledInput(String hint, String savedValue) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setText(savedValue);
        et.setHintTextColor(Color.parseColor("#64748B"));
        et.setTextColor(Color.WHITE);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        et.setPadding(36, 32, 36, 32);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#1E293B"));
        bg.setCornerRadius(24);
        bg.setStroke(2, Color.parseColor("#334155"));
        et.setBackground(bg);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, 20);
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

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, 16);
        btn.setLayoutParams(lp);
        return btn;
    }

    private void addSpacer(int height) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, height));
        mainContainer.addView(v);
    }
}
