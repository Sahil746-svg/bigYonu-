package com.bigyonu.agent;

import android.accessibilityservice.AccessibilityService;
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
            StringBuilder sb = new StringBuilder();
            walk(r, sb);
            String res = sb.toString().trim();
            return res.length() > 2000 ? res.substring(0, 2000) : res;
        } catch (Exception e) {
            return "";
        }
    }
    private void walk(AccessibilityNodeInfo n, StringBuilder sb) {
        if (n == null) return;
        if (n.getText() != null) sb.append(n.getText()).append(" ");
        else if (n.getContentDescription() != null) sb.append(n.getContentDescription()).append(" ");
        for (int i = 0; i < n.getChildCount(); i++) {
            walk(n.getChild(i), sb);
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
