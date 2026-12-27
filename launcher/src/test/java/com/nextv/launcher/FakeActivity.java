package com.nextv.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;

import java.io.File;

/**
 * 纯 JVM 下给 {@link PlaybackController} 用的 Activity：资源、文件目录、SharedPreferences 都转给 {@link FakeContext}。
 * {@code Activity()} 构造在 returnDefaultValues 下是空操作；{@code runOnUiThread} 是 final 的桩（什么都不做），
 * 所以流程里的主线程投递都走 {@link Tasks#main}，测试把它换成同步执行。
 */
final class FakeActivity extends Activity {
    private final FakeContext base;

    FakeActivity(FakeContext base) {
        this.base = base;
    }

    @Override
    public Resources getResources() {
        return base.getResources();
    }

    @Override
    public Context getApplicationContext() {
        return base;
    }

    @Override
    public File getFilesDir() {
        return base.getFilesDir();
    }

    @Override
    public SharedPreferences getSharedPreferences(String name, int mode) {
        return base.getSharedPreferences(name, mode);
    }
}
