package com.nextv.launcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 豆瓣「去哪儿看」URI 通常只有主剧 ID + 第 1 集种子 ID。
 * 这里按平台再拉分集列表，把第 N 集映射成真实分集 ID（腾讯 vid / 奇异果 tvId 等）。
 */
final class VendorEpisodeIds {
    private static final Map<String, String[]> CACHE = new ConcurrentHashMap<String, String[]>();

    private VendorEpisodeIds() {
    }

    /**
     * @param episodeIndex 0 起；&lt;0 表示不指定
     * @param seed         豆瓣 URI 里带的首集 ID，解析失败时仅第 1 集可回退
     */
    static String resolve(String kind, String showId, int episodeIndex, String seed) {
        if (showId == null || showId.length() == 0) {
            return seed == null ? "" : seed;
        }
        if (episodeIndex < 0) {
            return seed == null ? "" : seed;
        }
        String[] list = list(kind, showId);
        if (list != null && episodeIndex < list.length && list[episodeIndex] != null
                && list[episodeIndex].length() > 0) {
            return list[episodeIndex];
        }
        // 没拉到列表时：只有点第 1 集才敢用豆瓣种子 ID，避免第 N 集误开第 1 集。
        if (episodeIndex == 0 && seed != null && seed.length() > 0) {
            return seed;
        }
        return "";
    }

    /**
     * 奇异果 openplay 的 playInfo 必须是 JSON：videoId / episodeId / chnId。
     * <p>
     * 关键：{@code history} 不能缺省，也不能是 -1。缺省或 -1 时 ToB 开关
     * {@code open_play_detail_same_params} 会按本地观看历史改写分集，把指定 episodeId 盖掉。
     * 官方历史回跳用 {@code history:-1} 就是为了续播；我们指定某一集时必须给 ≥0
     * （0～1000 会被当成开播约 1 秒）。
     */
    static String iqiyiPlayInfo(String albumId, String tvId) {
        if (albumId == null || albumId.length() == 0 || tvId == null || tvId.length() == 0) {
            return "";
        }
        String chnId = iqiyiChnId(tvId);
        try {
            JSONObject json = new JSONObject();
            json.put("videoId", albumId);
            json.put("episodeId", tvId);
            json.put("customer", "tcl");
            // 强制从指定分集开头播，禁止走本地历史改集
            json.put("history", 0);
            if (chnId.length() > 0) {
                try {
                    json.put("chnId", Integer.parseInt(chnId));
                } catch (NumberFormatException ignored) {
                    json.put("chnId", chnId);
                }
            }
            return json.toString();
        } catch (Exception error) {
            return "";
        }
    }

    private static final Map<String, String> IQIYI_CHN = new ConcurrentHashMap<String, String>();

    /** 用 tvid 查频道号（电视剧多为 2）。 */
    static String iqiyiChnId(String tvId) {
        if (tvId == null || tvId.length() == 0) {
            return "";
        }
        String cached = IQIYI_CHN.get(tvId);
        if (cached != null) {
            return cached;
        }
        String chn = "";
        try {
            String raw = get("https://pcw-api.iqiyi.com/video/video/playervideoinfo?tvid=" + tvId,
                    "https://www.iqiyi.com/");
            JSONObject json = new JSONObject(raw);
            JSONObject data = json.optJSONObject("data");
            if (data != null) {
                int cid = data.optInt("cid", 0);
                if (cid > 0) {
                    chn = Integer.toString(cid);
                } else {
                    chn = data.optString("cid", "").trim();
                }
            }
        } catch (Exception error) {
            Notice.warn(Notice.SHELL, "iqiyi chn " + error.getClass().getSimpleName());
        }
        if (chn.length() > 0) {
            IQIYI_CHN.put(tvId, chn);
        }
        return chn;
    }

