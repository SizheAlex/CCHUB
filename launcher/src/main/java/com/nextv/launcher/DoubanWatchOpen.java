package com.nextv.launcher;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import org.json.JSONObject;

import java.net.URLDecoder;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 把豆瓣「去哪儿看」转成与历史/追更相同的电视端打开方式，再 {@link ExternalFilmOpen} 跳转。
 * <p>
 * 豆瓣 URI 一般只有<strong>主剧 ID + 第 1 集种子 ID</strong>；分集真实 ID 由
 * {@link VendorEpisodeIds} 按平台列表校准后再写入 Intent。
 */
final class DoubanWatchOpen {
    private static final Pattern QUERY = Pattern.compile("[?&]([^=&]+)=([^&]*)");

    private DoubanWatchOpen() {
    }

    /**
     * 打开详情/分集（可在后台线程调用：内部会拉分集列表）。
     * {@code episodeIndex} 为 0 起的集序号，&lt;0 表示不指定集。
     */
    static boolean open(Context context, DoubanArt.WatchSource source, int episodeIndex) {
        if (context == null || source == null) {
            return false;
        }
        Target target = targetOf(context, source, episodeIndex);
        if (target == null) {
            Notice.warn(Notice.SHELL, "watch map failed " + source.id + " " + source.title);
            return false;
        }
        Notice.info(Notice.SHELL, "watch map " + source.title + " -> show=" + target.id
                + " ep=" + episodeIndex + " epId=" + target.episodeId + " pkg=" + target.pkg);
        if (target.intent != null) {
            return ExternalFilmOpen.openIntent(context, target.intent);
        }
        return ExternalFilmOpen.open(context, target.id, target.pkg, target.openUri);
    }

    static boolean open(Context context, DoubanArt.WatchSource source) {
        return open(context, source, -1);
    }

    private static final class Target {
        final String id;
        final String pkg;
        final String openUri;
        final String episodeId;
        final Intent intent;

        Target(String id, String pkg, String openUri, String episodeId) {
            this(id, pkg, openUri, episodeId, null);
        }

        Target(String id, String pkg, String openUri, String episodeId, Intent intent) {
            this.id = id == null ? "" : id;
            this.pkg = pkg == null ? "" : pkg;
            this.openUri = openUri == null ? "" : openUri;
            this.episodeId = episodeId == null ? "" : episodeId;
            this.intent = intent;
        }
    }

