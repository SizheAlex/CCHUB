package com.nextv.launcher;

import android.content.Context;
import android.graphics.BitmapFactory;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 打开订阅地址时的读取入口。豆瓣走已有规则，其他网页走确认后保存的卡片结构。
 * 第一次只读当前这一屏，并记下还能不能再往下加载。用户选了几屏，之后打开才再取那么多屏。
 */
final class PageScan {
    static final String HTML = "html";
    static final String DOUBAN = "douban";
    static final String WIDE = "wide";
    /** 初次那一页之外，再下拉这么多次。 */
    static final int PULLS = 2;
    private static final String BROWSER = "Mozilla/5.0 (Linux; Android 9; AFT) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";

    static final class Result {
        final String kind;
        final String signature;
        final String next;
        final boolean landscape;
        /** 当前这一屏之外，页面上还能再加载。 */
        final boolean more;
        final LauncherContent.Card[] cards;

        Result(String kind, String signature, String next, boolean landscape, boolean more, LauncherContent.Card[] cards) {
            this.kind = kind == null ? "" : kind;
            this.signature = signature == null ? "" : signature;
            this.next = next == null ? "" : next;
            this.landscape = landscape;
            this.more = more;
            this.cards = cards == null ? new LauncherContent.Card[0] : cards;
        }
    }

    static final class Loaded {
        final LauncherContent.Card[] cards;
        final boolean landscape;

        Loaded(LauncherContent.Card[] cards, boolean landscape) {
            this.cards = cards == null ? new LauncherContent.Card[0] : cards;
            this.landscape = landscape;
        }
    }

    private PageScan() {
    }

    /** 添加地址后的第一次识别。只读当前这一屏。 */
    static Result recognize(String url) {
        return recognize(url, 0);
    }

    /** extra 是当前这一屏之外再取的屏数。豆瓣用现成规则，其他网页从 HTML 里学习卡片结构。 */
    static Result recognize(String url, int extra) {
        if (DoubanList.api(url, 0) != null) {
            return new Result(DOUBAN, "", "", false, false, DoubanList.load(url));
        }
        Read read = collect(url, extra);
        return new Result(HTML, read.signature, read.mode, read.landscape, read.more, read.cards);
    }

    /** 下次打开订阅。按保存下来的屏数再取。已经确认过的横版封面继续用横版卡片。 */
    static Loaded open(Context context, String url) {
        SubscriptionBook.Item item = find(context, url);
        if (DoubanList.api(url, 0) != null) {
            LauncherContent.Card[] cards = DoubanList.load(url);
            FeedIndex.remember(context, url, cards);
            return new Loaded(cards, false);
        }
        int extra = 0;
        if (item != null) {
            if (item.ruleScreens >= 0) {
                extra = item.ruleScreens;
            } else if (item.ruleNext.length() > 0) {
                extra = PULLS;
            }
        }
        Read read = collect(url, extra);
        boolean landscape = item != null && item.ruleShape.length() > 0
                ? WIDE.equals(item.ruleShape) : read.landscape;
        FeedIndex.remember(context, url, read.cards);
        return new Loaded(read.cards, landscape);
    }

    private static SubscriptionBook.Item find(Context context, String url) {
        if (context == null || url == null) {
            return null;
        }
        List<SubscriptionBook.Item> items = SubscriptionBook.load(SubscriptionBook.file(context));
        for (int i = 0; i < items.size(); i++) {
            if (url.equals(items.get(i).url)) {
                return items.get(i);
            }
        }
        return null;
    }

    private static final class Read {
        final String signature;
        final String mode;
        final boolean landscape;
        final boolean more;
        final LauncherContent.Card[] cards;

        Read(String signature, String mode, boolean landscape, boolean more, LauncherContent.Card[] cards) {
            this.signature = signature == null ? "" : signature;
            this.mode = mode == null ? "" : mode;
            this.landscape = landscape;
            this.more = more;
            this.cards = cards == null ? new LauncherContent.Card[0] : cards;
        }
    }