    static String[] list(String kind, String showId) {
        if (kind == null || showId == null || showId.length() == 0) {
            return new String[0];
        }
        String key = kind + ":" + showId;
        String[] cached = CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        String[] fetched;
        if ("ktcp".equals(kind) || "qq".equals(kind) || "tencent".equals(kind)) {
            fetched = tencentVids(showId);
        } else if ("qiyi".equals(kind)) {
            fetched = iqiyiTvIds(showId);
        } else if ("mgtv".equals(kind)) {
            fetched = mgtvPartIds(showId);
        } else if ("yst".equals(kind) || "bili".equals(kind)) {
            fetched = biliEpIds(showId);
        } else if ("cibn".equals(kind) || "youku".equals(kind)) {
            fetched = youkuVids(showId);
        } else if ("migu".equals(kind)) {
            fetched = miguPids(showId);
        } else {
            fetched = new String[0];
        }
        if (fetched == null) {
            fetched = new String[0];
        }
        CACHE.put(key, fetched);
        Notice.info(Notice.SHELL, "episode ids " + key + " n=" + fetched.length);
        return fetched;
    }

    /** 腾讯：cid → 有序 vid 列表。 */
    private static String[] tencentVids(String cid) {
        try {
            JSONObject body = new JSONObject();
            JSONObject params = new JSONObject();
            params.put("req_from", "web_vsite");
            params.put("page_id", "vsite_episode_list");
            params.put("page_type", "detail_operation");
            params.put("id_type", "1");
            params.put("cid", cid);
            params.put("vid", "");
            params.put("lid", "");
            params.put("page_context", "");
            params.put("detail_page_type", "1");
            params.put("page_size", "100");
            body.put("page_params", params);
            body.put("has_cache", 1);
            String raw = post(
                    "https://pbaccess.video.qq.com/trpc.universal_backend_service.page_server_rpc.PageServer/GetPageData"
                            + "?video_appid=3000010&vplatform=2&vversion_name=8.2.96",
                    body.toString(),
                    "https://v.qq.com/");
            JSONObject json = new JSONObject(raw);
            ArrayList<String> found = new ArrayList<String>();
            JSONObject data = json.optJSONObject("data");
            if (data == null) {
                return floatVinfoVids(cid);
            }
            JSONArray modules = data.optJSONArray("module_list_datas");
            if (modules == null) {
                return floatVinfoVids(cid);
            }
            for (int i = 0; i < modules.length(); i++) {
                JSONObject mld = modules.optJSONObject(i);
                if (mld == null) {
                    continue;
                }
                JSONArray datas = mld.optJSONArray("module_datas");
                if (datas == null) {
                    continue;
                }
                for (int j = 0; j < datas.length(); j++) {
                    JSONObject md = datas.optJSONObject(j);
                    if (md == null) {
                        continue;
                    }
                    JSONObject lists = md.optJSONObject("item_data_lists");
                    JSONArray items = lists == null ? null : lists.optJSONArray("item_datas");
                    if (items == null) {
                        continue;
                    }
                    for (int k = 0; k < items.length(); k++) {
                        JSONObject item = items.optJSONObject(k);
                        if (item == null) {
                            continue;
                        }
                        String id = item.optString("item_id", "").trim();
                        if (id.length() == 0) {
                            continue;
                        }
                        // 跳过明显预告（标题含预告且 order 空时仍保留；有 title 含预告则跳）
                        JSONObject p = item.optJSONObject("item_params");
                        String title = p == null ? "" : p.optString("union_title", p.optString("title", ""));
                        if (title.contains("预告") && !title.matches(".*_\\d+.*")) {
                            continue;
                        }
                        found.add(id);
                    }
                }
            }
            if (found.isEmpty()) {
                return floatVinfoVids(cid);
            }
            return found.toArray(new String[0]);
        } catch (Exception error) {
            Notice.warn(Notice.SHELL, "tencent episodes " + error.getClass().getSimpleName());
            return floatVinfoVids(cid);
        }
    }

    private static String[] floatVinfoVids(String cid) {
        try {
            String raw = get("https://node.video.qq.com/x/api/float_vinfo2?cid=" + cid, "https://v.qq.com/");
            int at = raw.indexOf("\"video_ids\"");
            if (at < 0) {
                return new String[0];
            }
            int lb = raw.indexOf('[', at);
            int rb = raw.indexOf(']', lb);
            if (lb < 0 || rb < 0) {
                return new String[0];
            }
            JSONArray array = new JSONArray(raw.substring(lb, rb + 1));
            ArrayList<String> found = new ArrayList<String>();
            for (int i = 0; i < array.length(); i++) {
                String id = array.optString(i, "").trim();
                if (id.length() > 0) {
                    found.add(id);
                }
            }
            return found.toArray(new String[0]);
        } catch (Exception error) {
            return new String[0];
        }
    }

