package com.nextv.launcher;

import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 从任意 HTML 里找出重复出现的影片卡片，并记下这组卡片的结构，供下次按同一结构再读。
 */
final class HtmlFilms {
    static final class Hit {
        final String title;
        final String picture;
        final String link;
        final String year;
        final String score;
        /** 页面上标明的封面宽高。没有标明时是 0。 */
        final int width;
        final int height;
        /** 来自顶部轮播，而不是下面的普通列表。 */
        final boolean banner;

        Hit(String title, String picture, String link, String year, String score, int width, int height) {
            this(title, picture, link, year, score, width, height, false);
        }

        Hit(String title, String picture, String link, String year, String score, int width, int height, boolean banner) {
            this.title = title;
            this.picture = picture;
            this.link = link;
            this.year = year;
            this.score = score;
            this.width = width;
            this.height = height;
            this.banner = banner;
        }
    }

    /** 列表不在标签里，而在页面脚本预先放好的数据里。 */
    static final String SCRIPT = "script";
    /** 腾讯视频频道。轮播和各列表在页面数据里，画面上常常只是占位图。 */
    static final String QQ = "qq";
    /** 下一页、页码这种分页。 */
    static final String PAGE = "page";
    /** 下拉或点击加载更多。后面几屏往往还在当前页里。 */
    static final String MORE = "more";

    static final class Plan {
        final String mode;
        final String signature;
        final Hit[] hits;

        Plan(String mode, String signature, Hit[] hits) {
            this.mode = mode == null ? "" : mode;
            this.signature = signature == null ? "" : signature;
            this.hits = hits == null ? new Hit[0] : hits;
        }
    }

    static final class Learned {
        final String signature;
        final String next;
        final Hit[] hits;

        Learned(String signature, String next, Hit[] hits) {
            this.signature = signature;
            this.next = next;
            this.hits = hits;
        }
    }

    private HtmlFilms() {
    }

    static Learned learn(String html, String pageUrl) {
        Node root = parse(html);
        List<Cand> found = new ArrayList<Cand>();
        collect(root, pageUrl == null ? "" : pageUrl, found);
        Map<String, List<Cand>> groups = new LinkedHashMap<String, List<Cand>>();
        for (int i = 0; i < found.size(); i++) {
            Cand cand = found.get(i);
            List<Cand> group = groups.get(cand.path);
            if (group == null) {
                group = new ArrayList<Cand>();
                groups.put(cand.path, group);
            }
            group.add(cand);
        }
        List<Hit> all = new ArrayList<Hit>();
        StringBuilder signature = new StringBuilder();
        List<Cand> banner = groups.get("banner");
        if (banner != null && score(banner, "banner") > 0) {
            appendHits(all, hits(banner));
            signature.append("banner");
        }
        for (Map.Entry<String, List<Cand>> entry : groups.entrySet()) {
            if ("banner".equals(entry.getKey()) || score(entry.getValue(), entry.getKey()) <= 0) {
                continue;
            }
            if (signature.length() > 0) {
                signature.append('\n');
            }
            signature.append(entry.getKey());
            appendHits(all, hits(entry.getValue()));
        }
        Hit[] hits = all.toArray(new Hit[all.size()]);
        String next = hits.length > 0 && nextUrl(root, pageUrl).length() > 0 ? "rel" : "";
        return new Learned(signature.toString(), next, hits);
    }

    /**
     * 先判断这份页面是分页还是下拉加载。
     * 腾讯视频频道的轮播和列表在页面数据里，画面上常常只有占位图，优先用那份数据。
     * 脚本里的条目比画面上多，就是下拉，直接带上后面几屏。
     * 有「下一页」才是分页。只有「加载更多」时先不猜页码。
     * 两种标记都没有、但画面上已经有卡片时，mode 为空，调用方再试一次页码。
     */
    static Plan plan(String html, String pageUrl, int pulls) {
        QqFeed qq = qqFeed(html, pageUrl);
        if (qq != null && qq.hits.length >= 2) {
            return new Plan(qq.more ? MORE : "", QQ, qq.hits);
        }
        Learned learned = learn(html, pageUrl);
        Hit[] script = scriptFeed(html, pageUrl, pulls);
        if (script.length > plainCount(learned.hits)) {
            return new Plan(MORE, SCRIPT, merge(bannersOf(learned.hits), script));
        }
        String labeled = loadMode(html, pageUrl);
        Hit[] embedded = embeddedFeed(html, pageUrl, learned.hits);
        Hit[] hits = embedded.length > 0 ? merge(embedded, learned.hits) : learned.hits;
        if (MORE.equals(labeled)) {
            return new Plan(MORE, learned.signature, hits);
        }
        if (PAGE.equals(labeled)) {
            return new Plan(PAGE, learned.signature, hits);
        }
        if (hits.length < 2 && script.length >= 2) {
            return new Plan(MORE, SCRIPT, script);
        }
        return new Plan("", learned.signature, hits);
    }

    /**
     * 有的页面只画出一部分，其余列表在首屏数据里。
     * 先从已经认出的地址里学习编号怎么拼成链接，再把数据里的海报和标题补上。
     */
    private static Hit[] embeddedFeed(String html, String pageUrl, Hit[] known) {
        if (html == null || html.length() == 0) {
            return new Hit[0];
        }
        String[] pattern = linkPattern(known);
        List<Hit> hits = new ArrayList<Hit>();
        String[] marks = {"__INITIAL_DATA__", "__INITIAL_STATE__", "__NEXT_DATA__", "__NUXT__"};
        for (int i = 0; i < marks.length; i++) {
            Json root = assignedObject(html, marks[i]);
            if (root != null) {
                walkCards(root, hits, pageUrl, html, pattern);
            }
        }
        if (hits.size() > 100) {
            return hits.subList(0, 100).toArray(new Hit[100]);
        }
        return hits.toArray(new Hit[hits.size()]);
    }

    private static Json assignedObject(String html, String mark) {
        int at = html.indexOf(mark);
        if (at < 0) {
            return null;
        }
        int brace = html.indexOf('{', at);
        if (brace < 0 || brace - at > 80) {
            return null;
        }
        try {
            return Json.read(html.substring(brace).replace(":undefined", ":null"));
        } catch (RuntimeException error) {
            return null;
        }
    }

    private static void walkCards(Json json, List<Hit> hits, String pageUrl, String html, String[] pattern) {
        if (hits.size() >= 100 || json == null) {
            return;
        }
        Map<String, Json> object = object(json);
        if (object != null) {
            Hit hit = cardOf(object, pageUrl, html, pattern);
            if (hit != null && !sameCard(hits, hit)) {
                hits.add(hit);
            }
            for (Json child : object.values()) {
                walkCards(child, hits, pageUrl, html, pattern);
            }
            return;
        }
        List<Json> list = array(json);
        if (list == null) {
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            walkCards(list.get(i), hits, pageUrl, html, pattern);
        }
    }

    private static Hit cardOf(Map<String, Json> object, String pageUrl, String html, String[] pattern) {
        String title = text(object.get("title"));
        if (!scriptTitle(title) || noise(title)) {
            title = text(object.get("name"));
        }
        if (!scriptTitle(title) || noise(title)) {
            return null;
        }
        String picture = poster(object, pageUrl);
        if (picture.length() == 0) {
            return null;
        }
        String id = actionId(object);
        if (id.length() == 0) {
            id = text(object.get("bvid"));
        }
        String link = linkFor(id, html, pattern, pageUrl);
        if (link.length() == 0) {
            link = httpField(object, pageUrl);
        }
        return new Hit(title.trim(), picture, link, "", "", 0, 0, false);
    }

    private static String poster(Map<String, Json> object, String pageUrl) {
        String[] keys = {"img", "pic", "cover", "image", "poster", "image_url", "thumb"};
        for (int i = 0; i < keys.length; i++) {
            String picture = absolute(pageUrl, text(object.get(keys[i])));
            if (picture.startsWith("http://")) {
                picture = "https://" + picture.substring("http://".length());
            }
            if (posterUrl(picture)) {
                return picture;
            }
        }
        return "";
    }

