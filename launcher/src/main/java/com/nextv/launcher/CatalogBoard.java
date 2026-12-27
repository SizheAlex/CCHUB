package com.nextv.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/**
 * 全网影视。第一排是电视剧、电影、综艺，下面是这一类的筛选，再下面是海报。
 * 分类和筛选单独成层；海报钉在硬件层上，换焦只改位移和缩放。
 */
final class CatalogBoard extends FrameLayout {
    private static final int PAGE = 0xFF353B45;
    private static final int POSTER = 0xFFD9D9D9;
    private static final int INK = 0xFF1A1D21;
    private static final int ACCENT = 0xFF5F8BD2;
    private static final int REST = 0xFFD5DAE2;
    /** 海报区左右留白。7×216 + 6×32 = 1704，(1920−1704)/2 = 108。 */
    private static final int MARGIN = 108;
    private static final int RIGHT = 1920 - MARGIN;
    private static final int KIND_Y = 40;
    private static final int KIND_H = 52;
    private static final int FILTER_Y = 116;
    private static final int FILTER_H = 44;
    /** 筛选行高 44，行间留白 28。 */
    private static final int FILTER_PITCH = 72;
    private static final int LABEL_W = 96;
    private static final int CHIP_GAP = 12;
    /** 筛选展开时海报区起点。末行底边 376，再留 64。 */
    private static final int GRID_TOP = 440;
    /** 筛选收起后，海报紧挨类别行。 */
    private static final int GRID_FOLDED = 120;
    private static final int COLS = 7;
    private static final int CARD_W = 216;
    private static final int CARD_H = 288;
    private static final int FOCUS_W = 240;
    private static final int FOCUS_H = 320;
    private static final int GAP = 32;
    private static final int PITCH = CARD_W + GAP;
    /** 海报 288，标题约落到 +340，再留出到下一张海报的空隙。 */
    private static final int ROW_PITCH = 408;
    private static final float POSTER_RADIUS = 16f;
    private static final int ZONE_KIND = 0;
    private static final int ZONE_FILTER = 1;
    private static final int ZONE_GRID = 2;
    private static final int KEEP_ROWS = 5;
    private static final float REST_SCALE = CARD_W / (float) FOCUS_W;

    interface Pick {
        void onPick(LauncherContent.Card card);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final String empty;
    private final Map<String, Bitmap> posters = new HashMap<String, Bitmap>();
    private final HashSet<String> loading = new HashSet<String>();
    private final int[] picks = new int[4];
    private final float[] chipScroll = new float[5];
    private final float[] chipScrollTarget = new float[5];
    private final float[] pill = new float[4];
    private final float[] pillTarget = new float[4];
    private final ArrayList<Tile> tiles = new ArrayList<Tile>();
    private final ArrayList<Row> rows = new ArrayList<Row>();
    private final CatalogChrome chrome;
    private final FrameLayout clipHost;
    private final FrameLayout gridHost;
    private final View cover;
    private final TextView emptyView;

    private Pick pick;
    private boolean open;
    private int zone = ZONE_KIND;
    private int kind;
    private int filterRow;
    private int gridRow;
    private int gridCol;
    private float gridScroll;
    private float gridScrollTarget;
    private float focusX;
    private float focusY;
    private float focusWeight;
    private float pillWeight;
    /** 0 筛选展开，1 收起。焦点在海报第二行及以下时收起。 */
    private float filterFold;
    private float filterFoldTarget;
    private FrameMotion motion;
    private long motionStamp;
    private boolean chaining;
    private final Chase[] chipChase = new Chase[5];
    private final Chase pillX = new Chase();
    private final Chase pillY = new Chase();
    private final Chase pillW = new Chase();
    private final Chase pillH = new Chase();
    private final Chase pillFade = new Chase();
    private final Chase focusCol = new Chase();
    private final Chase focusRow = new Chase();
    private final Chase focusFade = new Chase();
    private final Chase scrollChase = new Chase();
    private final Chase foldChase = new Chase();
    private int filterAlpha = 255;
    private boolean posterArmed;
    private int requestToken;
    private boolean settled;
    private boolean loadingMore;
    private int total;
    private int fetched;
    private LauncherContent.Card[] films = new LauncherContent.Card[0];
    private float drawnFold = Float.NaN;
    private float drawnPillWeight = Float.NaN;
    private final float[] drawnChipScroll = new float[5];
    private final float[] drawnPill = new float[4];
    private final Runnable loadLater = new Runnable() {
        @Override
        public void run() {
            load(0, false);
        }
    };