    private static Target targetOf(Context context, DoubanArt.WatchSource source, int episodeIndex) {
        String kind = kindOf(source);
        if ("ktcp".equals(kind)) {
            String cid = first(query(source.uri, "cid"), query(source.url, "cid"));
            String seedVid = first(query(source.uri, "vid"), query(source.url, "vid"));
            if (cid.length() == 0) {
                return null;
            }
            String episodeVid = VendorEpisodeIds.resolve("ktcp", cid, episodeIndex, seedVid);
            String pkg = TvHistoryCatcher.resolveKtcpPackage(context);
            Intent open = new Intent(TvHistoryCatcher.ACTION_KTCP_DETAIL);
            open.setPackage(pkg);
            open.addCategory(Intent.CATEGORY_DEFAULT);
            // 主剧 ID
            open.putExtra("videoId", cid);
            open.putExtra("cover_id", cid);
            // 分集 ID：必须是真实 vid，不能把「第 N 集」序号塞进 episodeId
            if (episodeVid.length() > 0) {
                open.putExtra("videoVId", episodeVid);
                open.putExtra("video_id", episodeVid);
                open.putExtra("cmdInfo", "vid=" + episodeVid);
                open.putExtra("episodeId", episodeVid);
            }
            return new Target("ktcp:" + cid, pkg, toIntentUri(open), episodeVid);
        }
        if ("qiyi".equals(kind)) {
            String aid = first(query(source.uri, "aid"), query(source.url, "aid"));
            String seedTv = first(query(source.uri, "tvid"), query(source.url, "tvid"));
            if (aid.length() == 0) {
                aid = digits(source.uri);
            }
            if (aid.length() == 0) {
                return null;
            }
            // 奇异果要求 videoId+episodeId。未选集按第 1 集；列表拉失败时禁止用种子盖成第 1 集。
            int ep = episodeIndex < 0 ? 0 : episodeIndex;
            String tvId = VendorEpisodeIds.resolve("qiyi", aid, ep, seedTv);
            if (tvId.length() == 0) {
                Notice.warn(Notice.SHELL, "qiyi episode missing aid=" + aid + " ep=" + ep
                        + " seed=" + seedTv);
                return null;
            }
            String playInfo = VendorEpisodeIds.iqiyiPlayInfo(aid, tvId);
            if (playInfo.length() == 0) {
                Notice.warn(Notice.SHELL, "qiyi playInfo empty aid=" + aid + " tvId=" + tvId);
                return null;
            }
            Notice.info(Notice.SHELL, "qiyi open ep=" + ep + " aid=" + aid + " tvId=" + tvId
                    + " playInfo=" + playInfo);
            String pkg = TvHistoryCatcher.PKG_QIYI;
            Intent open = new Intent(TvHistoryCatcher.ACTION_QIYI_DETAIL);
            open.setPackage(pkg);
            open.addCategory(Intent.CATEGORY_DEFAULT);
            // LoadingActivity 的 ACTION_DETAIL filter 带 Scheme=gala
            open.setData(android.net.Uri.parse("gala://page"));
            open.putExtra("videoId", aid);
            open.putExtra("startUpMode", "activity");
            open.putExtra("cmdstring", "playInfo");
            open.putExtra("cmdInfo", playInfo);
            open.putExtra("playInfo", playInfo);
            open.putExtra("episodeId", tvId);
            return new Target("qiyi:" + aid, pkg, toIntentUri(open), tvId);
        }
        if ("cibn".equals(kind)) {
            String showId = first(query(source.uri, "id"), query(source.uri, "showid"),
                    query(source.uri, "showId"), query(source.url, "id"));
            if (showId.length() == 0) {
                showId = digits(source.uri);
            }
            if (showId.length() == 0) {
                return null;
            }
            String epId = VendorEpisodeIds.resolve("cibn", showId, episodeIndex, "");
            // 酷喵认 video_id=encodevid（网页 id_X…==），不认 vid= / episode= 序号。
            String openUri = "cibntv_yingshi://yingshi_detail/?from=cchub&id=" + showId;
            if (epId.length() > 0) {
                openUri += "&video_id=" + epId + "&last_playPosition=0";
            }
            return new Target("cibn:" + showId, TvHistoryCatcher.PKG_CIBN, openUri, epId);
        }
        if ("migu".equals(kind)) {
            // 豆瓣 uri host=miguvideo；电视 Splash 只认 miguvideo://miguvideotv，且优先读 extras.action JSON。
            // contentID 常是第 1 集 pID；分集要用列表里对应集的 pID。
            String seedId = first(miguContentId(source.uri), query(source.url, "cid"),
                    query(source.uri, "cid"), query(source.uri, "contentID"));
            if (seedId.length() == 0) {
                return null;
            }
            int ep = episodeIndex < 0 ? 0 : episodeIndex;
            String episodeId = VendorEpisodeIds.resolve("migu", seedId, ep, seedId);
            // 列表拉不到时仍用种子 pID + index，靠咪视界按集号跳（比直接失败强）
            if (episodeId.length() == 0) {
                Notice.warn(Notice.SHELL, "migu episode list miss seed=" + seedId + " ep=" + ep
                        + "; fallback seed+index");
                episodeId = seedId;
            }
            String pkg = ExternalFilmOpen.resolveMiguPackage(context);
            Intent open = miguTvIntent(pkg, episodeId, ep + 1, source.uri);
            Notice.info(Notice.SHELL, "migu open ep=" + ep + " seed=" + seedId
                    + " contentID=" + episodeId);
            // 直接带 Intent，避免 intent: URI 往返丢掉/弄坏 extras.action
            return new Target("migu:" + seedId, pkg, "", episodeId, open);
        }
        if ("mgtv".equals(kind)) {
            String videoId = first(query(source.uri, "videoId"), query(source.uri, "clipId"),
                    query(source.uri, "clip_id"), query(source.url, "videoId"), digits(source.uri));
            if (videoId.length() == 0) {
                return null;
            }
            String partId = VendorEpisodeIds.resolve("mgtv", videoId, episodeIndex, "");
            String pkg = ExternalFilmOpen.resolveMgtvPackage(context);
            if (source.uri.startsWith("mgtvapp://")) {
                String openUri = source.uri;
                if (partId.length() > 0 && openUri.indexOf("partId=") < 0) {
                    openUri += (openUri.indexOf('?') >= 0 ? "&" : "?") + "partId=" + partId;
                }
                return new Target("mgtv:" + videoId, pkg, openUri, partId);
            }
            Intent open = new Intent(TvHistoryCatcher.ACTION_MGTV_DETAIL);
            open.setPackage(pkg);
            open.addCategory(Intent.CATEGORY_DEFAULT);
            open.putExtra("videoId", videoId);
            open.putExtra("clipId", videoId);
            open.putExtra("plId", videoId);
            if (partId.length() > 0) {
                open.putExtra("episodeId", partId);
                open.putExtra("partId", partId);
            }
            return new Target("mgtv:" + videoId, pkg, toIntentUri(open), partId);
        }
        if ("newtv".equals(kind)) {
            String videoId = first(query(source.uri, "videoId"), digits(source.uri));
            if (videoId.length() == 0) {
                return null;
            }
            Intent open = new Intent(TvHistoryCatcher.ACTION_NEWTV_SPLASH);
            open.setPackage(TvHistoryCatcher.PKG_NEWTV);
            open.addCategory(Intent.CATEGORY_DEFAULT);
            open.putExtra("videoId", videoId);
            if (episodeIndex >= 0) {
                open.putExtra("episodeId", String.valueOf(episodeIndex + 1));
            }
            return new Target("newtv:" + videoId, TvHistoryCatcher.PKG_NEWTV, toIntentUri(open),
                    episodeIndex >= 0 ? String.valueOf(episodeIndex + 1) : "");
        }
        if ("yst".equals(kind)) {
            // 豆瓣多为 bilibili://pgc/season/{id}；ID 在 path，且常不足 6 位。
            String seasonId = first(query(source.uri, "seasonId"), query(source.uri, "season_id"),
                    query(source.uri, "id"), biliSeasonId(source.uri), digits(source.uri));
            if (seasonId.length() == 0) {
                return null;
            }
            String epId = VendorEpisodeIds.resolve("yst", seasonId, episodeIndex,
                    first(query(source.uri, "epId"), query(source.uri, "epid"), ""));
            String openUri = source.uri.startsWith("yst://")
                    ? source.uri
                    : ("yst://com.xiaodianshi.tv.yst?type=3&isBangumi=1&seasonId=" + seasonId
                    + (epId.length() > 0 ? "&epId=" + epId : "")
                    + "&progress=0&from=cchub&resource=cchub");
            if (source.uri.startsWith("yst://") && epId.length() > 0 && openUri.indexOf("epId=") < 0) {
                openUri += (openUri.indexOf('?') >= 0 ? "&" : "?") + "epId=" + epId;
            }
            return new Target("yst:" + seasonId, TvHistoryCatcher.PKG_YST, openUri, epId);
        }
        String pkg = tvPackageFallback(context, source);
        String openUri = source.uri.length() > 0 && !source.uri.startsWith("douban://")
                ? source.uri
                : (source.url.startsWith("http") ? source.url : "");
        if (openUri.length() == 0 && pkg.length() == 0) {
            return null;
        }
        return new Target("watch:" + source.id, pkg, openUri, "");
    }

