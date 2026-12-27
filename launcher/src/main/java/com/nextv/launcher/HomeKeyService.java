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
    // 服务与桌面在同一进程，连接状态只在主线程读写，不持有服务实例。
    private static boolean connected;
    private boolean handling;

    static boolean connected() {
        return connected;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        connected = true;
    }

    @Override
    public boolean onUnbind(Intent intent) {
        connected = false;
        handling = false;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        connected = false;
        super.onDestroy();
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (event.getKeyCode() != KeyEvent.KEYCODE_HOME) {
            return false;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            // 关闭时不读取其他应用的窗口。按下、重复、抬起统一交给同一方。
            String active = HomeMode.handlesKey(this) ? activePackage() : null;
            handling = active != null;
            if (handling) {
                callDock(!getPackageName().equals(active));
            }
        }
        boolean consume = handling;
        if (event.getAction() == KeyEvent.ACTION_UP) {
            handling = false;
        }
        return consume;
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
