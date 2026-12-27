package com.nextv.launcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/**
 * 全网影视的分类和筛选。栏目顺序是电视剧、电影、综艺。
 * 筛选项写成豆瓣推荐接口认的标签，列表从 frodo 的 recommend 来。
 */
final class FilmCatalog {
    static final int SERIES = 0;
    static final int MOVIE = 1;
    static final int VARIETY = 2;
    private static final String API = "https://frodo.douban.com/api/v2";
    private static final String KEY = BuildConfig.DOUBAN_API_KEY;
    private static final int PAGE = 20;

    static final class Choice {
        final String name;
        final String value;

        Choice(String name, String value) {
            this.name = name;
            this.value = value;
        }
    }

    static final class Row {
        final String name;
        final Choice[] choices;
        /** 为真时选中值写入 sort，不写进 tags。 */
        final boolean sort;

        Row(String name, Choice[] choices, boolean sort) {
            this.name = name;
            this.choices = choices;
            this.sort = sort;
        }
    }

    static final class Page {
        final int total;
        final LauncherContent.Card[] cards;

        Page(int total, LauncherContent.Card[] cards) {
            this.total = total;
            this.cards = cards;
        }
    }

    private static final String[] KINDS = {"电视剧", "电影", "综艺"};
    private static final String[] MOVIE_TYPES = {
            "喜剧", "爱情", "动作", "科幻", "动画", "悬疑", "犯罪", "惊悚", "冒险", "音乐",
            "历史", "奇幻", "恐怖", "战争", "传记", "歌舞", "武侠", "灾难", "西部", "纪录片", "短片"
    };
    private static final String[] SERIES_FORMS = {
            "喜剧", "爱情", "悬疑", "动画", "武侠", "古装", "家庭", "犯罪", "科幻", "恐怖",
            "历史", "战争", "动作", "冒险", "传记", "剧情", "奇幻", "惊悚", "灾难", "歌舞", "音乐"
    };
    private static final String[] VARIETY_FORMS = {"真人秀", "脱口秀", "音乐", "歌舞"};
    private static final String[] MOVIE_AREAS = {
            "华语", "欧美", "韩国", "日本", "中国大陆", "美国", "中国香港", "中国台湾",
            "英国", "法国", "德国", "意大利", "西班牙", "印度", "泰国", "俄罗斯",
            "加拿大", "澳大利亚", "爱尔兰", "瑞典", "巴西", "丹麦"
    };
    private static final String[] TV_AREAS = {
            "华语", "欧美", "国外", "韩国", "日本", "中国大陆", "中国香港", "美国",
            "英国", "泰国", "中国台湾", "意大利", "法国", "德国", "西班牙", "俄罗斯",
            "瑞典", "巴西", "丹麦", "印度", "加拿大", "爱尔兰", "澳大利亚"
    };
    private static final String[] YEARS = {
            "2026", "2025", "2024", "2023", "2022", "2021", "2020", "2019",
            "2010年代", "2000年代", "90年代", "80年代", "70年代", "60年代", "更早"
    };

    private FilmCatalog() {
    }

    static String kindName(int kind) {
        return KINDS[clampKind(kind)];
    }

    static int kindCount() {
        return KINDS.length;
    }

    static Row[] rows(int kind) {
        kind = clampKind(kind);
        if (kind == MOVIE) {
            return new Row[] {
                    new Row("类型", words("全部类型", MOVIE_TYPES), false),
                    new Row("地区", words("全部地区", MOVIE_AREAS), false),
                    new Row("排序", sorts("首映时间"), true),
                    new Row("年代", words("全部年代", YEARS), false)
            };
        }
        if (kind == VARIETY) {
            return new Row[] {
                    new Row("形式", words("不限", VARIETY_FORMS), false),
                    new Row("地区", words("全部地区", TV_AREAS), false),
                    new Row("排序", sorts("首播时间"), true),
                    new Row("年代", words("全部年代", YEARS), false)
            };
        }
        return new Row[] {
                new Row("形式", words("不限", SERIES_FORMS), false),
                new Row("地区", words("全部地区", TV_AREAS), false),
                new Row("排序", sorts("首播时间"), true),
                new Row("年代", words("全部年代", YEARS), false)
        };
    }

