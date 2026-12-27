package com.nextv.launcher;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.KeyEvent;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Search page in three states: an empty keyboard with recent hot titles,
 * a typed query with suggestions, and the committed result grid.
 */
final class SearchBoard extends View {
    private static final int PAGE = 0xFF353B45;
    private static final int PANEL = 0xFF3F454E;
    private static final int SUGGEST_PANEL = 0xFF434951;
    private static final int FIELD = 0xFF6D7A8F;
    private static final int POSTER = 0xFFD9D9D9;
    private static final int INK = 0xFF1A1D21;
    private static final int ACCENT = 0xFF5F8BD2;
    private static final int TAB_REST = 0xFFADB4C0;
    /** 来源名贴在封面左上角，和 FongMi 的站点标一样是半透明红。 */
    private static final int SITE_MARK = 0xB3F44336;
    /** 集数更新贴在封面左下角，和 FongMi 的备注标一样是半透明绿。 */
    private static final int REMARK_MARK = 0xB3177535;
    private final String doubanTab;
    private final String webTab;
    private final String[] tabs;
    private static final String[][] KEYS = {
            {"A", "B", "C", "D", "E", "F"},
            {"G", "H", "I", "J", "K", "L"},
            {"M", "N", "O", "P", "Q", "R"},
            {"S", "T", "U", "V", "W", "X"},
            {"Y", "Z", "1", "2", "3", "4"},
            {"5", "6", "7", "8", "9", "0"}
    };
    private static final int KEY_CELL = 88;
    private static final int KEY_X = 46;
    private static final int KEY_Y = 298;
    private static final int COLS = 6;
    private static final int CARD_W = 240;
    private static final int CARD_H = 320;
    /** 焦点封面在 276×368 上加高 16，宽按 3:4。 */
    private static final int FOCUS_H = 384;
    private static final int FOCUS_W = 288;
    private static final int GAP = 48;
    private static final int PITCH = CARD_W + GAP;
    private static final int ROW_PITCH = 448;
    private static final int ROW_Y = 186;
    private static final int HOT_X = 676;
    private static final int SUGGEST_Y = 147;
    private static final int SUGGEST_PITCH = 90;
    private static final int SUGGEST_VISIBLE = 10;
    private static final int SUGGEST_LIMIT = 40;
    private static final int RESULT_X = 1196;
    private static final float SLIDE = 1056f;
    /**
     * 键盘宽 612，删除键右缘在 548。焦点进入热搜后整页左移，仍露出删除键和搜索框右缘这一截，
     * 让人知道往左可以回到输入面板。结果页同样在左边留 36。
     */
    private static final float HOT_SLIDE = 500f;
    /** 最近热搜用这条豆瓣榜，不走订阅里的电影热榜。 */
    private static final String HOT_LIST = "https://m.douban.com/subject_collection/ECQJFZRVQ?type=rank";
    private static final float POSTER_RADIUS = 16f;

    private static final int ZONE_KEYS = 0;
    private static final int ZONE_SUGGEST = 1;
    private static final int ZONE_TABS = 2;
    private static final int ZONE_GRID = 3;

    interface Pick {
        void onPick(LauncherContent.Card card);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path scorePath = new Path();
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final StringBuilder query = new StringBuilder();
    /**
     * 当前搜索结果已经解码的海报。只要这张图还在结果里就留着，
     * 不能用很小的缓存把屏幕上已经显示的封面挤掉再重新下载。
     */
    private final Map<String, Bitmap> posters = new HashMap<String, Bitmap>();
    /** 正在加载中的 URL，避免同一张图重复排队。 */
    private final java.util.HashSet<String> loading = new java.util.HashSet<String>();
    private final Map<Integer, CaptionScroll> captions = new HashMap<Integer, CaptionScroll>();
    private final List<String> suggestions = new ArrayList<String>();

    private LauncherContent.Card[] hot = new LauncherContent.Card[0];
    private LauncherContent.Card[] films = new LauncherContent.Card[0];
    private int zone = ZONE_KEYS;
    private int keyRow = 3;
    private int keyCol = 3;
    private int suggestIndex;
    private int suggestWindow;
    private int tabIndex;
    private int gridRow;
    private int gridCol;
    private int suggestToken;
    private int searchToken;
    private String filmQuery = "";
    /** 当前这次影片搜索已经到齐。豆瓣和网络源都返回后才算完成。 */
    private boolean filmSettled;
    /** 联想词上下移动时先别打豆瓣，停在一条上再搜，避免连着请求被回成空。 */
    private final Runnable searchLater = new Runnable() {
        @Override
        public void run() {
            String word = filmQuery;
            if (word.length() == 0) {
                return;
            }
            films = new LauncherContent.Card[0];
            gridRow = 0;
            gridCol = 0;
            filmSettled = false;
            requestFilms(word);
            invalidate();
        }
    };
    private boolean open;
    private boolean awaitPoster;
    private Pick pick;
    private float slide;
    private float focusX;
    private float focusY;
    private float focusWeight;
    private float scroll;
    private float suggestScroll;
    private FrameMotion motion;
    private long motionStamp;
    private boolean chaining;
    private final Chase slideChase = new Chase();
    private final Chase focusCol = new Chase();
    private final Chase focusRow = new Chase();
    private final Chase focusFade = new Chase();
    private final Chase scrollChase = new Chase();
    private final Chase suggestChase = new Chase();
    private boolean captionArmed;
    private boolean posterArmed;
    private boolean returnToGrid;
    private int posterRow = -1;
    private int posterTab = -1;