    /** 这个豆瓣平台在电视上对应的应用包名；对不上时为空串。 */
    static String packageOf(Context context, DoubanArt.WatchSource source) {
        if (context == null || source == null) {
            return "";
        }
        return tvPackageFallback(context, source);
    }

    static String kindOf(DoubanArt.WatchSource source) {
        String id = source.id == null ? "" : source.id.toLowerCase();
        String mobile = source.appBundleId == null ? "" : source.appBundleId.toLowerCase();
        String title = source.title == null ? "" : source.title;
        String uri = source.uri == null ? "" : source.uri.toLowerCase();
        if (id.contains("qq") || id.contains("tencent") || mobile.contains("qqlive")
                || uri.startsWith("txvideo:") || uri.startsWith("tenvideo")
                || title.contains("腾讯") || title.contains("极光")) {
            return "ktcp";
        }
        if (id.contains("iqiyi") || id.contains("qiyi") || mobile.contains("qiyi")
                || uri.startsWith("iqiyi:") || uri.startsWith("gala:")
                || title.contains("奇异果") || title.contains("爱奇艺")) {
            return "qiyi";
        }
        if (id.contains("youku") || id.contains("cibn") || mobile.contains("youku")
                || mobile.contains("cibn") || uri.contains("youku") || uri.contains("cibn")
                || title.contains("优酷") || title.contains("酷喵")) {
            return "cibn";
        }
        if (id.contains("migu") || mobile.contains("migu") || mobile.contains("cmvideo")
                || uri.contains("migu") || title.contains("咪咕") || title.contains("咪视频")) {
            return "migu";
        }
        if (id.contains("mgtv") || id.contains("hunantv") || mobile.contains("mgtv")
                || mobile.contains("hunantv") || uri.contains("mgtv") || title.contains("芒果")) {
            return "mgtv";
        }
        if (id.contains("newtv") || mobile.contains("newtv") || title.contains("央视")) {
            return "newtv";
        }
        if (id.contains("yst") || id.contains("bili") || mobile.contains("xiaodianshi")
                || mobile.contains("bili") || uri.startsWith("yst:") || uri.startsWith("bilibili:")
                || uri.contains("bilibili") || title.contains("小电视") || title.contains("哔哩")) {
            return "yst";
        }
        return "";
    }