    /** 当前分类和每一行的选中项。选中项越界时按第一项。 */
    static String url(int kind, int[] picks, int start) {
        kind = clampKind(kind);
        Row[] rows = rows(kind);
        StringBuilder tags = new StringBuilder();
        if (kind == SERIES) {
            addTag(tags, "电视剧");
        } else if (kind == MOVIE) {
            addTag(tags, "电影");
        } else if (kind == VARIETY) {
            addTag(tags, "综艺");
        }
        String sort = "T";
        for (int i = 0; i < rows.length; i++) {
            int pick = pickAt(picks, i, rows[i].choices.length);
            String value = rows[i].choices[pick].value;
            if (rows[i].sort) {
                if (value.length() > 0) {
                    sort = value;
                }
            } else {
                addTag(tags, value);
            }
        }
        String path = kind == MOVIE ? "movie/recommend" : "tv/recommend";
        return API + "/" + path + "?apikey=" + KEY
                + "&sort=" + sort
                + "&tags=" + encode(tags.toString())
                + "&start=" + Math.max(0, start)
                + "&count=" + PAGE;
    }

    static Page page(String body) {
        LauncherContent.Card[] none = new LauncherContent.Card[0];
        if (body == null || !body.startsWith("{")) {
            return new Page(0, none);
        }
        try {
            JSONObject json = new JSONObject(body);
            JSONArray rows = json.optJSONArray("items");
            if (rows == null) {
                rows = json.optJSONArray("subjects");
            }
            if (rows == null) {
                return new Page(json.optInt("total", 0), none);
            }
            List<LauncherContent.Card> cards = new ArrayList<LauncherContent.Card>();
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null || skip(row)) {
                    continue;
                }
                JSONObject subject = row.optJSONObject("subject");
                LauncherContent.Card card = DoubanList.film(subject == null ? row : subject);
                if (card != null) {
                    cards.add(card);
                }
            }
            int total = json.optInt("total", cards.size());
            return new Page(total, cards.toArray(new LauncherContent.Card[cards.size()]));
        } catch (Exception error) {
            return new Page(0, none);
        }
    }

    private static boolean skip(JSONObject row) {
        String type = row.optString("type", "");
        return "ad".equals(type) || "chart".equals(type) || "doulist".equals(type) || "playlist".equals(type);
    }

    private static int clampKind(int kind) {
        if (kind < 0 || kind >= KINDS.length) {
            return SERIES;
        }
        return kind;
    }

    private static int pickAt(int[] picks, int index, int length) {
        if (picks == null || index >= picks.length || length <= 0) {
            return 0;
        }
        int pick = picks[index];
        if (pick < 0 || pick >= length) {
            return 0;
        }
        return pick;
    }

    private static void addTag(StringBuilder tags, String value) {
        if (value == null || value.length() == 0) {
            return;
        }
        if (tags.length() > 0) {
            tags.append(',');
        }
        tags.append(value);
    }

    private static Choice[] words(String all, String[] names) {
        Choice[] choices = new Choice[names.length + 1];
        choices[0] = new Choice(all, "");
        for (int i = 0; i < names.length; i++) {
            choices[i + 1] = new Choice(names[i], names[i]);
        }
        return choices;
    }

    private static Choice[] sorts(String timeName) {
        return new Choice[] {
                new Choice("近期热度", "T"),
                new Choice(timeName, "R"),
                new Choice("高分优先", "S")
        };
    }

    private static String encode(String text) {
        try {
            return URLEncoder.encode(text, "UTF-8");
        } catch (Exception error) {
            return "";
        }
    }
}