    private static Read collect(String url, int extra) {
        int screens = extra < 0 ? 0 : Math.min(extra, 8);
        String page = web(url);
        String html = fetch(page);
        HtmlFilms.Plan plan = HtmlFilms.plan(html, page, screens);
        List<HtmlFilms.Hit> hits = new ArrayList<HtmlFilms.Hit>();
        addHits(hits, plan.hits);
        String mode = plan.mode;
        boolean more = HtmlFilms.PAGE.equals(mode) || HtmlFilms.MORE.equals(mode) || HtmlFilms.hasAnotherScreen(html, page);
        if (screens > 0 && HtmlFilms.QQ.equals(plan.signature)) {
            pullQq(html, hits, screens);
        } else if (screens > 0 && !HtmlFilms.SCRIPT.equals(plan.signature)) {
            if (HtmlFilms.MORE.equals(mode)) {
                pull(page, html, plan.signature, hits, false, screens);
            } else if (HtmlFilms.PAGE.equals(mode) || (mode.length() == 0 && hits.size() >= 2)) {
                int before = hits.size();
                pull(page, html, plan.signature, hits, true, screens);
                if (hits.size() > before) {
                    mode = HtmlFilms.PAGE;
                }
            }
        }
        HtmlFilms.Hit[] all = hits.toArray(new HtmlFilms.Hit[hits.size()]);
        return new Read(plan.signature, mode, landscape(all), more && screens == 0, cards(all));
    }

    /** 腾讯频道的下一屏不在当前页里，按页面给出的翻页参数再取。 */
    private static void pullQq(String html, List<HtmlFilms.Hit> hits, int times) {
        HtmlFilms.QqFeed first = HtmlFilms.qqFeed(html, "");
        if (first == null || !first.more || first.channelId.length() == 0 || first.pageContext.length() == 0) {
            return;
        }
        String context = first.pageContext;
        for (int pull = 0; pull < times && hits.size() < DoubanList.LIMIT; pull++) {
            HtmlFilms.QqPage page = HtmlFilms.qqPage(postQq(first.channelId, first.channelTag, context));
            if (page == null || page.hits.length == 0) {
                break;
            }
            int before = hits.size();
            addHits(hits, page.hits);
            if (hits.size() == before || !page.more || page.pageContext.length() == 0) {
                break;
            }
            context = page.pageContext;
        }
    }

