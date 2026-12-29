package com.nextv.launcher;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 菜单里「背景」打开的面板。上面选 Pixabay 或 Apple TV；
 * 下面是封面网格，选中哪个就把它下载到本地再设为背景。
 */
final class BackgroundBoard {
    private static final int LEFT = 120;
    private static final int TAB_Y = 150;
    private static final int TAB_W = 220;
    private static final int TAB_H = 72;
    private static final int TAB_GAP = 24;
    private static final int GRID_Y = 250;
    private static final int GRID_PAD = 16;
    private static final int COLS = 4;
    private static final int GAP_X = 40;
    private static final int TILE_W = (1920 - LEFT * 2 - GAP_X * (COLS - 1)) / COLS;
    private static final int TILE_H = TILE_W * 9 / 16;
    private static final int PITCH = TILE_H + 100;
    /** 窗口里只留可见行和上下各一行，竖滑时复用，翻几百个也不挂整表控件。 */
    private static final int KEEP_ROWS = 5;
    private static final int IDLE = 0xFFE4EBF3;
    private static final int BADGE = 0xFF2E7D32;

    private static final int TAB_PIXABAY = 0;
    private static final int TAB_APPLE = 1;

    interface Listener {
        void onBackdropChanged();
    }

    private final LauncherScreen screen;
    private final Fonts fonts;
    private final List<BackdropClip> pixabay = new ArrayList<BackdropClip>();
    private final List<BackdropClip> apple = new ArrayList<BackdropClip>();
    private final List<BackdropClip> videos = new ArrayList<BackdropClip>();
    private final List<Row> rows = new ArrayList<Row>();
    private final List<Tile> incoming = new ArrayList<Tile>();
    private final Chase scrollChase = new Chase();
    private boolean publishing;
    private Listener listener;

    private FrameLayout layer;
    private TextView[] tabs;
    private FrameLayout gridHost;
    private FrameLayout gridContent;
    private View ring;
    private TextView status;

    private boolean open;
    private boolean onTabs = true;
    private boolean chaining;
    private int tab;
    private int focus;
    private int boundFirst;
    private int statusTop = Integer.MIN_VALUE;
    private float scroll;
    private float scrollTarget;
    private FrameMotion scrollMotion;
    private long scrollStamp;
    private int nextPage = 1;
    private boolean more = true;
    private boolean loading;
    private boolean failed;
    private boolean appleLoaded;
    private String downloadKey = "";
    private int downloadPercent;
    private volatile int downloadToken;
    private volatile int loadToken;

    BackgroundBoard(LauncherScreen screen, Fonts fonts) {
        this.screen = screen;
        this.fonts = fonts;
    }

    void setListener(Listener listener) {
        this.listener = listener;
    }

    boolean isOpen() {
        return open;
    }

    void open() {
        ensure();
        open = true;
        onTabs = true;
        tab = currentTab();
        layer.setVisibility(View.VISIBLE);
        layer.setAlpha(0f);
        layer.animate().alpha(1f).setDuration(MenuColumn.MENU_MS).setInterpolator(LauncherScreen.MOTION).start();
        layer.bringToFront();
        showTab();
    }

    void close() {
        open = false;
        stopScrollMotion();
        if (layer != null) {
            layer.animate().cancel();
            layer.setVisibility(View.GONE);
        }
        hideRows();
    }

