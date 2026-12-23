package com.bigyonu.agent;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Rect;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

public class YonuAcc extends AccessibilityService {
    public static YonuAcc instance;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    public String readScreen() {
        try {
            AccessibilityNodeInfo r = getRootInActiveWindow();
            if (r == null) return "";
            int screenWidth = getResources().getDisplayMetrics().widthPixels;
            int screenHeight = getResources().getDisplayMetrics().heightPixels;
            StringBuilder sb = new StringBuilder();
            walk(r, sb, screenWidth, screenHeight);
            String res = sb.toString().trim();
            return res.length() > 2500 ? res.substring(0, 2500) : res;
        } catch (Exception e) {
            return "";
        }
    }

    private void walk(AccessibilityNodeInfo n, StringBuilder sb, int w, int h) {
        if (n == null || !n.isVisibleToUser()) return;
        Rect bounds = new Rect();
        n.getBoundsInScreen(bounds);
        boolean onScreen = bounds.top >= 0 && bounds.bottom <= h && bounds.left >= 0 && bounds.right <= w;

        if (onScreen) {
            if (n.getText() != null && n.getText().length() > 0) {
                sb.append(n.getText()).append(" ");
            } else if (n.getContentDescription() != null && n.getContentDescription().length() > 0) {
                sb.append(n.getContentDescription()).append(" ");
            }
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            walk(n.getChild(i), sb, w, h);
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {}

    @Override
    public void onInterrupt() {}

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }
}
