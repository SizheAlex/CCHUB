package com.nextv.launcher;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * Dock → App 反向删除同步。桌面长按删历史后，按来源包发各 App 已注册的 {@code *.del.toapp}。
 * 芒果无可靠反向协议，仅本地删。
 */
final class TvHistorySync {
    private static final String TAG = "NexTV/TvHistory";

    static final String ACTION_HISTORY_DEL_TOAPP = "com.tv.history.del.toapp";
    static final String ACTION_ALI_HISTORY_DEL_TOAPP = "com.tv.ali.history.del.toapp";
    static final String ACTION_HISTORY_SECRET_DEL_TOAPP = "com.tv.history.secret.del.toapp";

    static final String ACTION_QIYI_HISTORY_DEL = "com.tcl.qiyiguo.action.ACTION_PALYRECORD_DELETE";

    private TvHistorySync() {
    }

    static void notifyHistoryDeleted(Context context, LauncherContent.Card card) {
        if (context == null || card == null || card.id == null) {
            return;
        }
        String episodeId = PlayHistory.episodeId(context, card.id);
        notifyDeleted(context, card.id, card.component, episodeId);
    }

    private static void notifyDeleted(Context context, String id, String originPkg, String episodeId) {
        String videoId = stripId(id);
        if (videoId.length() == 0 && (originPkg == null || originPkg.length() == 0)) {
            return;
        }
        String pkg = originPkg == null ? "" : originPkg;
        try {
            if (id.startsWith("cibn:") || pkg.indexOf("cibn") >= 0 || TvHistoryCatcher.PKG_CIBN.equals(pkg)) {
                sendAliDelete(context, videoId);
                return;
            }
            if (id.startsWith("ktcp:") || TvHistoryCatcher.isKtcpPackage(pkg)) {
                sendKtcpDelete(context, videoId, pkg);
                return;
            }
            if (id.startsWith("qiyi:") || pkg.indexOf("qiyiguo") >= 0 || TvHistoryCatcher.PKG_QIYI.equals(pkg)) {
                sendQiyiDelete(context, videoId, episodeId);
                return;
            }
            if (id.startsWith("newtv:") || pkg.indexOf("newtv") >= 0 || pkg.indexOf("cboxtv") >= 0
                    || TvHistoryCatcher.PKG_NEWTV.equals(pkg)) {
                sendNewtvDelete(context, videoId);
                return;
            }
            if (id.startsWith("yst:") || pkg.indexOf("xiaodianshi") >= 0
                    || TvHistoryCatcher.PKG_YST.equals(pkg)) {
                sendGenericDelete(context, videoId, TvHistoryCatcher.PKG_YST);
                return;
            }
            if (id.startsWith("nextv:") || TvHistoryCatcher.PKG_NEXTV.equals(pkg)
                    || pkg.indexOf("nextv.player") >= 0) {
                sendGenericDelete(context, videoId, TvHistoryCatcher.PKG_NEXTV);
                return;
            }
            if (id.startsWith("mgtv:") || pkg.indexOf("mgtv") >= 0 || pkg.indexOf("hunantv") >= 0) {
                Notice.info(TAG, "skip dock→app delete for mgtv (no toapp protocol) id=" + id);
                return;
            }
            if (pkg.length() > 0) {
                sendGenericDelete(context, videoId, pkg);
            }
        } catch (Throwable error) {
            Notice.warn(TAG, "dock→app delete failed " + error.getClass().getSimpleName());
            Log.w(TAG, "dock→app delete", error);
        }
    }

    private static void sendAliDelete(Context context, String videoId) {
        Intent intent = new Intent(ACTION_ALI_HISTORY_DEL_TOAPP);
        intent.setPackage(TvHistoryCatcher.PKG_CIBN);
        putCommonExtras(intent, videoId, TvHistoryCatcher.PKG_CIBN);
        // 兼容通用 action。
        context.sendBroadcast(intent);
        Intent generic = new Intent(ACTION_HISTORY_DEL_TOAPP);
        generic.setPackage(TvHistoryCatcher.PKG_CIBN);
        putCommonExtras(generic, videoId, TvHistoryCatcher.PKG_CIBN);
        context.sendBroadcast(generic);
        Notice.info(TAG, "dock→app ali hist del videoId=" + videoId);
    }

