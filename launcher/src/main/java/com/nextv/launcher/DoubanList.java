package com.nextv.launcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 把豆瓣订阅地址解析成影片卡片。支持「想看 / 在看 / 看过」和片单。
 * 网络读取在调用方的线程里进行。
 */
final class DoubanList {
    private static final Pattern PEOPLE = Pattern.compile(
            "douban\\.com/people/(\\d+)/(wish|do|collect)(?:/|\\?|$)", Pattern.CASE_INSENSITIVE);
    private static final Pattern CHART = Pattern.compile(
            "subject_collection/([A-Za-z0-9_]+)", Pattern.CASE_INSENSITIVE);
    private static final int PAGE = 50;
    static final int LIMIT = 120;

    private DoubanList() {
    }

    static LauncherContent.Card[] load(String url) {
        String endpoint = api(url, 0);
        if (endpoint == null) {
            return new LauncherContent.Card[0];
        }
        boolean nested = PEOPLE.matcher(url).find();
        List<LauncherContent.Card> cards = new ArrayList<LauncherContent.Card>();
        int start = 0;
        int total = PAGE;
        while (start < total && cards.size() < LIMIT) {
            String body = DoubanArt.doubanBody(api(url, start));
            Page page = page(body, nested);
            if (page.cards.length == 0) {
                break;
            }
            total = page.total;
            for (int i = 0; i < page.cards.length && cards.size() < LIMIT; i++) {
                cards.add(page.cards[i]);
            }
            start += page.cards.length;
        }
        return cards.toArray(new LauncherContent.Card[cards.size()]);
    }

    /** 某一页的接口地址。认不出的地址返回 null。 */
    static String api(String url, int start) {
        if (url == null) {
            return null;
        }
        Matcher people = PEOPLE.matcher(url);
        if (people.find()) {
            return "https://m.douban.com/rexxar/api/v2/user/" + people.group(1)
                    + "/interests?status=" + status(people.group(2))
                    + "&start=" + start + "&count=" + PAGE;
        }
        Matcher chart = CHART.matcher(url);
        if (chart.find()) {
            return "https://m.douban.com/rexxar/api/v2/subject_collection/" + liveChart(chart.group(1))
                    + "/items?start=" + start + "&count=" + PAGE;
        }
        return null;
    }

    /** 豆瓣已经停掉的榜单换成现在还有条目的同主题榜。 */
    static String liveChart(String id) {
        if ("movie_hot_gaia".equals(id) || "movie_latest".equals(id)) {
            return "movie_real_time_hotest";
        }
        if ("tv_hot".equals(id)) {
            return "tv_real_time_hotest";
        }
        return id;
    }

    static String status(String leaf) {
        if ("do".equalsIgnoreCase(leaf)) {
            return "doing";
        }
        if ("collect".equalsIgnoreCase(leaf)) {
            return "done";
        }
        return "mark";
    }

    static final class Page {
        final int total;
        final LauncherContent.Card[] cards;

        Page(int total, LauncherContent.Card[] cards) {
            this.total = total;
            this.cards = cards;
        }
    }

    /** nested 为真时每条是兴趣记录，影片在 subject 里；否则每条自己就是影片。 */
    static Page page(String body, boolean nested) {
        LauncherContent.Card[] none = new LauncherContent.Card[0];
        if (body == null || !body.startsWith("{")) {
            return new Page(0, none);
        }
        try {
            JSONObject json = new JSONObject(body);
            JSONArray rows = json.optJSONArray(nested ? "interests" : "subject_collection_items");
            if (rows == null) {
                return new Page(json.optInt("total", 0), none);
            }
            List<LauncherContent.Card> cards = new ArrayList<LauncherContent.Card>();
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null) {
                    continue;
                }
                JSONObject subject = nested ? row.optJSONObject("subject") : row;
                LauncherContent.Card card = film(subject);
                if (card != null) {
                    cards.add(card);
                }
            }
            return new Page(json.optInt("total", cards.size()), cards.toArray(new LauncherContent.Card[cards.size()]));
        } catch (Exception error) {
            return new Page(0, none);
        }
    }

    static LauncherContent.Card film(JSONObject subject) {
        if (subject == null) {
            return null;
        }
        String id = subject.optString("id", "");
        String title = subject.optString("title", "").trim();
        if (!id.matches("\\d+") || title.length() == 0) {
            return null;
        }
        String episodes = subject.optString("episodes_info", "").trim();
        int count = subject.optInt("episodes_count", 0);
        if (episodes.length() == 0 && count > 0) {
            episodes = count + " 集";
        }
        JSONObject rating = subject.optJSONObject("rating");
        String score = rating == null ? "" : FilmMatcher.formatScore(rating.optString("value", ""));
        String director = DoubanArt.joinNames(subject.optJSONArray("directors"));
        String actor = DoubanArt.joinNames(subject.optJSONArray("actors"));
        String[] credits = subtitleCredits(subject.optString("card_subtitle", ""));
        if (director.length() == 0) {
            director = credits[0];
        }
        if (actor.length() == 0) {
            actor = credits[1];
        }
        return new LauncherContent.Card(
                title, null, false, null, true, 0, picture(subject),
                "msearch:" + id,
                year(subject),
                area(subject),
                director,
                actor,
                "",
                score,
                episodes);
    }

    /** 片单条目没有导演演员数组时，从「年 / 地区 / 类型 / 导演 / 演员」里取后两段。 */
    static String[] subtitleCredits(String subtitle) {
        String[] credits = new String[]{"", ""};
        if (subtitle == null || subtitle.length() == 0) {
            return credits;
        }
        String[] parts = subtitle.split(" / ");
        if (parts.length >= 4) {
            credits[0] = parts[3].trim();
        }
        if (parts.length >= 5) {
            credits[1] = parts[4].trim().replaceAll("\\s+", "、");
        }
        return credits;
    }

    static String picture(JSONObject subject) {
        String cover = DoubanArt.largePoster(subject.optString("cover_url", ""));
        if (cover.startsWith("http")) {
            return cover;
        }
        JSONObject pic = subject.optJSONObject("pic");
        if (pic != null) {
            String large = pic.optString("large", "");
            if (large.startsWith("http")) {
                return large;
            }
            String normal = pic.optString("normal", "");
            if (normal.startsWith("http")) {
                return normal;
            }
        }
        // 部分榜单只返回 cover.url，没有 pic 字段。
        JSONObject coverObject = subject.optJSONObject("cover");
        if (coverObject == null) {
            return "";
        }
        String url = DoubanArt.largePoster(coverObject.optString("url", ""));
        return url.startsWith("http") ? url : "";
    }

    static String year(JSONObject subject) {
        String year = subject.optString("year", "").trim();
        if (year.matches("\\d{4}")) {
            return year;
        }
        String head = head(subject.optString("card_subtitle", ""), 0);
        return head.matches("\\d{4}") ? head : "";
    }

    static String area(JSONObject subject) {
        String area = head(subject.optString("card_subtitle", ""), 1);
        return area.matches("\\d{4}") ? "" : area;
    }

    private static String head(String subtitle, int index) {
        if (subtitle == null || subtitle.length() == 0) {
            return "";
        }
        String[] parts = subtitle.split(" / ");
        if (index < 0 || index >= parts.length) {
            return "";
        }
        return parts[index].trim();
    }
}