    private static String tvPackageFallback(Context context, DoubanArt.WatchSource source) {
        String kind = kindOf(source);
        if ("ktcp".equals(kind)) {
            return TvHistoryCatcher.resolveKtcpPackage(context);
        }
        if ("qiyi".equals(kind)) {
            return TvHistoryCatcher.PKG_QIYI;
        }
        if ("cibn".equals(kind)) {
            return TvHistoryCatcher.PKG_CIBN;
        }
        if ("migu".equals(kind)) {
            return ExternalFilmOpen.resolveMiguPackage(context);
        }
        if ("mgtv".equals(kind)) {
            return ExternalFilmOpen.resolveMgtvPackage(context);
        }
        if ("newtv".equals(kind)) {
            return TvHistoryCatcher.PKG_NEWTV;
        }
        if ("yst".equals(kind)) {
            return TvHistoryCatcher.PKG_YST;
        }
        String mobile = source.appBundleId == null ? "" : source.appBundleId;
        return ExternalFilmOpen.isInstalled(context, mobile) ? mobile : "";
    }

    private static String miguContentId(String uri) {
        if (uri == null || uri.length() == 0) {
            return "";
        }
        String direct = first(query(uri, "contentID"), query(uri, "contentId"), query(uri, "cid"));
        if (direct.length() > 0) {
            return direct;
        }
        String action = query(uri, "action");
        if (action.length() == 0) {
            return "";
        }
        try {
            String json = URLDecoder.decode(action, "UTF-8");
            JSONObject root = new JSONObject(json);
            JSONObject params = root.optJSONObject("params");
            if (params == null) {
                return first(root.optString("contentID", ""), root.optString("contentId", ""));
            }
            return first(params.optString("contentID", ""), params.optString("contentId", ""));
        } catch (Exception ignored) {
            return "";
        }
    }

