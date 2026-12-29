package com.nextv.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Launchable apps on this device. Leanback activities win over a plain launcher
 * activity in the same package, because those are the ones that ship a banner.
 * <p>
 * 系统应用和应用商店安装的应用都显示；屏蔽 {@link #HIDDEN_PACKAGE_PREFIX}，
 * 白名单 / 置顶包例外。安装的应用排在前面并按打开次数排序，系统应用永远在后面。
 */
final class InstalledApps {
    private static final int BANNER_MAX_WIDTH = 720;
    private static final String PREF = "app_open_count";

    /** 与 SystemPanel ApiConfig.HIDDEN_PACKAGE_PREFIX 保持一致。 */
    private static final String HIDDEN_PACKAGE_PREFIX = "com.kinhank.";

    /** 与 SystemPanel ApiConfig.PINNED_LAUNCHER_PACKAGE 保持一致（前缀屏蔽例外）。 */
    private static final String PINNED_LAUNCHER_PACKAGE = "com.kinhank.launcher";

    /** 与 SystemPanel ApiConfig.VISIBLE_PACKAGE_WHITELIST 保持一致。 */
    private static final String[] VISIBLE_PACKAGE_WHITELIST = {
            "tv.huan.xiaoyoucast",
    };

    private InstalledApps() {
    }

    static LauncherContent.Card[] load(Context context) {
        PackageManager packages = context.getPackageManager();
        String self = context.getPackageName();
        LinkedHashMap<String, ResolveInfo> chosen = new LinkedHashMap<>();
        collect(packages, Intent.CATEGORY_LEANBACK_LAUNCHER, self, chosen);
        collect(packages, Intent.CATEGORY_LAUNCHER, self, chosen);

        ArrayList<LauncherContent.Card> cards = new ArrayList<>();
        HashSet<String> system = new HashSet<>();
        int banners = 0;
        int tinted = 0;
        for (ResolveInfo info : chosen.values()) {
            CharSequence label = info.loadLabel(packages);
            String title = label == null ? "" : label.toString().trim();
            if (title.length() == 0) {
                title = info.activityInfo.packageName;
            }
            Drawable banner = info.activityInfo.loadBanner(packages);
            if (banner == null && info.activityInfo.applicationInfo != null) {
                banner = info.activityInfo.applicationInfo.loadBanner(packages);
            }
            boolean wide = landscape(banner);
            Drawable artwork;
            if (wide) {
                artwork = downscale(context, banner);
                banners++;
            } else if (banner != null) {
                artwork = banner;
            } else {
                artwork = info.loadIcon(packages);
            }
            int plate = wide ? 0 : IconPalette.background(artwork);
            if (plate != 0) {
                tinted++;
            }
            String className = info.activityInfo.name;
            if (className.startsWith(".")) {
                className = info.activityInfo.packageName + className;
            }
            String component = new ComponentName(info.activityInfo.packageName, className).flattenToString();
            if (systemApp(info.activityInfo.applicationInfo)) {
                system.add(info.activityInfo.packageName);
            }
            cards.add(new LauncherContent.Card(title, null, false, artwork, wide, plate, null,
                    null, null, null, null, null, null, null, null, component));
        }
        sortByOpens(context, cards, system);
        Notice.info(Notice.SHELL, "apps=" + cards.size() + " banners=" + banners + " tinted=" + tinted);
        if (cards.isEmpty()) {
            return new LauncherContent.Card[]{new LauncherContent.Card(Text.of(context, R.string.apps_empty), null, false)};
        }
        return cards.toArray(new LauncherContent.Card[0]);
    }

    /** 应用列表里点开一次就加一。打开失败不计。 */
    static void recordOpen(Context context, String packageName) {
        if (context == null || packageName == null || packageName.length() == 0) {
            return;
        }
        SharedPreferences prefs = prefs(context);
        prefs.edit().putInt(packageName, prefs.getInt(packageName, 0) + 1).apply();
    }

    static int openCount(Context context, String packageName) {
        if (context == null || packageName == null || packageName.length() == 0) {
            return 0;
        }
        return prefs(context).getInt(packageName, 0);
    }

    /** 安装的应用在前，并按打开次数排序；系统应用永远在后面。次数相同仍按中文名。 */
    static void sortByOpens(Context context, List<LauncherContent.Card> cards) {
        sortByOpens(context, cards, null);
    }

    static void sortByOpens(Context context, List<LauncherContent.Card> cards, Set<String> system) {
        if (cards == null || cards.size() < 2) {
            return;
        }
        final Collator collator = Collator.getInstance(Locale.CHINA);
        Collections.sort(cards, (left, right) -> {
            boolean leftSystem = systemApp(system, left);
            boolean rightSystem = systemApp(system, right);
            if (leftSystem != rightSystem) {
                return leftSystem ? 1 : -1;
            }
            if (!leftSystem) {
                int byCount = Integer.compare(openCount(context, packageOf(right)), openCount(context, packageOf(left)));
                if (byCount != 0) {
                    return byCount;
                }
            }
            String leftTitle = left == null || left.title == null ? "" : left.title;
            String rightTitle = right == null || right.title == null ? "" : right.title;
            return collator.compare(leftTitle, rightTitle);
        });
    }

    static boolean systemApp(ApplicationInfo app) {
        if (app == null) {
            return false;
        }
        return (app.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                || (app.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
    }

    private static boolean systemApp(Set<String> system, LauncherContent.Card card) {
        return system != null && system.contains(packageOf(card));
    }

    static String packageOf(LauncherContent.Card card) {
        if (card == null || card.component == null || card.component.length() == 0) {
            return "";
        }
        int slash = card.component.indexOf('/');
        return slash < 0 ? card.component : card.component.substring(0, slash);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    private static void collect(PackageManager packages, String category, String self,
                                 LinkedHashMap<String, ResolveInfo> chosen) {
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(category);
        List<ResolveInfo> resolved = packages.queryIntentActivities(intent, 0);
        if (resolved == null) {
            return;
        }
        for (int i = 0; i < resolved.size(); i++) {
            ResolveInfo info = resolved.get(i);
            if (info.activityInfo == null || info.activityInfo.applicationInfo == null
                    || self.equals(info.activityInfo.packageName)) {
                continue;
            }
            if (!info.activityInfo.enabled || !info.activityInfo.applicationInfo.enabled) {
                continue;
            }
            if (!include(info.activityInfo.applicationInfo)) {
                continue;
            }
            String packageName = info.activityInfo.packageName;
            if (Intent.CATEGORY_LEANBACK_LAUNCHER.equals(category) || !chosen.containsKey(packageName)) {
                chosen.put(packageName, info);
            }
        }
    }

    /**
     * 强制可见包（置顶桌面 / 白名单）优先；
     * 再按隐藏前缀过滤；其余系统应用和用户应用都显示。
     */
    private static boolean include(ApplicationInfo app) {
        String pkg = app.packageName;
        if (forceVisible(pkg)) {
            return true;
        }
        if (HIDDEN_PACKAGE_PREFIX.length() > 0 && pkg.startsWith(HIDDEN_PACKAGE_PREFIX)) {
            return false;
        }
        return true;
    }

    private static boolean forceVisible(String pkg) {
        if (PINNED_LAUNCHER_PACKAGE.equals(pkg)) {
            return true;
        }
        for (int i = 0; i < VISIBLE_PACKAGE_WHITELIST.length; i++) {
            if (VISIBLE_PACKAGE_WHITELIST[i].equals(pkg)) {
                return true;
            }
        }
        return false;
    }

    private static boolean landscape(Drawable drawable) {
        if (drawable == null) {
            return false;
        }
        int width = drawable.getIntrinsicWidth();
        int height = drawable.getIntrinsicHeight();
        return width > 0 && height > 0 && width > height;
    }

    private static Drawable downscale(Context context, Drawable drawable) {
        if (!(drawable instanceof BitmapDrawable)) {
            return drawable;
        }
        Bitmap bitmap = ((BitmapDrawable) drawable).getBitmap();
        if (bitmap == null || bitmap.getWidth() <= BANNER_MAX_WIDTH) {
            return drawable;
        }
        int height = Math.max(1, Math.round(bitmap.getHeight() * (BANNER_MAX_WIDTH / (float) bitmap.getWidth())));
        Bitmap scaled = Bitmap.createScaledBitmap(bitmap, BANNER_MAX_WIDTH, height, true);
        return new BitmapDrawable(context.getResources(), scaled);
    }
}
