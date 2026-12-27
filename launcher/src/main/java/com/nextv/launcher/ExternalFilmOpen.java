package com.nextv.launcher;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

/**
 * 打开站外影视 App 的详情/分集页。
 * 与历史、追更卡回跳同一套 Intent 约定（极光 / 奇异果 / 酷喵 / 芒果 / 小电视 / 央视 / 咪咕）。
 */
final class ExternalFilmOpen {
    private ExternalFilmOpen() {
    }

    /**
     * @param id      历史 id，如 {@code ktcp:…} / {@code qiyi:…}；可空
     * @param pkg     电视端包名
     * @param openUri 回跳 URI（{@code intent:} / {@code mgtvapp://} / {@code yst://} / 其它 scheme）
     */
    static boolean open(Context context, String id, String pkg, String openUri) {
        if (context == null) {
            return false;
        }
        String safeId = id == null ? "" : id;
        String safePkg = pkg == null ? "" : pkg;
        String safeUri = openUri == null ? "" : openUri;
        try {
            Intent intent = build(context, safeId, safePkg, safeUri);
            if (intent == null) {
                return false;
            }
            return start(context, intent, safeUri.length() > 0 ? safeUri : safeId + " " + safePkg);
        } catch (Throwable error) {
            Notice.warn(Notice.SHELL, "external open " + error.getClass().getSimpleName());
            return false;
        }
    }

    /** 直接跳转已拼好的 Intent（避免 toUri/parseUri 丢 extras，咪视界依赖 extras.action）。 */
    static boolean openIntent(Context context, Intent intent) {
        if (context == null || intent == null) {
            return false;
        }
        try {
            return start(context, intent, String.valueOf(intent.getData()));
        } catch (Throwable error) {
            Notice.warn(Notice.SHELL, "external openIntent " + error.getClass().getSimpleName());
            return false;
        }
    }

    private static boolean start(Context context, Intent intent, String label) {
        Intent launch = new Intent(intent);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        // 用 ApplicationContext，避免详情页 hold 期间 Activity.startActivity 被 refuseLeave 拦掉。
        Context app = context.getApplicationContext();
        (app != null ? app : context).startActivity(launch);
        Notice.info(Notice.SHELL, "external open " + (label == null ? "" : label));
        return true;
    }

    /** 历史 / 追更卡片回跳。 */
    static boolean openCard(Context context, LauncherContent.Card card) {
        if (card == null) {
            return false;
        }
        return open(context, card.id, card.component, card.feed);
    }