    CatalogBoard(Context context) {
        super(context);
        empty = Text.of(context, BuildConfig.DOUBAN_API_KEY.isEmpty()
                ? R.string.catalog_not_configured : R.string.catalog_empty);
        setBackgroundColor(PAGE);
        setVisibility(GONE);
        setClipChildren(false);
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        for (int i = 0; i < chipChase.length; i++) {
            chipChase[i] = new Chase();
        }
        clipHost = new FrameLayout(context);
        clipHost.setClipChildren(true);
        addView(clipHost, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        gridHost = new FrameLayout(context);
        gridHost.setClipChildren(false);
        clipHost.addView(gridHost, new LayoutParams(LayoutParams.MATCH_PARENT, KEEP_ROWS * ROW_PITCH + 48));
        cover = new View(context);
        cover.setBackgroundColor(PAGE);
        cover.setLayerType(LAYER_TYPE_HARDWARE, null);
        addView(cover, new LayoutParams(LayoutParams.MATCH_PARENT, GRID_TOP));
        chrome = new CatalogChrome(context);
        chrome.setLayerType(LAYER_TYPE_HARDWARE, null);
        addView(chrome, new LayoutParams(LayoutParams.MATCH_PARENT, GRID_TOP));
        emptyView = new TextView(context);
        emptyView.setText(empty);
        emptyView.setTextColor(REST);
        emptyView.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 28);
        emptyView.setTypeface(medium);
        emptyView.setIncludeFontPadding(false);
        emptyView.setVisibility(GONE);
        addView(emptyView, LauncherScreen.params(MARGIN, GRID_TOP + 20, 800, 40));
        for (int i = 0; i < KEEP_ROWS; i++) {
            rows.add(new Row(context));
        }
    }

    void setPick(Pick next) {
        pick = next;
    }

    boolean isOpen() {
        return open;
    }

    void open() {
        open = true;
        setVisibility(VISIBLE);
        zone = ZONE_KIND;
        kind = FilmCatalog.SERIES;
        filterRow = 0;
        gridRow = 0;
        gridCol = 0;
        gridScroll = 0f;
        gridScrollTarget = 0f;
        focusX = 0f;
        focusY = 0f;
        focusWeight = 0f;
        filterFold = 0f;
        filterFoldTarget = 0f;
        for (int i = 0; i < picks.length; i++) {
            picks[i] = 0;
        }
        for (int i = 0; i < chipScroll.length; i++) {
            chipScroll[i] = 0f;
            chipScrollTarget[i] = 0f;
        }
        stopMotion();
        placePill(0, 0, pill);
        System.arraycopy(pill, 0, pillTarget, 0, 4);
        pillWeight = 1f;
        snapChases();
        films = new LauncherContent.Card[0];
        settled = false;
        loadingMore = false;
        total = 0;
        fetched = 0;
        clearPosterViews();
        PosterFace.recycleAll(posters);
        loading.clear();
        removeCallbacks(loadLater);
        load(0, false);
        markChromeDirty();
        applyMotion();
    }

    void close() {
        open = false;
        setVisibility(GONE);
        requestToken++;
        stopMotion();
        removeCallbacks(loadLater);
        clearPosterViews();
        PosterFace.recycleAll(posters);
        loading.clear();
        hideTiles();
    }

    void noteCoveredByPlayback() {
    }

    boolean resumeAfterPlayback() {
        if (!open && films.length == 0 && !settled) {
            return false;
        }
        open = true;
        setVisibility(VISIBLE);
        markChromeDirty();
        applyMotion();
        return true;
    }

    boolean onKey(int keyCode, int repeat) {
        if (!open) {
            return false;
        }
        if (repeat > 0 && keyCode == KeyEvent.KEYCODE_BACK) {
            return true;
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
                if (zone == ZONE_KIND) {
                    return false;
                }
                backToKind();
                return true;
            default:
                return true;
        }
    }

    private void backToKind() {
        zone = ZONE_KIND;
        filterRow = 0;
        gridRow = 0;
        gridCol = 0;
        gridScrollTarget = 0f;
        revealChip(0, kind);
        settleMotion();
    }

    private void move(int dx, int dy, boolean repeat) {
        boolean moved;
        if (zone == ZONE_KIND) {
            moved = moveKind(dx, dy);
        } else if (zone == ZONE_FILTER) {
            moved = moveFilter(dx, dy);
        } else {
            moved = moveGrid(dx, dy);
        }
        if (moved) {
            settleMotion(repeat);
        }
    }

    private boolean moveKind(int dx, int dy) {
        if (dy > 0) {
            zone = ZONE_FILTER;
            filterRow = 0;
            revealChip(1, picks[0]);
            return true;
        }
        if (dx == 0) {
            return false;
        }
        int next = kind + dx;
        if (next < 0 || next >= FilmCatalog.kindCount()) {
            return false;
        }
        kind = next;
        for (int i = 0; i < picks.length; i++) {
            picks[i] = 0;
        }
        for (int i = 1; i < chipScroll.length; i++) {
            chipScroll[i] = 0f;
            chipScrollTarget[i] = 0f;
        }
        revealChip(0, kind);
        schedule();
        return true;
    }

