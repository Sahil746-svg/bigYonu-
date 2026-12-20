package com.bigyonu.agent;

import android.Manifest;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

public class MainActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS}, 1);
        SharedPreferences sp = getSharedPreferences("yonu", MODE_PRIVATE);

        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(50, 100, 50, 50);

        EditText keyBox = new EditText(this);
        keyBox.setHint("Yahan Gemini API Key paste karein");
        keyBox.setText(sp.getString("key", ""));

        Button saveBtn = new Button(this);
        saveBtn.setText("1. Key Save Karein");
        saveBtn.setOnClickListener(v -> {
            sp.edit().putString("key", keyBox.getText().toString().trim()).apply();
            Toast.makeText(this, "Key Save Ho Gayi!", Toast.LENGTH_SHORT).show();
        });

        Button overlayBtn = new Button(this);
        overlayBtn.setText("2. Screen Upar Mic Ijazat Dein");
        overlayBtn.setOnClickListener(v -> {
            if (!Settings.canDrawOverlays(this)) {
                Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            } else {
                Toast.makeText(this, "Upar Mic Pehle Se Allow Hai!", Toast.LENGTH_SHORT).show();
            }
        });

        Button accBtn = new Button(this);
        accBtn.setText("3. Screen Control On Karein");
        accBtn.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));

        Button startBtn = new Button(this);
        startBtn.setText("4. Big Yonu Shuru Karein");
        startBtn.setOnClickListener(v -> {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Pehle Button 2 daba kar Screen Upar Mic ki ijazat dein!", Toast.LENGTH_LONG).show();
                return;
            }
            Intent i = new Intent(this, YonuService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
            moveTaskToBack(true);
        });

        l.addView(keyBox); l.addView(saveBtn); l.addView(overlayBtn); l.addView(accBtn); l.addView(startBtn);
        setContentView(l);
    }
}
