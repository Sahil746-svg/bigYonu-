package com.bigyonu.agent;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

public class YonuAcc extends AccessibilityService {
    public static YonuAcc instance;
    @Override protected void onServiceConnected() { instance = this; }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {}
    @Override public void onInterrupt() {}

    public String readScreen() {
        AccessibilityNodeInfo r = getRootInActiveWindow();
        if (r == null) return "";
        StringBuilder sb = new StringBuilder();
        walk(r, sb);
        return sb.toString();
    }
    private void walk(AccessibilityNodeInfo n, StringBuilder sb) {
        if (n == null) return;
        if (n.getText() != null) sb.append("[").append(n.getText()).append("] ");
        else if (n.getContentDescription() != null) sb.append("(").append(n.getContentDescription()).append(") ");
        for (int i = 0; i < n.getChildCount(); i++) walk(n.getChild(i), sb);
    }
    public boolean click(String t) {
        AccessibilityNodeInfo r = getRootInActiveWindow();
        if (r == null) return false;
        for (AccessibilityNodeInfo n : r.findAccessibilityNodeInfosByText(t)) {
            while (n != null) {
                if (n.isClickable()) return n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                n = n.getParent();
            }
        }
        return false;
    }
    public boolean type(String t) {
        AccessibilityNodeInfo r = getRootInActiveWindow();
        if (r == null) return false;
        AccessibilityNodeInfo e = findEdit(r);
        if (e != null) {
            Bundle b = new Bundle();
            b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, t);
            return e.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
        }
        return false;
    }
    private AccessibilityNodeInfo findEdit(AccessibilityNodeInfo n) {
        if (n == null) return null;
        if (n.isEditable()) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo f = findEdit(n.getChild(i));
            if (f != null) return f;
        }
        return null;
    }
    public void scroll() {
        Path p = new Path(); p.moveTo(500, 1500); p.lineTo(500, 500);
        dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0, 300)).build(), null, null);
    }
}