    /** 爱奇艺：albumId(aid) → 按 order 排序的 tvId 列表。 */
    private static String[] iqiyiTvIds(String aid) {
        try {
            ArrayList<long[]> pairs = new ArrayList<long[]>();
            for (int page = 1; page <= 20; page++) {
                String raw = get("https://pcw-api.iqiyi.com/albums/album/avlistinfo?aid=" + aid
                        + "&page=" + page + "&size=50", "https://www.iqiyi.com/");
                JSONObject json = new JSONObject(raw);
                JSONObject data = json.optJSONObject("data");
                JSONArray list = data == null ? null : data.optJSONArray("epsodelist");
                if (list == null || list.length() == 0) {
                    break;
                }
                for (int i = 0; i < list.length(); i++) {
                    JSONObject item = list.optJSONObject(i);
                    if (item == null) {
                        continue;
                    }
                    long tvId = item.optLong("tvId", 0L);
                    if (tvId <= 0L) {
                        String text = item.optString("tvId", "").trim();
                        if (text.length() > 0) {
                            try {
                                tvId = Long.parseLong(text);
                            } catch (NumberFormatException ignored) {
                                tvId = 0L;
                            }
                        }
                    }
                    if (tvId <= 0L) {
                        continue;
                    }
                    int order = item.optInt("order", pairs.size() + 1);
                    pairs.add(new long[]{order, tvId});
                }
                if (list.length() < 50) {
                    break;
                }
            }
            // 按 order 升序，避免接口偶发乱序导致第 N 集错位
            java.util.Collections.sort(pairs, new java.util.Comparator<long[]>() {
                @Override
                public int compare(long[] a, long[] b) {
                    return a[0] < b[0] ? -1 : (a[0] > b[0] ? 1 : 0);
                }
            });
            String[] found = new String[pairs.size()];
            for (int i = 0; i < pairs.size(); i++) {
                found[i] = Long.toString(pairs.get(i)[1]);
            }
            return found;
        } catch (Exception error) {
            Notice.warn(Notice.SHELL, "iqiyi episodes " + error.getClass().getSimpleName());
            return new String[0];
        }
    }

    /**
     * 咪咕：contentID（豆瓣常给第 1 集 pID）→ 按 index 排序的分集 pID。
     * API：program-sc …/content-info/{id}，datas[].pID。
     */
    private static String[] miguPids(String contentId) {
        try {
            String raw = get("https://program-sc.miguvideo.com/program/v3/cont/content-info/" + contentId,
                    "https://www.miguvideo.com/");
            if (raw == null || raw.length() == 0 || !raw.startsWith("{")) {
                raw = get("https://webapi.miguvideo.com/gateway/program/v3/cont/content-info/" + contentId,
                        "https://www.miguvideo.com/");
            }
            JSONObject json = new JSONObject(raw);
            JSONObject body = json.optJSONObject("body");
            JSONObject data = body == null ? json.optJSONObject("data") : body.optJSONObject("data");
            if (data == null) {
                return new String[0];
            }
            JSONArray list = data.optJSONArray("datas");
            if (list == null || list.length() == 0) {
                return new String[]{contentId};
            }
            java.util.TreeMap<Integer, String> byIndex = new java.util.TreeMap<Integer, String>();
            for (int i = 0; i < list.length(); i++) {
                JSONObject item = list.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                String pid = firstNonEmpty(item.optString("pID", ""), item.optString("contId", ""),
                        item.optString("contentID", ""));
                if (pid.length() == 0) {
                    continue;
                }
                int order = item.optInt("index", 0);
                if (order <= 0) {
                    try {
                        order = Integer.parseInt(item.optString("index", "").trim());
                    } catch (NumberFormatException ignored) {
                        order = i + 1;
                    }
                }
                if (order <= 0) {
                    order = i + 1;
                }
                byIndex.put(Integer.valueOf(order), pid);
            }
            if (byIndex.isEmpty()) {
                return new String[0];
            }
            return byIndex.values().toArray(new String[0]);
        } catch (Exception error) {
            Notice.warn(Notice.SHELL, "migu episodes " + error.getClass().getSimpleName());
            return new String[0];
        }
    }