    SearchBoard(Context context) {
        super(context);
        doubanTab = Text.of(context, R.string.search_tab_douban);
        webTab = Text.of(context, R.string.search_tab_web);
        tabs = new String[] {doubanTab, webTab};
        setBackgroundColor(PAGE);
        setLayerType(LAYER_TYPE_HARDWARE, null);
        setVisibility(GONE);
    }

    void setPick(Pick next) {
        pick = next;
    }

    void open() {
        open = true;
        setVisibility(VISIBLE);
        query.setLength(0);
        zone = ZONE_KEYS;
        keyRow = 3;
        keyCol = 3;
        suggestIndex = 0;
        suggestWindow = 0;
        tabIndex = 0;
        gridRow = 0;
        gridCol = 0;
        awaitPoster = false;
        suggestions.clear();
        films = new LauncherContent.Card[0];
        filmQuery = "";
        filmSettled = false;
        posterRow = -1;
        posterTab = -1;
        removeCallbacks(searchLater);
        stopMotion();
        slide = 0f;
        focusX = 0f;
        focusY = 0f;
        focusWeight = 0f;
        scroll = 0f;
        suggestScroll = 0f;
        snapChases();
        invalidate();
        loadHot();
    }

    void close() {
        open = false;
        setVisibility(GONE);
        stopMotion();
        PosterFace.recycleAll(posters);
        loading.clear();
        suggestToken += 1;
        searchToken += 1;
        filmQuery = "";
        removeCallbacks(searchLater);
        SourceCatalog.cancelSearch();
    }

    boolean isOpen() {
        return open && getVisibility() == VISIBLE;
    }

    /** Remember whether playback started from the result grid, so Back can land there again. */
    void noteCoveredByPlayback() {
        returnToGrid = zone == ZONE_GRID && films.length > 0;
    }

    boolean resumeAfterPlayback() {
        if (!open && films.length == 0) {
            return false;
        }
        open = true;
        setVisibility(VISIBLE);
        if (returnToGrid) {
            zone = ZONE_GRID;
        }
        settleMotion();
        return true;
    }

    boolean onKey(int keyCode, int repeat) {
        if (!isOpen()) {
            return false;
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                move(-1, 0, repeat > 0);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                move(1, 0, repeat > 0);
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                move(0, -1, repeat > 0);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                move(0, 1, repeat > 0);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_BUTTON_A:
                confirm();
                return true;
            case KeyEvent.KEYCODE_BACK:
                return back();
            default:
                return true;
        }
    }

    private void move(int dx, int dy, boolean repeat) {
        if (zone == ZONE_KEYS) {
            moveKeys(dx, dy);
        } else if (zone == ZONE_SUGGEST) {
            moveSuggest(dx, dy);
        } else if (zone == ZONE_TABS) {
            moveTabs(dx, dy);
        } else {
            moveGrid(dx, dy);
        }
        settleMotion(repeat);
    }

    private void moveKeys(int dx, int dy) {
        if (dy < 0 && keyRow == -1) {
            return;
        }
        if (dy > 0 && keyRow == KEYS.length - 1) {
            return;
        }
        if (dy < 0 && keyRow == 0) {
            keyRow = -1;
            keyCol = keyCol < 3 ? 0 : 1;
            return;
        }
        if (dy > 0 && keyRow == -1) {
            keyRow = 0;
            keyCol = keyCol == 0 ? 0 : 5;
            return;
        }
        if (dx < 0 && keyCol == 0) {
            return;
        }
        if (dx > 0 && keyRow == -1 && keyCol == 1) {
            enterRightOfKeys();
            return;
        }
        if (dx > 0 && keyRow >= 0 && keyCol == 5) {
            enterRightOfKeys();
            return;
        }
        keyRow += dy;
        keyCol += dx;
    }

    private void enterRightOfKeys() {
        if (query.length() == 0) {
            if (rowCount(shown()) == 0) {
                return;
            }
            zone = ZONE_GRID;
            gridRow = 0;
            gridCol = 0;
            return;
        }
        if (!suggestions.isEmpty()) {
            zone = ZONE_SUGGEST;
            return;
        }
        zone = ZONE_TABS;
    }

    private void moveSuggest(int dx, int dy) {
        if (dx < 0) {
            focusClear();
            return;
        }
        if (dx > 0) {
            searchSelected(true);
            enterResults();
            return;
        }
        int next = suggestIndex + dy;
        if (next < 0 || next >= suggestions.size() || next == suggestIndex) {
            return;
        }
        suggestIndex = next;
        placeSuggestion();
        searchSelected();
    }

    private void placeSuggestion() {
        int count = suggestions.size();
        int max = Math.max(0, count - SUGGEST_VISIBLE);
        if (suggestIndex < suggestWindow) {
            suggestWindow = Math.max(0, suggestIndex);
        } else if (suggestIndex >= suggestWindow + SUGGEST_VISIBLE) {
            suggestWindow = suggestIndex - SUGGEST_VISIBLE + 1;
        }
        if (suggestWindow > max) {
            suggestWindow = max;
        }
        if (suggestWindow < 0) {
            suggestWindow = 0;
        }
    }

