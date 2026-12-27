package com.bigyonu.agent;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.util.Base64;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class YonuAcc extends AccessibilityService {

    public static YonuAcc instance;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
        instance = null;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        instance = null;
    }

    public String dumpScreenDetails() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return "Screen empty or locked.";

        if (isSensitiveScreen(root)) {
            return "Screen locked for privacy.";
        }

        StringBuilder sb = new StringBuilder();
        traverseNode(root, sb, 0);
        String res = sb.toString();
        return res.length() > 3500 ? res.substring(0, 3500) : res;
    }

    private boolean isSensitiveScreen(AccessibilityNodeInfo root) {
        if (root.getPackageName() != null) {
            String pkg = root.getPackageName().toString().toLowerCase();
            if (pkg.contains("bank") || pkg.contains("easypaisa") || pkg.contains("jazzcash")
                    || pkg.contains("upaisa") || pkg.contains("sadapay") || pkg.contains("nayapay")
                    || pkg.contains("wallet") || pkg.contains("authenticator")) {
                return true;
            }
        }
        return containsPasswordField(root, 0);
    }

    private boolean containsPasswordField(AccessibilityNodeInfo node, int depth) {
        if (node == null || depth > 12) return false;
        if (node.isPassword()) return true;
        for (int i = 0; i < node.getChildCount(); i++) {
            if (containsPasswordField(node.getChild(i), depth + 1)) return true;
        }
        return false;
    }
    private void traverseNode(AccessibilityNodeInfo node, StringBuilder sb, int depth) {
        if (node == null || depth > 18) return;
        if (node.isPassword()) return;

        CharSequence text = node.getText();
        CharSequence desc = node.getContentDescription();
        boolean clickable = node.isClickable();
        boolean editable = node.isEditable();

        String label = "";
        if (text != null && text.length() > 0) label = text.toString().trim();
        else if (desc != null && desc.length() > 0) label = desc.toString().trim();

        if (!label.isEmpty() || clickable || editable) {
            Rect r = new Rect();
            node.getBoundsInScreen(r);
            int cx = r.centerX();
            int cy = r.centerY();
            if (cx > 0 && cy > 0) {
                sb.append("[")
                  .append(editable ? "INPUT" : (clickable ? "BTN" : "TXT"))
                  .append(": ").append(label.replace("\n", " ")).append(" @(")
                  .append(cx).append(",").append(cy).append(")]\n");
            }
        }

        for (int i = 0; i < node.getChildCount(); i++) {
            traverseNode(node.getChild(i), sb, depth + 1);
        }
    }

    public boolean clickByText(String targetText) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || targetText == null) return false;
        String lower = targetText.toLowerCase().trim();
        AccessibilityNodeInfo found = findNodeByText(root, lower);
        if (found != null) {
            if (performClickUpward(found)) return true;
            Rect r = new Rect();
            found.getBoundsInScreen(r);
            return tapAt(r.centerX(), r.centerY());
        }
        return false;
    }

    private AccessibilityNodeInfo findNodeByText(AccessibilityNodeInfo node, String lowerTarget) {
        if (node == null) return null;
        CharSequence t = node.getText();
        CharSequence d = node.getContentDescription();
        if (t != null && t.toString().toLowerCase().contains(lowerTarget)) return node;
        if (d != null && d.toString().toLowerCase().contains(lowerTarget)) return node;

        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo res = findNodeByText(node.getChild(i), lowerTarget);
            if (res != null) return res;
        }
        return null;
    }

    private boolean performClickUpward(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo curr = node;
        int guard = 0;
        while (curr != null && guard < 8) {
            if (curr.isClickable()) {
                return curr.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            }
            curr = curr.getParent();
            guard++;
        }
        return false;
    }
    public boolean typeFast(String textToType) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo input = findEditableNode(root);
        if (input != null) {
            input.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
            Bundle args = new Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, textToType);
            return input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        }
        return false;
    }

    public boolean typeByHint(String hintOrLabel, String textToType) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        if (hintOrLabel == null || hintOrLabel.trim().isEmpty()) {
            return typeFast(textToType);
        }
        AccessibilityNodeInfo targetInput = findEditableByHint(root, hintOrLabel.toLowerCase().trim());
        if (targetInput == null) targetInput = findEditableNode(root);
        if (targetInput != null) {
            targetInput.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
            Bundle args = new Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, textToType);
            return targetInput.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        }
        return false;
    }

    public boolean clearText() {
        return typeFast("");
    }

    private AccessibilityNodeInfo findEditableNode(AccessibilityNodeInfo node) {
        if (node == null) return null;
        if (node.isEditable()) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo res = findEditableNode(node.getChild(i));
            if (res != null) return res;
        }
        return null;
    }

    private AccessibilityNodeInfo findEditableByHint(AccessibilityNodeInfo node, String lowerHint) {
        if (node == null) return null;
        if (node.isEditable()) {
            CharSequence t = node.getText();
            CharSequence d = node.getContentDescription();
            CharSequence h = android.os.Build.VERSION.SDK_INT >= 26 ? node.getHintText() : null;
            if ((t != null && t.toString().toLowerCase().contains(lowerHint))
                    || (d != null && d.toString().toLowerCase().contains(lowerHint))
                    || (h != null && h.toString().toLowerCase().contains(lowerHint))) {
                return node;
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo res = findEditableByHint(node.getChild(i), lowerHint);
            if (res != null) return res;
        }
        return null;
    }
    public boolean tapAt(int x, int y) {
        if (x <= 0 || y <= 0) return false;
        Path p = new Path();
        p.moveTo(x, y);
        GestureDescription.StrokeDescription stroke = new GestureDescription.StrokeDescription(p, 0, 60);
        GestureDescription.Builder builder = new GestureDescription.Builder();
        builder.addStroke(stroke);
        return dispatchGesture(builder.build(), null, null);
    }

    public boolean longPressAt(int x, int y) {
        if (x <= 0 || y <= 0) return false;
        Path p = new Path();
        p.moveTo(x, y);
        GestureDescription.StrokeDescription stroke = new GestureDescription.StrokeDescription(p, 0, 650);
        GestureDescription.Builder builder = new GestureDescription.Builder();
        builder.addStroke(stroke);
        return dispatchGesture(builder.build(), null, null);
    }

    public boolean swipeGesture(int x1, int y1, int x2, int y2, int durationMs) {
        Path p = new Path();
        p.moveTo(x1, y1);
        p.lineTo(x2, y2);
        GestureDescription.StrokeDescription stroke = new GestureDescription.StrokeDescription(p, 0, durationMs);
        GestureDescription.Builder builder = new GestureDescription.Builder();
        builder.addStroke(stroke);
        return dispatchGesture(builder.build(), null, null);
    }

    public void scrollDown() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int cx = dm.widthPixels / 2;
        swipeGesture(cx, (int) (dm.heightPixels * 0.78), cx, (int) (dm.heightPixels * 0.25), 350);
    }

    public void scrollUp() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int cx = dm.widthPixels / 2;
        swipeGesture(cx, (int) (dm.heightPixels * 0.25), cx, (int) (dm.heightPixels * 0.78), 350);
    }

    public void swipeLeft() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int cy = dm.heightPixels / 2;
        swipeGesture((int) (dm.widthPixels * 0.85), cy, (int) (dm.widthPixels * 0.15), cy, 300);
    }

    public void swipeRight() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int cy = dm.heightPixels / 2;
        swipeGesture((int) (dm.widthPixels * 0.15), cy, (int) (dm.widthPixels * 0.85), cy, 300);
    }

    public void goBack() {
        performGlobalAction(GLOBAL_ACTION_BACK);
    }

    public void goHome() {
        performGlobalAction(GLOBAL_ACTION_HOME);
    }

    public void openRecents() {
        performGlobalAction(GLOBAL_ACTION_RECENTS);
    }

    public void openNotifications() {
        performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS);
    }

    public boolean openAppByName(String appName) {
        if (appName == null || appName.trim().isEmpty()) return false;
        String target = appName.toLowerCase().trim();
        PackageManager pm = getPackageManager();
        List<ApplicationInfo> apps = pm.getInstalledApplications(PackageManager.GET_META_DATA);
        for (ApplicationInfo app : apps) {
            String label = pm.getApplicationLabel(app).toString().toLowerCase();
            if (label.contains(target) || app.packageName.toLowerCase().contains(target)) {
                Intent launch = pm.getLaunchIntentForPackage(app.packageName);
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(launch);
                    return true;
                }
            }
        }
        return false;
    }
    public String captureScreenBase64() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return "";
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root != null && isSensitiveScreen(root)) return "";

        final String[] resultBase64 = new String[]{""};
        final CountDownLatch latch = new CountDownLatch(1);

        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
                @Override
                public void onSuccess(ScreenshotResult screenshot) {
                    try {
                        Bitmap rawBmp = Bitmap.wrapHardwareBuffer(
                                screenshot.getHardwareBuffer(),
                                screenshot.getColorSpace()
                        );
                        if (rawBmp != null) {
                            Bitmap softBmp = rawBmp.copy(Bitmap.Config.ARGB_8888, false);
                            rawBmp.recycle();
                            screenshot.getHardwareBuffer().close();

                            int targetW = 540;
                            int targetH = (int) ((double) softBmp.getHeight() / softBmp.getWidth() * targetW);
                            Bitmap scaled = Bitmap.createScaledBitmap(softBmp, targetW, targetH, true);
                            softBmp.recycle();

                            ByteArrayOutputStream baos = new ByteArrayOutputStream();
                            scaled.compress(Bitmap.CompressFormat.JPEG, 70, baos);
                            scaled.recycle();

                            resultBase64[0] = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
                        }
                    } catch (Exception ignored) {
                    } finally {
                        latch.countDown();
                    }
                }

                @Override
                public void onFailure(int errorCode) {
                    latch.countDown();
                }
            });
            latch.await(3, TimeUnit.SECONDS);
        } catch (Exception ignored) {}

        return resultBase64[0];
    }
}