    /** 芒果：clip/video id → playpartId 列表。 */
    private static String[] mgtvPartIds(String videoId) {
        try {
            ArrayList<String> found = new ArrayList<String>();
            for (int page = 1; page <= 20; page++) {
                String raw = get("https://pcweb.api.mgtv.com/episode/list?video_id=" + videoId
                        + "&page=" + page + "&size=50&version=5.5.35", "https://www.mgtv.com/");
                JSONObject json = new JSONObject(raw);
                JSONObject data = json.optJSONObject("data");
                JSONArray list = data == null ? null : data.optJSONArray("list");
                if (list == null || list.length() == 0) {
                    break;
                }
                for (int i = 0; i < list.length(); i++) {
                    JSONObject item = list.optJSONObject(i);
                    if (item == null) {
                        continue;
                    }
                    String id = firstNonEmpty(item.optString("video_id", ""),
                            item.optString("clip_id", ""), item.optString("partId", ""));
                    if (id.length() > 0) {
                        found.add(id);
                    }
                }
                if (list.length() < 50) {
                    break;
                }
            }
            return found.toArray(new String[0]);
        } catch (Exception error) {
            Notice.warn(Notice.SHELL, "mgtv episodes " + error.getClass().getSimpleName());
            return new String[0];
        }
    }

    /** 哔哩/小电视：season_id → ep_id 列表。 */
    private static String[] biliEpIds(String seasonId) {
        try {
            String raw = get("https://api.bilibili.com/pgc/view/web/season?season_id=" + seasonId,
                    "https://www.bilibili.com/");
            JSONObject json = new JSONObject(raw);
            JSONObject result = json.optJSONObject("result");
            if (result == null) {
                result = json.optJSONObject("data");
            }
            JSONArray episodes = result == null ? null : result.optJSONArray("episodes");
            if (episodes == null) {
                return new String[0];
            }
            ArrayList<String> found = new ArrayList<String>();
            for (int i = 0; i < episodes.length(); i++) {
                JSONObject item = episodes.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                long id = item.optLong("id", 0L);
                if (id <= 0L) {
                    id = item.optLong("ep_id", 0L);
                }
                if (id > 0L) {
                    found.add(Long.toString(id));
                }
            }
            return found.toArray(new String[0]);
        } catch (Exception error) {
            Notice.warn(Notice.SHELL, "bili episodes " + error.getClass().getSimpleName());
            return new String[0];
        }
    }

    /**
     * 优酷：show_id → 分集 encodevid（网页 {@code id_X…==}）。
     * openapi client_id 已失效，改抓 list 页 {@code __INITIAL_DATA__} 选集组件。
     */
    private static String[] youkuVids(String showId) {
        try {
            String page = get("https://list.youku.com/show/id_z" + showId + ".html",
                    "https://v.youku.com/", 2 * 1024 * 1024);
            String initial = youkuInitialJson(page);
            if (initial.length() == 0) {
                return new String[0];
            }
            JSONObject root = new JSONObject(initial);
            JSONArray modules = root.optJSONArray("moduleList");
            if (modules == null) {
                return new String[0];
            }
            for (int m = 0; m < modules.length(); m++) {
                JSONObject module = modules.optJSONObject(m);
                if (module == null) {
                    continue;
                }
                JSONArray components = module.optJSONArray("components");
                if (components == null) {
                    continue;
                }
                for (int c = 0; c < components.length(); c++) {
                    JSONObject comp = components.optJSONObject(c);
                    if (comp == null) {
                        continue;
                    }
                    String typeName = comp.optString("typeName", "");
                    if (typeName.indexOf("选集") < 0) {
                        continue;
                    }
                    JSONArray items = comp.optJSONArray("itemList");
                    if (items == null) {
                        continue;
                    }
                    // stageIndex → encodevid，再按集序输出（过滤预告等非 JUMP_TO_VIDEO）。
                    TreeMap<Integer, String> byStage = new TreeMap<Integer, String>();
                    ArrayList<String> ordered = new ArrayList<String>();
                    for (int i = 0; i < items.length(); i++) {
                        JSONObject item = items.optJSONObject(i);
                        if (item == null) {
                            continue;
                        }
                        if (!"JUMP_TO_VIDEO".equals(item.optString("action_type", ""))) {
                            continue;
                        }
                        String encode = firstNonEmpty(item.optString("action_value", ""),
                                item.optString("encodevid", ""), item.optString("encodeVid", ""));
                        if (encode.length() == 0) {
                            JSONObject action = item.optJSONObject("action");
                            if (action != null) {
                                encode = action.optString("value", "");
                            }
                        }
                        if (encode.length() == 0) {
                            continue;
                        }
                        String title = item.optString("title", "");
                        if (title.indexOf("集") < 0 && title.indexOf("期") < 0) {
                            continue;
                        }
                        int stage = item.optInt("stageIndex", Integer.MIN_VALUE);
                        if (stage == Integer.MIN_VALUE) {
                            stage = item.optInt("stage", Integer.MIN_VALUE);
                        }
                        if (stage == Integer.MIN_VALUE) {
                            stage = item.optInt("rank", Integer.MIN_VALUE);
                        }
                        if (stage != Integer.MIN_VALUE) {
                            byStage.put(Integer.valueOf(stage), encode);
                        } else {
                            ordered.add(encode);
                        }
                    }
                    if (!byStage.isEmpty()) {
                        return byStage.values().toArray(new String[0]);
                    }
                    if (!ordered.isEmpty()) {
                        return ordered.toArray(new String[0]);
                    }
                }
            }
            return new String[0];
        } catch (Exception error) {
            Notice.warn(Notice.SHELL, "youku episodes " + error.getClass().getSimpleName());
            return new String[0];
        }
    }

