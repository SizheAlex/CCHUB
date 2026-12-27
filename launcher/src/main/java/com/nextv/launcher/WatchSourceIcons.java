package com.nextv.launcher;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.util.DisplayMetrics;
import android.util.LruCache;

import java.util.HashSet;

/**
 * 播放源图标：优先用已安装电视 App 的 {@code android:icon}；
 * 没装时再用豆瓣返回的平台图标。都没有才只显示名称。
 */
final class WatchSourceIcons {
    static final int TILE = 72;
    static final int BUTTON = 30;
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(24);
    private static final HashSet<String> LOADING = new HashSet<String>();
    private static final HashSet<String> FAILED = new HashSet<String>();

    private WatchSourceIcons() {
    }

    static Drawable tile(Context context, String key, DoubanArt.WatchSource source, Runnable ready) {
        return drawable(context, key, source, TILE, ready);
    }

    static Drawable button(Context context, String key, DoubanArt.WatchSource source, Runnable ready) {
        return drawable(context, key, source, BUTTON, ready);
    }

    static String packageOf(Context context, String key, DoubanArt.WatchSource source) {
        if (WatchSourceOrder.VVPLAY.equals(key)) {
            return PlayerApp.PACKAGE;
        }
        return DoubanWatchOpen.packageOf(context, source);
    }

    private static Drawable drawable(Context context, String key, DoubanArt.WatchSource source,
                                    int size, Runnable ready) {
        Bitmap bitmap = installed(context, packageOf(context, key, source));
        if (bitmap == null && source != null && source.icon.length() > 0) {
            bitmap = remote(context, source.icon, ready);
        }
        if (bitmap == null || context == null) {
            return null;
        }
        BitmapDrawable icon = new BitmapDrawable(context.getResources(), bitmap);
        icon.setFilterBitmap(true);
        icon.setAntiAlias(true);
        icon.setBounds(0, 0, size, size);
        return icon;
    }

    private static Bitmap installed(Context context, String pkg) {
        if (context == null || pkg == null || pkg.length() == 0) {
            return null;
        }
        Bitmap cached = CACHE.get(pkg);
        if (cached != null && !cached.isRecycled()) {
            return cached;
        }
        try {
            PackageManager pm = context.getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            Drawable raw = loadDense(pm, info);
            if (raw == null) {
                raw = pm.getApplicationIcon(info);
            }
            Bitmap baked = bake(raw, TILE * 2);
            if (baked != null) {
                CACHE.put(pkg, baked);
            }
            return baked;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Bitmap remote(final Context context, final String url, final Runnable ready) {
        Bitmap cached = CACHE.get(url);
        if (cached != null && !cached.isRecycled()) {
            return cached;
        }
        synchronized (LOADING) {
            if (FAILED.contains(url) || !LOADING.add(url)) {
                return null;
            }
        }
        Tasks.io("watch-icon", new Runnable() {
            @Override
            public void run() {
                Bitmap fetched = PosterLoader.fetchNow(url, TILE * 2);
                final Bitmap baked = fetched == null ? null : scale(fetched, TILE * 2);
                if (baked != null) {
                    CACHE.put(url, baked);
                }
                synchronized (LOADING) {
                    LOADING.remove(url);
                    if (baked == null) {
                        FAILED.add(url);
                    }
                }
                if (baked != null && ready != null && context != null) {
                    Tasks.main(ready);
                }
            }
        });
        return null;
    }

    private static Drawable loadDense(PackageManager pm, ApplicationInfo info) {
        if (info == null || info.icon == 0) {
            return null;
        }
        try {
            Resources res = pm.getResourcesForApplication(info);
            int[] densities = {
                    DisplayMetrics.DENSITY_XXXHIGH,
                    DisplayMetrics.DENSITY_XXHIGH,
                    DisplayMetrics.DENSITY_XHIGH,
                    DisplayMetrics.DENSITY_HIGH,
            };
            for (int i = 0; i < densities.length; i++) {
                Drawable drawable = res.getDrawableForDensity(info.icon, densities[i], null);
                if (drawable != null) {
                    return drawable.mutate();
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Bitmap bake(Drawable raw, int edge) {
        if (raw == null || edge <= 0) {
            return null;
        }
        Bitmap bitmap = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Drawable copy = raw.getConstantState() != null
                ? raw.getConstantState().newDrawable().mutate() : raw.mutate();
        copy.setBounds(0, 0, edge, edge);
        copy.draw(canvas);
        return bitmap;
    }

    private static Bitmap scale(Bitmap source, int edge) {
        if (source.getWidth() == edge && source.getHeight() == edge) {
            return source;
        }
        return Bitmap.createScaledBitmap(source, edge, edge, true);
    }
}