    private void enterResults() {
        gridRow = 0;
        gridCol = 0;
        focusX = 0f;
        focusY = 0f;
        if (rowCount(shown()) == 0) {
            zone = ZONE_TABS;
            awaitPoster = true;
            return;
        }
        zone = ZONE_GRID;
        awaitPoster = false;
    }

    private void focusClear() {
        zone = ZONE_KEYS;
        keyRow = -1;
        keyCol = 0;
    }

    private void moveTabs(int dx, int dy) {
        if (dx < 0 && tabIndex == 0) {
            awaitPoster = false;
            zone = query.length() > 0 && !suggestions.isEmpty() ? ZONE_SUGGEST : ZONE_KEYS;
            return;
        }
        if (dx > 0 && tabIndex < tabs.length - 1) {
            tabIndex += 1;
            gridRow = 0;
            gridCol = 0;
            clampGrid();
            return;
        }
        if (dx < 0) {
            tabIndex -= 1;
            gridRow = 0;
            gridCol = 0;
            clampGrid();
            return;
        }
        if (dy > 0 && rowCount(shown()) > 0) {
            zone = ZONE_GRID;
            gridRow = 0;
            clampGrid();
        }
    }

    private void moveGrid(int dx, int dy) {
        LauncherContent.Card[] cards = shown();
        int rows = rowCount(cards);
        if (rows == 0) {
            zone = query.length() == 0 ? ZONE_KEYS : ZONE_TABS;
            return;
        }
        if (dy < 0 && gridRow == 0) {
            if (query.length() > 0) {
                zone = ZONE_TABS;
            }
            return;
        }
        if (dx < 0 && gridCol == 0) {
            awaitPoster = false;
            zone = query.length() > 0 && !suggestions.isEmpty() ? ZONE_SUGGEST : ZONE_KEYS;
            return;
        }
        int row = gridRow + dy;
        int col = gridCol + dx;
        if (row < 0 || row >= rows || col < 0 || col >= colsInRow(cards, row)) {
            return;
        }
        gridRow = row;
        gridCol = col;
    }

    private void confirm() {
        if (zone == ZONE_KEYS) {
            if (keyRow == -1 && keyCol == 0) {
                query.setLength(0);
                refreshQuery();
            } else if (keyRow == -1) {
                deleteOne();
            } else {
                query.append(KEYS[keyRow][keyCol]);
                refreshQuery();
            }
            settleMotion();
            return;
        }
        if (zone == ZONE_SUGGEST && suggestIndex >= 0 && suggestIndex < suggestions.size()) {
            searchSelected(true);
            enterResults();
            settleMotion();
            return;
        }
        if (zone == ZONE_GRID) {
            LauncherContent.Card card = cardAt(shown(), gridRow, gridCol);
            if (card != null && pick != null) {
                pick.onPick(card);
            }
            return;
        }
        settleMotion();
    }

    private boolean back() {
        if (zone == ZONE_GRID || zone == ZONE_TABS) {
            zone = query.length() > 0 && !suggestions.isEmpty() ? ZONE_SUGGEST : ZONE_KEYS;
            settleMotion();
            return true;
        }
        if (zone == ZONE_SUGGEST) {
            focusClear();
            settleMotion();
            return true;
        }
        if (zone == ZONE_KEYS && keyRow == -1 && keyCol == 0) {
            return false;
        }
        if (query.length() > 0) {
            deleteOne();
            return true;
        }
        return false;
    }

    private void deleteOne() {
        if (query.length() == 0) {
            return;
        }
        query.deleteCharAt(query.length() - 1);
        refreshQuery();
        settleMotion();
    }

    private boolean resultsInView() {
        return query.length() > 0 && (zone == ZONE_TABS || zone == ZONE_GRID);
    }

    /** 焦点在右栏时左栏让位。没输入时右栏是热搜，有输入时是分类和结果。 */
    private boolean columnOpen() {
        if (query.length() == 0) {
            return zone == ZONE_GRID;
        }
        return zone == ZONE_TABS || zone == ZONE_GRID;
    }

    private float slideSpan() {
        return query.length() > 0 ? SLIDE : HOT_SLIDE;
    }

    private void keepSelection(String chosen) {
        if (chosen != null && chosen.length() > 0) {
            int found = suggestions.indexOf(chosen);
            if (found < 0 && suggestions.size() > 0 && !chosen.equals(suggestions.get(0))) {
                suggestions.add(1, chosen);
                found = 1;
                if (suggestions.size() > SUGGEST_LIMIT) {
                    suggestions.remove(suggestions.size() - 1);
                }
            }
            if (found >= 0) {
                suggestIndex = found;
                return;
            }
        }
        suggestIndex = 0;
    }

    private String selectedSuggestion() {
        if (suggestIndex >= 0 && suggestIndex < suggestions.size()) {
            return suggestions.get(suggestIndex);
        }
        return query.toString();
    }

    private void searchSelected() {
        searchSelected(false);
    }

    /** now 为真时立刻搜当前联想。上下移动仍等 400 毫秒，避免连着打豆瓣。 */
    private void searchSelected(boolean now) {
        String word = selectedSuggestion();
        if (word.length() == 0 || word.equals(filmQuery)) {
            return;
        }
        filmQuery = word;
        removeCallbacks(searchLater);
        if (now) {
            searchLater.run();
            return;
        }
        postDelayed(searchLater, 400);
    }