    private static void sendKtcpDelete(Context context, String videoId, String pkg) {
        // SyncBroadcastReceiver：单条删除要求 srcApp == com.tv.ktcp.sync.open.detail。
        String target = TvHistoryCatcher.isKtcpPackage(pkg)
                ? pkg : TvHistoryCatcher.resolveKtcpPackage(context);
        Intent intent = new Intent(ACTION_HISTORY_DEL_TOAPP);
        intent.setPackage(target);
        intent.putExtra("videoId", videoId);
        intent.putExtra("srcApp", TvHistoryCatcher.ACTION_KTCP_DETAIL);
        context.sendBroadcast(intent);
        Notice.info(TAG, "dock→app ktcp hist del videoId=" + videoId + " pkg=" + target);
    }

    private static void sendQiyiDelete(Context context, String videoId, String episodeId) {
        Intent intent = new Intent(ACTION_QIYI_HISTORY_DEL);
        intent.setPackage(TvHistoryCatcher.PKG_QIYI);
        intent.putExtra("videoId", videoId);
        if (episodeId != null && episodeId.length() > 0) {
            intent.putExtra("episodeId", episodeId);
        } else {
            // DeleteRecordReceiver 要求 videoId+episodeId；无集 ID 时用 videoId 兜底一试。
            intent.putExtra("episodeId", videoId);
        }
        intent.putExtra("packageName", TvHistoryCatcher.PKG_QIYI);
        context.sendBroadcast(intent);
        Notice.info(TAG, "dock→app qiyi hist del videoId=" + videoId + " episodeId=" + episodeId);
    }

    private static void sendNewtvDelete(Context context, String videoId) {
        Intent intent = new Intent(ACTION_HISTORY_DEL_TOAPP);
        intent.setPackage(TvHistoryCatcher.PKG_NEWTV);
        putCommonExtras(intent, videoId, TvHistoryCatcher.PKG_NEWTV);
        context.sendBroadcast(intent);
        Intent secure = new Intent(ACTION_HISTORY_SECRET_DEL_TOAPP);
        secure.setPackage(TvHistoryCatcher.PKG_NEWTV);
        putCommonExtras(secure, videoId, TvHistoryCatcher.PKG_NEWTV);
        context.sendBroadcast(secure);
        Notice.info(TAG, "dock→app newtv hist del videoId=" + videoId);
    }

    private static void sendGenericDelete(Context context, String videoId, String pkg) {
        Intent intent = new Intent(ACTION_HISTORY_DEL_TOAPP);
        if (pkg != null && pkg.length() > 0) {
            intent.setPackage(pkg);
        }
        putCommonExtras(intent, videoId, pkg);
        context.sendBroadcast(intent);
        Notice.info(TAG, "dock→app hist del videoId=" + videoId + " pkg=" + pkg);
    }

    private static void putCommonExtras(Intent intent, String videoId, String pkg) {
        if (videoId != null && videoId.length() > 0) {
            intent.putExtra("videoId", videoId);
            intent.putExtra("showId", videoId);
            intent.putExtra("programId", videoId);
        }
        if (pkg != null && pkg.length() > 0) {
            intent.putExtra("packageName", pkg);
            intent.putExtra("package_name", pkg);
            intent.putExtra("srcApp", pkg);
            intent.putExtra("srcapp", pkg);
        }
    }

    private static String stripId(String id) {
        if (id == null || id.length() == 0) {
            return "";
        }
        int colon = id.indexOf(':');
        if (colon < 0 || colon + 1 >= id.length()) {
            return id;
        }
        String rest = id.substring(colon + 1);
        // ktcp:live:xxx
        if (rest.startsWith("live:")) {
            return rest.substring("live:".length());
        }
        return rest;
    }
}