    private boolean moveFilter(int dx, int dy) {
        FilmCatalog.Row[] rows = FilmCatalog.rows(kind);
        if (dy < 0) {
            if (filterRow == 0) {
                zone = ZONE_KIND;
                revealChip(0, kind);
            } else {
                filterRow -= 1;
                revealChip(filterRow + 1, picks[filterRow]);
            }
            return true;
        }
        if (dy > 0) {
            if (filterRow >= rows.length - 1) {
                if (films.length == 0) {
                    return false;
                }
                zone = ZONE_GRID;
                keepGridVisible();
                return true;
            }
            filterRow += 1;
            revealChip(filterRow + 1, picks[filterRow]);
            return true;
        }
        if (dx == 0) {
            return false;
        }
        int next = picks[filterRow] + dx;
        if (next < 0 || next >= rows[filterRow].choices.length) {
            return false;
        }
        picks[filterRow] = next;
        revealChip(filterRow + 1, next);
        schedule();
        return true;
    }

    private boolean moveGrid(int dx, int dy) {
        int rows = rowCount();
        if (rows == 0) {
            if (dy < 0) {
                zone = ZONE_FILTER;
                filterRow = FilmCatalog.rows(kind).length - 1;
                revealChip(filterRow + 1, picks[filterRow]);
                return true;
            }
            return false;
        }
        if (dy < 0 && gridRow == 0) {
            zone = ZONE_FILTER;
            filterRow = FilmCatalog.rows(kind).length - 1;
            revealChip(filterRow + 1, picks[filterRow]);
            return true;
        }
        if (dx < 0 && gridCol == 0) {
            return false;
        }
        int cols = colsInRow(gridRow);
        if (dx > 0 && gridCol >= cols - 1) {
            return false;
        }
        if (dy > 0 && gridRow >= rows - 1) {
            maybeMore();
            return false;
        }
        gridCol += dx;
        gridRow += dy;
        if (gridRow < 0) {
            gridRow = 0;
        }
        if (gridRow >= rowCount()) {
            gridRow = rowCount() - 1;
        }
        int here = colsInRow(gridRow);
        if (gridCol >= here) {
            gridCol = here - 1;
        }
        if (gridCol < 0) {
            gridCol = 0;
        }
        keepGridVisible();
        ensureVisible();
        if (dy > 0) {
            maybeMore();
        }
        return true;
    }

    private void confirm() {
        if (zone != ZONE_GRID || pick == null) {
            return;
        }
        LauncherContent.Card card = cardAt(gridRow, gridCol);
        if (card != null) {
            pick.onPick(card);
        }
    }

    private void schedule() {
        settled = false;
        // 换筛选时先留着上一屏海报，等新结果到了再换，避免中间空一截。
        requestToken++;
        gridRow = 0;
        gridCol = 0;
        gridScroll = 0f;
        gridScrollTarget = 0f;
        focusX = 0f;
        focusY = 0f;
        total = 0;
        fetched = 0;
        loadingMore = false;
        removeCallbacks(loadLater);
        postDelayed(loadLater, 280);
        snapChases();
        markChromeDirty();
        applyMotion();
    }

    private void load(final int start, final boolean more) {
        final int token = more ? requestToken : ++requestToken;
        final int wanted = kind;
        final int[] chosen = picks.clone();
        if (more) {
            loadingMore = true;
        }
        Tasks.io("catalog", new Runnable() {
            @Override
            public void run() {
                final FilmCatalog.Page page = BuildConfig.DOUBAN_API_KEY.isEmpty()
                        ? FilmCatalog.page("")
                        : FilmCatalog.page(DoubanArt.recommendBody(FilmCatalog.url(wanted, chosen, start)));
                post(new Runnable() {
                    @Override
                    public void run() {
                        if (!open || token != requestToken) {
                            return;
                        }
                        if (more && page.cards.length == 0) {
                            loadingMore = false;
                            total = films.length;
                            settled = true;
                            applyMotion();
                            return;
                        }
                        if (more) {
                            loadingMore = false;
                            films = join(films, page.cards);
                        } else {
                            films = page.cards;
                        }
                        fetched = start + 20;
                        total = page.total;
                        settled = true;
                        ensureVisible();
                        if (zone == ZONE_GRID) {
                            float before = gridScrollTarget;
                            keepGridVisible();
                            if (gridScrollTarget != before) {
                                settleMotion();
                            }
                        }
                        applyMotion();
                    }
                });
            }
        });
    }

    private void maybeMore() {
        if (loadingMore || !settled || films.length == 0 || fetched >= total) {
            return;
        }
        if (gridRow < rowCount() - 2) {
            return;
        }
        load(fetched, true);
    }

    private static LauncherContent.Card[] join(LauncherContent.Card[] first, LauncherContent.Card[] second) {
        if (second == null || second.length == 0) {
            return first;
        }
        List<LauncherContent.Card> all = new ArrayList<LauncherContent.Card>();
        if (first != null) {
            for (int i = 0; i < first.length; i++) {
                all.add(first[i]);
            }
        }
        for (int i = 0; i < second.length; i++) {
            all.add(second[i]);
        }
        return all.toArray(new LauncherContent.Card[all.size()]);
    }