    private void refreshQuery() {
        suggestions.clear();
        suggestIndex = 0;
        suggestWindow = 0;
        films = new LauncherContent.Card[0];
        filmQuery = "";
        filmSettled = false;
        suggestToken += 1;
        searchToken += 1;
        removeCallbacks(searchLater);
        SourceCatalog.cancelSearch();
        if (query.length() == 0) {
            if (zone == ZONE_SUGGEST || zone == ZONE_TABS) {
                zone = ZONE_KEYS;
            }
            settleMotion();
            return;
        }
        suggestions.add(query.toString());
        requestSuggestions();
        settleMotion();
    }

    private void settleMotion() {
        settleMotion(false);
    }

    private void settleMotion(boolean repeat) {
        slideChase.value = slide;
        focusCol.value = focusX;
        focusRow.value = focusY;
        focusFade.value = focusWeight;
        scrollChase.value = scroll;
        suggestChase.value = suggestScroll;
        slideChase.aim(columnOpen() ? 1f : 0f);
        focusCol.aim(gridCol);
        focusRow.aim(gridRow);
        focusFade.aim(zone == ZONE_GRID ? 1f : 0f);
        scrollChase.aim(zone == ZONE_GRID ? gridRow * ROW_PITCH : 0f);
        suggestChase.aim(suggestWindow * SUGGEST_PITCH);
        chaining = repeat || motion != null;
        if (motion != null) {
            return;
        }
        motionStamp = -1L;
        motion = new FrameMotion() {
            @Override
            boolean onFrame(long elapsedMs) {
                float dt = motionStamp < 0L ? 0.016f : (elapsedMs - motionStamp) / 1000f;
                motionStamp = elapsedMs;
                float focus = chaining ? 640f : Chase.FOCUS;
                float slideK = chaining ? 420f : Chase.SLIDE;
                boolean moving = false;
                moving |= slideChase.step(dt, slideK);
                moving |= focusCol.step(dt, focus);
                moving |= focusRow.step(dt, focus);
                moving |= focusFade.step(dt, focus);
                moving |= scrollChase.step(dt, slideK);
                moving |= suggestChase.step(dt, focus);
                slide = slideChase.value;
                focusX = focusCol.value;
                focusY = focusRow.value;
                focusWeight = focusFade.value;
                scroll = scrollChase.value;
                suggestScroll = suggestChase.value;
                invalidate();
                return moving;
            }

            @Override
            void onEnd() {
                if (motion != this) {
                    return;
                }
                motion = null;
                chaining = false;
                slide = slideChase.target;
                focusX = focusCol.target;
                focusY = focusRow.target;
                focusWeight = focusFade.target;
                scroll = scrollChase.target;
                suggestScroll = suggestChase.target;
                snapChases();
                invalidate();
            }
        };
        motion.start();
    }

    private void snapChases() {
        slideChase.snap(slide);
        focusCol.snap(focusX);
        focusRow.snap(focusY);
        focusFade.snap(focusWeight);
        scrollChase.snap(scroll);
        suggestChase.snap(suggestScroll);
    }

    private void armPoster() {
        if (posterArmed) {
            return;
        }
        posterArmed = true;
        postOnAnimation(new Runnable() {
            @Override
            public void run() {
                posterArmed = false;
                invalidate();
            }
        });
    }

    private void armCaption() {
        if (captionArmed) {
            return;
        }
        captionArmed = true;
        postOnAnimation(new Runnable() {
            @Override
            public void run() {
                captionArmed = false;
                invalidate();
            }
        });
    }

    private void stopMotion() {
        if (motion != null) {
            motion.stop();
            motion = null;
        }
        chaining = false;
    }

    private void loadHot() {
        if (activity() == null) {
            return;
        }
        Tasks.io("search-hot", new Runnable() {
            @Override
            public void run() {
                final LauncherContent.Card[] cards = DoubanList.load(HOT_LIST);
                post(new Runnable() {
                    @Override
                    public void run() {
                        if (!isOpen() || query.length() > 0) {
                            return;
                        }
                        hot = cards == null ? new LauncherContent.Card[0] : cards;
                        remember(hot);
                        invalidate();
                    }
                });
            }
        });
    }

    private void requestSuggestions() {
        final int token = ++suggestToken;
        final String word = query.toString();
        Tasks.io("search-suggest", new Runnable() {
            @Override
            public void run() {
                final List<String> found = fetchSuggestions(word);
                post(new Runnable() {
                    @Override
                    public void run() {
                        if (token != suggestToken || !word.contentEquals(query)) {
                            return;
                        }
                        suggestions.clear();
                        suggestions.add(word);
                        for (int i = 0; i < found.size() && suggestions.size() < SUGGEST_LIMIT; i++) {
                            String name = found.get(i);
                            if (!word.equals(name)) {
                                suggestions.add(name);
                            }
                        }
                        keepSelection(filmQuery.length() > 0 ? filmQuery : word);
                        int window = suggestWindow;
                        placeSuggestion();
                        if (window != suggestWindow) {
                            settleMotion();
                        } else {
                            invalidate();
                        }
                    }
                });
            }
        });
    }