    private static String postQq(String channelId, String channelTag, String pageContext) {
        HttpURLConnection connection = null;
        try {
            String endpoint = "https://pbaccess.video.qq.com/trpc.universal_backend_service.page_server_rpc.PageServer/GetPageData"
                    + "?video_appid=1200029&vversion_platform=5&vversion_name=8.5.50";
            connection = (HttpURLConnection) new URL(endpoint).openConnection();
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(8000);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("User-Agent", BROWSER);
            connection.setRequestProperty("Origin", "https://m.v.qq.com");
            connection.setRequestProperty("Referer", "https://m.v.qq.com/");
            pageContext = pageContext.trim();
            if (pageContext.length() == 0 || pageContext.charAt(0) != '{') {
                return "";
            }
            String body = "{\"page_params\":{\"req_from\":\"web_mobile\",\"page_type\":\"channel\",\"page_id\":"
                    + quoted(channelId) + ",\"lid\":\"\"},\"has_cache\":1,\"channelId\":" + quoted(channelId)
                    + ",\"channelTag\":" + quoted(channelTag) + ",\"page_context\":" + pageContext + "}";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            OutputStream output = connection.getOutputStream();
            output.write(bytes);
            output.close();
            if (connection.getResponseCode() != 200) {
                return "";
            }
            InputStream input = connection.getInputStream();
            ByteArrayOutputStream collected = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int total = 0;
            int read;
            while ((read = input.read(buffer)) >= 0 && total < 524288) {
                int take = Math.min(read, 524288 - total);
                collected.write(buffer, 0, take);
                total += take;
            }
            input.close();
            return collected.toString("UTF-8");
        } catch (Exception error) {
            return "";
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String quoted(String value) {
        StringBuilder out = new StringBuilder();
        out.append('"');
        if (value != null) {
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                if (c == '"' || c == '\\') {
                    out.append('\\');
                }
                out.append(c);
            }
        }
        out.append('"');
        return out.toString();
    }

    /** paging 为真时跟分页链接，没有链接就试页码。下拉只跟加载更多，不另造页码。 */
    private static void pull(String firstUrl, String firstHtml, String signature, List<HtmlFilms.Hit> hits,
            boolean paging, int times) {
        String page = firstUrl;
        String html = firstHtml;
        int lastCount = hits.size();
        List<String> pages = new ArrayList<String>();
        pages.add(page);
        for (int pull = 0; pull < times && hits.size() < DoubanList.LIMIT; pull++) {
            String following = paging ? HtmlFilms.pageUrl(html, page) : HtmlFilms.moreUrl(html, page);
            if (following.length() == 0 && paging) {
                following = HtmlFilms.bump(page, lastCount);
            }
            if (following.length() == 0 || pages.contains(following)) {
                break;
            }
            pages.add(following);
            html = fetch(following);
            int before = hits.size();
            addHits(hits, HtmlFilms.read(html, following, signature));
            if (hits.size() == before) {
                break;
            }
            lastCount = hits.size() - before;
            page = following;
        }
    }

    private static void addHits(List<HtmlFilms.Hit> hits, HtmlFilms.Hit[] more) {
        if (more == null) {
            return;
        }
        for (int i = 0; i < more.length && hits.size() < DoubanList.LIMIT; i++) {
            boolean seen = false;
            for (int j = 0; j < hits.size(); j++) {
                if (more[i].title.equals(hits.get(j).title) && more[i].link.equals(hits.get(j).link)) {
                    seen = true;
                    break;
                }
            }
            if (!seen) {
                hits.add(more[i]);
            }
        }
    }

    private static boolean landscape(HtmlFilms.Hit[] hits) {
        int marked = HtmlFilms.shape(hits);
        if (marked != 0) {
            return marked > 0;
        }
        int wide = 0;
        int tall = 0;
        int seen = 0;
        for (int i = 0; i < hits.length && seen < 3; i++) {
            if (hits[i].picture.length() == 0) {
                continue;
            }
            int[] size = bounds(hits[i].picture);
            if (size == null) {
                continue;
            }
            seen++;
            if (size[0] > size[1]) {
                wide++;
            } else {
                tall++;
            }
        }
        return wide > tall && wide > 0;
    }

    private static int[] bounds(String url) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(4000);
            connection.setReadTimeout(6000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", BROWSER);
            if (connection.getResponseCode() != 200) {
                return null;
            }
            InputStream input = connection.getInputStream();
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeStream(input, null, options);
            input.close();
            if (options.outWidth <= 0 || options.outHeight <= 0) {
                return null;
            }
            return new int[]{options.outWidth, options.outHeight};
        } catch (Exception error) {
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static LauncherContent.Card[] cards(HtmlFilms.Hit[] hits) {
        if (hits == null || hits.length == 0) {
            return new LauncherContent.Card[0];
        }
        List<LauncherContent.Card> cards = new ArrayList<LauncherContent.Card>();
        int limit = Math.min(hits.length, DoubanList.LIMIT);
        for (int i = 0; i < limit; i++) {
            cards.add(card(hits[i]));
        }
        return cards.toArray(new LauncherContent.Card[cards.size()]);
    }

    private static LauncherContent.Card card(HtmlFilms.Hit hit) {
        return new LauncherContent.Card(hit.title, null, false, null, true, 0, hit.picture,
                "", hit.year, "", "", "", "", FilmMatcher.formatScore(hit.score), "").withLink(hit.link);
    }

    private static String fetch(String url) {
        String web = web(url);
        return DoubanArt.request(web, BROWSER, web, false, 2097152);
    }

    /** 用户有时只发主机名，例如 m.v.qq.com。 */
    private static String web(String url) {
        if (url == null) {
            return "";
        }
        String value = url.trim();
        if (value.length() == 0 || value.contains("://")) {
            return value;
        }
        return "https://" + value;
    }
}