    private void ensureVisible() {
        int rows = rowCount();
        int first = Math.max(0, gridRow - 1);
        int last = Math.min(rows - 1, gridRow + 2);
        for (int row = last; row >= first; row--) {
            int cols = colsInRow(row);
            for (int col = cols - 1; col >= 0; col--) {
                requestPoster(cardAt(row, col));
            }
        }
    }

    private void requestPoster(LauncherContent.Card card) {
        if (card == null || card.picture == null || card.picture.length() == 0) {
            return;
        }
        final String picture = card.picture;
        if (posters.get(picture) != null || !loading.add(picture)) {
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

    private void armPoster() {
        if (posterArmed) {
            return;
        }
        posterArmed = true;
        postOnAnimation(new Runnable() {
            @Override
            public void run() {
                posterArmed = false;
                bindVisiblePosters();
            }
        });
    }

    private void applyMotion() {
        if (chromeDirty()) {
            chrome.invalidate();
            rememberChrome();
        }
        layoutTiles();
    }

    private boolean chromeDirty() {
        if (Float.isNaN(drawnFold) || drawnFold != filterFold || drawnPillWeight != pillWeight) {
            return true;
        }
        for (int i = 0; i < chipScroll.length; i++) {
            if (drawnChipScroll[i] != chipScroll[i]) {
                return true;
            }
        }
        for (int i = 0; i < pill.length; i++) {
            if (drawnPill[i] != pill[i]) {
                return true;
            }
        }
        return false;
    }

    private void rememberChrome() {
        drawnFold = filterFold;
        drawnPillWeight = pillWeight;
        System.arraycopy(chipScroll, 0, drawnChipScroll, 0, chipScroll.length);
        System.arraycopy(pill, 0, drawnPill, 0, pill.length);
    }

    private void markChromeDirty() {
        drawnFold = Float.NaN;
    }

    private void layoutTiles() {
        float origin = gridOrigin(filterFold);
        float clipTop = Math.max(KIND_Y + KIND_H + 4f, origin - 24f);
        int coverH = Math.round(clipTop);
        if (cover.getLayoutParams().height != coverH) {
            cover.setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, coverH));
        }
        int chromeH = filterFold > 0.98f ? GRID_FOLDED : GRID_TOP;
        if (chrome.getLayoutParams().height != chromeH) {
            chrome.setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, chromeH));
        }
        emptyView.setY(origin + 20f);
        boolean showEmpty = settled && films.length == 0;
        emptyView.setVisibility(showEmpty ? VISIBLE : GONE);
        if (showEmpty || films.length == 0) {
            hideTiles();
            gridHost.setTranslationY(0f);
            return;
        }
        int rowCount = rowCount();
        int first = Math.max(0, (int) Math.floor(gridScroll / ROW_PITCH) - 1);
        int last = Math.min(rowCount - 1, first + KEEP_ROWS - 1);
        for (int i = 0; i < rows.size(); i++) {
            int bound = rows.get(i).row;
            if (bound >= 0 && (bound < first || bound > last)) {
                rows.get(i).hide();
            }
        }
        for (int row = first; row <= last; row++) {
            rowSlot(row).bind(row, (row - first) * ROW_PITCH);
        }
        float cacheY = origin + first * ROW_PITCH - gridScroll - 20f;
        if (gridHost.getTranslationY() != cacheY) {
            gridHost.setTranslationY(cacheY);
        }
    }

    private void bindVisiblePosters() {
        for (int i = 0; i < tiles.size(); i++) {
            tiles.get(i).refreshPoster();
        }
    }

    private void hideTiles() {
        for (int i = 0; i < rows.size(); i++) {
            rows.get(i).hide();
        }
    }

    /** 还在窗口里的行继续用原来的那一层，竖滑时只补进新进来的一行。 */
    private Row rowSlot(int filmRow) {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).row == filmRow) {
                return rows.get(i);
            }
        }
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).row < 0) {
                return rows.get(i);
            }
        }
        return rows.get(0);
    }

    private void clearPosterViews() {
        for (int i = 0; i < tiles.size(); i++) {
            tiles.get(i).clearPoster();
        }
    }

    private void drawFocusPill(Canvas canvas) {
        if (pillWeight < 0.04f || pill[2] <= 0f) {
            return;
        }
        float clipLeft = pill[1] + pill[3] / 2f < FILTER_Y ? MARGIN : MARGIN + LABEL_W;
        canvas.save();
        canvas.clipRect(clipLeft, 0, RIGHT, gridOrigin(filterFold));
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(ACCENT);
        float fade = pill[1] >= FILTER_Y - 4f ? (1f - filterFold) : 1f;
        paint.setAlpha(Math.round(255f * pillWeight * fade));
        float radius = pill[3] / 2f;
        canvas.drawRoundRect(new RectF(pill[0], pill[1], pill[0] + pill[2], pill[1] + pill[3]), radius, radius, paint);
        paint.setAlpha(255);
        canvas.restore();
    }

    private void drawKind(Canvas canvas) {
        float y = KIND_Y;
        canvas.save();
        canvas.clipRect(MARGIN, y, RIGHT, y + KIND_H);
        canvas.translate(MARGIN - chipScroll[0], y);
        float x = 0f;
        for (int i = 0; i < FilmCatalog.kindCount(); i++) {
            float screen = MARGIN - chipScroll[0] + x;
            x = drawChip(canvas, FilmCatalog.kindName(i), x, 0f, KIND_H, 30, kind == i, screen, y) + CHIP_GAP;
        }
        canvas.restore();
    }

    private void drawFilters(Canvas canvas) {
        if (filterFold > 0.98f) {
            return;
        }
        float shift = (GRID_TOP - GRID_FOLDED) * filterFold;
        float origin = gridOrigin(filterFold);
        canvas.save();
        canvas.clipRect(0, KIND_Y + KIND_H + 8, RIGHT, origin);
        filterAlpha = filterFold > 0.02f ? Math.round(255f * (1f - filterFold)) : 255;
        FilmCatalog.Row[] rows = FilmCatalog.rows(kind);
        for (int r = 0; r < rows.length; r++) {
            float y = FILTER_Y + r * FILTER_PITCH - shift;
            paint.setTextAlign(Paint.Align.LEFT);
            paint.setTextSize(24);
            paint.setColor(ink(REST));
            canvas.drawText(rows[r].name, MARGIN, y + 30, paint);
            canvas.save();
            canvas.clipRect(MARGIN + LABEL_W, y, RIGHT, y + FILTER_H);
            canvas.translate(MARGIN + LABEL_W - chipScroll[r + 1], y);
            float x = 0f;
            for (int i = 0; i < rows[r].choices.length; i++) {
                float screen = MARGIN + LABEL_W - chipScroll[r + 1] + x;
                x = drawChip(canvas, rows[r].choices[i].name, x, 0f, FILTER_H, 24, picks[r] == i, screen, y) + CHIP_GAP;
            }
            canvas.restore();
        }
        filterAlpha = 255;
        canvas.restore();
    }

    private float drawChip(Canvas canvas, String text, float x, float y, float height, float textSize,
                           boolean on, float screenX, float screenY) {
        paint.setTextSize(textSize);
        float width = Math.max(height + 24f, paint.measureText(text) + 36f);
        boolean rowLit = pillOnRow(screenY, height);
        if (on && !rowLit) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(ink(Color.WHITE));
            canvas.drawRoundRect(new RectF(x, y, x + width, y + height), height / 2f, height / 2f, paint);
        }
        boolean lit = pillCovers(screenX, screenY, width, height);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setColor(ink(lit ? Color.WHITE : on && !rowLit ? INK : REST));
        paint.setTypeface(medium);
        Paint.FontMetrics metrics = paint.getFontMetrics();
        canvas.drawText(text, x + width / 2f, y + height / 2f - (metrics.ascent + metrics.descent) / 2f, paint);
        return x + width;
    }

    private String caption(LauncherContent.Card card) {
        String name = card == null || card.title == null ? "" : card.title;
        String year = card == null || card.year == null ? "" : card.year.trim();
        if (year.length() == 0 || name.contains(year)) {
            return name;
        }
        return name + " " + year;
    }

    private void revealChip(int row, int index) {
        float origin = row == 0 ? MARGIN : MARGIN + LABEL_W;
        float window = RIGHT - origin;
        float left = 0f;
        for (int i = 0; i < index; i++) {
            left += chipWidth(row, i) + CHIP_GAP;
        }
        float right = left + chipWidth(row, index);
        float scroll = chipScroll[row];
        if (left < scroll) {
            scroll = left;
        }
        if (right - scroll > window) {
            scroll = right - window;
        }
        chipScrollTarget[row] = Math.max(0f, scroll);
    }

    private float chipWidth(int row, int index) {
        String text;
        float textSize;
        float height;
        if (row == 0) {
            text = FilmCatalog.kindName(index);
            textSize = 30;
            height = KIND_H;
        } else {
            FilmCatalog.Row filter = FilmCatalog.rows(kind)[row - 1];
            text = filter.choices[index].name;
            textSize = 24;
            height = FILTER_H;
        }
        paint.setTextSize(textSize);
        return Math.max(height + 24f, paint.measureText(text) + 36f);
    }

    /**
     * 焦点停在第一行海报的初始高度。还能往下滚时，用滚动把当前行送到这条线上；
     * 滚到列表底部后不再留空，焦点才顺着往下移。
     */
    private void keepGridVisible() {
        syncFold();
        float origin = gridOrigin(filterFoldTarget);
        float desired = origin + gridRow * ROW_PITCH - GRID_TOP;
        float maxScroll = 0f;
        int rows = rowCount();
        if (rows > 0) {
            float lastBottom = (rows - 1) * ROW_PITCH + FOCUS_H + 72;
            maxScroll = origin + lastBottom - (1080f - 12f);
            if (maxScroll < 0f) {
                maxScroll = 0f;
            }
        }
        if (desired < 0f) {
            desired = 0f;
        }
        if (desired > maxScroll) {
            desired = maxScroll;
        }
        gridScrollTarget = desired;
    }

    private void placePill(int row, int index, float[] dest) {
        float origin = row == 0 ? MARGIN : MARGIN + LABEL_W;
        float left = origin - chipScrollTarget[row];
        for (int i = 0; i < index; i++) {
            left += chipWidth(row, i) + CHIP_GAP;
        }
        dest[0] = left;
        dest[1] = row == 0 ? KIND_Y : FILTER_Y + (row - 1) * FILTER_PITCH;
        dest[2] = chipWidth(row, index);
        dest[3] = row == 0 ? KIND_H : FILTER_H;
    }

    private void syncFold() {
        filterFoldTarget = zone == ZONE_GRID && gridRow >= 1 ? 1f : 0f;
    }

    private float gridOrigin(float fold) {
        return GRID_TOP + (GRID_FOLDED - GRID_TOP) * fold;
    }

    private void settleMotion() {
        settleMotion(false);
    }

    private void settleMotion(boolean repeat) {
        syncFold();
        if (zone != ZONE_GRID) {
            int row = zone == ZONE_KIND ? 0 : filterRow + 1;
            int index = zone == ZONE_KIND ? kind : picks[filterRow];
            placePill(row, index, pillTarget);
        }
        boolean onGrid = zone == ZONE_GRID;
        for (int i = 0; i < chipChase.length; i++) {
            chipChase[i].value = chipScroll[i];
            chipChase[i].aim(chipScrollTarget[i]);
        }
        pillX.value = pill[0];
        pillY.value = pill[1];
        pillW.value = pill[2];
        pillH.value = pill[3];
        pillFade.value = pillWeight;
        pillX.aim(pillTarget[0]);
        pillY.aim(pillTarget[1]);
        pillW.aim(pillTarget[2]);
        pillH.aim(pillTarget[3]);
        pillFade.aim(onGrid ? 0f : 1f);
        focusCol.value = focusX;
        focusRow.value = focusY;
        focusFade.value = focusWeight;
        focusCol.aim(onGrid ? gridCol : focusX);
        focusRow.aim(onGrid ? gridRow : focusY);
        focusFade.aim(onGrid ? 1f : 0f);
        scrollChase.value = gridScroll;
        foldChase.value = filterFold;
        scrollChase.aim(gridScrollTarget);
        foldChase.aim(filterFoldTarget);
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
                float slide = chaining ? 420f : Chase.SLIDE;
                boolean moving = false;
                for (int i = 0; i < chipChase.length; i++) {
                    moving |= chipChase[i].step(dt, focus);
                    chipScroll[i] = chipChase[i].value;
                }
                moving |= pillX.step(dt, focus);
                moving |= pillY.step(dt, focus);
                moving |= pillW.step(dt, focus);
                moving |= pillH.step(dt, focus);
                moving |= pillFade.step(dt, focus);
                moving |= focusCol.step(dt, focus);
                moving |= focusRow.step(dt, focus);
                moving |= focusFade.step(dt, focus);
                moving |= scrollChase.step(dt, slide);
                moving |= foldChase.step(dt, slide);
                pill[0] = pillX.value;
                pill[1] = pillY.value;
                pill[2] = pillW.value;
                pill[3] = pillH.value;
                pillWeight = pillFade.value;
                focusX = focusCol.value;
                focusY = focusRow.value;
                focusWeight = focusFade.value;
                gridScroll = scrollChase.value;
                filterFold = foldChase.value;
                applyMotion();
                return moving;
            }

            @Override
            void onEnd() {
                if (motion != this) {
                    return;
                }
                motion = null;
                chaining = false;
                snapToTargets();
                applyMotion();
            }
        };
        motion.start();
    }

    private void snapChases() {
        for (int i = 0; i < chipChase.length; i++) {
            chipChase[i].snap(chipScroll[i]);
        }
        pillX.snap(pill[0]);
        pillY.snap(pill[1]);
        pillW.snap(pill[2]);
        pillH.snap(pill[3]);
        pillFade.snap(pillWeight);
        focusCol.snap(focusX);
        focusRow.snap(focusY);
        focusFade.snap(focusWeight);
        scrollChase.snap(gridScroll);
        foldChase.snap(filterFold);
    }

    private void snapToTargets() {
        System.arraycopy(chipScrollTarget, 0, chipScroll, 0, chipScroll.length);
        pill[0] = pillTarget[0];
        pill[1] = pillTarget[1];
        pill[2] = pillTarget[2];
        pill[3] = pillTarget[3];
        pillWeight = zone == ZONE_GRID ? 0f : 1f;
        if (zone == ZONE_GRID) {
            focusX = gridCol;
            focusY = gridRow;
            focusWeight = 1f;
        } else {
            focusWeight = 0f;
        }
        gridScroll = gridScrollTarget;
        filterFold = filterFoldTarget;
        snapChases();
    }

    private void stopMotion() {
        if (motion != null) {
            motion.stop();
            motion = null;
        }
        chaining = false;
    }

    private int ink(int color) {
        if (filterAlpha >= 255) {
            return color;
        }
        int alpha = ((color >>> 24) * filterAlpha) / 255;
        return (color & 0x00ffffff) | (alpha << 24);
    }

    private boolean pillOnRow(float screenY, float height) {
        if (pillWeight < 0.25f) {
            return false;
        }
        float mid = screenY + height / 2f;
        return mid >= pill[1] - 6f && mid <= pill[1] + pill[3] + 6f;
    }

    private boolean pillCovers(float screenX, float screenY, float width, float height) {
        if (pillWeight < 0.25f) {
            return false;
        }
        float cx = screenX + width / 2f;
        float cy = screenY + height / 2f;
        return cx >= pill[0] && cx <= pill[0] + pill[2] && cy >= pill[1] && cy <= pill[1] + pill[3];
    }

    private float focusNear(int col, int row) {
        float dx = Math.abs(col - focusX);
        float dy = Math.abs(row - focusY);
        if (dx >= 1f || dy >= 1f) {
            return 0f;
        }
        return focusWeight * (1f - dx) * (1f - dy);
    }

    private int blend(int from, int to, float amount) {
        float t = amount < 0f ? 0f : amount > 1f ? 1f : amount;
        int fr = (from >> 16) & 0xff;
        int fg = (from >> 8) & 0xff;
        int fb = from & 0xff;
        int tr = (to >> 16) & 0xff;
        int tg = (to >> 8) & 0xff;
        int tb = to & 0xff;
        return Color.rgb(
                Math.round(fr + (tr - fr) * t),
                Math.round(fg + (tg - fg) * t),
                Math.round(fb + (tb - fb) * t));
    }

    private int rowCount() {
        if (films.length == 0) {
            return 0;
        }
        return (films.length + COLS - 1) / COLS;
    }

    private int colsInRow(int row) {
        int start = row * COLS;
        if (start >= films.length) {
            return 0;
        }
        return Math.min(COLS, films.length - start);
    }

    private LauncherContent.Card cardAt(int row, int col) {
        int index = row * COLS + col;
        if (index < 0 || index >= films.length) {
            return null;
        }
        return films[index];
    }

    private final class CatalogChrome extends View {
        CatalogChrome(Context context) {
            super(context);
            setWillNotDraw(false);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            filterAlpha = 255;
            paint.setTypeface(medium);
            drawFocusPill(canvas);
            drawKind(canvas);
            drawFilters(canvas);
        }
    }

    private final class Row {
        final FrameLayout host;
        final Tile[] cells = new Tile[COLS];
        int row = -1;
        float lastY = Float.NaN;
        float lastZ = -1f;

        Row(Context context) {
            host = new FrameLayout(context);
            host.setClipChildren(false);
            host.setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, ROW_PITCH + 24));
            gridHost.addView(host);
            for (int i = 0; i < COLS; i++) {
                cells[i] = new Tile(context, host);
                tiles.add(cells[i]);
            }
            hide();
        }

        void bind(int next, float y) {
            row = next;
            if (lastY != y) {
                host.setY(y);
                lastY = y;
            }
            if (host.getVisibility() != VISIBLE) {
                host.setVisibility(VISIBLE);
            }
            int cols = colsInRow(next);
            Tile raised = null;
            float best = 0f;
            for (int col = 0; col < COLS; col++) {
                if (col < cols) {
                    int index = next * COLS + col;
                    cells[col].bind(index, films[index]);
                    cells[col].place(col);
                    float near = focusNear(col, next);
                    if (near > best) {
                        best = near;
                        raised = cells[col];
                    }
                } else if (cells[col].index >= 0) {
                    cells[col].hide();
                }
            }
            if (raised != null) {
                raised.raise();
            }
        }

        void hide() {
            row = -1;
            lastY = Float.NaN;
            lastZ = -1f;
            host.setVisibility(GONE);
            for (int i = 0; i < COLS; i++) {
                cells[i].hide();
            }
        }
    }

    private final class Tile {
        final FrameLayout plate;
        final ImageView art;
        final TextView score;
        final TextView caption;
        final GradientDrawable face;
        final GradientDrawable scoreFace;
        int index = -1;
        String picture = "";
        float lastX = Float.NaN;
        float lastY = Float.NaN;
        float lastScale = Float.NaN;
        float lastCapX = Float.NaN;
        float lastCapY = Float.NaN;
        int lastCapColor = 0;
        float lastZ = -1f;

        Tile(Context context, FrameLayout parent) {
            plate = new FrameLayout(context);
            face = new GradientDrawable();
            face.setColor(POSTER);
            face.setCornerRadius(POSTER_RADIUS);
            plate.setBackground(face);
            plate.setLayoutParams(new LayoutParams(FOCUS_W, FOCUS_H));
            plate.setPivotX(FOCUS_W / 2f);
            plate.setPivotY(FOCUS_H / 2f);
            plate.setScaleX(REST_SCALE);
            plate.setScaleY(REST_SCALE);
            plate.setLayerType(LAYER_TYPE_HARDWARE, null);
            art = new ImageView(context);
            art.setScaleType(ImageView.ScaleType.FIT_XY);
            plate.addView(art, new LayoutParams(FOCUS_W, FOCUS_H));
            score = new TextView(context);
            score.setTextColor(Color.WHITE);
            score.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 22);
            score.setTypeface(medium);
            score.setIncludeFontPadding(false);
            score.setGravity(Gravity.CENTER);
            score.setPadding(10, 0, 10, 0);
            score.setMinWidth(76);
            scoreFace = new GradientDrawable();
            scoreFace.setColor(0xB3000000);
            scoreFace.setCornerRadii(new float[]{0f, 0f, 8f, 8f, 0f, 0f, POSTER_RADIUS, POSTER_RADIUS});
            score.setBackground(scoreFace);
            FrameLayout.LayoutParams scoreParams = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, 42, Gravity.BOTTOM | Gravity.START);
            plate.addView(score, scoreParams);
            caption = new TextView(context);
            caption.setTextColor(REST);
            caption.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 24);
            caption.setTypeface(medium);
            caption.setIncludeFontPadding(false);
            caption.setSingleLine(true);
            caption.setEllipsize(TextUtils.TruncateAt.END);
            caption.setLayoutParams(new LayoutParams(FOCUS_W, 36));
            parent.addView(plate);
            parent.addView(caption);
            hide();
        }

        void bind(int next, LauncherContent.Card card) {
            String nextPicture = card == null || card.picture == null ? "" : card.picture;
            String nextCaption = CatalogBoard.this.caption(card);
            String value = card == null || card.score == null ? "" : card.score;
            if (index != next || !picture.equals(nextPicture)
                    || !nextCaption.contentEquals(caption.getText())
                    || !value.contentEquals(score.getText())) {
                index = next;
                picture = nextPicture;
                caption.setText(nextCaption);
                if (value.length() == 0) {
                    score.setText("");
                    score.setVisibility(GONE);
                } else {
                    score.setText(value);
                    score.setVisibility(VISIBLE);
                }
                refreshPoster();
            }
            if (plate.getVisibility() != VISIBLE) {
                plate.setVisibility(VISIBLE);
            }
            if (caption.getVisibility() != VISIBLE) {
                caption.setVisibility(VISIBLE);
            }
            syncFocus();
        }

        void syncFocus() {
            if (index < 0) {
                return;
            }
            int col = index % COLS;
            int row = index / COLS;
            float near = focusNear(col, row);
            float scale = REST_SCALE + (1f - REST_SCALE) * near;
            if (lastScale != scale) {
                plate.setScaleX(scale);
                plate.setScaleY(scale);
                lastScale = scale;
            }
            float width = CARD_W + (FOCUS_W - CARD_W) * near;
            float height = CARD_H + (FOCUS_H - CARD_H) * near;
            float left = MARGIN + col * PITCH + (CARD_W - width) / 2f;
            float top = 20f + (CARD_H - height) / 2f;
            float capY = top + height + 6f;
            if (lastCapX != left) {
                caption.setX(left);
                lastCapX = left;
            }
            if (lastCapY != capY) {
                caption.setY(capY);
                lastCapY = capY;
            }
            int capW = Math.round(width);
            LayoutParams capParams = (LayoutParams) caption.getLayoutParams();
            if (capParams.width != capW) {
                capParams.width = capW;
                caption.setLayoutParams(capParams);
            }
            int color = blend(REST, Color.WHITE, near);
            if (lastCapColor != color) {
                caption.setTextColor(color);
                lastCapColor = color;
            }
        }

        void raise() {
            plate.bringToFront();
            caption.bringToFront();
        }

        void refreshPoster() {
            if (index < 0) {
                return;
            }
            Bitmap bitmap = picture.length() == 0 ? null : posters.get(picture);
            if (bitmap == null || bitmap.isRecycled()) {
                art.setImageDrawable(null);
                art.setVisibility(GONE);
            } else {
                art.setImageBitmap(bitmap);
                art.setVisibility(VISIBLE);
            }
        }

        void place(int col) {
            float focusLeft = MARGIN + col * PITCH + (CARD_W - FOCUS_W) / 2f;
            float focusTop = 20f + (CARD_H - FOCUS_H) / 2f;
            if (lastX != focusLeft) {
                plate.setX(focusLeft);
                lastX = focusLeft;
            }
            if (lastY != focusTop) {
                plate.setY(focusTop);
                lastY = focusTop;
            }
            syncFocus();
        }

        void hide() {
            index = -1;
            picture = "";
            lastX = Float.NaN;
            lastY = Float.NaN;
            lastScale = Float.NaN;
            lastCapX = Float.NaN;
            lastCapY = Float.NaN;
            lastCapColor = 0;
            lastZ = -1f;
            plate.setScaleX(REST_SCALE);
            plate.setScaleY(REST_SCALE);
            plate.setVisibility(GONE);
            caption.setVisibility(GONE);
        }

        void clearPoster() {
            art.setImageDrawable(null);
        }
    }
}