    private static boolean posterUrl(String url) {
        if (url == null || url.length() == 0) {
            return false;
        }
        if (imageUrl(url)) {
            return true;
        }
        String lower = url.toLowerCase(Locale.US);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return false;
        }
        if (lower.contains(".html") || lower.contains(".js") || lower.contains(".css")) {
            return false;
        }
        return lower.contains("ykimg.com") || lower.contains("alicdn.com") || lower.contains("qpic.cn")
                || lower.contains("/img") || lower.contains("/image") || lower.contains("/cover")
                || lower.contains("/pic");
    }

    private static String actionId(Map<String, Json> object) {
        Map<String, Json> action = object(object.get("action"));
        String value = action == null ? "" : text(action.get("value"));
        if (value.length() < 8 || value.length() > 32) {
            return "";
        }
        for (int i = 0; i < value.length(); i++) {
            if (!idChar(value.charAt(i))) {
                return "";
            }
        }
        return value;
    }

    private static String httpField(Map<String, Json> object, String pageUrl) {
        String[] keys = {"url", "link", "href"};
        for (int i = 0; i < keys.length; i++) {
            String value = text(object.get(keys[i]));
            if (value.startsWith("http://") || value.startsWith("https://") || value.startsWith("//")) {
                String absolute = absolute(pageUrl, value);
                if (absolute.length() > 0 && !posterUrl(absolute)) {
                    return absolute;
                }
            }
        }
        return "";
    }

    private static String[] linkPattern(Hit[] hits) {
        Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
        if (hits == null) {
            return new String[]{"", ""};
        }
        for (int i = 0; i < hits.length; i++) {
            String link = hits[i].link;
            if (link == null || link.length() == 0) {
                continue;
            }
            int end = link.toLowerCase(Locale.US).lastIndexOf(".html");
            int tokenEnd = end >= 0 ? end : link.length();
            int query = link.indexOf('?');
            if (query >= 0 && query < tokenEnd) {
                tokenEnd = query;
            }
            int start = tokenEnd;
            while (start > 0 && idChar(link.charAt(start - 1))) {
                start--;
            }
            if (tokenEnd - start < 8) {
                continue;
            }
            String key = link.substring(0, start) + "\n" + link.substring(tokenEnd);
            Integer count = counts.get(key);
            counts.put(key, count == null ? 1 : count + 1);
        }
        String chosen = "";
        int best = 1;
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            if (entry.getValue() > best) {
                best = entry.getValue();
                chosen = entry.getKey();
            }
        }
        int split = chosen.indexOf('\n');
        if (split < 0) {
            return new String[]{"", ""};
        }
        return new String[]{chosen.substring(0, split), chosen.substring(split + 1)};
    }

    private static String linkFor(String id, String html, String[] pattern, String pageUrl) {
        if (id == null || id.length() < 8) {
            return "";
        }
        if (pattern != null && pattern[0].length() > 0) {
            return pattern[0] + id + pattern[1];
        }
        int at = 0;
        while (at < html.length()) {
            int found = html.indexOf(id, at);
            if (found < 0) {
                return "";
            }
            int href = Math.max(html.lastIndexOf("href=\"", found), html.lastIndexOf("href='", found));
            if (href >= 0 && found - href < 180) {
                char quote = html.charAt(Math.min(html.length() - 1, href + 5));
                if (quote == '"' || quote == '\'') {
                    int end = html.indexOf(quote, href + 6);
                    if (end > href) {
                        return absolute(pageUrl, html.substring(href + 6, end));
                    }
                }
            }
            at = found + id.length();
        }
        return "";
    }

    /** 腾讯视频频道页里已经放好的轮播和列表。不是这种页面时返回 null。 */
    static final class QqFeed {
        final Hit[] hits;
        final boolean more;
        final String channelId;
        final String channelTag;
        final String pageContext;

        QqFeed(Hit[] hits, boolean more, String channelId, String channelTag, String pageContext) {
            this.hits = hits == null ? new Hit[0] : hits;
            this.more = more;
            this.channelId = channelId == null ? "" : channelId;
            this.channelTag = channelTag == null ? "" : channelTag;
            this.pageContext = pageContext == null ? "" : pageContext;
        }
    }

    /** 频道接口再返回的一屏。 */
    static final class QqPage {
        final Hit[] hits;
        final boolean more;
        final String pageContext;

        QqPage(Hit[] hits, boolean more, String pageContext) {
            this.hits = hits == null ? new Hit[0] : hits;
            this.more = more;
            this.pageContext = pageContext == null ? "" : pageContext;
        }
    }

    static QqFeed qqFeed(String html, String pageUrl) {
        String raw = pinia(html);
        if (raw.length() == 0) {
            return null;
        }
        try {
            Map<String, Json> root = object(Json.read(raw));
            Map<String, Json> channel = object(root == null ? null : root.get("channel"));
            if (channel == null) {
                return null;
            }
            Map<String, Json> mods = object(channel.get("channelModData"));
            if (mods == null) {
                return null;
            }
            String tag = "";
            String channelId = "";
            Map<String, Json> current = object(channel.get("curChannel"));
            if (current != null) {
                tag = text(current.get("channelTag"));
                channelId = text(current.get("channelId"));
            }
            List<Json> modules = array(tag.length() > 0 ? mods.get(tag) : null);
            if (modules == null) {
                for (Map.Entry<String, Json> entry : mods.entrySet()) {
                    List<Json> found = array(entry.getValue());
                    if (found != null) {
                        modules = found;
                        if (tag.length() == 0) {
                            tag = entry.getKey();
                        }
                        break;
                    }
                }
            }
            if (modules == null) {
                return null;
            }
            List<Hit> hits = new ArrayList<Hit>();
            for (int i = 0; i < modules.size(); i++) {
                Map<String, Json> module = object(modules.get(i));
                if (module == null) {
                    continue;
                }
                String type = text(module.get("type"));
                if ("type_133".equals(type)) {
                    continue;
                }
                boolean banner = "FOCUS".equals(text(module.get("_tplType"))) || "type_83".equals(type);
                addQqItems(hits, array(module.get("list")), banner, pageUrl, false);
            }
            if (hits.size() < 2) {
                return null;
            }
            boolean more = false;
            String pageContext = "";
            Map<String, Json> nextRoot = object(channel.get("channelNext"));
            Map<String, Json> next = nextRoot == null || tag.length() == 0 ? null : object(nextRoot.get(tag));
            if (next != null) {
                more = flag(next.get("hasNext"));
                pageContext = text(next.get("pageContext"));
            }
            return new QqFeed(hits.toArray(new Hit[hits.size()]), more, channelId, tag, pageContext);
        } catch (RuntimeException error) {
            return null;
        }
    }

    /** 频道翻页接口的返回。认不出来就返回 null。 */
    static QqPage qqPage(String json) {
        if (json == null || json.length() == 0) {
            return null;
        }
        try {
            Map<String, Json> root = object(Json.read(json));
            if (root == null) {
                return null;
            }
            String ret = text(root.get("ret"));
            if (ret.length() > 0 && !"0".equals(ret)) {
                return null;
            }
            Map<String, Json> data = object(root.get("data"));
            if (data == null) {
                return null;
            }
            List<Json> modules = array(data.get("module_list_datas"));
            if (modules == null) {
                return null;
            }
            List<Hit> hits = new ArrayList<Hit>();
            for (int i = 0; i < modules.size(); i++) {
                Map<String, Json> module = object(modules.get(i));
                List<Json> datas = module == null ? null : array(module.get("module_datas"));
                Map<String, Json> first = datas == null || datas.size() == 0 ? null : object(datas.get(0));
                if (first == null) {
                    continue;
                }
                String type = qqType(object(first.get("module_params")));
                if ("type_133".equals(type)) {
                    continue;
                }
                Map<String, Json> lists = object(first.get("item_data_lists"));
                addQqItems(hits, lists == null ? null : array(lists.get("item_datas")), "type_83".equals(type),
                        "https://m.v.qq.com/", true);
            }
            Json next = data.get("next_page_context");
            String pageContext = next != null && object(next) != null ? next.slice() : "";
            return new QqPage(hits.toArray(new Hit[hits.size()]), flag(data.get("has_next_page")), pageContext);
        } catch (RuntimeException error) {
            return null;
        }
    }

    /** 页面脚本里的一段 JSON。只取出频道数据要用的对象、数组和字符串。 */
    private static final class Json {
        private static final Object NONE = new Object();
        final String raw;
        final int start;
        final int end;
        final Object value;

        Json(String raw, int start, int end, Object value) {
            this.raw = raw;
            this.start = start;
            this.end = end;
            this.value = value;
        }

        String slice() {
            return raw.substring(start, end);
        }

        static Json read(String raw) {
            Parser parser = new Parser(raw);
            Json value = parser.value();
            parser.skip();
            return value;
        }

        private static final class Parser {
            final String raw;
            int index;

            Parser(String raw) {
                this.raw = raw == null ? "" : raw;
            }

            Json value() {
                skip();
                if (index >= raw.length()) {
                    throw new IllegalArgumentException("json");
                }
                char c = raw.charAt(index);
                if (c == '{') {
                    return object();
                }
                if (c == '[') {
                    return array();
                }
                if (c == '"') {
                    return string();
                }
                if (c == 't' || c == 'f') {
                    return bool();
                }
                if (c == 'n') {
                    return nul();
                }
                return number();
            }

            Json object() {
                int start = index;
                index++;
                Map<String, Json> map = new LinkedHashMap<String, Json>();
                skip();
                if (index < raw.length() && raw.charAt(index) == '}') {
                    index++;
                    return new Json(raw, start, index, map);
                }
                while (index < raw.length()) {
                    skip();
                    String key = string().value.toString();
                    skip();
                    if (index >= raw.length() || raw.charAt(index) != ':') {
                        throw new IllegalArgumentException("json");
                    }
                    index++;
                    map.put(key, value());
                    skip();
                    if (index >= raw.length()) {
                        throw new IllegalArgumentException("json");
                    }
                    char next = raw.charAt(index);
                    index++;
                    if (next == '}') {
                        return new Json(raw, start, index, map);
                    }
                    if (next != ',') {
                        throw new IllegalArgumentException("json");
                    }
                }
                throw new IllegalArgumentException("json");
            }

            Json array() {
                int start = index;
                index++;
                List<Json> list = new ArrayList<Json>();
                skip();
                if (index < raw.length() && raw.charAt(index) == ']') {
                    index++;
                    return new Json(raw, start, index, list);
                }
                while (index < raw.length()) {
                    list.add(value());
                    skip();
                    if (index >= raw.length()) {
                        throw new IllegalArgumentException("json");
                    }
                    char next = raw.charAt(index);
                    index++;
                    if (next == ']') {
                        return new Json(raw, start, index, list);
                    }
                    if (next != ',') {
                        throw new IllegalArgumentException("json");
                    }
                }
                throw new IllegalArgumentException("json");
            }

            Json string() {
                int start = index;
                index++;
                StringBuilder out = new StringBuilder();
                while (index < raw.length()) {
                    char c = raw.charAt(index);
                    if (c == '"') {
                        index++;
                        return new Json(raw, start, index, out.toString());
                    }
                    if (c == '\\' && index + 1 < raw.length()) {
                        char next = raw.charAt(index + 1);
                        if (next == 'u' && index + 5 < raw.length()) {
                            int code = 0;
                            boolean ok = true;
                            for (int k = 0; k < 4; k++) {
                                int digit = Character.digit(raw.charAt(index + 2 + k), 16);
                                if (digit < 0) {
                                    ok = false;
                                    break;
                                }
                                code = (code << 4) + digit;
                            }
                            if (ok) {
                                out.append((char) code);
                                index += 6;
                                continue;
                            }
                        }
                        out.append(next == 'n' || next == 't' || next == 'r' ? ' ' : next);
                        index += 2;
                        continue;
                    }
                    out.append(c);
                    index++;
                }
                throw new IllegalArgumentException("json");
            }

            Json bool() {
                int start = index;
                if (raw.startsWith("true", index)) {
                    index += 4;
                    return new Json(raw, start, index, Boolean.TRUE);
                }
                if (raw.startsWith("false", index)) {
                    index += 5;
                    return new Json(raw, start, index, Boolean.FALSE);
                }
                throw new IllegalArgumentException("json");
            }

            Json nul() {
                int start = index;
                if (!raw.startsWith("null", index)) {
                    throw new IllegalArgumentException("json");
                }
                index += 4;
                return new Json(raw, start, index, NONE);
            }

            Json number() {
                int start = index;
                if (raw.charAt(index) == '-') {
                    index++;
                }
                while (index < raw.length()) {
                    char c = raw.charAt(index);
                    if ((c >= '0' && c <= '9') || c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-') {
                        index++;
                        continue;
                    }
                    break;
                }
                if (index == start || (index == start + 1 && raw.charAt(start) == '-')) {
                    throw new IllegalArgumentException("json");
                }
                return new Json(raw, start, index, raw.substring(start, index));
            }

            void skip() {
                while (index < raw.length()) {
                    char c = raw.charAt(index);
                    if (c != ' ' && c != '\n' && c != '\r' && c != '\t') {
                        return;
                    }
                    index++;
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Json> object(Json json) {
        if (json == null || !(json.value instanceof Map)) {
            return null;
        }
        return (Map<String, Json>) json.value;
    }

    @SuppressWarnings("unchecked")
    private static List<Json> array(Json json) {
        if (json == null || !(json.value instanceof List)) {
            return null;
        }
        return (List<Json>) json.value;
    }

    private static String text(Json json) {
        if (json == null || json.value == null || json.value == Json.NONE || json.value instanceof Boolean) {
            return "";
        }
        if (json.value instanceof String) {
            return (String) json.value;
        }
        return "";
    }

    private static boolean flag(Json json) {
        return json != null && Boolean.TRUE.equals(json.value);
    }

    private static String pinia(String html) {
        if (html == null || html.length() == 0) {
            return "";
        }
        String mark = "window.__PINIA__=";
        int at = html.indexOf(mark);
        if (at < 0) {
            return "";
        }
        int end = html.indexOf("</script>", at);
        if (end < 0) {
            return "";
        }
        return html.substring(at + mark.length(), end).replace(":undefined", ":null");
    }

    private static String qqType(Map<String, Json> params) {
        if (params == null) {
            return "";
        }
        String[] keys = {"ZT_leaf_orig_type", "ZT_leaf_type", "mod_type"};
        for (int i = 0; i < keys.length; i++) {
            String value = text(params.get(keys[i]));
            if (value.length() > 0) {
                return value;
            }
        }
        return "";
    }

    private static void addQqItems(List<Hit> hits, List<Json> items, boolean banner, String pageUrl, boolean api) {
        if (items == null) {
            return;
        }
        for (int i = 0; i < items.size(); i++) {
            Map<String, Json> item = object(items.get(i));
            if (item == null) {
                continue;
            }
            Map<String, Json> fields = api ? object(item.get("item_params")) : item;
            if (fields == null) {
                continue;
            }
            String title = text(fields.get("title"));
            String pic = text(fields.get(api ? "image_url" : "pic"));
            if (pic.length() == 0) {
                pic = text(fields.get("pic"));
            }
            String cid = text(fields.get("cid"));
            if (cid.length() < 6) {
                cid = text(item.get(api ? "item_id" : "itemId"));
            }
            String vid = text(fields.get("vid"));
            Hit hit = qqHit(title, pic, cid, vid, banner, pageUrl);
            if (hit != null && !sameCard(hits, hit)) {
                hits.add(hit);
            }
        }
    }

    private static Hit qqHit(String title, String pic, String cid, String vid, boolean banner, String pageUrl) {
        if (!scriptTitle(title)) {
            return null;
        }
        String picture = absolute(pageUrl == null || pageUrl.length() == 0 ? "https://m.v.qq.com/" : pageUrl, pic);
        if (!qqPicture(picture)) {
            return null;
        }
        String link = qqLink(cid, vid);
        if (link.length() == 0) {
            return null;
        }
        int width = 0;
        int height = 0;
        String lower = picture.toLowerCase(Locale.US);
        if (lower.contains("vcover_vt")) {
            width = 3;
            height = 4;
        } else if (lower.contains("1080x") || lower.contains("540x") || lower.contains("vcover_hz")
                || lower.contains("x607") || lower.contains("x304")) {
            width = 16;
            height = 9;
        }
        return new Hit(title.trim(), picture, link, "", "", width, height, banner);
    }

    private static boolean qqPicture(String picture) {
        if (picture == null || picture.length() == 0 || picture.contains("common_pic")) {
            return false;
        }
        String lower = picture.toLowerCase(Locale.US);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return false;
        }
        return lower.contains("qpic.cn") || lower.contains("gtimg.cn") || imageUrl(picture);
    }

    private static String qqLink(String cid, String vid) {
        if (cid != null && cid.length() >= 6 && cid.length() <= 32) {
            return "https://m.v.qq.com/x/cover/" + cid + ".html";
        }
        if (vid != null && vid.length() >= 6 && vid.length() <= 32) {
            return "https://m.v.qq.com/x/m/play?vid=" + vid;
        }
        return "";
    }

    /** 下一页或 rel=next 返回 page，加载更多返回 more，都没有则是空字符串。 */
    static String loadMode(String html, String pageUrl) {
        String[] found = continuation(parse(html), pageUrl);
        if (found[0].length() > 0) {
            return PAGE;
        }
        if (found[1].length() > 0) {
            return MORE;
        }
        return "";
    }

    static String pageUrl(String html, String pageUrl) {
        return continuation(parse(html), pageUrl)[0];
    }

    static String moreUrl(String html, String pageUrl) {
        return continuation(parse(html), pageUrl)[1];
    }

    static Hit[] read(String html, String pageUrl, String signature) {
        if (signature == null || signature.length() == 0) {
            return new Hit[0];
        }
        Node root = parse(html);
        List<Cand> found = new ArrayList<Cand>();
        collect(root, pageUrl == null ? "" : pageUrl, found);
        String[] paths = signature.split("\n");
        List<Hit> all = new ArrayList<Hit>();
        for (int p = 0; p < paths.length; p++) {
            if (paths[p].length() == 0) {
                continue;
            }
            List<Cand> chosen = new ArrayList<Cand>();
            for (int i = 0; i < found.size(); i++) {
                if (paths[p].equals(found.get(i).path)) {
                    chosen.add(found.get(i));
                }
            }
            appendHits(all, hits(chosen));
        }
        return all.toArray(new Hit[all.size()]);
    }

    /** 脚本里比首屏多出一屏时，说明还能往下加载。 */
    static boolean hasAnotherScreen(String html, String pageUrl) {
        return scriptFeed(html, pageUrl, 1).length > scriptFeed(html, pageUrl, 0).length;
    }

    /**
     * 从点击地址里取出播放 ID。认 B 站 BV、分集号、查询参数、腾讯封面编号，以及路径里的数字编号。
     * 认不出来就返回空字符串，地址本身仍会另存。
     */
    static String playId(String url) {
        if (url == null || url.length() == 0) {
            return "";
        }
        String bv = prefixed(url, "BV", 10);
        if (bv.length() > 0) {
            return bv;
        }
        String episode = episodeId(url);
        if (episode.length() > 0) {
            return episode;
        }
        String query = queryId(url);
        if (query.length() > 0) {
            return query;
        }
        String subject = pathId(url, "/subject/");
        if (subject.length() > 0) {
            return subject;
        }
        String marked = pathId(url, "/id/");
        if (marked.length() > 0) {
            return marked;
        }
        String cover = coverId(url);
        if (cover.length() > 0) {
            return cover;
        }
        String tagged = taggedId(url);
        if (tagged.length() > 0) {
            return tagged;
        }
        String html = htmlId(url);
        if (html.length() > 0) {
            return html;
        }
        return trailingId(url);
    }

    private static String prefixed(String url, String prefix, int length) {
        int at = 0;
        while (at < url.length()) {
            int found = url.indexOf(prefix, at);
            if (found < 0) {
                return "";
            }
            int end = found + prefix.length();
            int digits = 0;
            while (end < url.length() && idChar(url.charAt(end)) && digits < length) {
                digits++;
                end++;
            }
            if (digits >= length) {
                return url.substring(found, end);
            }
            at = found + prefix.length();
        }
        return "";
    }

    private static String episodeId(String url) {
        String lower = url.toLowerCase(Locale.US);
        String[] marks = {"/ep", "/ss", "/av", "ep", "ss"};
        for (int i = 0; i < marks.length; i++) {
            int at = lower.indexOf(marks[i]);
            if (at < 0) {
                continue;
            }
            int start = at + marks[i].length();
            String digits = digitsAt(url, start);
            if (digits.length() > 0) {
                return url.substring(at, start).replace("/", "") + digits;
            }
        }
        return "";
    }

    private static String queryId(String url) {
        int question = url.indexOf('?');
        if (question < 0) {
            return "";
        }
        String[] keys = {"vod_id", "vodid", "movieid", "subject_id", "cid", "vid", "aid", "id", "mid"};
        String[] parts = url.substring(question + 1).split("&");
        for (int k = 0; k < keys.length; k++) {
            for (int i = 0; i < parts.length; i++) {
                int eq = parts[i].indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                if (!parts[i].substring(0, eq).equalsIgnoreCase(keys[k])) {
                    continue;
                }
                String value = parts[i].substring(eq + 1).trim();
                int cut = value.indexOf('#');
                if (cut >= 0) {
                    value = value.substring(0, cut);
                }
                if (value.length() > 0 && value.length() <= 32) {
                    return value;
                }
            }
        }
        return "";
    }

    private static String coverId(String url) {
        String lower = url.toLowerCase(Locale.US);
        int at = lower.indexOf("/cover/");
        if (at < 0) {
            return "";
        }
        int start = at + "/cover/".length();
        int end = start;
        while (end < url.length() && idChar(url.charAt(end))) {
            end++;
        }
        if (end - start < 6 || end - start > 32) {
            return "";
        }
        if (end < url.length()) {
            char next = url.charAt(end);
            if (next != '.' && next != '/' && next != '?' && next != '#') {
                return "";
            }
        }
        return url.substring(start, end);
    }

    private static String pathId(String url, String mark) {
        String lower = url.toLowerCase(Locale.US);
        int at = lower.indexOf(mark);
        if (at < 0) {
            return "";
        }
        return digitsAt(url, at + mark.length());
    }

    /** 地址里 id_ 后面的那一段，优酷这类页面用它当节目编号。 */
    private static String taggedId(String url) {
        String lower = url.toLowerCase(Locale.US);
        int at = 0;
        while (at < lower.length()) {
            int found = lower.indexOf("id_", at);
            if (found < 0) {
                return "";
            }
            int start = found + 3;
            int end = start;
            while (end < url.length() && idChar(url.charAt(end))) {
                end++;
            }
            if (end - start >= 8 && end - start <= 32) {
                return url.substring(start, end);
            }
            at = found + 3;
        }
        return "";
    }

    private static String htmlId(String url) {
        String lower = url.toLowerCase(Locale.US);
        int at = lower.indexOf(".html");
        if (at < 0) {
            return "";
        }
        int start = at;
        while (start > 0 && Character.isDigit(url.charAt(start - 1))) {
            start--;
        }
        if (at - start < 2) {
            return "";
        }
        if (start > 0 && idChar(url.charAt(start - 1))) {
            return "";
        }
        return url.substring(start, at);
    }

    private static String trailingId(String url) {
        int end = url.length();
        int hash = url.indexOf('#');
        if (hash >= 0) {
            end = hash;
        }
        int query = url.indexOf('?');
        if (query >= 0 && query < end) {
            end = query;
        }
        if (end > 0 && url.charAt(end - 1) == '/') {
            end--;
        }
        int start = end;
        while (start > 0 && Character.isDigit(url.charAt(start - 1))) {
            start--;
        }
        if (end - start < 2) {
            return "";
        }
        if (start > 0 && url.charAt(start - 1) != '/') {
            return "";
        }
        return url.substring(start, end);
    }

    private static String digitsAt(String url, int start) {
        int end = start;
        while (end < url.length() && Character.isDigit(url.charAt(end))) {
            end++;
        }
        if (end == start) {
            return "";
        }
        return url.substring(start, end);
    }

    private static boolean idChar(char c) {
        return (c >= '0' && c <= '9') || (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
    }

    static String nextUrl(String html, String pageUrl) {
        return nextUrl(parse(html), pageUrl);
    }

    private static int score(List<Cand> group, String path) {
        if (icons(group)) {
            return 0;
        }
        List<String> titles = new ArrayList<String>();
        int withLink = 0;
        for (int i = 0; i < group.size(); i++) {
            Cand cand = group.get(i);
            if (!titles.contains(cand.title)) {
                titles.add(cand.title);
            }
            if (cand.link.length() > 0) {
                withLink++;
            }
        }
        int least = "banner".equals(path) ? 1 : 2;
        if (titles.size() < least) {
            return 0;
        }
        return titles.size() * 1000 + withLink * 10 - path.length();
    }

    private static boolean icons(List<Cand> group) {
        int measured = 0;
        int tiny = 0;
        for (int i = 0; i < group.size(); i++) {
            Cand cand = group.get(i);
            if (cand.width <= 0 || cand.height <= 0) {
                continue;
            }
            measured++;
            if (cand.width <= 48 && cand.height <= 48) {
                tiny++;
            }
        }
        return measured >= 2 && tiny == measured;
    }

    private static Hit[] hits(List<Cand> group) {
        List<Hit> hits = new ArrayList<Hit>();
        List<String> seen = new ArrayList<String>();
        for (int i = 0; i < group.size(); i++) {
            Cand cand = group.get(i);
            if (seen.contains(cand.title)) {
                continue;
            }
            seen.add(cand.title);
            hits.add(new Hit(cand.title, cand.picture, cand.link, year(cand.text), scoreOf(cand.text),
                    cand.width, cand.height, "banner".equals(cand.path)));
        }
        return hits.toArray(new Hit[hits.size()]);
    }

    private static void appendHits(List<Hit> into, Hit[] more) {
        if (more == null) {
            return;
        }
        for (int i = 0; i < more.length; i++) {
            Hit hit = more[i];
            if (seenHit(into, hit)) {
                continue;
            }
            into.add(hit);
        }
    }

    private static Hit[] merge(Hit[] first, Hit[] second) {
        List<Hit> into = new ArrayList<Hit>();
        appendHits(into, first);
        appendHits(into, second);
        return into.toArray(new Hit[into.size()]);
    }

    private static boolean sameCard(List<Hit> into, Hit hit) {
        for (int i = 0; i < into.size(); i++) {
            Hit have = into.get(i);
            if (hit.title.equals(have.title) && hit.link.equals(have.link)) {
                return true;
            }
        }
        return false;
    }

    private static boolean seenHit(List<Hit> into, Hit hit) {
        String key = hit.link.length() > 0 ? hit.link : hit.title;
        for (int i = 0; i < into.size(); i++) {
            Hit have = into.get(i);
            String other = have.link.length() > 0 ? have.link : have.title;
            if (key.equals(other) || hit.title.equals(have.title)) {
                return true;
            }
        }
        return false;
    }

    private static Hit[] bannersOf(Hit[] hits) {
        List<Hit> banners = new ArrayList<Hit>();
        if (hits == null) {
            return new Hit[0];
        }
        for (int i = 0; i < hits.length; i++) {
            if (hits[i].banner) {
                banners.add(hits[i]);
            }
        }
        return banners.toArray(new Hit[banners.size()]);
    }

    private static int plainCount(Hit[] hits) {
        int count = 0;
        if (hits == null) {
            return 0;
        }
        for (int i = 0; i < hits.length; i++) {
            if (!hits[i].banner) {
                count++;
            }
        }
        return count;
    }

    private static void collect(Node node, String pageUrl, List<Cand> out) {
        if (node.tag.equals("document") || node.tag.equals("html") || node.tag.equals("body") || node.tag.equals("head")) {
            for (int i = 0; i < node.children.size(); i++) {
                collect(node.children.get(i), pageUrl, out);
            }
            return;
        }
        int mark = out.size();
        for (int i = 0; i < node.children.size(); i++) {
            collect(node.children.get(i), pageUrl, out);
        }
        ImageRef picture = picture(node, pageUrl);
        String title = title(node);
        boolean self = picture != null && title.length() > 0;
        int added = out.size() - mark;
        if (bannerSlide(node) && self) {
            while (out.size() > mark) {
                out.remove(out.size() - 1);
            }
            out.add(new Cand("banner", title, picture.url, link(node, pageUrl), text(node), picture.width, picture.height));
            return;
        }
        if (added >= 2) {
            return;
        }
        if (!self) {
            return;
        }
        if (added == 1) {
            out.remove(out.size() - 1);
        }
        out.add(new Cand(node.path, title, picture.url, link(node, pageUrl), text(node), picture.width, picture.height));
    }

    private static String title(Node node) {
        String alt = best(alts(node), false);
        List<String> texts = textsOf(node, true);
        if (texts.size() == 0) {
            texts = textsOf(node, false);
        }
        if (alt.length() > 0) {
            for (int i = 0; i < texts.size(); i++) {
                if (alt.equals(texts.get(i).trim())) {
                    return alt;
                }
            }
        }
        String anchor = best(texts, false);
        if (anchor.length() > 0) {
            return anchor;
        }
        if (alt.length() > 0) {
            return alt;
        }
        String named = best(named(node), false);
        if (named.length() > 0) {
            return named;
        }
        return best(textsOf(node, false), true);
    }

    private static String best(List<String> values, boolean allowLoose) {
        String chosen = "";
        int rank = -1;
        for (int i = 0; i < values.size(); i++) {
            String value = values.get(i);
            if (!goodTitle(value)) {
                continue;
            }
            if (!allowLoose && noise(value)) {
                continue;
            }
            int score = rank(value);
            if (score > rank) {
                rank = score;
                chosen = value;
            }
        }
        return chosen;
    }

    private static int rank(String value) {
        int cjk = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c >= 0x4e00 && c <= 0x9fff) {
                cjk++;
            }
        }
        return cjk * 10 + Math.min(value.length(), 24);
    }

    private static boolean goodTitle(String value) {
        if (value == null) {
            return false;
        }
        String text = value.trim();
        if (text.length() < 2 || text.length() > 40) {
            return false;
        }
        if (text.matches("\\d{4}") || text.matches("\\d\\.\\d")) {
            return false;
        }
        if (noise(text)) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= 0x4e00 && c <= 0x9fff)) {
                return true;
            }
        }
        return false;
    }

    private static boolean noise(String text) {
        return "更多".equals(text) || "播放".equals(text) || "详情".equals(text) || "首页".equals(text)
                || "登录".equals(text) || "注册".equals(text) || "下一页".equals(text) || "上一页".equals(text)
                || "下页".equals(text) || "分享".equals(text) || "评论".equals(text) || "收藏".equals(text)
                || "next".equals(text.toLowerCase(Locale.US));
    }

    private static List<String> textsOf(Node node, boolean anchorsOnly) {
        List<String> values = new ArrayList<String>();
        textsOf(node, anchorsOnly, values);
        return values;
    }

    private static void textsOf(Node node, boolean anchorsOnly, List<String> values) {
        if (!anchorsOnly && node.own.length() > 0) {
            values.add(node.own.toString());
        }
        if (anchorsOnly && node.tag.equals("a") && node.own.length() > 0) {
            values.add(node.own.toString());
        }
        for (int i = 0; i < node.children.size(); i++) {
            Node child = node.children.get(i);
            if (anchorsOnly && node.tag.equals("a")) {
                textsOf(child, false, values);
            } else {
                textsOf(child, anchorsOnly, values);
            }
        }
    }

    private static List<String> named(Node node) {
        List<String> values = new ArrayList<String>();
        named(node, values);
        return values;
    }

    private static void named(Node node, List<String> values) {
        String[] keys = {"data-title", "title", "aria-label"};
        for (int i = 0; i < keys.length; i++) {
            String value = node.attr.get(keys[i]);
            if (value != null && value.trim().length() > 0) {
                values.add(value.trim());
            }
        }
        for (int i = 0; i < node.children.size(); i++) {
            named(node.children.get(i), values);
        }
    }

    /** slide 要整词匹配。slick-slider 里含有 slide 这几个字母，但不能把它当成一张轮播。 */
    private static boolean hasWord(String blob, String word) {
        int at = 0;
        while (at < blob.length()) {
            int found = blob.indexOf(word, at);
            if (found < 0) {
                return false;
            }
            int end = found + word.length();
            boolean left = found == 0 || !letter(blob.charAt(found - 1));
            boolean right = end >= blob.length() || !letter(blob.charAt(end));
            if (left && right) {
                return true;
            }
            at = found + word.length();
        }
        return false;
    }

    private static boolean bannerSlide(Node node) {
        String className = node.attr.get("class");
        String id = node.attr.get("id");
        String blob = ((className == null ? "" : className) + " " + (id == null ? "" : id)).toLowerCase(Locale.US);
        return hasWord(blob, "slide") || blob.contains("lunbo")
                || (hasWord(blob, "banner") && hasWord(blob, "item"))
                || (hasWord(blob, "carousel") && hasWord(blob, "item"))
                || (hasWord(blob, "swiper") && hasWord(blob, "item"));
    }

    private static List<String> alts(Node node) {
        List<String> values = new ArrayList<String>();
        alts(node, values);
        return values;
    }

    private static void alts(Node node, List<String> values) {
        String alt = node.attr.get("alt");
        if (alt != null && alt.trim().length() > 0) {
            values.add(alt.trim());
        }
        for (int i = 0; i < node.children.size(); i++) {
            alts(node.children.get(i), values);
        }
    }

    /** 1 是横版封面，-1 是竖版，0 是页面没标明宽高。 */
    static int shape(Hit[] hits) {
        int wide = 0;
        int tall = 0;
        int seen = 0;
        if (hits == null) {
            return 0;
        }
        for (int i = 0; i < hits.length && seen < 4; i++) {
            if (hits[i].width <= 0 || hits[i].height <= 0) {
                continue;
            }
            seen++;
            if (hits[i].width > hits[i].height) {
                wide++;
            } else {
                tall++;
            }
        }
        if (wide + tall == 0) {
            return 0;
        }
        return wide > tall ? 1 : -1;
    }

    /**
     * 有的页面首屏只画出几条，下拉要看的内容已经放在脚本里。
     * 首屏那几条会在脚本里重复出现。按这个条数，再取 pulls 屏。
     */
    static Hit[] scriptFeed(String html, String pageUrl, int pulls) {
        if (html == null || html.length() == 0) {
            return new Hit[0];
        }
        Map<String, ScriptRow> rows = new LinkedHashMap<String, ScriptRow>();
        int cursor = 0;
        while (cursor < html.length()) {
            int at = html.indexOf("\"title\":\"", cursor);
            if (at < 0) {
                break;
            }
            String title = jsonString(html, at + 9, 80);
            cursor = at + 9;
            if (!scriptTitle(title)) {
                continue;
            }
            int picAt = fieldBefore(html, at, "\"pic\":\"", 500);
            String key = "\"pic\":\"";
            if (picAt < 0) {
                picAt = fieldBefore(html, at, "\"cover\":\"", 500);
                key = "\"cover\":\"";
            }
            if (picAt < 0) {
                continue;
            }
            String picture = absolute(pageUrl, jsonString(html, picAt + key.length(), 400));
            if (!imageUrl(picture)) {
                continue;
            }
            String bvid = fieldAfter(html, at, "\"bvid\":\"", 1200);
            String id = bvid.length() > 0 ? bvid : title;
            Hit hit = new Hit(title, picture, videoLink(bvid), "", "", coverWidth(picture), coverHeight(picture));
            ScriptRow row = rows.get(id);
            if (row == null) {
                rows.put(id, new ScriptRow(hit));
            } else {
                row.count++;
            }
        }
        int unique = rows.size();
        if (unique < 2) {
            return new Hit[0];
        }
        int repeated = 0;
        for (ScriptRow row : rows.values()) {
            if (row.count >= 2) {
                repeated++;
            }
        }
        int screen = repeated >= 2 ? repeated : Math.min(10, unique);
        int keep = Math.min(unique, screen * (1 + Math.max(0, pulls)));
        Hit[] hits = new Hit[keep];
        int index = 0;
        for (ScriptRow row : rows.values()) {
            if (index >= keep) {
                break;
            }
            hits[index++] = row.hit;
        }
        return hits;
    }

    private static int fieldBefore(String html, int at, String key, int span) {
        int found = html.lastIndexOf(key, at);
        if (found < 0 || found < at - span) {
            return -1;
        }
        int other = html.lastIndexOf("\"title\":\"", at - 1);
        if (other > found) {
            return -1;
        }
        return found;
    }

    private static String fieldAfter(String html, int at, String key, int span) {
        int found = html.indexOf(key, at);
        if (found < 0 || found > at + span) {
            return "";
        }
        int other = html.indexOf("\"title\":\"", at + 9);
        if (other >= 0 && other < found) {
            return "";
        }
        return jsonString(html, found + key.length(), 40);
    }

    private static String jsonString(String raw, int start, int max) {
        StringBuilder out = new StringBuilder();
        int i = start;
        while (i < raw.length() && out.length() < max) {
            char c = raw.charAt(i);
            if (c == '"') {
                return out.toString().trim();
            }
            if (c == '\\' && i + 1 < raw.length()) {
                char next = raw.charAt(i + 1);
                if (next == 'u' && i + 5 < raw.length()) {
                    int code = 0;
                    boolean ok = true;
                    for (int k = 0; k < 4; k++) {
                        int digit = Character.digit(raw.charAt(i + 2 + k), 16);
                        if (digit < 0) {
                            ok = false;
                            break;
                        }
                        code = (code << 4) + digit;
                    }
                    if (ok) {
                        out.append((char) code);
                        i += 6;
                        continue;
                    }
                }
                out.append(next == 'n' || next == 't' ? ' ' : next);
                i += 2;
                continue;
            }
            out.append(c);
            i++;
        }
        return out.toString().trim();
    }

    private static boolean scriptTitle(String title) {
        if (title == null) {
            return false;
        }
        String text = title.trim();
        return text.length() >= 2 && text.length() <= 80 && !text.matches("\\d+(\\.\\d+)?");
    }

    private static boolean imageUrl(String url) {
        if (url == null) {
            return false;
        }
        String lower = url.toLowerCase(Locale.US);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return false;
        }
        return lower.contains(".jpg") || lower.contains(".jpeg") || lower.contains(".png")
                || lower.contains(".webp") || lower.contains("/bfs/");
    }

    private static String videoLink(String bvid) {
        if (bvid == null || bvid.length() < 4 || !bvid.startsWith("BV")) {
            return "";
        }
        return "https://m.bilibili.com/video/" + bvid;
    }

    private static int coverWidth(String picture) {
        return picture.contains("/bfs/archive/") ? 16 : 0;
    }

    private static int coverHeight(String picture) {
        return picture.contains("/bfs/archive/") ? 9 : 0;
    }

    private static ImageRef picture(Node node, String pageUrl) {
        ImageRef direct = image(node, pageUrl);
        if (direct != null) {
            return direct;
        }
        ImageRef backdrop = backdrop(node, pageUrl);
        if (backdrop != null) {
            return backdrop;
        }
        for (int i = 0; i < node.children.size(); i++) {
            ImageRef nested = picture(node.children.get(i), pageUrl);
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }

    private static ImageRef image(Node node, String pageUrl) {
        if (!node.tag.equals("img") && !node.tag.equals("source")) {
            return null;
        }
        String raw = "";
        String[] keys = {"data-src", "data-original", "data-lazy-src", "data-echo", "src"};
        for (int i = 0; i < keys.length; i++) {
            String value = node.attr.get(keys[i]);
            if (value != null && value.trim().length() > 0 && !value.trim().startsWith("data:")) {
                raw = value.trim();
                break;
            }
        }
        if (raw.length() == 0) {
            return null;
        }
        String url = absolute(pageUrl, raw);
        if (url.length() == 0) {
            return null;
        }
        return new ImageRef(url, measure(node, true), measure(node, false));
    }

    /** 轮播常用背景图或 data-background，而不是 img。 */
    private static ImageRef backdrop(Node node, String pageUrl) {
        String[] keys = {"data-background", "data-bg", "data-lazy-bg", "data-src", "data-original"};
        String raw = "";
        for (int i = 0; i < keys.length; i++) {
            String value = node.attr.get(keys[i]);
            if (value != null && value.trim().length() > 0 && !value.trim().startsWith("data:")) {
                raw = value.trim();
                break;
            }
        }
        boolean marked = raw.length() > 0;
        if (raw.length() == 0 && bannerSlide(node)) {
            raw = cssUrl(node.attr.get("style"));
        }
        if (raw.length() == 0 || (!marked && !bannerSlide(node))) {
            return null;
        }
        String url = absolute(pageUrl, raw);
        if (!imageUrl(url) && !bannerSlide(node)) {
            return null;
        }
        if (url.length() == 0) {
            return null;
        }
        return new ImageRef(url, measure(node, true), measure(node, false));
    }

    private static String cssUrl(String style) {
        if (style == null) {
            return "";
        }
        String lower = style.toLowerCase(Locale.US);
        int at = lower.indexOf("url(");
        if (at < 0) {
            return "";
        }
        int start = at + 4;
        while (start < style.length()) {
            char c = style.charAt(start);
            if (c != '"' && c != '\'' && c != ' ') {
                break;
            }
            start++;
        }
        int end = start;
        while (end < style.length()) {
            char c = style.charAt(end);
            if (c == ')' || c == '"' || c == '\'') {
                break;
            }
            end++;
        }
        return style.substring(start, end).trim();
    }

    private static int measure(Node node, boolean width) {
        String key = width ? "width" : "height";
        int value = pixels(node.attr.get(key));
        if (value > 0) {
            return value;
        }
        String style = node.attr.get("style");
        int[] ratio = aspect(style);
        if (ratio != null) {
            return width ? ratio[0] : ratio[1];
        }
        return stylePixels(style, key);
    }

    private static int[] aspect(String style) {
        if (style == null) {
            return null;
        }
        String lower = style.toLowerCase(Locale.US).replace(" ", "");
        int at = lower.indexOf("aspect-ratio:");
        if (at < 0) {
            return null;
        }
        int start = at + "aspect-ratio:".length();
        int slash = lower.indexOf('/', start);
        int end = lower.indexOf(';', start);
        if (end < 0) {
            end = lower.length();
        }
        if (slash < 0 || slash > end) {
            return null;
        }
        int wide = pixels(lower.substring(start, slash));
        int tall = pixels(lower.substring(slash + 1, end));
        if (wide <= 0 || tall <= 0) {
            return null;
        }
        return new int[]{wide, tall};
    }

    private static int stylePixels(String style, String key) {
        if (style == null) {
            return 0;
        }
        String lower = style.toLowerCase(Locale.US);
        int at = lower.indexOf(key + ":");
        if (at < 0) {
            return 0;
        }
        int start = at + key.length() + 1;
        int end = lower.indexOf(';', start);
        if (end < 0) {
            end = lower.length();
        }
        return pixels(lower.substring(start, end));
    }

    private static int pixels(String raw) {
        if (raw == null || raw.indexOf('%') >= 0) {
            return 0;
        }
        int value = 0;
        boolean digit = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c >= '0' && c <= '9') {
                digit = true;
                value = value * 10 + (c - '0');
            } else if (digit) {
                break;
            }
        }
        return digit ? value : 0;
    }

    private static String link(Node node, String pageUrl) {
        if (node.tag.equals("a")) {
            String href = node.attr.get("href");
            if (href != null && href.trim().length() > 0 && !href.trim().startsWith("#") && !href.trim().startsWith("javascript:")) {
                String absolute = absolute(pageUrl, href.trim());
                if (absolute.length() > 0) {
                    return absolute;
                }
            }
        }
        for (int i = 0; i < node.children.size(); i++) {
            String nested = link(node.children.get(i), pageUrl);
            if (nested.length() > 0) {
                return nested;
            }
        }
        return "";
    }

    private static String text(Node node) {
        StringBuilder all = new StringBuilder();
        text(node, all);
        return all.toString();
    }

    private static void text(Node node, StringBuilder all) {
        if (node.own.length() > 0) {
            if (all.length() > 0) {
                all.append(' ');
            }
            all.append(node.own);
        }
        for (int i = 0; i < node.children.size(); i++) {
            text(node.children.get(i), all);
        }
    }

    private static String year(String text) {
        for (int i = 0; i + 4 <= text.length(); i++) {
            if (i > 0 && Character.isDigit(text.charAt(i - 1))) {
                continue;
            }
            String piece = text.substring(i, i + 4);
            if (!piece.matches("(19|20)\\d{2}")) {
                continue;
            }
            if (i + 4 < text.length() && Character.isDigit(text.charAt(i + 4))) {
                continue;
            }
            return piece;
        }
        return "";
    }

    private static String scoreOf(String text) {
        for (int i = 0; i + 3 <= text.length(); i++) {
            char a = text.charAt(i);
            char b = text.charAt(i + 1);
            char c = text.charAt(i + 2);
            if (a < '0' || a > '9' || b != '.' || c < '0' || c > '9') {
                continue;
            }
            if (i > 0 && (Character.isDigit(text.charAt(i - 1)) || text.charAt(i - 1) == '.')) {
                continue;
            }
            if (i + 3 < text.length() && Character.isDigit(text.charAt(i + 3))) {
                continue;
            }
            return text.substring(i, i + 3);
        }
        return "";
    }

    private static String nextUrl(Node root, String pageUrl) {
        String[] found = continuation(root, pageUrl);
        return found[0].length() > 0 ? found[0] : found[1];
    }

    /** [0] 是分页地址，[1] 是加载更多地址。 */
    private static String[] continuation(Node node, String pageUrl) {
        String[] found = new String[]{"", ""};
        walk(node, pageUrl, found);
        return found;
    }

    private static void walk(Node node, String pageUrl, String[] found) {
        if (found[0].length() > 0 && found[1].length() > 0) {
            return;
        }
        String rel = node.attr.get("rel");
        boolean marked = rel != null && rel.toLowerCase(Locale.US).contains("next");
        String label = text(node);
        if (found[0].length() == 0 && (marked || pageLabel(label))) {
            String url = action(node, pageUrl);
            if (url.length() > 0 && !url.equals(pageUrl)) {
                found[0] = url;
            }
        }
        if (found[1].length() == 0 && pullLabel(label)) {
            String url = action(node, pageUrl);
            if (url.length() > 0 && !url.equals(pageUrl)) {
                found[1] = url;
            }
        }
        for (int i = 0; i < node.children.size(); i++) {
            if (found[0].length() > 0 && found[1].length() > 0) {
                return;
            }
            walk(node.children.get(i), pageUrl, found);
        }
    }

    private static boolean pageLabel(String label) {
        String text = shortLabel(label);
        return "下一页".equals(text) || "下页".equals(text) || "next".equals(text);
    }

    private static boolean pullLabel(String label) {
        String text = shortLabel(label);
        if (text.length() == 0) {
            return false;
        }
        return text.contains("加载更多") || text.contains("查看更多") || text.contains("更多内容")
                || text.contains("load more") || text.contains("show more");
    }

    private static String shortLabel(String label) {
        String text = label == null ? "" : label.trim().toLowerCase(Locale.US);
        if (text.length() == 0 || text.length() > 24) {
            return "";
        }
        return text;
    }

    private static String action(Node node, String pageUrl) {
        String[] keys = {"href", "data-href", "data-url", "data-next", "data-link"};
        for (int i = 0; i < keys.length; i++) {
            String value = node.attr.get(keys[i]);
            if (value == null) {
                continue;
            }
            value = value.trim();
            if (value.length() == 0 || value.startsWith("#") || value.startsWith("javascript:")) {
                continue;
            }
            String absolute = absolute(pageUrl, value);
            if (absolute.length() > 0) {
                return absolute;
            }
        }
        return "";
    }

    /**
     * 页面没有「加载更多」链接时，仍按页码或偏移再取下一页。
     * batch 是上一页的条数，用来推 offset。
     */
    static String bump(String pageUrl, int batch) {
        if (pageUrl == null || pageUrl.length() == 0) {
            return "";
        }
        String url = pageUrl;
        int hash = url.indexOf('#');
        if (hash >= 0) {
            url = url.substring(0, hash);
        }
        String paged = raiseQuery(url, new String[]{"page", "p", "pn", "pageno", "pagenum", "pageindex"}, 1);
        if (paged.length() > 0) {
            return paged;
        }
        String pathed = raisePath(url);
        if (pathed.length() > 0) {
            return pathed;
        }
        int step = queryNumber(url, new String[]{"limit", "count", "size", "pagesize", "page_size"});
        if (step <= 0) {
            step = batch > 0 ? batch : 20;
        }
        String shifted = raiseQuery(url, new String[]{"offset", "start", "from"}, step);
        if (shifted.length() > 0) {
            return shifted;
        }
        return url + (url.indexOf('?') >= 0 ? "&" : "?") + "page=2";
    }

    private static String raiseQuery(String url, String[] keys, int delta) {
        for (int i = 0; i < keys.length; i++) {
            int value = queryNumber(url, new String[]{keys[i]});
            if (value >= 0) {
                return replaceQuery(url, keys[i], value + delta);
            }
        }
        return "";
    }

    private static int queryNumber(String url, String[] keys) {
        int question = url.indexOf('?');
        if (question < 0) {
            return -1;
        }
        String[] parts = url.substring(question + 1).split("&");
        for (int i = 0; i < parts.length; i++) {
            int eq = parts[i].indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = parts[i].substring(0, eq);
            for (int k = 0; k < keys.length; k++) {
                if (!key.equalsIgnoreCase(keys[k])) {
                    continue;
                }
                String raw = parts[i].substring(eq + 1);
                int number = 0;
                int digits = 0;
                for (int c = 0; c < raw.length(); c++) {
                    char ch = raw.charAt(c);
                    if (ch < '0' || ch > '9') {
                        break;
                    }
                    digits++;
                    number = number * 10 + (ch - '0');
                }
                return digits > 0 ? number : -1;
            }
        }
        return -1;
    }

    private static String replaceQuery(String url, String key, int value) {
        int question = url.indexOf('?');
        String path = question < 0 ? url : url.substring(0, question);
        String query = question < 0 ? "" : url.substring(question + 1);
        String[] parts = query.split("&");
        StringBuilder next = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            int eq = parts[i].indexOf('=');
            String name = eq < 0 ? parts[i] : parts[i].substring(0, eq);
            if (next.length() > 0) {
                next.append('&');
            }
            if (name.equalsIgnoreCase(key)) {
                next.append(name).append('=').append(value);
            } else {
                next.append(parts[i]);
            }
        }
        return path + "?" + next;
    }

    private static String raisePath(String url) {
        String lower = url.toLowerCase(Locale.US);
        int at = lower.indexOf("/page/");
        int width = 6;
        if (at < 0) {
            at = lower.indexOf("/p/");
            width = 3;
        }
        if (at < 0) {
            return "";
        }
        int start = at + width;
        int end = start;
        int number = 0;
        int digits = 0;
        while (end < url.length() && url.charAt(end) >= '0' && url.charAt(end) <= '9') {
            digits++;
            number = number * 10 + (url.charAt(end) - '0');
            end++;
        }
        if (digits == 0) {
            return "";
        }
        return url.substring(0, start) + (number + 1) + url.substring(end);
    }

    static String absolute(String pageUrl, String ref) {
        if (ref == null) {
            return "";
        }
        String value = ref.trim();
        if (value.length() == 0 || value.startsWith("data:") || value.startsWith("javascript:")) {
            return "";
        }
        if (value.startsWith("//")) {
            return "https:" + value;
        }
        if (value.startsWith("http://") || value.startsWith("https://")) {
            return value;
        }
        if (pageUrl == null || pageUrl.length() == 0) {
            return "";
        }
        try {
            return new URL(new URL(pageUrl), value).toString();
        } catch (Exception error) {
            return "";
        }
    }

    /** 属性引号里的 > 不能当成标签结束，否则轮播这种长属性会把后面的海报切丢。 */
    private static int tagEnd(String html, int open) {
        boolean quoted = false;
        char quote = 0;
        for (int i = open + 1; i < html.length(); i++) {
            char c = html.charAt(i);
            if (quoted) {
                if (c == quote) {
                    quoted = false;
                }
                continue;
            }
            if (c == '"' || c == '\'') {
                quoted = true;
                quote = c;
                continue;
            }
            if (c == '>') {
                return i;
            }
        }
        return -1;
    }

    private static Node parse(String html) {
        Node root = new Node("document", "");
        if (html == null || html.length() == 0) {
            return root;
        }
        List<Node> stack = new ArrayList<Node>();
        stack.add(root);
        int index = 0;
        int nodes = 1;
        while (index < html.length() && nodes < 8000) {
            int open = html.indexOf('<', index);
            if (open < 0) {
                appendText(stack.get(stack.size() - 1), html.substring(index));
                break;
            }
            if (open > index) {
                appendText(stack.get(stack.size() - 1), html.substring(index, open));
            }
            if (html.startsWith("<!--", open)) {
                int end = html.indexOf("-->", open + 4);
                index = end < 0 ? html.length() : end + 3;
                continue;
            }
            if (html.startsWith("<!", open) || html.startsWith("<?", open)) {
                int end = html.indexOf('>', open);
                index = end < 0 ? html.length() : end + 1;
                continue;
            }
            int close = tagEnd(html, open);
            if (close < 0) {
                break;
            }
            String raw = html.substring(open + 1, close).trim();
            index = close + 1;
            if (raw.length() == 0) {
                continue;
            }
            boolean ending = raw.charAt(0) == '/';
            if (ending) {
                raw = raw.substring(1).trim();
            }
            boolean self = raw.endsWith("/");
            if (self) {
                raw = raw.substring(0, raw.length() - 1).trim();
            }
            int space = 0;
            while (space < raw.length() && !isSpace(raw.charAt(space))) {
                space++;
            }
            String tag = raw.substring(0, space).toLowerCase(Locale.US);
            if (tag.length() == 0 || !letter(tag.charAt(0))) {
                continue;
            }
            if (ending) {
                for (int i = stack.size() - 1; i >= 1; i--) {
                    Node top = stack.remove(stack.size() - 1);
                    if (top.tag.equals(tag)) {
                        break;
                    }
                }
                continue;
            }
            Node parent = stack.get(stack.size() - 1);
            Node node = new Node(tag, path(parent, tag));
            attributes(space < raw.length() ? raw.substring(space) : "", node.attr);
            parent.children.add(node);
            nodes++;
            if (self || voidTag(tag)) {
                continue;
            }
            if (tag.equals("script") || tag.equals("style") || tag.equals("noscript")) {
                String marker = "</" + tag;
                int at = indexOfIgnoreCase(html, marker, index);
                index = at < 0 ? html.length() : Math.max(index, html.indexOf('>', at) + 1);
                continue;
            }
            stack.add(node);
        }
        return root;
    }

    private static String path(Node parent, String tag) {
        if (parent.tag.equals("document") || parent.tag.equals("html") || parent.tag.equals("body") || parent.tag.equals("head")) {
            return tag;
        }
        return parent.path + "/" + tag;
    }

    private static void appendText(Node node, String raw) {
        String text = collapse(decode(raw));
        if (text.length() == 0) {
            return;
        }
        if (node.own.length() > 0) {
            node.own.append(' ');
        }
        node.own.append(text);
    }

    private static String collapse(String raw) {
        StringBuilder out = new StringBuilder();
        boolean space = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t' || c == '\u00a0') {
                space = out.length() > 0;
                continue;
            }
            if (space) {
                out.append(' ');
                space = false;
            }
            out.append(c);
        }
        return out.toString().trim();
    }

    static String decode(String raw) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c != '&') {
                out.append(c);
                continue;
            }
            int semi = raw.indexOf(';', i + 1);
            if (semi < 0 || semi > i + 8) {
                out.append(c);
                continue;
            }
            String entity = raw.substring(i + 1, semi);
            if ("amp".equals(entity)) {
                out.append('&');
            } else if ("lt".equals(entity)) {
                out.append('<');
            } else if ("gt".equals(entity)) {
                out.append('>');
            } else if ("quot".equals(entity)) {
                out.append('"');
            } else if ("apos".equals(entity)) {
                out.append('\'');
            } else if ("nbsp".equals(entity)) {
                out.append(' ');
            } else if (entity.startsWith("#x") || entity.startsWith("#X")) {
                out.append(character(entity.substring(2), 16));
            } else if (entity.startsWith("#")) {
                out.append(character(entity.substring(1), 10));
            } else {
                out.append(c);
                continue;
            }
            i = semi;
        }
        return out.toString();
    }

    private static char character(String digits, int radix) {
        try {
            int value = Integer.parseInt(digits, radix);
            if (value <= 0 || value > 0xffff) {
                return ' ';
            }
            return (char) value;
        } catch (NumberFormatException error) {
            return ' ';
        }
    }

    private static void attributes(String raw, Map<String, String> into) {
        int i = 0;
        while (i < raw.length()) {
            while (i < raw.length() && isSpace(raw.charAt(i))) {
                i++;
            }
            if (i >= raw.length() || raw.charAt(i) == '/') {
                break;
            }
            int start = i;
            while (i < raw.length() && raw.charAt(i) != '=' && !isSpace(raw.charAt(i)) && raw.charAt(i) != '/') {
                i++;
            }
            String key = raw.substring(start, i).toLowerCase(Locale.US);
            while (i < raw.length() && isSpace(raw.charAt(i))) {
                i++;
            }
            if (i >= raw.length() || raw.charAt(i) != '=') {
                continue;
            }
            i++;
            while (i < raw.length() && isSpace(raw.charAt(i))) {
                i++;
            }
            if (i >= raw.length()) {
                break;
            }
            char quote = raw.charAt(i);
            String value;
            if (quote == '"' || quote == '\'') {
                int end = raw.indexOf(quote, i + 1);
                if (end < 0) {
                    break;
                }
                value = raw.substring(i + 1, end);
                i = end + 1;
            } else {
                int end = i;
                while (end < raw.length() && !isSpace(raw.charAt(end)) && raw.charAt(end) != '>') {
                    end++;
                }
                value = raw.substring(i, end);
                i = end;
            }
            into.put(key, decode(value).trim());
        }
    }

    private static int indexOfIgnoreCase(String html, String marker, int from) {
        String lower = html.toLowerCase(Locale.US);
        return lower.indexOf(marker, from);
    }

    private static boolean voidTag(String tag) {
        return tag.equals("area") || tag.equals("base") || tag.equals("br") || tag.equals("col")
                || tag.equals("embed") || tag.equals("hr") || tag.equals("img") || tag.equals("input")
                || tag.equals("link") || tag.equals("meta") || tag.equals("param") || tag.equals("source")
                || tag.equals("track") || tag.equals("wbr");
    }

    private static boolean letter(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    private static boolean isSpace(char c) {
        return c == ' ' || c == '\n' || c == '\r' || c == '\t';
    }

    private static final class ScriptRow {
        final Hit hit;
        int count;

        ScriptRow(Hit hit) {
            this.hit = hit;
            this.count = 1;
        }
    }

    private static final class Cand {
        final String path;
        final String title;
        final String picture;
        final String link;
        final String text;
        final int width;
        final int height;

        Cand(String path, String title, String picture, String link, String text, int width, int height) {
            this.path = path;
            this.title = title;
            this.picture = picture;
            this.link = link;
            this.text = text;
            this.width = width;
            this.height = height;
        }
    }

    private static final class ImageRef {
        final String url;
        final int width;
        final int height;

        ImageRef(String url, int width, int height) {
            this.url = url;
            this.width = width;
            this.height = height;
        }
    }

    private static final class Node {
        final String tag;
        final String path;
        final Map<String, String> attr = new LinkedHashMap<String, String>();
        final StringBuilder own = new StringBuilder();
        final List<Node> children = new ArrayList<Node>();

        Node(String tag, String path) {
            this.tag = tag;
            this.path = path;
        }
    }
}