    /** @return false 表示该关掉面板 */
    boolean onKey(int keyCode, int repeat) {
        if (!open) {
            return false;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_MENU) {
            return false;
        }
        if (onTabs) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT && tab > 0) {
                tab--;
                showTab();
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && tab < tabs.length - 1) {
                tab++;
                showTab();
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && !videos.isEmpty()) {
                onTabs = false;
                paintFocus();
            } else if (isConfirm(keyCode) && repeat == 0) {
                confirmTab();
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (focus % COLS > 0) {
                moveFocus(focus - 1, repeat > 0);
            }
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (focus % COLS < COLS - 1 && focus + 1 < videos.size()) {
                moveFocus(focus + 1, repeat > 0);
            }
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            if (focus < COLS) {
                onTabs = true;
                paintFocus();
            } else {
                moveFocus(focus - COLS, repeat > 0);
            }
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            int below = focus + COLS;
            if (below < videos.size()) {
                moveFocus(below, repeat > 0);
            } else if (row(focus) < row(videos.size() - 1)) {
                moveFocus(videos.size() - 1, repeat > 0);
            } else if (failed) {
                loadMore();
            }
        } else if (isConfirm(keyCode) && repeat == 0) {
            pick(videos.get(focus));
        }
        return true;
    }

    private int currentTab() {
        return HomeBackdrop.videoKey(screen.getContext()).startsWith("pixabay:") ? TAB_PIXABAY : TAB_APPLE;
    }

    private void confirmTab() {
        if (videos.isEmpty()) {
            loadMore();
            return;
        }
        String current = HomeBackdrop.videoKey(screen.getContext());
        if (belongsToTab(current)) {
            HomeBackdrop.useVideo(screen.getContext());
            changed(R.string.background_video_set);
            return;
        }
        onTabs = false;
        paintFocus();
    }

    private boolean belongsToTab(String key) {
        if (key == null || key.length() == 0) {
            return false;
        }
        if (tab == TAB_APPLE) {
            return key.startsWith("apple:");
        }
        return tab == TAB_PIXABAY && key.startsWith("pixabay:");
    }

    private void changed(int message) {
        refreshBadges();
        Notice.brief(screen.getContext(), Text.of(screen.getContext(), message));
        if (listener != null) {
            listener.onBackdropChanged();
        }
    }

    private void showTab() {
        showPlatform();
        refreshBadges();
        paintFocus();
    }

    private void showPlatform() {
        loadToken++;
        loading = false;
        videos.clear();
        if (tab == TAB_APPLE) {
            videos.addAll(apple);
            more = false;
            failed = false;
            if (apple.isEmpty()) {
                rebuildTiles();
                loadApple();
            } else {
                rebuildTiles();
                setStatus(0);
            }
            return;
        }
        videos.addAll(pixabay);
        more = true;
        if (pixabay.isEmpty()) {
            nextPage = 1;
            more = true;
            rebuildTiles();
            loadPixabay();
        } else {
            rebuildTiles();
            setStatus(more ? 0 : R.string.background_end);
        }
    }

    private void paintFocus() {
        for (int i = 0; i < tabs.length; i++) {
            boolean focused = onTabs && i == tab;
            boolean shown = i == tab;
            GradientDrawable face = (GradientDrawable) tabs[i].getBackground();
            face.setColor(focused ? Color.WHITE : shown ? IDLE : 0x33FFFFFF);
            tabs[i].setTextColor(shown ? Color.BLACK : Color.WHITE);
            tabs[i].setAlpha(focused || !onTabs && shown ? 1f : 0.6f);
        }
        boolean grid = !onTabs && focus < videos.size();
        ring.setVisibility(grid ? View.VISIBLE : View.GONE);
        for (int i = 0; i < rows.size(); i++) {
            rows.get(i).paintFocus(grid);
        }
        if (grid) {
            placeRing();
        }
        requestVisibleCovers();
    }

    private void placeRing() {
        if (onTabs || focus >= videos.size()) {
            return;
        }
        int col = focus % COLS;
        int filmRow = row(focus);
        ring.setTranslationX(LEFT + col * (TILE_W + GAP_X) - 8);
        ring.setTranslationY(GRID_PAD + (filmRow - boundFirst) * PITCH - 8);
    }

    private void moveFocus(int index, boolean repeat) {
        if (videos.isEmpty()) {
            return;
        }
        focus = Math.max(0, Math.min(videos.size() - 1, index));
        scrollTarget = Math.max(0, row(focus) - 1) * PITCH;
        paintFocus();
        settleMotion(repeat);
        if (tab == TAB_PIXABAY && more && !loading && row(focus) >= row(videos.size() - 1) - 1) {
            loadPixabay();
        }
    }

    private static int row(int index) {
        return index / COLS;
    }

    private int rowCount() {
        return videos.isEmpty() ? 0 : row(videos.size() - 1) + 1;
    }

    private void loadMore() {
        if (tab == TAB_APPLE) {
            loadApple();
        } else {
            loadPixabay();
        }
    }

    private void loadPixabay() {
        if (loading || !more || tab != TAB_PIXABAY) {
            return;
        }
        if (ApiConfig.PIXABAY_KEY.isEmpty()) {
            more = false;
            setStatus(R.string.background_not_configured);
            return;
        }
        loading = true;
        failed = false;
        setStatus(R.string.background_loading);
        final int page = nextPage;
        final int token = ++loadToken;
        Tasks.io("pixabay-page", new Runnable() {
            @Override
            public void run() {
                final PixabayVideos.Page result = PixabayVideos.fetch(page);
                screen.post(new Runnable() {
                    @Override
                    public void run() {
                        loadedPixabay(token, page, result);
                    }
                });
            }
        });
    }

    private void loadedPixabay(int token, int page, PixabayVideos.Page result) {
        if (token != loadToken) {
            return;
        }
        loading = false;
        if (result.error != null) {
            failed = true;
            if (tab == TAB_PIXABAY) {
                setStatus(videos.isEmpty() ? R.string.background_failed_first : R.string.background_failed_more);
            }
            return;
        }
        nextPage = page + 1;
        more = result.more;
        for (int i = 0; i < result.videos.size(); i++) {
            pixabay.add(BackdropClip.pixabay(result.videos.get(i)));
        }
        if (tab != TAB_PIXABAY) {
            return;
        }
        int keep = focus;
        boolean stay = !onTabs && !videos.isEmpty();
        videos.clear();
        videos.addAll(pixabay);
        if (stay) {
            focus = Math.max(0, Math.min(videos.size() - 1, keep));
            scrollTarget = Math.max(0, row(focus) - 1) * PITCH;
            layoutTiles();
        } else {
            rebuildTiles();
        }
        if (videos.isEmpty()) {
            setStatus(R.string.background_empty);
        } else {
            setStatus(more ? 0 : R.string.background_end);
        }
        refreshBadges();
        paintFocus();
    }

    private void loadApple() {
        if (loading || appleLoaded && !apple.isEmpty()) {
            return;
        }
        loading = true;
        failed = false;
        setStatus(R.string.background_loading);
        final int token = ++loadToken;
        final File cache = new File(screen.getContext().getCacheDir(), "aerial");
        Tasks.io("apple-aerial", new Runnable() {
            @Override
            public void run() {
                final AppleAerials.Page cached = AppleAerials.cached(cache);
                if (cached.error == null && !cached.videos.isEmpty()) {
                    screen.post(new Runnable() {
                        @Override
                        public void run() {
                            loadedApple(token, cached);
                        }
                    });
                    AppleAerials.refresh(cache);
                    return;
                }
                screen.post(new Runnable() {
                    @Override
                    public void run() {
                        if (token == loadToken && tab == TAB_APPLE && videos.isEmpty()) {
                            setStatus(R.string.background_loading);
                        }
                    }
                });
                final AppleAerials.Page result = AppleAerials.fetch(cache);
                screen.post(new Runnable() {
                    @Override
                    public void run() {
                        loadedApple(token, result);
                    }
                });
            }
        });
    }

    private void loadedApple(int token, AppleAerials.Page result) {
        if (token != loadToken) {
            return;
        }
        loading = false;
        if (result.error != null) {
            failed = true;
            if (tab == TAB_APPLE) {
                setStatus(R.string.background_failed_first);
            }
            return;
        }
        apple.clear();
        apple.addAll(result.videos);
        appleLoaded = true;
        more = false;
        if (tab != TAB_APPLE) {
            return;
        }
        videos.clear();
        videos.addAll(apple);
        rebuildTiles();
        setStatus(videos.isEmpty() ? R.string.background_empty : 0);
        refreshBadges();
        paintFocus();
    }

    private void rebuildTiles() {
        ensureRows();
        focus = 0;
        snapScroll();
        layoutTiles();
    }

    private void setStatus(int text) {
        status.setText(text == 0 ? "" : Text.of(screen.getContext(), text));
        placeStatus();
    }

    private void placeStatus() {
        int rowsCount = rowCount();
        int top = GRID_PAD + (rowsCount - boundFirst) * PITCH + (rowsCount == 0 ? 40 : 0);
        if (statusTop == top) {
            return;
        }
        statusTop = top;
        FrameLayout.LayoutParams at = (FrameLayout.LayoutParams) status.getLayoutParams();
        at.topMargin = top;
        status.setLayoutParams(at);
    }

    private void ensureRows() {
        while (rows.size() < KEEP_ROWS) {
            rows.add(new Row());
        }
    }

    /** 还在窗口里的行继续用原来的那一层，竖滑时只补进新进来的一行。 */
    private void layoutTiles() {
        ensureRows();
        if (videos.isEmpty()) {
            hideRows();
            boundFirst = 0;
            gridContent.setTranslationY(0f);
            placeStatus();
            return;
        }
        int first = Math.max(0, (int) Math.floor(scroll / PITCH) - 1);
        int last = Math.min(rowCount() - 1, first + KEEP_ROWS - 1);
        for (int i = 0; i < rows.size(); i++) {
            int bound = rows.get(i).row;
            if (bound >= 0 && (bound < first || bound > last)) {
                rows.get(i).hide();
            }
        }
        for (int filmRow = first; filmRow <= last; filmRow++) {
            rowSlot(filmRow).bind(filmRow, GRID_PAD + (filmRow - first) * PITCH);
        }
        boundFirst = first;
        applyShift();
        placeStatus();
        if (!onTabs) {
            placeRing();
        }
        requestVisibleCovers();
    }

    private void applyShift() {
        float shift = boundFirst * PITCH - scroll;
        if (gridContent.getTranslationY() != shift) {
            gridContent.setTranslationY(shift);
        }
    }

    private void syncBoundRows() {
        int first = videos.isEmpty() ? 0 : Math.max(0, (int) Math.floor(scroll / PITCH) - 1);
        if (first != boundFirst) {
            layoutTiles();
        } else {
            applyShift();
        }
    }

    /** 后进先出：先排远处的行，最后排焦点行，眼前的封面先出来。 */
    private void requestVisibleCovers() {
        int center = onTabs ? 0 : row(focus);
        for (int dist = KEEP_ROWS; dist >= 0; dist--) {
            requestRow(center - dist);
            if (dist != 0) {
                requestRow(center + dist);
            }
        }
    }

    private void requestRow(int filmRow) {
        if (filmRow < 0) {
            return;
        }
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).row == filmRow) {
                rows.get(i).requestCovers();
                return;
            }
        }
    }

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
        Row slot = new Row();
        rows.add(slot);
        return slot;
    }

    private void hideRows() {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).row >= 0) {
                rows.get(i).hide();
            }
        }
        incoming.clear();
        publishing = false;
    }

    private void enqueue(Tile tile) {
        if (!incoming.contains(tile)) {
            incoming.add(tile);
        }
        if (!publishing) {
            publishing = true;
            gridHost.postOnAnimation(publishFaces);
        }
    }

    private final Runnable publishFaces = new Runnable() {
        @Override
        public void run() {
            publishing = false;
            int count = 0;
            while (!incoming.isEmpty() && count < 3) {
                incoming.remove(0).applyPending();
                count++;
            }
            if (!incoming.isEmpty()) {
                publishing = true;
                gridHost.postOnAnimation(this);
            }
        }
    };

    private void settleMotion(boolean repeat) {
        scrollChase.value = scroll;
        scrollChase.aim(scrollTarget);
        chaining = repeat || scrollMotion != null;
        if (scrollMotion != null) {
            return;
        }
        if (scrollChase.settled()) {
            layoutTiles();
            return;
        }
        scrollStamp = -1L;
        scrollMotion = new FrameMotion(gridHost) {
            @Override
            boolean onFrame(long elapsedMs) {
                float dt = scrollStamp < 0L ? 0.016f : (elapsedMs - scrollStamp) / 1000f;
                scrollStamp = elapsedMs;
                float slide = chaining ? 420f : Chase.SLIDE;
                boolean moving = scrollChase.step(dt, slide);
                scroll = scrollChase.value;
                syncBoundRows();
                return moving;
            }

            @Override
            void onEnd() {
                if (scrollMotion != this) {
                    return;
                }
                scrollMotion = null;
                chaining = false;
                scrollChase.snap(scrollChase.target);
                scroll = scrollChase.value;
                syncBoundRows();
            }
        };
        scrollMotion.start();
    }

    private void snapScroll() {
        stopScrollMotion();
        scroll = 0f;
        scrollTarget = 0f;
        scrollChase.snap(0f);
        if (gridContent != null) {
            gridContent.setLayerType(View.LAYER_TYPE_NONE, null);
            gridContent.setTranslationY(0f);
        }
    }

    private void stopScrollMotion() {
        if (scrollMotion != null) {
            scrollMotion.stop();
            scrollMotion = null;
        }
        chaining = false;
    }

    private void pick(final BackdropClip video) {
        if (video.key.equals(HomeBackdrop.videoKey(screen.getContext()))) {
            HomeBackdrop.useVideo(screen.getContext());
            changed(R.string.background_video_set);
            return;
        }
        if (video.key.equals(downloadKey)) {
            return;
        }
        final int token = ++downloadToken;
        downloadKey = video.key;
        downloadPercent = 0;
        refreshBadges();
        final File target = new File(HomeBackdrop.folder(screen.getContext()), video.fileName);
        Tasks.io("backdrop-video", new Runnable() {
            private int shown = -1;

            @Override
            public void run() {
                boolean ok = PixabayVideos.download(video.url, video.size, target, new PixabayVideos.Progress() {
                    @Override
                    public boolean onProgress(long done, long total) {
                        if (token != downloadToken) {
                            return false;
                        }
                        final int percent = total > 0 ? (int) Math.min(99, done * 100 / total) : 0;
                        if (percent != shown) {
                            shown = percent;
                            screen.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (token == downloadToken) {
                                        downloadPercent = percent;
                                        refreshBadges();
                                    }
                                }
                            });
                        }
                        return true;
                    }
                });
                final boolean done = ok;
                screen.post(new Runnable() {
                    @Override
                    public void run() {
                        downloaded(token, video, target, done);
                    }
                });
            }
        });
    }

    private void downloaded(int token, BackdropClip video, File target, boolean ok) {
        if (token != downloadToken) {
            return;
        }
        downloadKey = "";
        if (!ok) {
            refreshBadges();
            Notice.alert(screen.getContext(), Text.of(screen.getContext(), R.string.background_download_failed));
            return;
        }
        HomeBackdrop.useVideo(screen.getContext(), video.key, target);
        changed(R.string.background_video_set);
    }

    private void refreshBadges() {
        if (layer == null) {
            return;
        }
        String current = HomeBackdrop.videoMode(screen.getContext())
                ? HomeBackdrop.videoKey(screen.getContext()) : "";
        for (int i = 0; i < rows.size(); i++) {
            rows.get(i).paintState(current);
        }
    }

    private void ensure() {
        if (layer != null) {
            return;
        }
        layer = new FrameLayout(screen.getContext());
        layer.setLayoutParams(LauncherScreen.params(0, 0, 1920, 1080));
        layer.setBackgroundColor(0xD9000000);
        layer.setContentDescription(Text.of(screen.getContext(), R.string.quick_background));
        TextView title = screen.label(Text.of(screen.getContext(), R.string.background_title), 40, fonts.medium, Color.WHITE);
        title.setLayoutParams(LauncherScreen.params(LEFT, 64, 800, 52));
        layer.addView(title);
        int[] names = {R.string.background_pixabay, R.string.background_apple};
        tabs = new TextView[names.length];
        for (int i = 0; i < names.length; i++) {
            TextView pill = screen.label(Text.of(screen.getContext(), names[i]), 28, fonts.medium, Color.BLACK);
            GradientDrawable face = new GradientDrawable();
            face.setCornerRadius(TAB_H / 2f);
            face.setColor(IDLE);
            pill.setBackground(face);
            pill.setGravity(Gravity.CENTER);
            pill.setLayoutParams(LauncherScreen.params(LEFT + i * (TAB_W + TAB_GAP), TAB_Y, TAB_W, TAB_H));
            layer.addView(pill);
            tabs[i] = pill;
        }
        gridHost = new FrameLayout(screen.getContext());
        gridHost.setClipChildren(true);
        gridHost.setLayoutParams(LauncherScreen.params(0, GRID_Y, 1920, 1080 - GRID_Y));
        gridContent = new FrameLayout(screen.getContext());
        gridContent.setClipChildren(false);
        gridContent.setLayoutParams(new FrameLayout.LayoutParams(1920, GRID_PAD + KEEP_ROWS * PITCH + 80));
        GradientDrawable ringFace = new GradientDrawable();
        ringFace.setCornerRadius(24f);
        ringFace.setStroke(5, Color.WHITE);
        ring = new View(screen.getContext());
        ring.setBackground(ringFace);
        ring.setLayoutParams(new FrameLayout.LayoutParams(TILE_W + 16, TILE_H + 16));
        ring.setVisibility(View.GONE);
        gridContent.addView(ring);
        status = screen.label("", 22, fonts.regular, 0xB3FFFFFF);
        status.setGravity(Gravity.CENTER);
        status.setLayoutParams(LauncherScreen.params(0, GRID_PAD, 1920, 60));
        gridContent.addView(status);
        gridHost.addView(gridContent);
        layer.addView(gridHost);
        screen.addView(layer);
        ensureRows();
    }

    private TextView badge(String text) {
        TextView view = screen.label(text, 20, fonts.medium, Color.WHITE);
        GradientDrawable face = new GradientDrawable();
        face.setCornerRadius(20f);
        face.setColor(BADGE);
        view.setBackground(face);
        view.setGravity(Gravity.CENTER);
        return view;
    }

    private static void round(View view, final float radius) {
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View host, Outline outline) {
                outline.setRoundRect(0, 0, host.getWidth(), host.getHeight(), radius);
            }
        });
        view.setClipToOutline(true);
    }

    private static String meta(BackdropClip video) {
        if (video.duration <= 0 && video.size <= 0) {
            return video.key.startsWith("apple:") ? "Apple TV" : "";
        }
        String length = (video.duration / 60) + ":" + String.format(java.util.Locale.US, "%02d", video.duration % 60);
        if (video.size <= 0) {
            return length;
        }
        return length + "  ·  " + Math.max(1, Math.round(video.size / 1048576f)) + " MB";
    }

    private static boolean isConfirm(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
                || keyCode == KeyEvent.KEYCODE_BUTTON_A;
    }

    private final class Row {
        final FrameLayout host;
        final Tile[] cells = new Tile[COLS];
        int row = -1;
        float lastY = Float.NaN;

        Row() {
            host = new FrameLayout(screen.getContext());
            host.setClipChildren(false);
            host.setLayoutParams(new FrameLayout.LayoutParams(1920, PITCH));
            gridContent.addView(host);
            for (int i = 0; i < COLS; i++) {
                cells[i] = new Tile(i);
                host.addView(cells[i].root);
            }
            hide();
            ring.bringToFront();
            status.bringToFront();
        }

        void bind(int next, float y) {
            row = next;
            if (lastY != y) {
                host.setY(y);
                lastY = y;
            }
            if (host.getVisibility() != View.VISIBLE) {
                host.setVisibility(View.VISIBLE);
            }
            int start = next * COLS;
            for (int col = 0; col < COLS; col++) {
                int index = start + col;
                if (index < videos.size()) {
                    cells[col].bind(index, videos.get(index));
                } else {
                    cells[col].hide();
                }
            }
        }

        void hide() {
            row = -1;
            lastY = Float.NaN;
            host.setVisibility(View.INVISIBLE);
            for (int i = 0; i < COLS; i++) {
                cells[i].hide();
            }
        }

        void paintFocus(boolean grid) {
            for (int i = 0; i < COLS; i++) {
                cells[i].setFocused(grid && cells[i].index == focus);
            }
        }

        void paintState(String current) {
            for (int i = 0; i < COLS; i++) {
                cells[i].paintState(current);
            }
        }

        void requestCovers() {
            for (int i = COLS - 1; i >= 0; i--) {
                cells[i].requestCover();
            }
        }
    }

    private final class Tile {
        final FrameLayout root;
        final ImageView cover;
        final TextView badge;
        final TextView state;
        final TextView title;
        final TextView meta;
        BackdropClip video;
        int index = -1;
        Bitmap face;
        Bitmap pending;
        boolean bound;
        boolean requested;

        Tile(int col) {
            root = new FrameLayout(screen.getContext());
            root.setClipChildren(false);
            root.setLayoutParams(LauncherScreen.params(LEFT + col * (TILE_W + GAP_X), 0, TILE_W, PITCH));
            cover = new ImageView(screen.getContext());
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cover.setBackgroundColor(0xFF1E242B);
            root.addView(cover, LauncherScreen.params(0, 0, TILE_W, TILE_H));
            state = screen.label("", 24, fonts.medium, Color.WHITE);
            state.setGravity(Gravity.CENTER);
            state.setBackgroundColor(0x99000000);
            round(state, 16f);
            state.setVisibility(View.GONE);
            root.addView(state, LauncherScreen.params(0, 0, TILE_W, TILE_H));
            badge = badge(Text.of(screen.getContext(), R.string.background_current));
            badge.setVisibility(View.GONE);
            root.addView(badge, LauncherScreen.params(12, 12, 136, 40));
            title = screen.label("", 22, fonts.medium, Color.WHITE);
            title.setEllipsize(TextUtils.TruncateAt.END);
            root.addView(title, LauncherScreen.params(4, TILE_H + 16, TILE_W - 8, 30));
            meta = screen.label("", 18, fonts.regular, 0x99FFFFFF);
            root.addView(meta, LauncherScreen.params(4, TILE_H + 50, TILE_W - 8, 24));
            hide();
        }

        void bind(int next, BackdropClip clip) {
            if (index == next && video == clip && bound) {
                root.setVisibility(View.VISIBLE);
                return;
            }
            unbind();
            index = next;
            video = clip;
            title.setText(clip.title);
            meta.setText(meta(clip));
            root.setVisibility(View.VISIBLE);
            bound = true;
            requested = false;
            cover.setTag(clip.cover);
            String current = HomeBackdrop.videoMode(screen.getContext())
                    ? HomeBackdrop.videoKey(screen.getContext()) : "";
            paintState(current);
            setFocused(!onTabs && index == focus);
        }

        void requestCover() {
            if (!bound || requested || video == null || face != null) {
                return;
            }
            requested = true;
            final String picture = video.cover;
            PosterLoader.loadFace(cover, picture, TILE_W, 3000000, TILE_W, TILE_H, 16f,
                    new PosterLoader.Ready() {
                        @Override
                        public boolean active() {
                            return bound && picture.equals(cover.getTag());
                        }

                        @Override
                        public void onReady(Bitmap bitmap) {
                            if (bound && picture.equals(cover.getTag())) {
                                if (pending != null && pending != bitmap) {
                                    PosterFace.recycle(pending);
                                }
                                pending = bitmap;
                                enqueue(Tile.this);
                            } else {
                                PosterFace.recycle(bitmap);
                            }
                        }
                    });
        }

        void applyPending() {
            if (!bound || pending == null) {
                if (pending != null) {
                    PosterFace.recycle(pending);
                    pending = null;
                }
                return;
            }
            if (face != null && face != pending) {
                PosterFace.recycle(face);
            }
            face = pending;
            pending = null;
            cover.setImageBitmap(face);
        }

        void hide() {
            unbind();
            index = -1;
            video = null;
            root.setVisibility(View.INVISIBLE);
        }

        void unbind() {
            if (!bound) {
                return;
            }
            bound = false;
            requested = false;
            cover.setImageDrawable(null);
            PosterFace.recycle(face);
            PosterFace.recycle(pending);
            face = null;
            pending = null;
        }

        void setFocused(boolean focused) {
            cover.setAlpha(focused || onTabs ? 1f : 0.7f);
            title.setAlpha(focused ? 1f : 0.7f);
        }

        void paintState(String current) {
            if (video == null) {
                badge.setVisibility(View.GONE);
                state.setVisibility(View.GONE);
                return;
            }
            badge.setVisibility(video.key.equals(current) ? View.VISIBLE : View.GONE);
            if (video.key.equals(downloadKey)) {
                state.setVisibility(View.VISIBLE);
                state.setText(Text.of(screen.getContext(), R.string.background_downloading, downloadPercent));
            } else {
                state.setVisibility(View.GONE);
            }
        }
    }
}