    private static Intent build(Context context, String id, String pkg, String openUri) throws Exception {
        if (openUri.startsWith("intent:")) {
            Intent intent = Intent.parseUri(openUri, Intent.URI_INTENT_SCHEME);
            if (pkg.length() > 0 && intent.getPackage() == null) {
                intent.setPackage(pkg);
            }
            return intent;
        }
        if (openUri.startsWith("mgtvapp://")) {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(openUri));
            intent.setPackage(pkg.length() > 0 ? pkg : resolveMgtvPackage(context));
            intent.addCategory(Intent.CATEGORY_DEFAULT);
            return intent;
        }
        if (id.startsWith("mgtv:")) {
            Intent intent = new Intent(TvHistoryCatcher.ACTION_MGTV_DETAIL);
            intent.setPackage(pkg.length() > 0 ? pkg : resolveMgtvPackage(context));
            intent.addCategory(Intent.CATEGORY_DEFAULT);
            String videoId = id.substring("mgtv:".length());
            if (videoId.length() > 0) {
                intent.putExtra("videoId", videoId);
                intent.putExtra("clipId", videoId);
                intent.putExtra("plId", videoId);
            }
            return intent;
        }
        if (id.startsWith("yst:") && openUri.length() > 0) {
            Intent intent = new Intent("com.xiaodianshi.tv.yst.uri");
            intent.setData(Uri.parse(openUri));
            intent.addCategory(Intent.CATEGORY_DEFAULT);
            intent.putExtra("uri", openUri);
            intent.setPackage(pkg.length() > 0 ? pkg : TvHistoryCatcher.PKG_YST);
            return intent;
        }
        if (id.startsWith("qiyi:")) {
            Intent intent = new Intent(TvHistoryCatcher.ACTION_QIYI_DETAIL);
            intent.setPackage(pkg.length() > 0 ? pkg : TvHistoryCatcher.PKG_QIYI);
            intent.addCategory(Intent.CATEGORY_DEFAULT);
            String videoId = id.substring("qiyi:".length());
            if (videoId.length() > 0) {
                intent.putExtra("videoId", videoId);
            }
            return intent;
        }
        if (id.startsWith("newtv:")) {
            Intent intent = new Intent(TvHistoryCatcher.ACTION_NEWTV_SPLASH);
            intent.setPackage(pkg.length() > 0 ? pkg : TvHistoryCatcher.PKG_NEWTV);
            intent.addCategory(Intent.CATEGORY_DEFAULT);
            String videoId = id.substring("newtv:".length());
            if (videoId.length() > 0) {
                intent.putExtra("videoId", videoId);
            }
            return intent;
        }
        if (id.startsWith("ktcp:")) {
            Intent intent = new Intent(TvHistoryCatcher.ACTION_KTCP_DETAIL);
            String ktcpPkg = pkg.length() > 0 && TvHistoryCatcher.isKtcpPackage(pkg)
                    ? pkg : TvHistoryCatcher.resolveKtcpPackage(context);
            intent.setPackage(ktcpPkg);
            intent.addCategory(Intent.CATEGORY_DEFAULT);
            String videoId = id.startsWith("ktcp:live:")
                    ? id.substring("ktcp:live:".length())
                    : id.substring("ktcp:".length());
            if (videoId.length() > 0) {
                intent.putExtra("videoId", videoId);
                intent.putExtra("cover_id", videoId);
            }
            return intent;
        }
        if (id.startsWith("cibn:") && openUri.length() == 0) {
            String showId = id.substring("cibn:".length());
            openUri = "cibntv_yingshi://yingshi_detail/?from=cchub&id=" + showId;
            pkg = pkg.length() > 0 ? pkg : TvHistoryCatcher.PKG_CIBN;
        }
        if (openUri.length() > 0) {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(openUri));
            if (pkg.length() > 0) {
                intent.setPackage(pkg);
            }
            intent.addCategory(Intent.CATEGORY_DEFAULT);
            // 咪视界 Splash 的 miguvideo filter 同时要 DEFAULT + BROWSABLE
            if (openUri.startsWith("miguvideo:")) {
                intent.addCategory(Intent.CATEGORY_BROWSABLE);
            }
            return intent;
        }
        if (pkg.length() > 0) {
            return context.getPackageManager().getLaunchIntentForPackage(pkg);
        }
        return null;
    }

    static String resolveMgtvPackage(Context context) {
        if (isInstalled(context, TvHistoryCatcher.PKG_MGTV)) {
            return TvHistoryCatcher.PKG_MGTV;
        }
        if (isInstalled(context, TvHistoryCatcher.PKG_MGTV_TV)) {
            return TvHistoryCatcher.PKG_MGTV_TV;
        }
        return TvHistoryCatcher.PKG_MGTV_TV;
    }

    static String resolveMiguPackage(Context context) {
        if (isInstalled(context, "cn.miguvideo.migutv")) {
            return "cn.miguvideo.migutv";
        }
        if (isInstalled(context, "com.cmcc.cmvideo")) {
            return "com.cmcc.cmvideo";
        }
        return "cn.miguvideo.migutv";
    }

    static boolean isInstalled(Context context, String pkg) {
        if (context == null || pkg == null || pkg.length() == 0) {
            return false;
        }
        try {
            context.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
