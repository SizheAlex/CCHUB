package com.nextv.launcher;

import android.app.Activity;
import android.app.role.RoleManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.provider.Settings;

/** 系统默认桌面和已授权的主页键服务是两个入口，独立的应用图标始终保留。 */
final class HomeMode {
    private static final String PREFS = "nextv_launcher";
    private static final String HANDLE_HOME = "handle_home_key";

    private HomeMode() {
    }

    static boolean handlesKey(Context context) {
        // 升级前已经在用主页键服务的电视保持原来的行为。
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(HANDLE_HOME, true);
    }

    static void setKeyHandling(Context context, boolean enabled) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(HANDLE_HOME, enabled).apply();
    }

    private static Intent homeIntent() {
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
    }

    private static boolean isSystemHome(Context context) {
        ResolveInfo home = context.getPackageManager().resolveActivity(
                homeIntent(), PackageManager.MATCH_DEFAULT_ONLY);
        return home != null && home.activityInfo != null
                && context.getPackageName().equals(home.activityInfo.packageName);
    }

    static boolean enabled(Context context) {
        return (HomeKeyService.connected() && handlesKey(context)) || isSystemHome(context);
    }

    /** 主页键服务已连上，或 CCHub 已经是系统桌面，开关才能真正生效。 */
    static boolean authorized(Context context) {
        return HomeKeyService.connected() || isSystemHome(context);
    }

    static boolean isAlternative(ActivityInfo info, String ownPackage) {
        // Android 首次配置时的临时 FallbackHome 不能作为长期可用的桌面。
        return info != null && info.exported && info.enabled && info.packageName != null
                && !ownPackage.equals(info.packageName) && !"android".equals(info.packageName)
                && info.name != null && !info.name.endsWith("FallbackHome");
    }

    private static boolean hasAlternative(Context context) {
        for (ResolveInfo item : context.getPackageManager().queryIntentActivities(
                homeIntent(), PackageManager.MATCH_DEFAULT_ONLY)) {
            if (isAlternative(item.activityInfo, context.getPackageName())) {
                return true;
            }
        }
        return false;
    }

    static void setEnabled(Activity activity, boolean enabled) {
        PackageManager pm = activity.getPackageManager();
        ComponentName entry = new ComponentName(activity, HomeActivity.class);
        try {
            if (!enabled) {
                // 小米电视等设备的原厂桌面仍是默认桌面，这时只要放行按键。
                if (isSystemHome(activity)) {
                    if (!hasAlternative(activity)) {
                        Notice.alert(activity, Text.of(activity, R.string.home_no_alternative));
                        return;
                    }
                    // 只退出 HOME 角色，不禁用应用、无障碍服务或其他桌面。
                    pm.setComponentEnabledSetting(entry, PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                            PackageManager.DONT_KILL_APP);
                }
                setKeyHandling(activity, false);
                return;
            }
            if (pm.getComponentEnabledSetting(entry) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                pm.setComponentEnabledSetting(entry, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                        PackageManager.DONT_KILL_APP);
            }
            if (HomeKeyService.connected() || isSystemHome(activity)) {
                setKeyHandling(activity, true);
                return;
            }
            // 没有已授权的按键服务时，交给系统选择。取消选择不会把开关误显示为开启。
            requestHome(activity);
        } catch (SecurityException | IllegalArgumentException error) {
            Notice.warn(Notice.SHELL, "home selection unavailable", error);
            Notice.alert(activity, Text.of(activity, R.string.home_choose_manually));
        }
    }

    private static void requestHome(Activity activity) {
        if (Build.VERSION.SDK_INT >= 29) {
            RoleManager roles = activity.getSystemService(RoleManager.class);
            if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME)
                    && launch(activity, roles.createRequestRoleIntent(RoleManager.ROLE_HOME))) {
                return;
            }
        }
        if (launch(activity, new Intent(Settings.ACTION_HOME_SETTINGS))) {
            return;
        }
        // 部分电视没有默认桌面设置页，只能由用户在系统设置中授权主页键服务。
        if (launch(activity, new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))) {
            Notice.alert(activity, Text.of(activity, R.string.home_choose_manually));
            setKeyHandling(activity, true);
            return;
        }
        // 小米电视没有系统无障碍页，打开电视设置并说明开关还不能生效。
        if (launch(activity, new Intent("com.xiaomi.mitv.settings.SETTINGS"))) {
            Notice.alert(activity, Text.of(activity, R.string.home_service_mitv));
            setKeyHandling(activity, true);
            return;
        }
        Notice.alert(activity, Text.of(activity, R.string.home_service_unavailable));
    }

    static boolean canLaunch(PackageManager pm, Intent intent) {
        return pm != null && intent != null && intent.resolveActivity(pm) != null;
    }

    private static boolean launch(Activity activity, Intent intent) {
        if (!canLaunch(activity.getPackageManager(), intent)) {
            return false;
        }
        try {
            activity.startActivity(intent);
            return true;
        } catch (ActivityNotFoundException | SecurityException ignored) {
            return false;
        }
    }
}
