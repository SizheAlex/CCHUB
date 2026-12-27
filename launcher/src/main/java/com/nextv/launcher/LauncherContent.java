package com.nextv.launcher;

import android.content.Context;
import android.graphics.drawable.Drawable;

/**
 * Launcher sections. Follow copies a Figma frame.
 * Application is replaced at runtime with the apps installed on the device.
 */
final class LauncherContent {
    static final int HISTORY = 0;
    /** 影视仓：搜索、订阅管理和订阅列表合在这一栏。旧代码里的订阅栏也是这个序号。 */
    static final int SUBSCRIPTION = 1;
    static final int FOLLOW = 2;
    static final int APPLICATIONS = 3;
    private static final String PREF = "nextv_launcher";
    private static final String SECTION = "section";
    /** 去掉收藏栏之前的栏目序号。收藏当时排在第 2 位。 */
    private static final String SECTION_ORDER = "section_order";
    private static final int ORDER_DROP_FAVORITE = 2;
    /** 影仓和订阅合并成影视仓之后的栏目序号。 */
    private static final int ORDER_MERGE_GODOWN = 3;
    /** 订阅分区里豆瓣书架的三个分类名；{@link #init(Context)} 之后才有值。 */
    private static String[] shelf;
    /** 四个分区；{@link #init(Context)} 之后才有值。 */
    private static Section[] sections;
    private static String manageSubscription;

    /** 从资源里构建菜单、分类与占位文案。必须在 LauncherActivity.onCreate 里第一时间调用，重复调用无副作用。 */
    static void init(Context context) {
        if (sections != null) {
            return;
        }
        shelf = new String[]{
                Text.of(context, R.string.shelf_douban_tv),
                Text.of(context, R.string.shelf_douban_movie),
                Text.of(context, R.string.shelf_douban_variety)
        };
        manageSubscription = Text.of(context, R.string.subscription_manage);
        sections = buildSections(context);
    }

    static String[] shelf() {
        if (shelf == null) {
            throw new IllegalStateException("LauncherContent.init(Context) must run before shelf() is read");
        }
        return shelf;
    }

    static Section[] sections() {
        if (sections == null) {
            throw new IllegalStateException("LauncherContent.init(Context) must run before sections() is read");
        }
        return sections;
    }

    /** 上次离开时停着的栏目。没有记录，或上次停在已删除的收藏时，回到历史。 */
    static int rememberedSection(Context context) {
        android.content.SharedPreferences prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        int index = prefs.getInt(SECTION, HISTORY);
        if (prefs.getInt(SECTION_ORDER, 1) < ORDER_DROP_FAVORITE) {
            if (index == 2) {
                index = HISTORY;
            } else if (index > 2) {
                index -= 1;
            }
            prefs.edit().putInt(SECTION, index).putInt(SECTION_ORDER, ORDER_DROP_FAVORITE).commit();
        }
        if (prefs.getInt(SECTION_ORDER, 1) < ORDER_MERGE_GODOWN) {
            // 合并前：0 历史、1 订阅、2 追更、3 影仓、4 应用。订阅和影仓都回到影视仓。
            if (index == 3) {
                index = SUBSCRIPTION;
            } else if (index > 3) {
                index -= 1;
            }
            prefs.edit().putInt(SECTION, index).putInt(SECTION_ORDER, ORDER_MERGE_GODOWN).commit();
        }
        if (index < 0 || index >= sections().length) {
            return HISTORY;
        }
        return index;
    }

    static void rememberSection(Context context, int index) {
        if (index < 0 || index >= sections().length) {
            return;
        }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putInt(SECTION, index).commit();
    }

    static int shelfIndex(String title) {
        String[] names = shelf();
        for (int i = 0; i < names.length; i++) {
            if (names[i].equals(title)) {
                return i;
            }
        }
        return 0;
    }

    /** 影视仓里“订阅管理”这张卡的标题，LauncherActivity 用它判断点的是不是这张卡。 */
    static String manageSubscriptionTitle() {
        if (manageSubscription == null) {
            throw new IllegalStateException("LauncherContent.init(Context) must run before manageSubscriptionTitle() is read");
        }
        return manageSubscription;
    }

    static final class Glyph {
        final int drawable;
        final int frame;
        final int x;
        final int y;
        final int w;
        final int h;

        Glyph(int drawable, int frame, int x, int y, int w, int h) {
            this.drawable = drawable;
            this.frame = frame;
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }
    }

