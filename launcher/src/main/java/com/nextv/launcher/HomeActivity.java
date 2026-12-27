package com.nextv.launcher;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/**
 * 系统桌面入口，本身不画界面，只铺系统壁纸。
 * Android 9 把桌面层永远合成在所有应用之下，透明桌面盖不住应用；
 * 所以 Dock 放在普通任务里，这里每次被叫到前台就把 Dock 拉到最前，再退到所有应用后面。
 */
public final class HomeActivity extends Activity {
    private boolean homeKey;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        homeKey = true;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        homeKey = true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 这里每次都会把自己退到后台，自己的 stop 状态说明不了什么；看 Dock 是不是正被别的应用盖着。
        // 系统「一键清理」也会走这条路，那时 Dock 在前台或刚被拉起，不能当成浮在应用上。
        // Dock 被系统回收后 covered 仍保留，这样 Home 还能浮在下面那个应用上。
        boolean overApp = homeKey && LauncherActivity.covered();
        Intent dock = new Intent(this, LauncherActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(LauncherActivity.EXTRA_HOME_KEY, homeKey)
                .putExtra(LauncherActivity.EXTRA_OVER_APP, overApp);
        homeKey = false;
        startActivity(dock);
        overridePendingTransition(0, 0);
        moveTaskToBack(true);
    }

    @Override
    public void onBackPressed() {
    }
}