    private List<String> fetchSuggestions(String word) {
        List<String> found = new ArrayList<String>();
        HttpURLConnection connection = null;
        try {
            URL url = new URL("https://suggest.video.iqiyi.com/?if=mobile&key=" + URLEncoder.encode(word, "UTF-8"));
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(6000);
            connection.setReadTimeout(6000);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0");
            if (connection.getResponseCode() != 200) {
                return found;
            }
            java.io.InputStream input = connection.getInputStream();
            java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int read;
            while ((read = input.read(chunk)) >= 0) {
                buffer.write(chunk, 0, read);
            }
            input.close();
            JSONArray data = new JSONObject(buffer.toString("UTF-8")).optJSONArray("data");
            if (data == null) {
                return found;
            }
            for (int i = 0; i < data.length() && found.size() < SUGGEST_LIMIT; i++) {
                JSONObject item = data.optJSONObject(i);
                String name = item == null ? "" : item.optString("name").trim();
                if (name.length() > 0 && !found.contains(name)) {
                    found.add(name);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
        return found;
    }

    private void requestFilms(String word) {
        Activity activity = activity();
        if (activity == null) {
            return;
        }
        final int token = ++searchToken;
        final String expected = word;
        SourceCatalog.search(activity, word, new SourceCatalog.VideoListener() {
            @Override
            public void onVideos(LauncherContent.Card[] cards) {
                onVideos(cards, false);
            }

            @Override
            public void onVideos(LauncherContent.Card[] cards, boolean done) {
                if (token != searchToken || !expected.equals(filmQuery)) {
                    return;
                }
                films = cards == null ? new LauncherContent.Card[0] : cards;
                filmSettled = done;
                remember(films);
                if (awaitPoster && rowCount(shown()) > 0 && zone == ZONE_TABS) {
                    zone = ZONE_GRID;
                    gridRow = 0;
                    gridCol = 0;
                    focusX = 0f;
                    focusY = 0f;
                    awaitPoster = false;
                    clampGrid();
                    settleMotion();
                    return;
                }
                clampGrid();
                invalidate();
            }

            @Override
            public void onError(String message) {
                if (token != searchToken || !expected.equals(filmQuery)) {
                    return;
                }
                filmSettled = true;
                invalidate();
            }
        });
    }

    private void remember(LauncherContent.Card[] cards) {
        retainPosters();
        ensureVisible();
    }

    /** 丢掉已经不在这次结果里的封面。还在列表里的，哪怕暂时滚出屏幕也先留着。 */
    private void retainPosters() {
        java.util.HashSet<String> keep = new java.util.HashSet<String>();
        collectPictures(hot, keep);
        collectPictures(films, keep);
        java.util.Iterator<Map.Entry<String, Bitmap>> it = posters.entrySet().iterator();
        while (it.hasNext()) {
            if (!keep.contains(it.next().getKey())) {
                it.remove();
            }
        }
        if (posters.size() <= 72) {
            return;
        }
        java.util.HashSet<String> visible = new java.util.HashSet<String>();
        collectVisible(visible);
        it = posters.entrySet().iterator();
        while (it.hasNext() && posters.size() > 72) {
            if (!visible.contains(it.next().getKey())) {
                it.remove();
            }
        }
    }

    private void collectPictures(LauncherContent.Card[] cards, java.util.HashSet<String> into) {
        if (cards == null) {
            return;
        }
        for (int i = 0; i < cards.length; i++) {
            String picture = cards[i] == null ? null : cards[i].picture;
            if (picture != null && picture.length() > 0) {
                into.add(picture);
            }
        }
    }

    /** 只排队眼前这几行。后排的网络源封面不再插到正在看的封面前面。 */
    private void ensureVisible() {
        LauncherContent.Card[] cards = shown();
        int rows = rowCount(cards);
        if (rows == 0) {
            return;
        }
        int first = Math.max(0, gridRow - 1);
        int last = Math.min(rows - 1, gridRow + 2);
        for (int row = last; row >= first; row--) {
            int cols = colsInRow(cards, row);
            for (int col = cols - 1; col >= 0; col--) {
                requestPoster(cardAt(cards, row, col));
            }
        }
    }

    private void collectVisible(java.util.HashSet<String> into) {
        LauncherContent.Card[] cards = shown();
        int rows = rowCount(cards);
        int first = Math.max(0, gridRow - 1);
        int last = Math.min(rows - 1, gridRow + 2);
        for (int row = first; row <= last && row < rows; row++) {
            int cols = colsInRow(cards, row);
            for (int col = 0; col < cols; col++) {
                LauncherContent.Card card = cardAt(cards, row, col);
                if (card != null && card.picture != null && card.picture.length() > 0) {
                    into.add(card.picture);
                }
            }
        }
    }

    private void requestPoster(LauncherContent.Card card) {
        if (card == null) {
            return;
        }
        final String picture = card.picture;
        if (picture == null || picture.length() == 0 || posters.get(picture) != null || !loading.add(picture)) {
            return;
        }
        PosterLoader.loadFace(this, picture, 480, 1500000, FOCUS_W, FOCUS_H, POSTER_RADIUS,
                new PosterLoader.Ready() {
                    @Override
                    public void onReady(Bitmap face) {
                        loading.remove(picture);
                        if (face != null && open) {
                            posters.put(picture, face);
                            armPoster();
                        } else {
                            PosterFace.recycle(face);
                        }
                    }
                });
    }

    private Activity activity() {
        Context context = getContext();
        return context instanceof Activity ? (Activity) context : null;
    }

    private LauncherContent.Card[] shown() {
        if (query.length() == 0) {
            return hot;
        }
        return filter(films);
    }

    private LauncherContent.Card[] filter(LauncherContent.Card[] cards) {
        String want = tabIndex >= 0 && tabIndex < tabs.length ? tabs[tabIndex] : doubanTab;
        boolean web = webTab.equals(want);
        List<LauncherContent.Card> kept = new ArrayList<LauncherContent.Card>();
        for (int i = 0; i < cards.length; i++) {
            LauncherContent.Card card = cards[i];
            if (card == null) {
                continue;
            }
            String source = card.source == null ? "" : card.source;
            if (web) {
                if (!doubanTab.equals(source)) {
                    kept.add(card);
                }
            } else if (want.equals(source)) {
                kept.add(card);
            }
        }
        return kept.toArray(new LauncherContent.Card[kept.size()]);
    }

    private int rowCount(LauncherContent.Card[] cards) {
        if (cards == null || cards.length == 0) {
            return 0;
        }
        return (cards.length + COLS - 1) / COLS;
    }

    private int colsInRow(LauncherContent.Card[] cards, int row) {
        int start = row * COLS;
        if (cards == null || start >= cards.length) {
            return 0;
        }
        return Math.min(COLS, cards.length - start);
    }

    private LauncherContent.Card cardAt(LauncherContent.Card[] cards, int row, int col) {
        int index = row * COLS + col;
        if (cards == null || index < 0 || index >= cards.length) {
            return null;
        }
        return cards[index];
    }

    private void clampGrid() {
        LauncherContent.Card[] cards = shown();
        int rows = rowCount(cards);
        if (rows == 0) {
            gridCol = 0;
            gridRow = 0;
            if (zone == ZONE_GRID) {
                zone = query.length() == 0 ? ZONE_KEYS : ZONE_TABS;
            }
            return;
        }
        if (gridRow >= rows) {
            gridRow = rows - 1;
        }
        int cols = colsInRow(cards, gridRow);
        if (gridCol >= cols) {
            gridCol = cols - 1;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.save();
        canvas.translate(-slide * slideSpan(), 0f);
        drawKeyboard(canvas);
        if (query.length() > 0) {
            drawSuggestions(canvas);
        }
        drawResults(canvas);
        canvas.restore();
        drawProgress(canvas);
        if (posterRow != gridRow || posterTab != tabIndex) {
            posterRow = gridRow;
            posterTab = tabIndex;
            ensureVisible();
        }
    }

    private void drawKeyboard(Canvas canvas) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(PANEL);
        canvas.drawRect(0, 0, 612, 1080, paint);
        round(canvas, 64, 82, 484, 88, 16, FIELD);
        drawLens(canvas, 108, 126);
        paint.setTypeface(medium);
        paint.setTextAlign(Paint.Align.LEFT);
        if (query.length() == 0) {
            paint.setColor(0xFFE6EBF2);
            paint.setTextSize(28);
            canvas.drawText(Text.of(getContext(), R.string.search_hint), 152, 82 + 56, paint);
        } else {
            paint.setColor(Color.WHITE);
            paint.setTextSize(48);
            canvas.drawText(fit(query.toString(), 360), 152, 82 + 62, paint);
        }
        boolean clearFocus = zone == ZONE_KEYS && keyRow == -1 && keyCol == 0;
        boolean deleteFocus = zone == ZONE_KEYS && keyRow == -1 && keyCol == 1;
        round(canvas, 64, 202, 128, 56, 8, clearFocus ? Color.WHITE : FIELD);
        round(canvas, 420, 202, 128, 56, 8, Color.WHITE);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(24);
        paint.setColor(clearFocus ? INK : 0xFFECEEF1);
        canvas.drawText(Text.of(getContext(), R.string.search_clear), 128, 202 + 36, paint);
        paint.setColor(INK);
        canvas.drawText(Text.of(getContext(), R.string.search_delete), 484, 202 + 36, paint);
        if (deleteFocus) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3);
            paint.setColor(Color.WHITE);
            canvas.drawRoundRect(new RectF(416, 198, 552, 262), 10, 10, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        paint.setTextSize(40);
        for (int row = 0; row < KEYS.length; row++) {
            for (int col = 0; col < KEYS[row].length; col++) {
                float left = KEY_X + col * KEY_CELL;
                float top = KEY_Y + row * KEY_CELL;
                boolean focused = zone == ZONE_KEYS && keyRow == row && keyCol == col;
                if (focused) {
                    round(canvas, left, top, KEY_CELL, KEY_CELL, 16, Color.WHITE);
                }
                paint.setColor(focused ? INK : Color.WHITE);
                paint.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(KEYS[row][col], left + KEY_CELL / 2f, top + 58, paint);
            }
        }
    }

    private void drawLens(Canvas canvas, float cx, float cy) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(Color.WHITE);
        canvas.drawCircle(cx, cy, 12, paint);
        canvas.drawLine(cx + 8, cy + 8, cx + 18, cy + 18, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawSuggestions(Canvas canvas) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(SUGGEST_PANEL);
        canvas.drawRect(612, 0, 1092, 1080, paint);
        paint.setTypeface(medium);
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setColor(Color.WHITE);
        paint.setTextSize(40);
        canvas.drawText(Text.of(getContext(), R.string.search_suggest), 660, 108, paint);
        canvas.save();
        canvas.clipRect(612, 140, 1092, 1080);
        paint.setTextSize(36);
        for (int i = 0; i < suggestions.size(); i++) {
            float top = SUGGEST_Y + i * SUGGEST_PITCH - suggestScroll;
            if (top > 1080 || top + 80 < 140) {
                continue;
            }
            boolean cursor = zone == ZONE_SUGGEST && i == suggestIndex;
            boolean chosen = i == suggestIndex;
            if (cursor) {
                round(canvas, 636, top, 432, 80, 8, Color.WHITE);
            } else if (chosen) {
                round(canvas, 636, top, 432, 80, 8, ACCENT);
            }
            paint.setColor(cursor ? INK : Color.WHITE);
            canvas.drawText(fit(suggestions.get(i), 390), 660, top + 52, paint);
        }
        canvas.restore();
    }

    private void drawResults(Canvas canvas) {
        boolean films = query.length() > 0;
        float origin = films ? RESULT_X : HOT_X;
        if (!films) {
            paint.setTypeface(medium);
            paint.setTextAlign(Paint.Align.LEFT);
            paint.setColor(Color.WHITE);
            paint.setTextSize(40);
            canvas.drawText(Text.of(getContext(), R.string.search_hot), HOT_X, 108, paint);
        } else {
            drawTabs(canvas, RESULT_X - 32);
        }
        LauncherContent.Card[] cards = shown();
        int rows = rowCount(cards);
        float shift = slide * slideSpan();
        canvas.save();
        canvas.clipRect(shift, 150, shift + 1920, 1080);
        for (int pass = 0; pass < 2; pass++) {
            for (int row = 0; row < rows; row++) {
                int cols = colsInRow(cards, row);
                for (int col = 0; col < cols; col++) {
                    float near = focusNear(col, row);
                    if ((pass == 0 && near > 0.5f) || (pass == 1 && near <= 0.5f)) {
                        continue;
                    }
                    LauncherContent.Card card = cardAt(cards, row, col);
                    float width = CARD_W + (FOCUS_W - CARD_W) * near;
                    float height = CARD_H + (FOCUS_H - CARD_H) * near;
                    float left = origin + col * PITCH + (CARD_W - width) / 2f;
                    float top = ROW_Y + row * ROW_PITCH - scroll + (CARD_H - height) / 2f;
                    if (top > 1080 || top + height < 140) {
                        continue;
                    }
                    drawPoster(canvas, card, left, top, width, height);
                    paint.setTypeface(medium);
                    paint.setColor(Color.WHITE);
                    paint.setTextSize(28);
                    int index = row * COLS + col;
                    CaptionScroll caption = captions.get(Integer.valueOf(index));
                    if (caption == null) {
                        caption = new CaptionScroll();
                        captions.put(Integer.valueOf(index), caption);
                    }
                    boolean live = caption.draw(canvas, paint, posterCaption(card), left, top + height + 36, width,
                            zone == ZONE_GRID && gridRow == row && gridCol == col, true);
                    if (live) {
                        armCaption();
                    }
                }
            }
        }
        canvas.restore();
    }

    private float focusNear(int col, int row) {
        float dx = Math.abs(col - focusX);
        float dy = Math.abs(row - focusY);
        if (dx >= 1f || dy >= 1f) {
            return 0f;
        }
        return focusWeight * (1f - dx) * (1f - dy);
    }

    /** 结果区右上角。搜索还在返回时写「搜索中」，豆瓣和网络源都到齐后写「搜索完成」。 */
    private void drawProgress(Canvas canvas) {
        if (query.length() == 0 || filmQuery.length() == 0) {
            return;
        }
        paint.setTypeface(medium);
        paint.setTextAlign(Paint.Align.RIGHT);
        paint.setTextSize(32);
        paint.setColor(filmSettled ? Color.WHITE : TAB_REST);
        canvas.drawText(Text.of(getContext(), filmSettled ? R.string.search_done : R.string.search_running), 1872, 108, paint);
    }

    private void drawTabs(Canvas canvas, float start) {
        paint.setTypeface(medium);
        paint.setTextSize(40);
        float[] widths = new float[tabs.length];
        float[] lefts = new float[tabs.length];
        float cursor = 0f;
        for (int i = 0; i < tabs.length; i++) {
            lefts[i] = cursor;
            float textWidth = Math.min(paint.measureText(tabs[i]), 280f);
            widths[i] = textWidth + 64f;
            cursor += textWidth + 72f;
        }
        float window = tabWindow(start);
        float selectedLeft = tabIndex >= 0 && tabIndex < lefts.length ? lefts[tabIndex] : 0f;
        float selectedRight = selectedLeft + (tabIndex >= 0 && tabIndex < widths.length ? widths[tabIndex] : 0f);
        float scroll = 0f;
        if (selectedRight > window) {
            scroll = selectedRight - window;
        }
        if (selectedLeft < scroll) {
            scroll = selectedLeft;
        }
        canvas.save();
        canvas.clipRect(start, 40f, start + window, 150f);
        for (int i = 0; i < tabs.length; i++) {
            float chip = start + lefts[i] - scroll;
            if (chip + widths[i] < start || chip > start + window) {
                continue;
            }
            boolean focused = zone == ZONE_TABS && tabIndex == i;
            boolean selected = tabIndex == i;
            if (focused) {
                round(canvas, chip, 54, widths[i], 80, 16, Color.WHITE);
            } else if (selected) {
                round(canvas, chip, 54, widths[i], 80, 16, resultsInView() ? TAB_REST : Color.WHITE);
            }
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setColor(focused || (selected && !resultsInView()) ? INK : Color.WHITE);
            if (selected && !focused && resultsInView()) {
                paint.setColor(INK);
            }
            canvas.drawText(fit(tabs[i], widths[i] - 64f), chip + widths[i] / 2f, 108, paint);
        }
        canvas.restore();
    }

    /** 页签画在滑动后的画布上，右端停在进度文字左边。 */
    private float tabWindow(float start) {
        float screenStart = start - slide * slideSpan();
        return Math.max(240f, 1680f - screenStart);
    }

    private void drawPoster(Canvas canvas, LauncherContent.Card card, float left, float top, float width, float height) {
        RectF box = new RectF(left, top, left + width, top + height);
        Bitmap bitmap = card.picture == null ? null : posters.get(card.picture);
        if (bitmap == null || bitmap.isRecycled()) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(POSTER);
            canvas.drawRoundRect(box, POSTER_RADIUS, POSTER_RADIUS, paint);
        } else {
            canvas.drawBitmap(bitmap, null, box, paint);
        }
        String source = card.source == null ? "" : card.source;
        if (source.length() > 0 && !doubanTab.equals(source)) {
            drawCornerMark(canvas, source, left, top, width - 16f, SITE_MARK, false);
        }
        String score = query.length() == 0 && card.score != null ? card.score : "";
        String remarks = card.episodes == null ? "" : card.episodes.trim();
        if (score.length() > 0) {
            drawScore(canvas, score, box);
        } else if (remarks.length() > 0) {
            drawCornerMark(canvas, remarks, left, top + height - 36f, width - 16f, REMARK_MARK, true);
        }
    }

    /** 热搜海报左下角的豆瓣评分。外角交给封面圆角裁掉，只圆右上。 */
    private void drawScore(Canvas canvas, String score, RectF box) {
        float grown = (box.width() - CARD_W) / (float) (FOCUS_W - CARD_W);
        if (grown < 0f) {
            grown = 0f;
        } else if (grown > 1f) {
            grown = 1f;
        }
        float textSize = 20f + 2f * grown;
        float badgeH = 40f + 2f * grown;
        paint.setTypeface(medium);
        paint.setTextSize(textSize);
        paint.setTextAlign(Paint.Align.LEFT);
        float badgeW = Math.max(70f + 6f * grown, paint.measureText(score) + 20f);
        float top = box.bottom - badgeH;
        float right = box.left + badgeW;
        float radius = 8f;
        scorePath.rewind();
        scorePath.moveTo(box.left, top);
        scorePath.lineTo(right - radius, top);
        scorePath.quadTo(right, top, right, top + radius);
        scorePath.lineTo(right, box.bottom);
        scorePath.lineTo(box.left + POSTER_RADIUS, box.bottom);
        scorePath.quadTo(box.left, box.bottom, box.left, box.bottom - POSTER_RADIUS);
        scorePath.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xB3000000);
        canvas.drawPath(scorePath, paint);
        paint.setColor(Color.WHITE);
        Paint.FontMetrics metrics = paint.getFontMetrics();
        canvas.drawText(score, box.left + 10f, top + badgeH / 2f - (metrics.ascent + metrics.descent) / 2f, paint);
    }

    /** 影片结果的标题下补上年份，标题里已经写了同年就不再重复。热搜不加。 */
    private String posterCaption(LauncherContent.Card card) {
        String title = card == null || card.title == null ? "" : card.title;
        if (query.length() == 0) {
            return title;
        }
        String year = card.year == null ? "" : card.year.trim();
        if (year.length() == 0 || title.contains(year)) {
            return title;
        }
        return title + " " + year;
    }

    /** 左上角来源名四角里只缺左下；左下角更新信息只圆右侧，贴着封面边。 */
    private void drawCornerMark(Canvas canvas, String text, float left, float top, float maxWidth, int color,
                                boolean remark) {
        paint.setTypeface(medium);
        paint.setTextSize(22);
        paint.setTextAlign(Paint.Align.LEFT);
        String shown = fit(text, Math.max(48f, maxWidth - 16f));
        float width = paint.measureText(shown) + 16f;
        float height = 36f;
        float[] radii = remark
                ? new float[] {0f, 0f, 6f, 6f, 6f, 6f, POSTER_RADIUS, POSTER_RADIUS}
                : new float[] {POSTER_RADIUS, POSTER_RADIUS, 12f, 12f, 12f, 12f, 0f, 0f};
        Path path = new Path();
        path.addRoundRect(new RectF(left, top, left + width, top + height), radii, Path.Direction.CW);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        canvas.drawPath(path, paint);
        paint.setColor(Color.WHITE);
        canvas.drawText(shown, left + 8f, top + 25f, paint);
    }

    private void round(Canvas canvas, float x, float y, float width, float height, float radius, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        canvas.drawRoundRect(new RectF(x, y, x + width, y + height), radius, radius, paint);
    }

    private String fit(String text, float width) {
        if (text == null) {
            return "";
        }
        if (paint.measureText(text) <= width) {
            return text;
        }
        String ellipsis = "…";
        int end = text.length();
        while (end > 0 && paint.measureText(text.substring(0, end) + ellipsis) > width) {
            end -= 1;
        }
        return text.substring(0, end) + ellipsis;
    }
}
