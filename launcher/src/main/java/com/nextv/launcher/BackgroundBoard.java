package com.nextv.launcher;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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
 * 菜单里「背景」打开的面板。上面选图片还是视频；视频下面是 Pixabay 的封面网格，
 * 往下翻自动取下一页，选中哪个就把它下载到本地再设为背景。
 */
final class BackgroundBoard {
    private static final int LEFT = 120;
    private static final int TAB_Y = 150;
    private static final int TAB_W = 180;
    private static final int TAB_H = 72;
    private static final int TAB_GAP = 24;
    private static final int GRID_Y = 252;
    private static final int GRID_PAD = 16;
    private static final int COLS = 4;
    private static final int GAP_X = 40;
    private static final int TILE_W = (1920 - LEFT * 2 - GAP_X * (COLS - 1)) / COLS;
    private static final int TILE_H = TILE_W * 9 / 16;
    private static final int PITCH = TILE_H + 100;
    /** 焦点行上下各多留几行封面，其余的释放掉，翻几百个也不占内存。 */
    private static final int KEEP_ROWS = 3;
    private static final long SCROLL_MS = 220L;
    private static final int IDLE = 0xFFE4EBF3;
    private static final int BADGE = 0xFF2E7D32;

    private static final int TAB_IMAGE = 0;
    private static final int TAB_VIDEO = 1;

    interface Listener {
        void onBackdropChanged();
    }

    private final LauncherScreen screen;
    private final Fonts fonts;
    private final List<PixabayVideos.Video> videos = new ArrayList<PixabayVideos.Video>();
    private final List<Tile> tiles = new ArrayList<Tile>();
    private Listener listener;

    private FrameLayout layer;
    private TextView[] tabs;
    private FrameLayout imageHost;
    private TextView imageBadge;
    private FrameLayout gridHost;
    private FrameLayout gridContent;
    private View ring;
    private TextView status;