    /**
     * 电视咪视界：data=miguvideo://miguvideotv + extras.action=JUMP_DETAIL_PAGE JSON。
     * SplashActivity.processDeeplink 对 miguvideotv 优先读 extras.action，query 编码容易踩坑。
     */
    private static Intent miguTvIntent(String pkg, String contentId, int episodeNumber, String doubanUri) {
        String pageId = "";
        String frameId = "default-frame";
        try {
            String action = query(doubanUri, "action");
            if (action.length() > 0) {
                JSONObject root = new JSONObject(URLDecoder.decode(action, "UTF-8"));
                JSONObject params = root.optJSONObject("params");
                if (params != null) {
                    pageId = params.optString("pageID", "");
                    frameId = first(params.optString("frameID", ""), "default-frame");
                }
            }
        } catch (Exception ignored) {
        }
        String actionJson = "";
        try {
            JSONObject params = new JSONObject();
            params.put("contentID", contentId);
            params.put("contentId", contentId);
            params.put("frameID", frameId.length() > 0 ? frameId : "default-frame");
            if (pageId.length() > 0) {
                params.put("pageID", pageId);
            }
            if (episodeNumber > 0) {
                params.put("index", episodeNumber);
            }
            params.put("location", "cchub");
            JSONObject action = new JSONObject();
            action.put("type", "JUMP_DETAIL_PAGE");
            action.put("timeStamp", 0);
            action.put("params", params);
            actionJson = action.toString();
        } catch (Exception ignored) {
        }
        Intent open = new Intent(Intent.ACTION_VIEW);
        open.setData(Uri.parse("miguvideo://miguvideotv"));
        if (pkg != null && pkg.length() > 0) {
            open.setPackage(pkg);
        }
        open.addCategory(Intent.CATEGORY_DEFAULT);
        open.addCategory(Intent.CATEGORY_BROWSABLE);
        if (actionJson.length() > 0) {
            open.putExtra("action", actionJson);
        }
        open.putExtra("type", "JUMP_DETAIL_PAGE");
        open.putExtra("contentID", contentId);
        return open;
    }

    private static String query(String link, String key) {
        if (link == null || key == null || key.length() == 0) {
            return "";
        }
        Matcher matcher = QUERY.matcher(link.contains("?") ? ("&" + link.substring(link.indexOf('?') + 1)) : link);
        while (matcher.find()) {
            if (key.equalsIgnoreCase(matcher.group(1))) {
                try {
                    return URLDecoder.decode(matcher.group(2), "UTF-8");
                } catch (Exception ignored) {
                    return matcher.group(2);
                }
            }
        }
        matcher = QUERY.matcher(link);
        while (matcher.find()) {
            if (key.equalsIgnoreCase(matcher.group(1))) {
                try {
                    return URLDecoder.decode(matcher.group(2), "UTF-8");
                } catch (Exception ignored) {
                    return matcher.group(2);
                }
            }
        }
        return "";
    }

    private static String digits(String text) {
        if (text == null) {
            return "";
        }
        Matcher matcher = Pattern.compile("(\\d{6,})").matcher(text);
        return matcher.find() ? matcher.group(1) : "";
    }

    /** {@code bilibili://pgc/season/48578} / {@code .../ss48578} → seasonId。 */
    private static String biliSeasonId(String uri) {
        if (uri == null || uri.length() == 0) {
            return "";
        }
        Matcher season = Pattern.compile("(?:pgc/season/|/ss|/season/)(\\d{3,})", Pattern.CASE_INSENSITIVE)
                .matcher(uri);
        if (season.find()) {
            return season.group(1);
        }
        Matcher loose = Pattern.compile("(?:bilibili|bangumi)[^0-9]{0,24}(\\d{3,})", Pattern.CASE_INSENSITIVE)
                .matcher(uri);
        return loose.find() ? loose.group(1) : "";
    }

    private static String first(String a, String b) {
        return a != null && a.length() > 0 ? a : (b == null ? "" : b);
    }

    private static String first(String a, String b, String c) {
        return first(first(a, b), c);
    }

    private static String first(String a, String b, String c, String d) {
        return first(first(a, b, c), d);
    }

    private static String first(String a, String b, String c, String d, String e) {
        return first(first(a, b, c, d), e);
    }

    private static String toIntentUri(Intent intent) {
        try {
            return intent.toUri(Intent.URI_INTENT_SCHEME);
        } catch (Throwable ignored) {
            return "";
        }
    }
}