    static final class Card {
        final String title;
        final String source;
        final boolean fresh;
        final Drawable artwork;
        final boolean wide;
        final int plateColor;
        final String picture;
        final String id;
        final String year;
        final String area;
        final String director;
        final String actor;
        final String brief;
        final String score;
        final String episodes;
        /** 已安装应用的入口，形如 {@code 包名/类名}。影片卡片为空。 */
        final String component;
        /** 用户订阅的页面地址。普通卡片为空。 */
        final String feed;
        /**
         * 收成这张封面的站点结果，JSON 数组，每项是站点 key 和 vod_id。
         * 详情页仍按片名把全部源找出来再分组；这个字段只用来认出「就是这一条」。
         */
        final String hits;
        /** 订阅页上这张卡片的点击地址。还没用来播放，先和播放 ID 一起记在本地。 */
        final String link;
        /** 历史卡片左下角的观看进度。取不到时为空，界面不画。 */
        final String progress;

        Card(String title, String source, boolean fresh) {
            this(title, source, fresh, null, false, 0);
        }

        Card(String title, String source, boolean fresh, Drawable artwork, boolean wide, int plateColor) {
            this(title, source, fresh, artwork, wide, plateColor, null);
        }

        Card(String title, String source, boolean fresh, Drawable artwork, boolean wide, int plateColor, String picture) {
            this(title, source, fresh, artwork, wide, plateColor, picture, null, null, null, null, null, null, null, null);
        }

        Card(String title, String source, boolean fresh, Drawable artwork, boolean wide, int plateColor, String picture,
                String id, String year, String area, String director, String actor, String brief, String score, String episodes) {
            this(title, source, fresh, artwork, wide, plateColor, picture, id, year, area, director, actor, brief, score, episodes, null);
        }

        Card(String title, String source, boolean fresh, Drawable artwork, boolean wide, int plateColor, String picture,
                String id, String year, String area, String director, String actor, String brief, String score, String episodes,
                String component) {
            this(title, source, fresh, artwork, wide, plateColor, picture, id, year, area, director, actor, brief, score,
                    episodes, component, null, null);
        }

        Card(String title, String source, boolean fresh, Drawable artwork, boolean wide, int plateColor, String picture,
                String id, String year, String area, String director, String actor, String brief, String score, String episodes,
                String component, String feed) {
            this(title, source, fresh, artwork, wide, plateColor, picture, id, year, area, director, actor, brief, score,
                    episodes, component, feed, null);
        }

        Card(String title, String source, boolean fresh, Drawable artwork, boolean wide, int plateColor, String picture,
                String id, String year, String area, String director, String actor, String brief, String score, String episodes,
                String component, String feed, String hits) {
            this(title, source, fresh, artwork, wide, plateColor, picture, id, year, area, director, actor, brief, score,
                    episodes, component, feed, hits, "");
        }

        Card(String title, String source, boolean fresh, Drawable artwork, boolean wide, int plateColor, String picture,
                String id, String year, String area, String director, String actor, String brief, String score, String episodes,
                String component, String feed, String hits, String link) {
            this(title, source, fresh, artwork, wide, plateColor, picture, id, year, area, director, actor, brief, score,
                    episodes, component, feed, hits, link, "");
        }

        Card(String title, String source, boolean fresh, Drawable artwork, boolean wide, int plateColor, String picture,
                String id, String year, String area, String director, String actor, String brief, String score, String episodes,
                String component, String feed, String hits, String link, String progress) {
            this.title = title;
            this.source = source;
            this.fresh = fresh;
            this.artwork = artwork;
            this.wide = wide;
            this.plateColor = plateColor;
            this.picture = picture;
            this.id = id;
            this.year = year;
            this.area = area;
            this.director = director;
            this.actor = actor;
            this.brief = brief;
            this.score = score;
            this.episodes = episodes;
            this.component = component;
            this.feed = feed;
            this.hits = hits;
            this.link = link == null ? "" : link;
            this.progress = progress == null ? "" : progress;
        }

        Card enrich(Card extra) {
            if (extra == null) {
                return this;
            }
            return new Card(title, source, fresh, artwork, wide, plateColor, picture, id,
                    pick(extra.year, year), pick(extra.area, area), pick(extra.director, director),
                    pick(extra.actor, actor), pick(extra.brief, brief), pick(extra.score, score),
                    pick(extra.episodes, episodes), component, feed, hits, link, progress);
        }

        Card withHits(String hits) {
            if (hits == null || hits.length() == 0 || hits.equals(this.hits)) {
                return this;
            }
            return new Card(title, source, fresh, artwork, wide, plateColor, picture, id, year, area, director, actor,
                    brief, score, episodes, component, feed, hits, link, progress);
        }