    /** 从优酷 list 页抠出 {@code window.__INITIAL_DATA__ = {...}} 的 JSON 正文。 */
    private static String youkuInitialJson(String page) {
        if (page == null) {
            return "";
        }
        int mark = page.indexOf("window.__INITIAL_DATA__");
        if (mark < 0) {
            return "";
        }
        int brace = page.indexOf('{', mark);
        if (brace < 0) {
            return "";
        }
        int depth = 0;
        boolean inString = false;
        boolean escape = false;
        for (int i = brace; i < page.length(); i++) {
            char ch = page.charAt(i);
            if (inString) {
                if (escape) {
                    escape = false;
                } else if (ch == '\\') {
                    escape = true;
                } else if (ch == '"') {
                    inString = false;
                }
                continue;
            }
            if (ch == '"') {
                inString = true;
            } else if (ch == '{') {
                depth++;
            } else if (ch == '}') {
                depth--;
                if (depth == 0) {
                    return page.substring(brace, i + 1);
                }
            }
        }
        return "";
    }

    private static String firstNonEmpty(String a, String b, String c) {
        if (a != null && a.length() > 0) {
            return a;
        }
        if (b != null && b.length() > 0) {
            return b;
        }
        return c == null ? "" : c;
    }

    private static String firstNonEmpty(String a, String b) {
        return firstNonEmpty(a, b, "");
    }

    private static String get(String address, String referer) throws Exception {
        return get(address, referer, 512 * 1024);
    }

    private static String get(String address, String referer, int maxBytes) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(15000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120.0.0.0 Safari/537.36");
        if (referer != null) {
            connection.setRequestProperty("Referer", referer);
        }
        int code = connection.getResponseCode();
        InputStream input = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
        if (input == null) {
            connection.disconnect();
            return "";
        }
        try {
            return read(input, maxBytes);
        } finally {
            connection.disconnect();
        }
    }

    private static String post(String address, String json, String referer) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(15000);
        connection.setDoOutput(true);
        connection.setRequestMethod("POST");
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        connection.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120.0.0.0 Safari/537.36");
        if (referer != null) {
            connection.setRequestProperty("Referer", referer);
            connection.setRequestProperty("Origin", referer.replaceAll("/$", ""));
        }
        OutputStream output = connection.getOutputStream();
        output.write(json.getBytes("UTF-8"));
        output.close();
        int code = connection.getResponseCode();
        InputStream input = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
        if (input == null) {
            connection.disconnect();
            return "";
        }
        try {
            return read(input, 1024 * 1024);
        } finally {
            connection.disconnect();
        }
    }

    private static String read(InputStream input, int maxBytes) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int n;
        while ((n = input.read(buffer)) != -1 && total < maxBytes) {
            output.write(buffer, 0, n);
            total += n;
        }
        input.close();
        return output.toString("UTF-8");
    }
}
