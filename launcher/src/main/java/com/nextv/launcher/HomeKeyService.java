package com.nextv.launcher;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * 抢在系统前面接住遥控器 Home 键。
 * 系统自己处理 Home 要先等双击判定（约 300ms）才启动桌面，这里按下就直接把 Dock 叫到最前。
 * 服务没开时一切照旧，由 {@link HomeActivity} 接系统的 Home。
 */
public final class HomeKeyService extends AccessibilityService {
    /** 这一次 Home 交还给系统处理（拿不到前台窗口时）。 */
    private boolean passThrough;

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (event.getKeyCode() != KeyEvent.KEYCODE_HOME) {
            return false;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            String active = activePackage();
            Notice.info(Notice.SHELL, "home key over " + active);
            passThrough = active == null;
            if (!passThrough) {
                callDock(!getPackageName().equals(active));
            }
        }
        return !passThrough;
    }

    private void callDock(boolean overApp) {
        Intent dock = new Intent(this, LauncherActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(LauncherActivity.EXTRA_HOME_KEY, true);
        // 前台已经是 Dock 自己时不改它记着的状态（可能正浮在应用上）。
        if (overApp) {
            dock.putExtra(LauncherActivity.EXTRA_OVER_APP, true);
        }
        startActivity(dock);
    }

    private String activePackage() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            return null;
        }
        CharSequence name = root.getPackageName();
        root.recycle();
        return name == null ? null : name.toString();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
    }
}
