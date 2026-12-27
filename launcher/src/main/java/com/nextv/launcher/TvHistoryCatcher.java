package com.nextv.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.Charset;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 抓取视频 App 推给桌面的历史广播（腾讯极光/酷喵/小电视/奇异果/芒果/央视频/NexTV Player 等）。
 * <p>
 * {@link #install(Context)} 动态挂在 ApplicationContext，离开桌面播片仍能收。
 * 已落盘：酷喵 {@code com.tv.ali.history.add}；云视听小电视 TCL / 康佳 / 酷开；
 * 银河奇异果 TCL {@code com.tv.history.add}（{@code packageName=com.tcl.qiyiguo}）；
 * 云视听极光 {@code com.tv.history.add}/{@code .secure.add}/{@code live.history.add}
 * （{@code package_name=com.ktcp.csvideo} 或 {@code com.ktcp.video}）；
 * 芒果TV TCL {@code com.tv.history.add}（{@code packageName=com.hunantv.market}）；
 * 芒果TV 通用渠道路径（如 HWQJF / {@code com.mgtv.tv}）{@code com.mgtv.history.add}；
 * 央视频TV {@code com.tv.history.add}/{@code .secure.add}
 * （{@code packageName=com.newtv.cboxtv}），康佳路径另发 {@code com.tv.playrecord.add.to.konka.videorecords}；
 * NexTV Player {@code com.tv.history.add}（{@code packageName=com.nextv.player}）。
 * <p>
 * 追更/收藏（落 {@link PlayFollow}）：酷喵 {@code com.tv.ali.favorite.add}；
 * 奇异果 / 小电视 TCL / 央视频 {@code com.tv.favorite.add}；
 * 极光 {@code com.tv.favorite.add}/{@code .secure.add}（云配 {@code watch_action.follow}）；
 * NexTV Player {@code com.tv.favorite.add}。
 * 日志：{@code adb logcat -s NexTV/TvHistory:V}；落盘 {@code files/probe-tv-history.log}。
 */
public final class TvHistoryCatcher extends BroadcastReceiver {
    static final String TAG = "NexTV/TvHistory";

    static final String ACTION_ALI_ADD = "com.tv.ali.history.add";
    static final String ACTION_ALI_DEL = "com.tv.ali.history.del.tolauncher";
    static final String ACTION_ALI_FAV_ADD = "com.tv.ali.favorite.add";
    static final String ACTION_ALI_FAV_DEL = "com.tv.ali.favorite.del.tolauncher";
    static final String ACTION_TV_ADD = "com.tv.history.add";
    static final String ACTION_TV_DEL = "com.tv.history.del.tolauncher";
    static final String ACTION_TV_SECURE_ADD = "com.tv.history.secure.add";
    static final String ACTION_TV_SECURE_DEL = "com.tv.history.secure.del.tolauncher";
    static final String ACTION_LIVE_ADD = "com.tv.live.history.add";
    static final String ACTION_FAV_ADD = "com.tv.favorite.add";
    static final String ACTION_FAV_SECURE_ADD = "com.tv.favorite.secure.add";
    static final String ACTION_FAV_DEL = "com.tv.favorite.del.tolauncher";
    static final String ACTION_FAV_SECURE_DEL = "com.tv.favorite.secure.del.tolauncher";
    static final String ACTION_KONKA_ADD = "com.tv.playrecord.add.to.konka.videorecords";
    static final String ACTION_KONKA_DEL = "com.tv.playrecord.delete.to.konka.videorecords";
    static final String ACTION_COOCAA_ADD = "coocaa.intent.action.broadcast.thirdplayrecords";
    /** 芒果非 TCL 渠道（CommonHistorySender），如 com.mgtv.tv / HWQJF。 */
    static final String ACTION_MGTV_COMMON_ADD = "com.mgtv.history.add";
    static final String ACTION_MGTV_COMMON_DEL = "com.mgtv.history.del";
    /** 酷喵酷开渠道收藏。 */
    static final String ACTION_COOCAA_FAV_ADD = "coocaa.intent.action.broadcast.thirdplaycollects";

    static final String PKG_YST = "com.xiaodianshi.tv.yst";
    static final String PKG_CIBN = "com.cibn.tv";
    static final String PKG_QIYI = "com.tcl.qiyiguo";
    /** TCL 渠道极光。 */
    static final String PKG_KTCP_CSVIDEO = "com.ktcp.csvideo";
    /** 另一套极光（本机常见）。 */
    static final String PKG_KTCP_VIDEO = "com.ktcp.video";
    /** @deprecated 兼容旧引用；优先 {@link #PKG_KTCP_CSVIDEO} / {@link #resolveKtcpPackage}。 */
    static final String PKG_KTCP = PKG_KTCP_CSVIDEO;
    static final String PKG_MGTV = "com.hunantv.market";
    static final String PKG_MGTV_TV = "com.mgtv.tv";
    /** 央视频TV（未来电视 / NewTV）。 */
    static final String PKG_NEWTV = "com.newtv.cboxtv";
    /** NexTV 独立 Player。 */
    static final String PKG_NEXTV = "com.nextv.player";
    static final String ACTION_NEXTV_PLAY = "com.nextv.player.PLAY";
    static final String ACTION_QIYI_DETAIL = "com.tcl.qiyiguo.action.ACTION_DETAIL";
    static final String ACTION_KTCP_DETAIL = "com.tv.ktcp.sync.open.detail";
    static final String ACTION_MGTV_DETAIL = "com.mgtv.playhistory.from.tc";
    /** 央视频默认回跳 Action（广播里 srcApp 默认也是它）。 */
    static final String ACTION_NEWTV_SPLASH = "tv.newtv.cboxtv.SplashActivity";

    static final String[] ACTIONS = {
            ACTION_TV_ADD,
            ACTION_TV_DEL,
            "com.tv.history.change",
            ACTION_TV_SECURE_ADD,
            ACTION_TV_SECURE_DEL,
            ACTION_LIVE_ADD,
            ACTION_ALI_ADD,
            ACTION_ALI_DEL,
            ACTION_ALI_FAV_ADD,
            ACTION_ALI_FAV_DEL,
            ACTION_FAV_ADD,
            ACTION_FAV_DEL,
            ACTION_FAV_SECURE_ADD,
            ACTION_FAV_SECURE_DEL,
            ACTION_KONKA_ADD,
            ACTION_KONKA_DEL,
            ACTION_COOCAA_ADD,
            ACTION_COOCAA_FAV_ADD,
            ACTION_MGTV_COMMON_ADD,
            ACTION_MGTV_COMMON_DEL,
    };

    private static final Object LOCK = new Object();
    private static final TvHistoryCatcher INSTANCE = new TvHistoryCatcher();
    private static boolean installed;

    static void install(Context context) {
        if (context == null) {
            return;
        }
        synchronized (LOCK) {
            if (installed) {
                return;
            }
            IntentFilter filter = new IntentFilter();
            for (int i = 0; i < ACTIONS.length; i++) {
                filter.addAction(ACTIONS[i]);
            }
            Context app = context.getApplicationContext();
            // API 33+ 需显式导出，否则收不到其它 App 的隐式广播。
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(INSTANCE, filter, Context.RECEIVER_EXPORTED);
            } else {
                app.registerReceiver(INSTANCE, filter);
            }
            installed = true;
            Notice.info(TAG, "installed actions=" + ACTIONS.length);
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        Context app = context == null ? null : context.getApplicationContext();
        if (app != null) {
            install(app);
        }
        dump(app, intent);
        ingest(app, intent);
    }

    static void ingest(Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        String action = intent.getAction();
        if (isFavoriteDel(action)) {
            ingestFavoriteDel(context, intent, action);
            return;
        }
        if (isFavoriteAdd(action)) {
            ingestFavoriteAdd(context, intent, action);
            return;
        }
        if (isHistoryDel(action)) {
            ingestHistoryDel(context, intent, action);
            return;
        }
        if (ACTION_ALI_ADD.equals(action)) {
            ingestYouku(context, intent);
            return;
        }
        // NexTV Player：行业约定 com.tv.history.add，靠 packageName 分流。
        if (ACTION_TV_ADD.equals(action) && fromNextv(intent)) {
            ingestNextv(context, intent);
            return;
        }
        // 极光：package_name（下划线）；可走 add / secure.add / live.history.add。
        if ((ACTION_TV_ADD.equals(action) || ACTION_TV_SECURE_ADD.equals(action)
                || ACTION_LIVE_ADD.equals(action)) && fromKtcp(context, intent)) {
            ingestKtcp(context, intent, action);
            return;
        }
        // 芒果TV 通用渠道（com.mgtv.tv 等）：com.mgtv.history.add。
        if (ACTION_MGTV_COMMON_ADD.equals(action)) {
            ingestMgtvCommon(context, intent);
            return;
        }
        // 芒果TV TCL：packageName=com.hunantv.market / srcApp=com.mgtv.playhistory.from.tc。
        if (ACTION_TV_ADD.equals(action) && fromMgtv(intent)) {
            ingestMgtv(context, intent);
            return;
        }
        // 央视频TV：LauncherBroadcastSender → com.tv.history.add；同机也可能再发康佳 action。
        if ((ACTION_TV_ADD.equals(action) || ACTION_TV_SECURE_ADD.equals(action)
                || ACTION_KONKA_ADD.equals(action)) && fromNewtv(intent)) {
            ingestNewtv(context, intent, ACTION_KONKA_ADD.equals(action));
            return;
        }
        // 奇异果与小电视共用 com.tv.history.add，按 packageName / srcApp 分流。
        if (ACTION_TV_ADD.equals(action) && fromQiyi(intent)) {
            ingestQiyi(context, intent);
            return;
        }
        if (ACTION_TV_ADD.equals(action) || ACTION_KONKA_ADD.equals(action) || ACTION_COOCAA_ADD.equals(action)) {
            ingestYst(context, intent, action);
        }
    }

    private static boolean isFavoriteAdd(String action) {
        return ACTION_FAV_ADD.equals(action)
                || ACTION_FAV_SECURE_ADD.equals(action)
                || ACTION_ALI_FAV_ADD.equals(action)
                || ACTION_COOCAA_FAV_ADD.equals(action);
    }

    private static boolean isFavoriteDel(String action) {
        return ACTION_FAV_DEL.equals(action)
                || ACTION_FAV_SECURE_DEL.equals(action)
                || ACTION_ALI_FAV_DEL.equals(action);
    }

    private static boolean isHistoryDel(String action) {
        return ACTION_TV_DEL.equals(action)
                || ACTION_TV_SECURE_DEL.equals(action)
                || ACTION_ALI_DEL.equals(action)
                || ACTION_KONKA_DEL.equals(action)
                || ACTION_MGTV_COMMON_DEL.equals(action);
    }

    /** App → Dock 删历史。 */
    private static void ingestHistoryDel(Context context, Intent intent, String action) {
        boolean encrypted = ACTION_TV_SECURE_DEL.equals(action) && intent.getBooleanExtra("encrypt", false);
        int encryptType = 0;
        Bundle extras = intent.getExtras();
        if (extras != null && extras.containsKey("encryptType")) {
            Object raw = extras.get("encryptType");
            if (raw instanceof Number) {
                encryptType = ((Number) raw).intValue();
            }
        }
        byte[] encryptIv = extras == null ? null : extras.getByteArray("encryptIv");
        String videoId = encrypted
                ? ktcpText(context, intent, "videoId", true, encryptType, encryptIv)
                : first(first(text(intent, "videoId"), text(intent, "showId")),
                first(text(intent, "programId"), text(intent, "jumpId")));
        if (videoId.length() == 0 && ACTION_KONKA_DEL.equals(action)) {
            videoId = first(text(intent, "id"), text(intent, "avId"));
        }
        String pkg = encrypted
                ? first(ktcpText(context, intent, "package_name", true, encryptType, encryptIv),
                ktcpText(context, intent, "packageName", true, encryptType, encryptIv))
                : first(first(text(intent, "packageName"), text(intent, "package_name")),
                first(text(intent, "srcApp"), text(intent, "srcapp")));
        if (ACTION_ALI_DEL.equals(action) || PKG_CIBN.equals(pkg) || pkg.indexOf("cibn") >= 0) {
            removeHistory(context, videoId, PKG_CIBN, "cibn:");
            return;
        }
        if (ACTION_MGTV_COMMON_DEL.equals(action) || fromMgtv(intent)
                || PKG_MGTV.equals(pkg) || PKG_MGTV_TV.equals(pkg)
                || pkg.indexOf("mgtv") >= 0 || pkg.indexOf("hunantv") >= 0) {
            removeHistory(context, videoId, pkg.length() > 0 ? pkg : PKG_MGTV, "mgtv:");
            return;
        }
        if (fromNextv(intent) || PKG_NEXTV.equals(pkg) || pkg.indexOf("nextv.player") >= 0) {
            removeHistory(context, videoId, PKG_NEXTV, "nextv:");
            return;
        }
        if (isKtcpPackage(pkg) || fromKtcp(context, intent)) {
            String ktcpPkg = normalizeKtcpPackage(context, pkg);
            removeHistory(context, videoId, ktcpPkg, "ktcp:");
            return;
        }
        if (fromNewtv(intent) || PKG_NEWTV.equals(pkg) || pkg.indexOf("newtv") >= 0
                || pkg.indexOf("cboxtv") >= 0) {
            removeHistory(context, videoId, PKG_NEWTV, "newtv:");
            return;
        }
        if (fromQiyi(intent) || PKG_QIYI.equals(pkg) || pkg.indexOf("qiyiguo") >= 0) {
            removeHistory(context, videoId, PKG_QIYI, "qiyi:");
            return;
        }
        if (fromYst(intent, ACTION_TV_ADD) || PKG_YST.equals(pkg) || pkg.indexOf("xiaodianshi") >= 0
                || ACTION_KONKA_DEL.equals(action)) {
            removeHistory(context, videoId, PKG_YST, "yst:");
        }
    }

    private static void removeHistory(Context context, String videoId, String pkg, String idPrefix) {
        if (videoId != null && videoId.length() > 0) {
            PlayHistory.remove(context, idPrefix + videoId, null);
            // 极光直播历史 id 形如 ktcp:live:xxx
            if ("ktcp:".equals(idPrefix)) {
                PlayHistory.remove(context, "ktcp:live:" + videoId, null);
            }
            Notice.info(TAG, "history removed " + idPrefix + videoId);
            return;
        }
        if (pkg != null && pkg.length() > 0) {
            PlayHistory.removeByOriginPkg(context, pkg, null);
            Notice.info(TAG, "history cleared pkg=" + pkg);
        }
    }

    /** 收藏/追剧 add → {@link PlayFollow}（分流同历史）。 */
    private static void ingestFavoriteAdd(Context context, Intent intent, String action) {
        // 酷喵：非 TCL 发 ali.favorite.add；TCL 发通用 favorite.add 且 packageName=com.cibn.tv。
        if (ACTION_ALI_FAV_ADD.equals(action) || ACTION_COOCAA_FAV_ADD.equals(action) || fromCibn(intent)) {
            ingestYoukuFavorite(context, intent);
            return;
        }
        if (fromNextv(intent)) {
            ingestNextvFavorite(context, intent);
            return;
        }
        if (fromKtcpFavorite(context, intent, action)) {
            ingestKtcpFavorite(context, intent, action);
            return;
        }
        if (fromNewtv(intent)) {
            ingestNewtvFavorite(context, intent);
            return;
        }
        if (fromQiyi(intent)) {
            ingestQiyiFavorite(context, intent);
            return;
        }
        if (fromYstFavorite(intent)) {
            ingestYstFavorite(context, intent);
        }
    }

    private static boolean fromCibn(Intent intent) {
        String pkg = first(first(text(intent, "packageName"), text(intent, "package_name")),
                first(text(intent, "srcApp"), text(intent, "srcapp")));
        return PKG_CIBN.equals(pkg) || pkg.indexOf("cibn") >= 0;
    }

    private static void ingestFavoriteDel(Context context, Intent intent, String action) {
        boolean encrypted = ACTION_FAV_SECURE_DEL.equals(action) && intent.getBooleanExtra("encrypt", false);
        int encryptType = 0;
        Bundle extras = intent.getExtras();
        if (extras != null && extras.containsKey("encryptType")) {
            Object raw = extras.get("encryptType");
            if (raw instanceof Number) {
                encryptType = ((Number) raw).intValue();
            }
        }
        byte[] encryptIv = extras == null ? null : extras.getByteArray("encryptIv");
        String videoId = encrypted
                ? ktcpText(context, intent, "videoId", true, encryptType, encryptIv)
                : first(text(intent, "videoId"), text(intent, "showId"), text(intent, "programId"));
        String pkg = encrypted
                ? first(ktcpText(context, intent, "package_name", true, encryptType, encryptIv),
                ktcpText(context, intent, "packageName", true, encryptType, encryptIv))
                : first(first(text(intent, "packageName"), text(intent, "package_name")),
                first(text(intent, "srcApp"), text(intent, "srcapp")));
        if (ACTION_ALI_FAV_DEL.equals(action) || PKG_CIBN.equals(pkg) || pkg.indexOf("cibn") >= 0) {
            removeFollow(context, videoId, PKG_CIBN, "cibn:");
            return;
        }
        if (fromNextv(intent) || PKG_NEXTV.equals(pkg) || pkg.indexOf("nextv.player") >= 0) {
            removeFollow(context, videoId, PKG_NEXTV, "nextv:");
            return;
        }
        if (isKtcpPackage(pkg) || fromKtcpFavorite(context, intent, action)) {
            String ktcpPkg = normalizeKtcpPackage(context, pkg);
            removeFollow(context, videoId, ktcpPkg, "ktcp:");
            return;
        }
        if (fromNewtv(intent) || PKG_NEWTV.equals(pkg)) {
            removeFollow(context, videoId, PKG_NEWTV, "newtv:");
            return;
        }
        if (fromQiyi(intent) || PKG_QIYI.equals(pkg)) {
            removeFollow(context, videoId, PKG_QIYI, "qiyi:");
            return;
        }
        if (fromYstFavorite(intent) || PKG_YST.equals(pkg) || pkg.indexOf("xiaodianshi") >= 0) {
            removeFollow(context, videoId, PKG_YST, "yst:");
        }
    }

    private static void removeFollow(Context context, String videoId, String pkg, String idPrefix) {
        if (videoId != null && videoId.length() > 0) {
            PlayFollow.remove(context, idPrefix + videoId, null);
            Notice.info(TAG, "follow removed " + idPrefix + videoId);
            return;
        }
        if (pkg != null && pkg.length() > 0) {
            PlayFollow.removeByOriginPkg(context, pkg, null);
            Notice.info(TAG, "follow cleared pkg=" + pkg);
        }
    }

    /**
     * 酷喵收藏/追剧。字段对齐 {@code DmodeDataManager.sendFavAdd}：
     * {@code videoId}/{@code programId}/{@code showId}、{@code videoName}、封面、{@code uri}、{@code showStrId}；
     * 酷开渠道路径用 {@code title}/{@code id}/{@code imageUrl}。
     */
    private static void ingestYoukuFavorite(Context context, Intent intent) {
        String showId = first(first(text(intent, "showId"), text(intent, "programId")),
                first(text(intent, "videoId"), text(intent, "id")));
        if (showId.length() == 0) {
            Notice.warn(TAG, "youku favorite skip: empty id");
            return;
        }
        String title = first(text(intent, "videoName"), text(intent, "title"));
        if (title.length() == 0) {
            title = titleFromHistory(context, "cibn:" + showId);
        }
        if (title.length() == 0) {
            title = showId;
        }
        String cover = first(first(text(intent, "videoHorImgUrl"), text(intent, "videoHImgUrl")),
                first(text(intent, "videoImgUrl"), text(intent, "imageUrl")));
        String episodeName = first(text(intent, "episodeName"), text(intent, "updateInfo"),
                text(intent, "tips"));
        long position = number(intent, "currentPosition");
        if (position == 0L) {
            position = number(intent, "position");
        }
        long duration = number(intent, "duration");
        String openUri = text(intent, "uri");
        if (openUri.length() == 0) {
            openUri = "cibntv_yingshi://yingshi_detail/?from=dfavor&id=" + showId;
        }
        String pkg = first(first(text(intent, "srcapp"), text(intent, "srcApp")),
                first(text(intent, "packageName"), text(intent, "package_name")));
        if (pkg.length() == 0 || pkg.indexOf("cibn") < 0) {
            pkg = PKG_CIBN;
        }
        long updatedAt = viewTimeOf(intent);
        if (updatedAt <= 0L) {
            updatedAt = number(intent, "saveTime");
        }
        saveFollow(context, "cibn:" + showId, title, cover, episodeName, position, duration, pkg, openUri,
                Text.of(context, R.string.history_origin_cibn), updatedAt, null);
    }

    /** 收藏广播偶发不带片名时，用同 id 历史标题补上。 */
    private static String titleFromHistory(Context context, String id) {
        if (context == null || id == null || id.length() == 0) {
            return "";
        }
        LauncherContent.Card[] cards = PlayHistory.load(context);
        for (int i = 0; i < cards.length; i++) {
            LauncherContent.Card card = cards[i];
            if (card != null && id.equals(card.id) && card.title != null && card.title.length() > 0) {
                return card.title;
            }
        }
        return "";
    }

    private static void ingestKtcpFavorite(Context context, Intent intent, String action) {
        boolean encrypted = intent.getBooleanExtra("encrypt", false)
                || ACTION_FAV_SECURE_ADD.equals(action);
        int encryptType = 0;
        Bundle extras = intent.getExtras();
        if (extras != null && extras.containsKey("encryptType")) {
            Object raw = extras.get("encryptType");
            if (raw instanceof Number) {
                encryptType = ((Number) raw).intValue();
            }
        }
        byte[] encryptIv = extras == null ? null : extras.getByteArray("encryptIv");
        String title = ktcpText(context, intent, "videoName", encrypted, encryptType, encryptIv);
        if (title.length() == 0) {
            return;
        }
        String videoId = ktcpText(context, intent, "videoId", encrypted, encryptType, encryptIv);
        if (videoId.length() == 0) {
            return;
        }
        String cover = first(
                ktcpText(context, intent, "horizontalImgUrl", encrypted, encryptType, encryptIv),
                ktcpText(context, intent, "videoImgUrl", encrypted, encryptType, encryptIv));
        String episodeName = first(
                ktcpText(context, intent, "updateInfo", encrypted, encryptType, encryptIv),
                ktcpText(context, intent, "episodeName", encrypted, encryptType, encryptIv));
        long position = number(intent, "currentPosition");
        if (position < 0L) {
            position = 0L;
        }
        long duration = number(intent, "duration");
        String cmdInfo = ktcpText(context, intent, "cmdInfo", encrypted, encryptType, encryptIv);
        String episodeId = ktcpText(context, intent, "episodeId", encrypted, encryptType, encryptIv);
        if ("-1".equals(episodeId)) {
            episodeId = "";
        }
        String srcApp = first(
                ktcpText(context, intent, "srcApp", encrypted, encryptType, encryptIv),
                ktcpText(context, intent, "srcapp", encrypted, encryptType, encryptIv),
                ACTION_KTCP_DETAIL);
        String pkg = normalizeKtcpPackage(context,
                first(ktcpText(context, intent, "package_name", encrypted, encryptType, encryptIv),
                        ktcpText(context, intent, "packageName", encrypted, encryptType, encryptIv)));
        String openUri = buildKtcpOpenUri(srcApp, pkg, videoId, "", episodeId, cmdInfo);
        String detail = episodeName.length() > 0 && !episodeName.equals(title) ? episodeName : "";
        saveFollow(context, "ktcp:" + videoId, title, cover, detail, position, duration, pkg, openUri,
                Text.of(context, R.string.history_origin_ktcp), viewTimeOf(intent), episodeId);
    }

    private static void ingestQiyiFavorite(Context context, Intent intent) {
        String title = text(intent, "videoName");
        if (title.length() == 0) {
            return;
        }
        String videoId = text(intent, "videoId");
        if (videoId.length() == 0) {
            return;
        }
        String cover = text(intent, "videoImgUrl");
        String episodeName = first(text(intent, "updateInfo"), text(intent, "episodeName"));
        long position = number(intent, "currentPosition");
        long duration = number(intent, "duration");
        String pkg = first(text(intent, "packageName"), PKG_QIYI);
        String srcApp = first(text(intent, "srcApp"), ACTION_QIYI_DETAIL);
        String cmdInfo = text(intent, "cmdInfo");
        String cmdstring = text(intent, "cmdstring");
        String episodeId = text(intent, "episodeId");
        String openUri = buildQiyiOpenUri(srcApp, pkg, videoId, cmdInfo, cmdstring);
        saveFollow(context, "qiyi:" + videoId, title, cover, episodeName, position, duration, pkg, openUri,
                Text.of(context, R.string.history_origin_qiyi), viewTimeOf(intent), episodeId);
    }

    private static void ingestNewtvFavorite(Context context, Intent intent) {
        String title = text(intent, "videoName");
        if (title.length() == 0) {
            return;
        }
        String videoId = text(intent, "videoId");
        if (videoId.length() == 0) {
            return;
        }
        String cover = text(intent, "videoImgUrl");
        String episodeName = first(text(intent, "updateInfo"), text(intent, "episodeName"),
                text(intent, "videoSubName"));
        long position = number(intent, "currentPosition");
        long duration = number(intent, "duration");
        String pkg = first(text(intent, "packageName"), PKG_NEWTV);
        String srcApp = first(text(intent, "srcApp"), ACTION_NEWTV_SPLASH);
        String episodeId = text(intent, "episodeId");
        String openUri = buildNewtvOpenUri(srcApp, pkg, videoId, episodeId,
                position, text(intent, "cmdInfo"), text(intent, "cmdstring"),
                text(intent, "startUpMode"), text(intent, "paramsJson"), text(intent, "action"));
        saveFollow(context, "newtv:" + videoId, title, cover, episodeName, position, duration, pkg, openUri,
                Text.of(context, R.string.history_origin_newtv), viewTimeOf(intent), episodeId);
    }

    private static void ingestYstFavorite(Context context, Intent intent) {
        String title = text(intent, "videoName");
        if (title.length() == 0) {
            title = text(intent, "title");
        }
        if (title.length() == 0) {
            return;
        }
        String videoId = first(text(intent, "videoId"), text(intent, "id"));
        if (videoId.length() == 0) {
            return;
        }
        String cover = ystLandscapeCover(first(text(intent, "videoImgUrl"), text(intent, "imageUrl")));
        String episodeName = first(text(intent, "episodeName"), text(intent, "updateInfo"));
        long position = number(intent, "currentPosition");
        long duration = number(intent, "duration");
        String pkg = normalizeYstPkg(first(text(intent, "packageName"), text(intent, "srcApp"), PKG_YST));
        String cmdInfo = text(intent, "cmdInfo");
        String episodeId = text(intent, "episodeId");
        boolean bangumi = isBangumi(cmdInfo, text(intent, "uri"), text(intent, "action"));
        long progressSec = progressSeconds(position, duration);
        String openUri = buildYstUri(videoId, episodeId, bangumi, progressSec, "tcl");
        saveFollow(context, "yst:" + videoId, title, cover, episodeName, position, duration, pkg, openUri,
                Text.of(context, R.string.history_origin_yst), viewTimeOf(intent), episodeId);
    }

    private static boolean fromKtcpFavorite(Context context, Intent intent, String action) {
        if (ACTION_FAV_SECURE_ADD.equals(action) || ACTION_FAV_SECURE_DEL.equals(action)
                || intent.getBooleanExtra("encrypt", false)) {
            String pkgCipher = first(text(intent, "package_name"), text(intent, "packageName"));
            if (KtcpHistoryCrypto.matchesPackageCipher(context, pkgCipher)) {
                return true;
            }
            if ((ACTION_FAV_SECURE_ADD.equals(action) || ACTION_FAV_SECURE_DEL.equals(action))
                    && text(intent, "videoName").length() + text(intent, "videoId").length() > 0) {
                return true;
            }
        }
        return fromKtcp(context, intent);
    }

    private static boolean fromYstFavorite(Intent intent) {
        String pkg = first(text(intent, "packageName"), text(intent, "srcApp"), text(intent, "srcapp"));
        if (pkg.indexOf("xiaodianshi") >= 0 || PKG_YST.equals(pkg)) {
            return true;
        }
        String cmd = text(intent, "cmdInfo").toLowerCase(Locale.US);
        return cmd.startsWith("tcl/") || "tcl".equalsIgnoreCase(text(intent, "recTag"));
    }

    /** 酷喵推送 → PlayHistory。 */
    private static void ingestYouku(Context context, Intent intent) {
        String title = text(intent, "videoName");
        if (title.length() == 0) {
            return;
        }
        String showId = first(text(intent, "showId"), text(intent, "programId"), text(intent, "videoId"));
        if (showId.length() == 0) {
            return;
        }
        String cover = first(text(intent, "videoHorImgUrl"), text(intent, "videoHImgUrl"),
                text(intent, "videoImgUrl"));
        String episodeName = first(text(intent, "episodeName"), text(intent, "currentPlayCount"),
                text(intent, "tips"));
        long position = number(intent, "currentPosition");
        long duration = number(intent, "duration");
        String openUri = text(intent, "uri");
        String pkg = text(intent, "srcapp");
        if (pkg.length() == 0) {
            pkg = PKG_CIBN;
        }
        save(context, "cibn:" + showId, title, cover, episodeName, position, duration, pkg, openUri,
                Text.of(context, R.string.history_origin_cibn), "cibn", viewTimeOf(intent), null);
    }

    /**
     * 云视听小电视：TCL {@code com.tv.history.add}、康佳 playrecord、酷开 thirdplayrecords。
     * 字段见 SystemPanel docs/B站播放历史广播.md。
     * <p>
     * 主标题一律用 {@code videoName}（正片剧名 / 短片标题）；{@code episodeName} 只作副标题。
     */
    private static void ingestYst(Context context, Intent intent, String action) {
        if (!fromYst(intent, action)) {
            Log.i(TAG, "ingest skip: not recognized as 小电视 broadcast action=" + action);
            return;
        }
        boolean coocaa = ACTION_COOCAA_ADD.equals(action);
        String videoName = coocaa ? first(text(intent, "title"), text(intent, "videoName"))
                : text(intent, "videoName");
        String episodeName = coocaa ? first(text(intent, "subTitle"), text(intent, "episodeName"))
                : text(intent, "episodeName");
        // 短片/正片主标题都取 videoName，不再误用 episodeName（pageTitle）。
        String title = videoName;
        if (title.length() == 0) {
            return;
        }
        String videoId = coocaa ? first(text(intent, "id"), text(intent, "videoId"))
                : text(intent, "videoId");
        if (videoId.length() == 0) {
            return;
        }
        String cmdInfo = text(intent, "cmdInfo");
        boolean bangumi = isBangumi(cmdInfo, text(intent, "uri"), text(intent, "action"));
        String cover = first(
                text(intent, "videoHorImgUrl"),
                text(intent, "videoHImgUrl"),
                coocaa ? first(text(intent, "imageUrl"), text(intent, "videoImgUrl"))
                        : text(intent, "videoImgUrl"));
        cover = ystLandscapeCover(cover);
        String episodeId = text(intent, "episodeId");
        long position = coocaa ? number(intent, "position") : number(intent, "currentPosition");
        long duration = number(intent, "duration");
        long progressSec = progressSeconds(position, duration);
        String detail = episodeName.length() > 0 && !episodeName.equals(title) ? episodeName : "";
        String openUri = text(intent, "uri");
        if (openUri.length() == 0) {
            openUri = extractYstUri(text(intent, "action"));
        }
        if (openUri.length() == 0) {
            String channel = ACTION_KONKA_ADD.equals(action) ? "konka"
                    : (ACTION_COOCAA_ADD.equals(action) ? "kukai" : "tcl");
            openUri = buildYstUri(videoId, episodeId, bangumi, progressSec, channel);
        }
        String pkg = first(text(intent, "packageName"), text(intent, "srcApp"), text(intent, "srcapp"));
        pkg = normalizeYstPkg(pkg);
        save(context, "yst:" + videoId, title, cover, detail, position, duration, pkg, openUri,
                Text.of(context, R.string.history_origin_yst), "yst", viewTimeOf(intent), episodeId);
    }

    /**
     * 云视听极光（{@link #PKG_KTCP_CSVIDEO} / {@link #PKG_KTCP_VIDEO}）：见「腾讯极光TCL播放历史.md」。
     * 包名 extra 是 {@code package_name}；进度/片长为毫秒；封面优先横图。
     * {@code encrypt=true} 时字符串 extras 经 {@link KtcpHistoryCrypto} 解密。
     */
    private static void ingestKtcp(Context context, Intent intent, String action) {
        boolean encrypted = intent.getBooleanExtra("encrypt", false);
        int encryptType = 0;
        Bundle extras = intent.getExtras();
        if (extras != null && extras.containsKey("encryptType")) {
            Object raw = extras.get("encryptType");
            if (raw instanceof Number) {
                encryptType = ((Number) raw).intValue();
            }
        }
        byte[] encryptIv = extras == null ? null : extras.getByteArray("encryptIv");
        String title = ktcpText(context, intent, "videoName", encrypted, encryptType, encryptIv);
        if (title.length() == 0) {
            return;
        }
        String videoId = ktcpText(context, intent, "videoId", encrypted, encryptType, encryptIv);
        if (videoId.length() == 0) {
            return;
        }
        String videoVId = ktcpText(context, intent, "videoVId", encrypted, encryptType, encryptIv);
        String cover = first(
                ktcpText(context, intent, "horizontalImgUrl", encrypted, encryptType, encryptIv),
                ktcpText(context, intent, "videoImgUrl", encrypted, encryptType, encryptIv));
        String episodeName = ktcpText(context, intent, "episodeName", encrypted, encryptType, encryptIv);
        long position = ACTION_LIVE_ADD.equals(action) ? 0L : number(intent, "currentPosition");
        // 极光特殊进度：-2 / -3 表示完结态，按 0 展示即可。
        if (position < 0L) {
            position = 0L;
        }
        long duration = number(intent, "duration");
        String cmdInfo = ktcpText(context, intent, "cmdInfo", encrypted, encryptType, encryptIv);
        String episodeId = ktcpText(context, intent, "episodeId", encrypted, encryptType, encryptIv);
        if ("-1".equals(episodeId)) {
            episodeId = "";
        }
        String srcApp = first(
                ktcpText(context, intent, "srcApp", encrypted, encryptType, encryptIv),
                ktcpText(context, intent, "srcapp", encrypted, encryptType, encryptIv),
                ACTION_KTCP_DETAIL);
        String pkg = normalizeKtcpPackage(context,
                first(ktcpText(context, intent, "package_name", encrypted, encryptType, encryptIv),
                        ktcpText(context, intent, "packageName", encrypted, encryptType, encryptIv)));
        String openUri = buildKtcpOpenUri(srcApp, pkg, videoId, videoVId, episodeId, cmdInfo);
        String detail = episodeName.length() > 0 && !episodeName.equals(title) ? episodeName : "";
        String id = ACTION_LIVE_ADD.equals(action) ? ("ktcp:live:" + videoId) : ("ktcp:" + videoId);
        if (encrypted) {
            Log.i(TAG, "ktcp decrypted title=" + title + " id=" + id + " vid=" + videoVId + " pkg=" + pkg);
        }
        save(context, id, title, cover, detail, position, duration, pkg, openUri,
                Text.of(context, R.string.history_origin_ktcp), "ktcp", viewTimeOf(intent), episodeId);
    }

    /** 只认极光推送：明文 package/srcApp，或 secure 密文能解出 csvideo / video。 */
    private static boolean fromKtcp(Context context, Intent intent) {
        if (intent.getBooleanExtra("encrypt", false)
                && (ACTION_TV_SECURE_ADD.equals(intent.getAction())
                || ACTION_TV_ADD.equals(intent.getAction())
                || ACTION_LIVE_ADD.equals(intent.getAction()))) {
            String pkgCipher = first(text(intent, "package_name"), text(intent, "packageName"));
            if (KtcpHistoryCrypto.matchesPackageCipher(context, pkgCipher)) {
                return true;
            }
            // 密钥未命中时仍认 secure.add（字符串稍后按同一密钥尝试解密）。
            if (ACTION_TV_SECURE_ADD.equals(intent.getAction())
                    && text(intent, "videoName").length() > 0
                    && text(intent, "videoId").length() > 0) {
                return true;
            }
        }
        String pkg = first(text(intent, "package_name"), text(intent, "packageName"));
        if (isKtcpPackage(pkg)) {
            return true;
        }
        String src = first(text(intent, "srcApp"), text(intent, "srcapp"));
        return ACTION_KTCP_DETAIL.equals(src) || src.indexOf("ktcp") >= 0;
    }

    static boolean isKtcpPackage(String pkg) {
        if (pkg == null || pkg.length() == 0) {
            return false;
        }
        return PKG_KTCP_CSVIDEO.equals(pkg)
                || PKG_KTCP_VIDEO.equals(pkg)
                || pkg.indexOf("ktcp") >= 0
                || pkg.indexOf("csvideo") >= 0;
    }

    /**
     * 历史回跳 / 落盘用的极光包名：优先广播带来的合法包；否则本机已装的 csvideo → video。
     */
    static String resolveKtcpPackage(Context context) {
        if (context != null) {
            if (packageInstalled(context, PKG_KTCP_CSVIDEO)) {
                return PKG_KTCP_CSVIDEO;
            }
            if (packageInstalled(context, PKG_KTCP_VIDEO)) {
                return PKG_KTCP_VIDEO;
            }
        }
        return PKG_KTCP_CSVIDEO;
    }

    private static String normalizeKtcpPackage(Context context, String pkg) {
        if (isKtcpPackage(pkg) && pkg.indexOf('/') < 0) {
            if (PKG_KTCP_CSVIDEO.equals(pkg) || PKG_KTCP_VIDEO.equals(pkg)) {
                return pkg;
            }
            // 其它含 ktcp 的变体仍原样保留，便于回跳到实际发送方。
            return pkg;
        }
        return resolveKtcpPackage(context);
    }

    private static boolean packageInstalled(Context context, String pkg) {
        try {
            context.getPackageManager().getApplicationInfo(pkg, 0);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String ktcpText(Context context, Intent intent, String key,
                                   boolean encrypted, int encryptType, byte[] iv) {
        String raw = text(intent, key);
        if (!encrypted || raw.length() == 0) {
            return raw;
        }
        return KtcpHistoryCrypto.decrypt(context, raw, encryptType, iv);
    }

    /**
     * 回跳 {@code com.tv.ktcp.sync.open.detail}：videoId=cover_id，cmdInfo 可带 vid=…。
     */
    private static String buildKtcpOpenUri(String action, String pkg, String videoId,
                                          String videoVId, String episodeId, String cmdInfo) {
        String detailAction = action != null && action.length() > 0 ? action : ACTION_KTCP_DETAIL;
        Intent open = new Intent(detailAction);
        open.setPackage(pkg != null && pkg.length() > 0 ? pkg : PKG_KTCP_CSVIDEO);
        open.addCategory(Intent.CATEGORY_DEFAULT);
        if (videoId != null && videoId.length() > 0) {
            open.putExtra("videoId", videoId);
            open.putExtra("cover_id", videoId);
        }
        if (videoVId != null && videoVId.length() > 0) {
            open.putExtra("videoVId", videoVId);
            open.putExtra("video_id", videoVId);
        }
        if (episodeId != null && episodeId.length() > 0) {
            open.putExtra("episodeId", episodeId);
        }
        if (cmdInfo != null && cmdInfo.length() > 0) {
            open.putExtra("cmdInfo", cmdInfo);
        } else if (videoVId != null && videoVId.length() > 0) {
            open.putExtra("cmdInfo", "vid=" + videoVId);
        }
        try {
            return open.toUri(Intent.URI_INTENT_SCHEME);
        } catch (Throwable ignored) {
            return "";
        }
    }

    /**
     * 芒果TV TCL：见「芒果TVTCL播放历史.md」。
     * {@code currentPosition}/{@code duration} 为毫秒；回跳优先 {@code cmdInfo}=mgtvapp://…。
     */
    private static void ingestMgtv(Context context, Intent intent) {
        String title = text(intent, "videoName");
        if (title.length() == 0) {
            return;
        }
        String videoId = text(intent, "videoId");
        if (videoId.length() == 0) {
            return;
        }
        String cover = text(intent, "videoImgUrl");
        String episodeName = text(intent, "episodeName");
        String episodeId = text(intent, "episodeId");
        long position = number(intent, "currentPosition");
        if (position < 0L) {
            position = 0L;
        }
        long duration = number(intent, "duration");
        String cmdInfo = text(intent, "cmdInfo");
        String srcApp = first(text(intent, "srcApp"), text(intent, "srcapp"), ACTION_MGTV_DETAIL);
        String pkg = first(text(intent, "packageName"), PKG_MGTV);
        if (pkg.indexOf("hunantv") < 0 && pkg.indexOf("mgtv") < 0 && pkg.indexOf('/') < 0) {
            pkg = PKG_MGTV;
        }
        String openUri = buildMgtvOpenUri(cmdInfo, srcApp, pkg, videoId, episodeId, position);
        String detail = episodeName.length() > 0 && !episodeName.equals(title) ? episodeName : "";
        save(context, "mgtv:" + videoId, title, cover, detail, position, duration, pkg, openUri,
                Text.of(context, R.string.history_origin_mgtv), "mgtv", viewTimeOf(intent), episodeId);
    }

    /**
     * 芒果TV CommonHistorySender（{@code com.mgtv.tv} / HWQJF 等）：
     * action={@link #ACTION_MGTV_COMMON_ADD}；{@code offset}/{@code duration} 为秒（字符串）；
     * {@code jumpId}/{@code playpartId}/{@code jumpKind}/{@code from}/{@code image}/{@code title}。
     */
    private static void ingestMgtvCommon(Context context, Intent intent) {
        String title = first(text(intent, "title"), text(intent, "clipTitle"));
        if (title.length() == 0) {
            return;
        }
        String jumpId = text(intent, "jumpId");
        if (jumpId.length() == 0) {
            return;
        }
        String playpartId = text(intent, "playpartId");
        String jumpKind = text(intent, "jumpKind");
        String cover = first(text(intent, "image"), text(intent, "imageH"));
        String clipTitle = text(intent, "clipTitle");
        // CommonHistorySender 的 offset/duration 与 Tcl 的 watchTime 一样是秒。
        long offsetSec = number(intent, "offset");
        if (offsetSec < 0L) {
            offsetSec = 0L;
        }
        long durationSec = number(intent, "duration");
        if (durationSec < 0L) {
            durationSec = 0L;
        }
        long positionMs = offsetSec * 1000L;
        long durationMs = durationSec * 1000L;
        String pkg = first(text(intent, "from"), PKG_MGTV_TV);
        if (pkg.indexOf("hunantv") < 0 && pkg.indexOf("mgtv") < 0) {
            pkg = PKG_MGTV_TV;
        }
        String openUri = buildMgtvCommonOpenUri(pkg, jumpId, playpartId, jumpKind, title, positionMs);
        String detail = clipTitle.length() > 0 && !clipTitle.equals(title) ? clipTitle : "";
        save(context, "mgtv:" + jumpId, title, cover, detail, positionMs, durationMs, pkg, openUri,
                Text.of(context, R.string.history_origin_mgtv), "mgtv", viewTimeOf(intent), playpartId);
    }

    private static boolean fromMgtv(Intent intent) {
        String pkg = text(intent, "packageName");
        if (PKG_MGTV.equals(pkg) || PKG_MGTV_TV.equals(pkg)
                || pkg.indexOf("hunantv") >= 0 || pkg.indexOf("mgtv") >= 0) {
            return true;
        }
        String src = first(text(intent, "srcApp"), text(intent, "srcapp"));
        if (ACTION_MGTV_DETAIL.equals(src) || src.indexOf("mgtv.playhistory") >= 0) {
            return true;
        }
        String cmd = text(intent, "cmdInfo");
        return cmd.startsWith("mgtvapp://");
    }

    /**
     * 优先原样保存 {@code mgtvapp://}；否则拼 intent: URI（action=srcApp）。
     */
    private static String buildMgtvOpenUri(String cmdInfo, String srcApp, String pkg,
                                           String videoId, String episodeId, long playTimeMs) {
        if (cmdInfo != null && cmdInfo.startsWith("mgtvapp://")) {
            return cmdInfo;
        }
        String detailAction = srcApp != null && srcApp.length() > 0 ? srcApp : ACTION_MGTV_DETAIL;
        Intent open = new Intent(detailAction);
        open.setPackage(pkg != null && pkg.length() > 0 ? pkg : PKG_MGTV);
        open.addCategory(Intent.CATEGORY_DEFAULT);
        if (videoId != null && videoId.length() > 0) {
            open.putExtra("videoId", videoId);
            open.putExtra("clipId", videoId);
            open.putExtra("plId", videoId);
        }
        if (episodeId != null && episodeId.length() > 0) {
            open.putExtra("episodeId", episodeId);
            open.putExtra("partId", episodeId);
        }
        if (playTimeMs > 0L) {
            open.putExtra("playTime", playTimeMs);
            open.putExtra("currentPosition", playTimeMs);
        }
        if (cmdInfo != null && cmdInfo.length() > 0) {
            open.putExtra("cmdInfo", cmdInfo);
        }
        try {
            return open.toUri(Intent.URI_INTENT_SCHEME);
        } catch (Throwable ignored) {
            return cmdInfo == null ? "" : cmdInfo;
        }
    }

    /**
     * 对齐 TclHistorySender 的 mgtvapp://vod/player 拼法；
     * jumpKind 来自 Starcor5xBroadcastJumpUtil：2→合集 plId，1→clipId，其它仅 partId。
     */
    private static String buildMgtvCommonOpenUri(String pkg, String jumpId, String playpartId,
                                                 String jumpKind, String title, long playTimeMs) {
        StringBuilder uri = new StringBuilder("mgtvapp://vod/player?");
        boolean first = true;
        if (playpartId != null && playpartId.length() > 0) {
            uri.append("partId=").append(playpartId);
            first = false;
        }
        if ("2".equals(jumpKind) && jumpId != null && jumpId.length() > 0) {
            uri.append(first ? "" : "&").append("plId=").append(jumpId);
            first = false;
        } else if ("1".equals(jumpKind) && jumpId != null && jumpId.length() > 0) {
            uri.append(first ? "" : "&").append("clipId=").append(jumpId);
            first = false;
        } else if (jumpId != null && jumpId.length() > 0 && (playpartId == null || !jumpId.equals(playpartId))) {
            uri.append(first ? "" : "&").append("plId=").append(jumpId);
            first = false;
        }
        int type = "2".equals(jumpKind) ? 2 : ("1".equals(jumpKind) ? 3 : 11);
        uri.append(first ? "" : "&").append("type=").append(type);
        if (title != null && title.length() > 0) {
            uri.append("&title=").append(Uri.encode(title));
        }
        if (playTimeMs > 0L) {
            uri.append("&playTime=").append(playTimeMs);
        }
        uri.append("&from=").append(pkg != null && pkg.length() > 0 ? pkg : PKG_MGTV_TV);
        return uri.toString();
    }

    /**
     * 央视频TV：见「央视频TV播放历史.md」。
     * 主路径 {@code com.tv.history.add}（LauncherBroadcastSender）进度/时长为毫秒；
     * 同次写入成功后可能再发康佳 {@code com.tv.playrecord.add.to.konka.videorecords}，其 duration 为秒。
     */
    private static void ingestNewtv(Context context, Intent intent, boolean konkaPath) {
        String title = text(intent, "videoName");
        if (title.length() == 0) {
            return;
        }
        String videoId = text(intent, "videoId");
        if (videoId.length() == 0) {
            return;
        }
        String cover = text(intent, "videoImgUrl");
        String episodeName = text(intent, "episodeName");
        String episodeId = text(intent, "episodeId");
        long position = number(intent, "currentPosition");
        if (position < 0L) {
            position = 0L;
        }
        long duration = number(intent, "duration");
        if (duration < 0L) {
            duration = 0L;
        }
        // 康佳路径把 duration 写成秒；主路径与 currentPosition 均为毫秒。
        if (konkaPath) {
            duration = duration * 1000L;
        }
        String srcApp = first(text(intent, "srcApp"), text(intent, "srcapp"), ACTION_NEWTV_SPLASH);
        String pkg = first(text(intent, "packageName"), PKG_NEWTV);
        if (pkg.indexOf("newtv") < 0 && pkg.indexOf("cboxtv") < 0) {
            pkg = PKG_NEWTV;
        }
        String cmdInfo = text(intent, "cmdInfo");
        String cmdstring = text(intent, "cmdstring");
        String openUri = buildNewtvOpenUri(srcApp, pkg, videoId, episodeId, position, cmdInfo, cmdstring,
                text(intent, "startUpMode"), text(intent, "paramsJson"), text(intent, "action"));
        String detail = episodeName.length() > 0 && !episodeName.equals(title) ? episodeName : "";
        save(context, "newtv:" + videoId, title, cover, detail, position, duration, pkg, openUri,
                Text.of(context, R.string.history_origin_newtv), "newtv", viewTimeOf(intent), episodeId);
    }

    private static boolean fromNewtv(Intent intent) {
        String pkg = text(intent, "packageName");
        if (PKG_NEWTV.equals(pkg) || pkg.indexOf("newtv") >= 0 || pkg.indexOf("cboxtv") >= 0) {
            return true;
        }
        String src = first(text(intent, "srcApp"), text(intent, "srcapp"));
        if (src.indexOf("newtv") >= 0 || src.indexOf("cboxtv") >= 0) {
            return true;
        }
        String action = text(intent, "action");
        return action.indexOf("newtv.cboxtv") >= 0;
    }

    /**
     * 优先用广播 srcApp（多为 {@link #ACTION_NEWTV_SPLASH} 或详情 Activity Action）拼 intent: URI；
     * 康佳路径若带 {@code action=OPEN_APP} + paramsJson，仍回落到 Splash + videoId。
     */
    private static String buildNewtvOpenUri(String srcApp, String pkg, String videoId, String episodeId,
                                            long playTimeMs, String cmdInfo, String cmdstring,
                                            String startUpMode, String paramsJson, String openAction) {
        String detailAction = srcApp != null && srcApp.length() > 0 ? srcApp : ACTION_NEWTV_SPLASH;
        if (detailAction.indexOf("newtv") < 0 && detailAction.indexOf("cboxtv") < 0) {
            detailAction = ACTION_NEWTV_SPLASH;
        }
        Intent open = new Intent(detailAction);
        open.setPackage(pkg != null && pkg.length() > 0 ? pkg : PKG_NEWTV);
        open.addCategory(Intent.CATEGORY_DEFAULT);
        if (videoId != null && videoId.length() > 0) {
            open.putExtra("videoId", videoId);
        }
        if (episodeId != null && episodeId.length() > 0) {
            open.putExtra("episodeId", episodeId);
        }
        if (playTimeMs > 0L) {
            open.putExtra("currentPosition", (int) Math.min(playTimeMs, Integer.MAX_VALUE));
            open.putExtra("playTime", playTimeMs);
        }
        if (cmdInfo != null && cmdInfo.length() > 0) {
            open.putExtra("cmdInfo", cmdInfo);
        }
        if (cmdstring != null && cmdstring.length() > 0) {
            open.putExtra("cmdstring", cmdstring);
        }
        if (startUpMode != null && startUpMode.length() > 0) {
            open.putExtra("startUpMode", startUpMode);
        }
        if (paramsJson != null && paramsJson.length() > 0) {
            open.putExtra("paramsJson", paramsJson);
        }
        if (openAction != null && openAction.length() > 0) {
            open.putExtra("action", openAction);
        }
        try {
            return open.toUri(Intent.URI_INTENT_SCHEME);
        } catch (Throwable ignored) {
            return "";
        }
    }

    /** NexTV Player 推送：packageName / srcApp 指向 com.nextv.player。 */
    private static boolean fromNextv(Intent intent) {
        String pkg = first(first(text(intent, "packageName"), text(intent, "package_name")),
                first(text(intent, "srcApp"), text(intent, "srcapp")));
        return PKG_NEXTV.equals(pkg) || pkg.indexOf("nextv.player") >= 0
                || ACTION_NEXTV_PLAY.equals(pkg) || pkg.indexOf("nextv.player.PLAY") >= 0;
    }

    /**
     * NexTV Player → Dock 历史。字段对齐行业约定：videoName / videoId / 双封面 / 进度 / cmdInfo。
     */
    private static void ingestNextv(Context context, Intent intent) {
        String title = text(intent, "videoName");
        if (title.length() == 0) {
            return;
        }
        String videoId = text(intent, "videoId");
        if (videoId.length() == 0) {
            return;
        }
        String cover = first(text(intent, "horizontalImgUrl"), text(intent, "videoImgUrl"));
        String episodeName = first(text(intent, "episodeName"), text(intent, "updateInfo"));
        long position = number(intent, "currentPosition");
        long duration = number(intent, "duration");
        String episodeId = text(intent, "episodeId");
        String cmdInfo = text(intent, "cmdInfo");
        String openUri = buildNextvOpenUri(videoId, title, cmdInfo, episodeId, position);
        String detail = episodeName.length() > 0 && !episodeName.equals(title) ? episodeName : "";
        save(context, "nextv:" + videoId, title, cover, detail, position, duration, PKG_NEXTV, openUri,
                Text.of(context, R.string.history_origin_nextv), "nextv", viewTimeOf(intent), episodeId);
    }

    private static void ingestNextvFavorite(Context context, Intent intent) {
        String title = text(intent, "videoName");
        if (title.length() == 0) {
            return;
        }
        String videoId = text(intent, "videoId");
        if (videoId.length() == 0) {
            return;
        }
        String cover = first(text(intent, "horizontalImgUrl"), text(intent, "videoImgUrl"));
        String episodeName = first(text(intent, "episodeName"), text(intent, "updateInfo"));
        long position = number(intent, "currentPosition");
        long duration = number(intent, "duration");
        String episodeId = text(intent, "episodeId");
        String cmdInfo = text(intent, "cmdInfo");
        String openUri = buildNextvOpenUri(videoId, title, cmdInfo, episodeId, position);
        saveFollow(context, "nextv:" + videoId, title, cover, episodeName, position, duration, PKG_NEXTV, openUri,
                Text.of(context, R.string.history_origin_nextv), viewTimeOf(intent), episodeId);
    }

    /** 拼 intent: URI，打开时还原为 {@link FilmPlay} + title/year/hits/videoId。 */
    private static String buildNextvOpenUri(String videoId, String title, String cmdInfo,
                                            String episodeId, long positionMs) {
        Intent open = new Intent(ACTION_NEXTV_PLAY);
        open.setClassName(PKG_NEXTV, "com.nextv.launcher.FilmPlay");
        open.setPackage(PKG_NEXTV);
        open.addCategory(Intent.CATEGORY_DEFAULT);
        String year = "";
        String hits = "";
        String picture = "";
        String resolvedTitle = title == null ? "" : title;
        if (cmdInfo != null && cmdInfo.length() > 0) {
            try {
                org.json.JSONObject json = new org.json.JSONObject(cmdInfo);
                if (resolvedTitle.length() == 0) {
                    resolvedTitle = json.optString("title", "");
                }
                year = json.optString("year", "");
                hits = json.optString("hits", "");
                picture = json.optString("picture", "");
                if (episodeId == null || episodeId.length() == 0) {
                    episodeId = json.optString("episodeId", "");
                }
                if (positionMs <= 0L) {
                    positionMs = json.optLong("position", 0L);
                }
                String id = json.optString("videoId", "");
                if (id.length() > 0) {
                    videoId = id;
                }
            } catch (Exception ignored) {
            }
        }
        if (resolvedTitle.length() > 0) {
            open.putExtra("title", resolvedTitle);
        }
        open.putExtra("year", year);
        open.putExtra("hits", hits);
        open.putExtra("videoId", videoId == null ? "" : videoId);
        open.putExtra("picture", picture);
        if (episodeId != null && episodeId.length() > 0) {
            open.putExtra("episodeId", episodeId);
        }
        if (positionMs > 0L) {
            open.putExtra("position", positionMs);
        }
        if (cmdInfo != null && cmdInfo.length() > 0) {
            open.putExtra("cmdInfo", cmdInfo);
        }
        open.putExtra("startUpMode", "activity");
        try {
            return open.toUri(Intent.URI_INTENT_SCHEME);
        } catch (Throwable ignored) {
            return "";
        }
    }

    /**
     * 银河奇异果 TCL：{@code com.tv.history.add}，见 docs/爱奇艺TCL播放历史.md。
     * {@code currentPosition} 已是毫秒；回跳用 {@code ACTION_DETAIL} + {@code playInfo(=cmdInfo)}。
     */
    private static void ingestQiyi(Context context, Intent intent) {
        String title = text(intent, "videoName");
        if (title.length() == 0) {
            return;
        }
        String videoId = text(intent, "videoId");
        if (videoId.length() == 0) {
            return;
        }
        String cover = text(intent, "videoImgUrl");
        String episodeName = first(text(intent, "episodeName"), text(intent, "updateInfo"));
        long position = number(intent, "currentPosition");
        long duration = number(intent, "duration");
        String cmdInfo = text(intent, "cmdInfo");
        String srcApp = first(text(intent, "srcApp"), text(intent, "srcapp"), ACTION_QIYI_DETAIL);
        String pkg = first(text(intent, "packageName"), PKG_QIYI);
        if (pkg.indexOf("qiyiguo") < 0 && pkg.indexOf('/') < 0) {
            pkg = PKG_QIYI;
        }
        String episodeId = text(intent, "episodeId");
        String openUri = buildQiyiOpenUri(srcApp, pkg, videoId, cmdInfo, text(intent, "cmdstring"));
        String detail = episodeName.length() > 0 && !episodeName.equals(title) ? episodeName : "";
        save(context, "qiyi:" + videoId, title, cover, detail, position, duration, pkg, openUri,
                Text.of(context, R.string.history_origin_qiyi), "qiyi", viewTimeOf(intent), episodeId);
    }

    /** 只认奇异果推送，避免与小电视同名 action 混淆。 */
    private static boolean fromQiyi(Intent intent) {
        String pkg = text(intent, "packageName");
        if (PKG_QIYI.equals(pkg) || pkg.indexOf("qiyiguo") >= 0) {
            return true;
        }
        String src = first(text(intent, "srcApp"), text(intent, "srcapp"));
        return src.indexOf("qiyiguo") >= 0;
    }

    /**
     * 拼 intent: URI，打开时 {@link Intent#parseUri} 还原为 ACTION_DETAIL + playInfo。
     * 奇异果 openplay 读 {@code playInfo}；广播侧字段名是 {@code cmdInfo}（cmdstring=playInfo）。
     */
    private static String buildQiyiOpenUri(String action, String pkg, String videoId,
                                           String cmdInfo, String cmdstring) {
        String detailAction = action != null && action.length() > 0 ? action : ACTION_QIYI_DETAIL;
        Intent open = new Intent(detailAction);
        open.setPackage(pkg != null && pkg.length() > 0 ? pkg : PKG_QIYI);
        open.addCategory(Intent.CATEGORY_DEFAULT);
        // ACTION_DETAIL 的 intent-filter 带 Scheme=gala
        open.setData(Uri.parse("gala://page"));
        if (videoId != null && videoId.length() > 0) {
            open.putExtra("videoId", videoId);
        }
        if (cmdInfo != null && cmdInfo.length() > 0) {
            open.putExtra("cmdInfo", cmdInfo);
            // openplay 期望 playInfo；广播侧 cmdInfo 本身一般已是 JSON。
            open.putExtra("playInfo", cmdInfo);
        }
        if (cmdstring != null && cmdstring.length() > 0) {
            open.putExtra("cmdstring", cmdstring);
        } else {
            open.putExtra("cmdstring", "playInfo");
        }
        open.putExtra("startUpMode", "activity");
        try {
            return open.toUri(Intent.URI_INTENT_SCHEME);
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static void save(Context context, String id, String title, String cover, String episodeName,
                             long position, long duration, String pkg, String openUri,
                             String originLabel, String sourceKey) {
        save(context, id, title, cover, episodeName, position, duration, pkg, openUri,
                originLabel, sourceKey, -1L, null);
    }

    private static void save(Context context, String id, String title, String cover, String episodeName,
                             long position, long duration, String pkg, String openUri,
                             String originLabel, String sourceKey, long updatedAt, String episodeId) {
        LauncherContent.Card card = new LauncherContent.Card(
                title, null, false, null, true, 0, cover.length() == 0 ? null : cover,
                id, "", null, null, null, null, null, null,
                pkg, openUri.length() == 0 ? null : openUri);
        PlayHistory.remember(context, card, cover, 0, episodeName == null ? "" : episodeName,
                position, duration, updatedAt, episodeId, null);
        PlayHistory.rememberSource(context, card, new SourceCatalog.PlayLine(
                originLabel, 0, sourceKey, sourceKey, "", new SourceCatalog.Episode[0]));
        Log.i(TAG, "mapped title=" + title + " id=" + id + " pos=" + position
                + " at=" + updatedAt + " cover=" + cover + " open=" + openUri + " origin=" + originLabel);
        Notice.info(TAG, "history saved " + title + " id=" + id + " pos=" + position
                + " cover=" + cover + " open=" + openUri);
    }

    private static void saveFollow(Context context, String id, String title, String cover, String episodeName,
                                   long position, long duration, String pkg, String openUri,
                                   String originLabel) {
        saveFollow(context, id, title, cover, episodeName, position, duration, pkg, openUri,
                originLabel, -1L, null);
    }

    private static void saveFollow(Context context, String id, String title, String cover, String episodeName,
                                   long position, long duration, String pkg, String openUri,
                                   String originLabel, long updatedAt, String episodeId) {
        LauncherContent.Card card = new LauncherContent.Card(
                title, null, false, null, true, 0, cover.length() == 0 ? null : cover,
                id, "", null, null, null, null, null, null,
                pkg, openUri.length() == 0 ? null : openUri);
        PlayFollow.remember(context, card, cover, 0, episodeName == null ? "" : episodeName,
                position, duration, updatedAt, episodeId, null);
        Log.i(TAG, "follow mapped title=" + title + " id=" + id + " origin=" + originLabel
                + " at=" + updatedAt + " cover=" + cover + " open=" + openUri);
        Notice.info(TAG, "follow saved " + title + " id=" + id + " cover=" + cover + " open=" + openUri);
    }

    /** 广播里的 viewTime / datetime；没有则 -1（落盘时用当前时间）。 */
    private static long viewTimeOf(Intent intent) {
        long v = number(intent, "viewTime");
        if (v <= 0L) {
            v = number(intent, "view_time");
        }
        if (v <= 0L) {
            v = number(intent, "datetime");
        }
        if (v <= 0L) {
            v = number(intent, "updateTime");
        }
        return v <= 0L ? -1L : v;
    }

    /** 只收下小电视自己的推送，避免其它 App 的同名 action 误入。 */
    private static boolean fromYst(Intent intent, String action) {
        String pkg = first(text(intent, "packageName"), text(intent, "srcApp"), text(intent, "srcapp"));
        if (pkg.indexOf("xiaodianshi") >= 0 || PKG_YST.equals(pkg)) {
            return true;
        }
        if ("bilibili".equalsIgnoreCase(text(intent, "from"))) {
            return true;
        }
        // 酷开包名可能只在 action JSON 里；有 yst 深链也认。
        if (ACTION_COOCAA_ADD.equals(action)) {
            return extractYstUri(text(intent, "action")).length() > 0
                    || text(intent, "imageUrl").length() > 0 && text(intent, "id").length() > 0;
        }
        // TCL 路径固定带 cmdInfo=tcl/... 与 recTag=tcl。
        if (ACTION_TV_ADD.equals(action)) {
            String cmd = text(intent, "cmdInfo").toLowerCase(Locale.US);
            return cmd.startsWith("tcl/") && "tcl".equalsIgnoreCase(text(intent, "recTag"));
        }
        return false;
    }

    private static String normalizeYstPkg(String pkg) {
        if (pkg == null || pkg.length() == 0 || pkg.indexOf("xiaodianshi") >= 0) {
            return PKG_YST;
        }
        return pkg;
    }

    private static boolean isBangumi(String cmdInfo, String uri, String actionJson) {
        String cmd = cmdInfo == null ? "" : cmdInfo.toLowerCase(Locale.US);
        if (cmd.indexOf("pugc") >= 0 || cmd.indexOf("/ugc") >= 0 || "tcl/ugc".equals(cmd)) {
            return false;
        }
        if (cmd.indexOf("pgc") >= 0) {
            return true;
        }
        String blob = (uri == null ? "" : uri) + (actionJson == null ? "" : actionJson);
        return blob.indexOf("isBangumi=1") >= 0;
    }

    /**
     * B 站封面常是竖图；历史横卡需要横版。对 hdslb 图床追加 {@code @672w_378h_1c} 中心裁切。
     */
    private static String ystLandscapeCover(String url) {
        if (url == null || url.length() == 0) {
            return "";
        }
        String lower = url.toLowerCase(Locale.US);
        if (lower.indexOf("hdslb.com") < 0 && lower.indexOf("biliimg.com") < 0
                && lower.indexOf("bilivideo.com") < 0) {
            return url;
        }
        int cut = url.indexOf('@');
        String base = cut > 0 ? url.substring(0, cut) : url;
        int query = base.indexOf('?');
        if (query > 0) {
            base = base.substring(0, query);
        }
        return base + "@672w_378h_1c.jpg";
    }

    /** progress 写入深链用秒；若明显是毫秒（远大于 duration）则换算。 */
    private static long progressSeconds(long position, long duration) {
        if (position <= 0L) {
            return 0L;
        }
        if (duration > 0L && position > duration * 2L) {
            return position / 1000L;
        }
        if (position >= 100000L) {
            return position / 1000L;
        }
        return position;
    }

    /**
     * 按文档拼 yst:// 回跳。渠道 from/resource 对齐康佳/酷开约定，TCL 用 tcl/tclhistory。
     */
    private static String buildYstUri(String videoId, String episodeId, boolean bangumi,
                                     long progressSec, String channel) {
        if (videoId == null || videoId.length() == 0) {
            return "";
        }
        String from = channel == null || channel.length() == 0 ? "tcl" : channel;
        String resource = from + "history";
        StringBuilder uri = new StringBuilder("yst://com.xiaodianshi.tv.yst?type=3");
        if (bangumi) {
            uri.append("&isBangumi=1&seasonId=").append(videoId);
            if (episodeId != null && episodeId.length() > 0) {
                uri.append("&epId=").append(episodeId);
            }
        } else {
            uri.append("&isBangumi=0&avId=").append(videoId);
            if (episodeId != null && episodeId.length() > 0) {
                uri.append("&cId=").append(episodeId);
            }
        }
        uri.append("&progress=").append(Math.max(0L, progressSec))
                .append("&from=").append(from)
                .append("&resource=").append(resource);
        return uri.toString();
    }

    private static String extractYstUri(String raw) {
        if (raw == null || raw.length() == 0) {
            return "";
        }
        String normalized = raw.replace("\\/", "/");
        int start = normalized.indexOf("yst://");
        if (start < 0) {
            return "";
        }
        int end = start;
        while (end < normalized.length()) {
            char c = normalized.charAt(end);
            if (c == '"' || c == '\'' || c == ' ' || c == '}' || c == ',' || c == '\n' || c == '\r') {
                break;
            }
            end++;
        }
        return normalized.substring(start, end);
    }

    /**
     * 把收到的历史广播完整打到 logcat，便于对照真实字段。
     * 过滤：{@code adb logcat -s NexTV/TvHistory:V}
     */
    static void dump(Context context, Intent intent) {
        if (intent == null) {
            return;
        }
        String action = intent.getAction();
        Log.i(TAG, "======== TV HISTORY BROADCAST ========");
        Log.i(TAG, "action=" + action);
        String pkg = intent.getPackage();
        if (pkg != null && pkg.length() > 0) {
            Log.i(TAG, "intentPkg=" + pkg);
        }
        if (intent.getComponent() != null) {
            Log.i(TAG, "component=" + intent.getComponent().flattenToShortString());
        }
        if (intent.getData() != null) {
            Log.i(TAG, "data=" + intent.getData());
        }
        try {
            Log.i(TAG, "toUri=" + intent.toUri(0));
        } catch (Exception error) {
            Log.w(TAG, "toUri fail " + error.getMessage());
        }
        Bundle extras = intent.getExtras();
        if (extras == null || extras.isEmpty()) {
            Log.i(TAG, "extras=<empty>");
        } else {
            Log.i(TAG, "extras.count=" + extras.size());
            for (String key : extras.keySet()) {
                Object value = extras.get(key);
                String type = value == null ? "null" : value.getClass().getSimpleName();
                String shown = stringify(value);
                // 单行打印每个字段，避免整包 extras 被 logcat 截断。
                Log.i(TAG, "extra[" + key + "](" + type + ")=" + shown);
            }
        }
        Log.i(TAG, "======== END TV HISTORY BROADCAST ========");

        StringBuilder fileLine = new StringBuilder();
        fileLine.append("action=").append(action);
        if (extras != null && !extras.isEmpty()) {
            fileLine.append(" extras={");
            boolean first = true;
            for (String key : extras.keySet()) {
                if (!first) {
                    fileLine.append(", ");
                }
                first = false;
                fileLine.append(key).append('=').append(stringify(extras.get(key)));
            }
            fileLine.append('}');
        } else {
            fileLine.append(" extras=<empty>");
        }
        Notice.info(TAG, fileLine.toString());
        if (context != null) {
            appendFile(context, fileLine.toString());
        }
    }

    private static String text(Intent intent, String key) {
        String value = intent.getStringExtra(key);
        return value == null ? "" : value.trim();
    }

    private static String first(String a, String b) {
        if (a != null && a.length() > 0) {
            return a;
        }
        return b == null ? "" : b;
    }

    private static String first(String a, String b, String c) {
        if (a != null && a.length() > 0) {
            return a;
        }
        if (b != null && b.length() > 0) {
            return b;
        }
        return c == null ? "" : c;
    }

    private static long number(Intent intent, String key) {
        Bundle extras = intent.getExtras();
        if (extras == null || !extras.containsKey(key)) {
            return 0L;
        }
        Object raw = extras.get(key);
        if (raw instanceof Number) {
            return ((Number) raw).longValue();
        }
        try {
            return Long.parseLong(String.valueOf(raw));
        } catch (Exception ignored) {
            return 0L;
        }
    }

    private static String stringify(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof Bundle) {
            Bundle bundle = (Bundle) value;
            StringBuilder text = new StringBuilder("{");
            boolean first = true;
            for (String key : bundle.keySet()) {
                if (!first) {
                    text.append(", ");
                }
                first = false;
                text.append(key).append('=').append(stringify(bundle.get(key)));
            }
            return text.append('}').toString();
        }
        if (value instanceof byte[]) {
            return "byte[" + ((byte[]) value).length + "]";
        }
        if (value instanceof Object[]) {
            Object[] array = (Object[]) value;
            StringBuilder text = new StringBuilder("[");
            for (int i = 0; i < array.length; i++) {
                if (i > 0) {
                    text.append(", ");
                }
                text.append(stringify(array[i]));
            }
            return text.append(']').toString();
        }
        String raw = String.valueOf(value);
        if (raw.length() > 800) {
            return raw.substring(0, 800) + "…(len=" + raw.length() + ")";
        }
        return raw;
    }

    private static void appendFile(Context context, String line) {
        try {
            File file = new File(context.getFilesDir(), "probe-tv-history.log");
            FileOutputStream out = new FileOutputStream(file, true);
            try {
                OutputStreamWriter writer = new OutputStreamWriter(out, Charset.forName("UTF-8"));
                String stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
                        .format(new Date());
                writer.write(stamp);
                writer.write(' ');
                writer.write(line);
                writer.write('\n');
                writer.flush();
                writer.close();
            } finally {
                out.close();
            }
        } catch (Exception e) {
            Notice.warn(TAG, "write fail " + e.getMessage());
        }
    }
}