        Card withLink(String link) {
            String value = link == null ? "" : link;
            if (value.equals(this.link)) {
                return this;
            }
            return new Card(title, source, fresh, artwork, wide, plateColor, picture, id, year, area, director, actor,
                    brief, score, episodes, component, feed, hits, value, progress);
        }

        Card withProgress(String progress) {
            String value = progress == null ? "" : progress;
            if (value.equals(this.progress)) {
                return this;
            }
            return new Card(title, source, fresh, artwork, wide, plateColor, picture, id, year, area, director, actor,
                    brief, score, episodes, component, feed, hits, link, value);
        }

        private static String pick(String preferred, String fallback) {
            return preferred != null && preferred.length() > 0 ? preferred : fallback;
        }
    }

    static final class Section {
        final String zh;
        final String en;
        final Glyph icon;
        final Glyph selectedIcon;
        Card[] cards;

        Section(String zh, String en, Glyph icon, Card[] cards) {
            this(zh, en, icon, null, cards);
        }

        Section(String zh, String en, Glyph icon, Glyph selectedIcon, Card[] cards) {
            this.zh = zh;
            this.en = en;
            this.icon = icon;
            this.selectedIcon = selectedIcon;
            this.cards = cards;
        }
    }

    private static final Glyph SEARCH_ICON = new Glyph(R.drawable.ic_search, 24, 0, 0, 24, 24);
    private static final Glyph HISTORY_ICON = new Glyph(R.drawable.ic_history, 24, 0, 0, 24, 24);
    private static final Glyph SUBSCRIPTION_ICON = new Glyph(R.drawable.ic_subscription, 24, 0, 0, 24, 24);
    private static final Glyph FOLLOW_ICON = new Glyph(R.drawable.ic_follow, 24, 0, 0, 24, 24);
    private static final Glyph APPS = new Glyph(R.drawable.ic_apps, 24, 0, 0, 24, 24);

    private static Section[] buildSections(Context c) {
        return new Section[]{
                new Section(Text.of(c, R.string.menu_history), "History", HISTORY_ICON, titles(
                        Text.of(c, R.string.history_empty))),
                new Section(Text.of(c, R.string.menu_search), "TV Box", SEARCH_ICON, subscriptionHome(c)),
                new Section(Text.of(c, R.string.menu_follow), "Saved", FOLLOW_ICON, titles(
                        Text.of(c, R.string.follow_empty))),
                new Section(Text.of(c, R.string.menu_apps), "Application", APPS, titles(
                        Text.of(c, R.string.app_settings), Text.of(c, R.string.app_files),
                        Text.of(c, R.string.app_store), Text.of(c, R.string.app_browser),
                        Text.of(c, R.string.app_gallery), Text.of(c, R.string.app_weather),
                        Text.of(c, R.string.app_clock)))
        };
    }

    /**
     * 影视仓首页：搜索影片、订阅管理、豆瓣影库，然后是订阅列表里的每一条。
     */
    static Card[] subscriptionHome(Context context) {
        java.util.ArrayList<Card> cards = new java.util.ArrayList<Card>();
        if (context != null) {
            cards.add(new Card(Text.of(context, R.string.search_films), null, false,
                    HubCover.drawable(context, HubCover.SEARCH), true, 0));
            cards.add(new Card(manageSubscriptionTitle(), null, false,
                    HubCover.drawable(context, HubCover.MANAGE), true, 0));
            cards.add(new Card(Text.of(context, R.string.godown_all), null, false,
                    HubCover.drawable(context, HubCover.CATALOG), true, 0));
        } else {
            cards.add(new Card(manageSubscriptionTitle(), null, false));
        }
        if (context != null) {
            java.util.List<SubscriptionBook.Item> saved = SubscriptionBook.open(context);
            java.util.List<String> feeds = new java.util.ArrayList<String>();
            for (int i = 0; i < saved.size(); i++) {
                SubscriptionBook.Item item = saved.get(i);
                cards.add(new Card(item.name, null, false, null, false, 0, FeedCover.path(context, item.url),
                        null, null, null, null, null, null, null, null, null, item.url));
                feeds.add(item.url);
            }
            FeedCover.ensure(context, feeds);
        }
        return cards.toArray(new Card[cards.size()]);
    }

    private static Card[] titles(String... names) {
        Card[] cards = new Card[names.length];
        for (int i = 0; i < names.length; i++) {
            cards[i] = new Card(names[i], null, false);
        }
        return cards;
    }

    private LauncherContent() {
    }
}