    private boolean open;
    private boolean onTabs = true;
    private int tab;
    private int focus;
    private int scrollRow;
    private int nextPage = 1;
    private boolean more = true;
    private boolean loading;
    private boolean failed;
    private int downloadId;
    private int downloadPercent;
    private volatile int downloadToken;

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
        tab = HomeBackdrop.videoMode(screen.getContext()) ? TAB_VIDEO : TAB_IMAGE;
        layer.setVisibility(View.VISIBLE);
        layer.setAlpha(0f);
        layer.animate().alpha(1f).setDuration(MenuColumn.MENU_MS).setInterpolator(LauncherScreen.MOTION).start();
        layer.bringToFront();
        showTab();
    }

    void close() {
        open = false;
        if (layer != null) {
            layer.animate().cancel();
            layer.setVisibility(View.GONE);
        }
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
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && tab == TAB_VIDEO && !videos.isEmpty()) {
                onTabs = false;
                paintFocus();
            } else if (isConfirm(keyCode) && repeat == 0) {
                confirmTab();
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (focus % COLS > 0) {
                moveFocus(focus - 1);
            }
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (focus % COLS < COLS - 1 && focus + 1 < videos.size()) {
                moveFocus(focus + 1);
            }
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            if (focus < COLS) {
                onTabs = true;
                paintFocus();
            } else {
                moveFocus(focus - COLS);
            }
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            int below = focus + COLS;
            if (below < videos.size()) {
                moveFocus(below);
            } else if (row(focus) < row(videos.size() - 1)) {
                moveFocus(videos.size() - 1);
            } else if (failed) {
                loadMore();
            }
        } else if (isConfirm(keyCode) && repeat == 0) {
            pick(videos.get(focus));
        }
        return true;
    }

    private void confirmTab() {
        if (tab == TAB_IMAGE) {
            HomeBackdrop.useImage(screen.getContext());
            changed(R.string.background_image_set);
            return;
        }
        if (videos.isEmpty()) {
            loadMore();
            return;
        }
        if (HomeBackdrop.video(screen.getContext()) != null) {
            HomeBackdrop.useVideo(screen.getContext());
            changed(R.string.background_video_set);
            return;
        }
        onTabs = false;
        paintFocus();
    }

    private void changed(int message) {
        refreshBadges();
        Notice.brief(screen.getContext(), Text.of(screen.getContext(), message));
        if (listener != null) {
            listener.onBackdropChanged();
        }
    }

    private void showTab() {
        boolean video = tab == TAB_VIDEO;
        imageHost.setVisibility(video ? View.GONE : View.VISIBLE);
        gridHost.setVisibility(video ? View.VISIBLE : View.GONE);
        if (video && videos.isEmpty() && !loading) {
            loadMore();
        }
        refreshBadges();
        paintFocus();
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
        boolean grid = !onTabs && focus < tiles.size();
        ring.setVisibility(grid ? View.VISIBLE : View.GONE);
        for (int i = 0; i < tiles.size(); i++) {
            tiles.get(i).setFocused(grid && i == focus);
        }
        if (grid) {
            Tile tile = tiles.get(focus);
            FrameLayout.LayoutParams at = (FrameLayout.LayoutParams) tile.root.getLayoutParams();
            ring.setTranslationX(at.leftMargin - 8);
            ring.setTranslationY(at.topMargin - 8);
        }
    }

    private void moveFocus(int index) {
        focus = Math.max(0, Math.min(videos.size() - 1, index));
        int target = Math.max(0, row(focus) - 1);
        if (target != scrollRow) {
            scrollRow = target;
            gridContent.animate().translationY(-scrollRow * PITCH).setDuration(SCROLL_MS)
                    .setInterpolator(LauncherScreen.MOTION).start();
        }
        paintFocus();
        bindCovers();
        if (more && !loading && row(focus) >= row(videos.size() - 1) - 1) {
            loadMore();
        }
    }

    private static int row(int index) {
        return index / COLS;
    }

    private void loadMore() {
        if (ApiConfig.PIXABAY_KEY.isEmpty()) {
            setStatus(R.string.background_not_configured);
            return;
        }
        if (loading || !more) {
            return;
        }
        loading = true;
        failed = false;
        setStatus(R.string.background_loading);
        final int page = nextPage;
        Tasks.io("pixabay-page", new Runnable() {
            @Override
            public void run() {
                final PixabayVideos.Page result = PixabayVideos.fetch(page);
                screen.post(new Runnable() {
                    @Override
                    public void run() {
                        loaded(page, result);
                    }
                });
            }
        });
    }

    private void loaded(int page, PixabayVideos.Page result) {
        loading = false;
        if (result.error != null) {
            failed = true;
            setStatus(videos.isEmpty() ? R.string.background_failed_first : R.string.background_failed_more);
            return;
        }
        nextPage = page + 1;
        more = result.more;
        int start = videos.size();
        videos.addAll(result.videos);
        for (int i = start; i < videos.size(); i++) {
            Tile tile = new Tile(videos.get(i), i);
            tiles.add(tile);
            gridContent.addView(tile.root);
        }
        ring.bringToFront();
        if (videos.isEmpty()) {
            setStatus(R.string.background_empty);
        } else {
            setStatus(more ? 0 : R.string.background_end);
        }
        refreshBadges();
        paintFocus();
        bindCovers();
    }

    private void setStatus(int text) {
        status.setText(text == 0 ? "" : Text.of(screen.getContext(), text));
        int rows = videos.isEmpty() ? 0 : row(videos.size() - 1) + 1;
        FrameLayout.LayoutParams at = (FrameLayout.LayoutParams) status.getLayoutParams();
        at.topMargin = GRID_PAD + rows * PITCH + (rows == 0 ? 40 : 0);
        status.setLayoutParams(at);
    }

    private void bindCovers() {
        int center = row(focus);
        for (int i = 0; i < tiles.size(); i++) {
            int distance = Math.abs(row(i) - center);
            if (distance <= KEEP_ROWS) {
                tiles.get(i).bind();
            } else {
                tiles.get(i).unbind();
            }
        }
    }

    private void pick(final PixabayVideos.Video video) {
        if (video.id == HomeBackdrop.videoId(screen.getContext())) {
            HomeBackdrop.useVideo(screen.getContext());
            changed(R.string.background_video_set);
            return;
        }
        if (video.id == downloadId) {
            return;
        }
        final int token = ++downloadToken;
        downloadId = video.id;
        downloadPercent = 0;
        refreshBadges();
        final File target = new File(HomeBackdrop.folder(screen.getContext()), "pixabay-" + video.id + ".mp4");
        Tasks.io("pixabay-video", new Runnable() {
            private int shown = -1;

            @Override
            public void run() {
                boolean ok = PixabayVideos.download(video, target, new PixabayVideos.Progress() {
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

    private void downloaded(int token, PixabayVideos.Video video, File target, boolean ok) {
        if (token != downloadToken) {
            return;
        }
        downloadId = 0;
        if (!ok) {
            refreshBadges();
            Notice.alert(screen.getContext(), Text.of(screen.getContext(), R.string.background_download_failed));
            return;
        }
        HomeBackdrop.useVideo(screen.getContext(), video.id, target);
        Tasks.io("backdrop-still", new Runnable() {
            @Override
            public void run() {
                Bitmap still = VideoStill.load(target.getAbsolutePath());
                PosterFace.recycle(still);
            }
        });
        changed(R.string.background_video_set);
    }

    private void refreshBadges() {
        if (layer == null) {
            return;
        }
        boolean videoMode = HomeBackdrop.videoMode(screen.getContext());
        int current = videoMode ? HomeBackdrop.videoId(screen.getContext()) : 0;
        imageBadge.setVisibility(videoMode ? View.GONE : View.VISIBLE);
        for (int i = 0; i < tiles.size(); i++) {
            tiles.get(i).paintState(current);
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
        int[] names = {R.string.background_image, R.string.background_video};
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
        TextView hint = screen.label(Text.of(screen.getContext(), R.string.background_hint), 20, fonts.regular, 0x99FFFFFF);
        hint.setLayoutParams(LauncherScreen.params(LEFT + 2 * (TAB_W + TAB_GAP) + 16, TAB_Y + 24, 1000, 28));
        layer.addView(hint);

        imageHost = new FrameLayout(screen.getContext());
        imageHost.setLayoutParams(LauncherScreen.params(0, GRID_Y, 1920, 1080 - GRID_Y));
        int previewW = 800;
        int previewH = previewW * 9 / 16;
        ImageView preview = new ImageView(screen.getContext());
        preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 2;
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        preview.setImageBitmap(BitmapFactory.decodeResource(screen.getResources(), R.drawable.bg_home, options));
        preview.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        round(preview, 18f);
        preview.setLayoutParams(LauncherScreen.params(LEFT, GRID_PAD, previewW, previewH));
        imageHost.addView(preview);
        imageBadge = badge(Text.of(screen.getContext(), R.string.background_current));
        imageBadge.setLayoutParams(LauncherScreen.params(LEFT + 16, GRID_PAD + 16, 136, 40));
        imageHost.addView(imageBadge);
        TextView caption = screen.label(Text.of(screen.getContext(), R.string.background_image_caption), 22, fonts.regular, 0xCCFFFFFF);
        caption.setLayoutParams(LauncherScreen.params(LEFT, GRID_PAD + previewH + 20, previewW, 30));
        imageHost.addView(caption);
        layer.addView(imageHost);

        gridHost = new FrameLayout(screen.getContext());
        gridHost.setClipChildren(true);
        gridHost.setLayoutParams(LauncherScreen.params(0, GRID_Y, 1920, 1080 - GRID_Y));
        gridContent = new FrameLayout(screen.getContext());
        gridContent.setClipChildren(false);
        gridContent.setLayoutParams(new FrameLayout.LayoutParams(1920, 100000));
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

    private static String meta(PixabayVideos.Video video) {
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

    private final class Tile {
        final PixabayVideos.Video video;
        final FrameLayout root;
        final ImageView cover;
        final TextView badge;
        final TextView state;
        final TextView title;
        Bitmap face;
        boolean bound;

        Tile(PixabayVideos.Video video, int index) {
            this.video = video;
            root = new FrameLayout(screen.getContext());
            root.setClipChildren(false);
            int x = LEFT + (index % COLS) * (TILE_W + GAP_X);
            int y = GRID_PAD + row(index) * PITCH;
            root.setLayoutParams(LauncherScreen.params(x, y, TILE_W, PITCH));
            cover = new ImageView(screen.getContext());
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cover.setBackgroundColor(0xFF1E242B);
            cover.setLayerType(View.LAYER_TYPE_HARDWARE, null);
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
            title = screen.label(video.title, 22, fonts.medium, Color.WHITE);
            title.setEllipsize(TextUtils.TruncateAt.END);
            root.addView(title, LauncherScreen.params(4, TILE_H + 16, TILE_W - 8, 30));
            TextView meta = screen.label(meta(video), 18, fonts.regular, 0x99FFFFFF);
            root.addView(meta, LauncherScreen.params(4, TILE_H + 50, TILE_W - 8, 24));
        }

        void bind() {
            if (bound) {
                return;
            }
            bound = true;
            cover.setTag(video.cover);
            PosterLoader.loadFace(cover, video.cover, 480, 600000, TILE_W, TILE_H, 16f,
                    new PosterLoader.Ready() {
                        @Override
                        public void onReady(Bitmap bitmap) {
                            if (bound && video.cover.equals(cover.getTag())) {
                                if (face != null && face != bitmap) {
                                    PosterFace.recycle(face);
                                }
                                face = bitmap;
                                cover.setImageBitmap(bitmap);
                            } else {
                                PosterFace.recycle(bitmap);
                            }
                        }
                    });
        }

        void unbind() {
            if (!bound) {
                return;
            }
            bound = false;
            cover.setImageDrawable(null);
            PosterFace.recycle(face);
            face = null;
        }

        void setFocused(boolean focused) {
            cover.setAlpha(focused || onTabs ? 1f : 0.7f);
            title.setAlpha(focused ? 1f : 0.7f);
        }

        void paintState(int current) {
            badge.setVisibility(video.id == current ? View.VISIBLE : View.GONE);
            if (video.id == downloadId) {
                state.setVisibility(View.VISIBLE);
                state.setText(Text.of(screen.getContext(), R.string.background_downloading, downloadPercent));
            } else {
                state.setVisibility(View.GONE);
            }
        }
    }
}
