package com.nextv.launcher;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;

/**
 * Horizontal card row (launcher sections and shelf) with a recycle pool.
 */
final class CardRail {
    private static final long CARD_MS = LauncherScreen.ROW_MS;
    /** 连按或长按时缩短行程，接上一段还没走完的位移，避免每次都从慢起重新加速。 */
    private static final long CARD_CHAIN_MS = LauncherScreen.ROW_CHAIN_MS;
    private static final long CARD_STAGGER_MS = 28L;
    private static final float PLATE_W = 318f;
    private static final float PLATE_H = 179f;

    private static final int CARD_ORIGIN_X = 128;
    private static final int CARD_GAP = 40;
    // 列表停住时，第一张和最后一张都离屏幕边 128。焦点平时停在画面中间，
    // 只有滑到两头、中间凑不满时，才跟着往左或往右走。
    // 底边仍停在原来的 913 / 921，加高的部分向上长，和下方栏目的空隙不变。
    private static final int CARD_W = 283;
    private static final int CARD_H = 159;
    /**
     * Figma 78:237 相对 283×159 卡片；plate 是焦点态 318×179 再 scale，
     * 所以条/图标/字要用 CARD→PLATE 比例放大，缩回去才和稿一致。
     * 进度在左下，条高 36；字 16、左右 12；来源图标 24，圆角 4，放在进度文字前面，间距 8。
     * 底色 rgba(0,0,0,0.7)。贴封面的左下外角用封面的 8，不另放大。
     */
    private static final float PROGRESS_CHIP_H = 36f * PLATE_H / CARD_H;
    private static final float COVER_RADIUS = 8f;
    /** 阴影画进封面自己的图层里，横滑时跟着位移和缩放走，不必每帧重算投影。 */
    private static final int SHADOW_PAD = 22;
    private static final int ORIGIN_ICON = Math.round(24f * PLATE_H / CARD_H);
    private static final float ORIGIN_TEXT_PX = 16f * PLATE_H / CARD_H;
    private static final int ORIGIN_PAD_L = Math.round(12f * PLATE_W / CARD_W);
    private static final int ORIGIN_PAD_R = Math.round(12f * PLATE_W / CARD_W);
    private static final int ORIGIN_TEXT_GAP = Math.round(8f * PLATE_W / CARD_W);
    private static final float ORIGIN_ICON_RADIUS = 4f * PLATE_H / CARD_H;
    private static final float ORIGIN_INNER_RADIUS = 8f * PLATE_H / CARD_H;
    private static final int CHIP_COLOR = 0xB3000000;
    private static final int CARD_Y = 754;
    /** 焦点封面在 318×179 上加高 16，宽按原比例。底边仍停在 921。 */
    private static final float FOCUSED_CARD_H = 195f;
    private static final float FOCUSED_CARD_W = PLATE_W * FOCUSED_CARD_H / PLATE_H;
    private static final float FOCUSED_CARD_Y = 921f - FOCUSED_CARD_H;
    private static final int SHELF_ORIGIN_X = 80;
    private static final int SHELF_GAP = 40;
    private static final int SHELF_CARD_W = 202;
    private static final int SHELF_CARD_H = 280;
    private static final int SHELF_CARD_Y = 713;
    /** 竖版焦点在 214×300 上加高 16，宽按原比例。底边仍停在 1003。 */
    private static final int SHELF_FOCUS_H = 316;
    private static final int SHELF_FOCUS_W = (int) Math.round(214f * SHELF_FOCUS_H / 300f);
    private static final int SHELF_FOCUS_Y = 1003 - SHELF_FOCUS_H;
    /** 横版封面和竖版卡片底边对齐，大约一屏五个半。 */
    private static final int SHELF_WIDE_W = 300;
    private static final int SHELF_WIDE_H = 169;
    private static final int SHELF_WIDE_Y = 824;
    /** 横版焦点在 312×189 上加高 16，宽按原比例。底边仍停在 1003。 */
    private static final int SHELF_WIDE_FOCUS_H = 205;
    private static final int SHELF_WIDE_FOCUS_W = (int) Math.round(312f * SHELF_WIDE_FOCUS_H / 189f);
    private static final int SHELF_WIDE_FOCUS_Y = 1003 - SHELF_WIDE_FOCUS_H;

    private final LauncherScreen screen;
    private final Fonts fonts;
    private final ArrayList<CardSlot> cards = new ArrayList<CardSlot>();
    private final ArrayList<CardSlot> exiting = new ArrayList<CardSlot>();
    private final ArrayList<CardSlot> pool = new ArrayList<CardSlot>();
    private FrameLayout cardHost;
    private FrameMotion cardAnimator;
    private long cardStamp;
    private boolean cardsWarmed;
    private boolean cardGlide;
    private long cardUnitMs = CARD_MS;
    /** 横滑过程中标题不改宽度、不跑字幕，避免每帧重绘标题。 */
    private boolean rowMoving;
    private int rowFocus;
    // 订阅可能有数百部影片。只为当前屏和两侧的缓冲卡创建 View。
    private LauncherContent.Card[] shelfCards;
    private int shelfStart;
    private final HashMap<String, Drawable> originIcons = new HashMap<String, Drawable>();
    private Bitmap cardShadow;
    private int shadowPlateW;
    private int shadowPlateH;

    CardRail(LauncherScreen screen, Fonts fonts) {
        this.screen = screen;
        this.fonts = fonts;
    }

    FrameLayout cardHost() {
        return cardHost;
    }

    void attach() {
        cardHost = new FrameLayout(screen.getContext());
        cardHost.setClipChildren(false);
        screen.addView(cardHost, new FrameLayout.LayoutParams(DesignScaleLayout.DESIGN_WIDTH, DesignScaleLayout.DESIGN_HEIGHT));
    }

    boolean isAnimating() {
        return cardAnimator != null;
    }

    void setHostVisibility(int visibility) {
        if (cardHost != null) {
            cardHost.setVisibility(visibility);
        }
    }

    void setScore(int index, String score) {
        index -= shelfStart;
        if (index >= 0 && index < cards.size()) {
            cards.get(index).setScore(score);
        }
    }

    void clearAll() {
        stopCardAnimator();
        recycleAll(exiting);
        recycleAll(cards);
        shelfStart = 0;
        shelfCards = null;
    }

    void showSection(LauncherContent.Section section, int focus, boolean animate, int direction) {
        showSection(section, focus, animate, direction, 0);
    }

    void showSection(LauncherContent.Section section, int focus, boolean animate, int direction, int glideMs) {
        stopCardAnimator();
        recycleAll(exiting);
        boolean glide = animate && glideMs > 0;
        cardGlide = glide;
        cardUnitMs = glide ? glideMs : CARD_MS;
        float leaveX = glide ? 28f : 36f;
        float leaveY = glide ? 16f : 28f;
        float enterX = glide ? 48f : 88f;
        float enterY = glide ? 16f : 22f;
        if (animate) {
            for (int i = 0; i < cards.size(); i++) {
                CardSlot slot = cards.get(i);
                slot.entering = false;
                slot.exiting = true;
                slot.focused = false;
                slot.capture();
                slot.tx = slot.x - leaveX;
                slot.ty = slot.y - direction * leaveY;
                slot.tw = slot.w;
                slot.th = slot.h;
                exiting.add(slot);
            }
        } else {
            recycleAll(cards);
        }
        cards.clear();
        shelfCards = screen.shelfOpen() ? section.cards : null;
        shelfStart = shelfCards == null ? 0 : shelfWindowStart(focus, shelfCards.length);
        int end = shelfCards == null ? section.cards.length
                : Math.min(section.cards.length, shelfStart + SHELF_WINDOW);
        for (int i = shelfStart; i < end; i++) {
            cards.add(obtainCard(section.cards[i]));
        }
        assignTargets(focus);
        for (int i = 0; i < cards.size(); i++) {
            CardSlot slot = cards.get(i);
            slot.w = slot.tw;
            slot.h = slot.th;
            slot.alpha = animate ? 0f : 1f;
            slot.x = slot.tx + (animate ? enterX : 0f);
            slot.y = slot.ty + (animate ? direction * enterY : 0f);
            slot.entering = animate;
            slot.delay = glide ? 0f : Math.min(i, 8) * CARD_STAGGER_MS;
            slot.capture();
            slot.x = slot.sx;
            slot.y = slot.sy;
            slot.apply();
        }
        screen.shelf.publishShelfInfo(focus);
        screen.raiseSearch();
        if (!animate) {
            return;
        }
        long stagger = glide ? 0L : Math.min(Math.max(0, cards.size() - 1), 8) * CARD_STAGGER_MS;
        startCardAnimator(cardUnitMs + stagger, false);
    }

    void moveRow(int focus, boolean animate) {
        moveRow(focus, animate, false);
    }

    void moveRow(int focus, boolean animate, boolean repeat) {
        if (cards.isEmpty()) {
            return;
        }
        boolean chaining = cardAnimator != null || repeat;
        stopCardMotion(animate);
        if (shelfCards != null) {
            moveShelfWindow(focus);
        }
        cardGlide = chaining;
        cardUnitMs = chaining ? CARD_CHAIN_MS : CARD_MS;
        for (int i = 0; i < cards.size(); i++) {
            CardSlot slot = cards.get(i);
            slot.entering = false;
            slot.exiting = false;
            slot.capture();
        }
        assignTargets(focus);
        rowFocus = focus;
        if (!animate) {
            rowMoving = false;
            screen.shelf.publishShelfInfo(focus);
            for (int i = 0; i < cards.size(); i++) {
                cards.get(i).snap();
                cards.get(i).apply();
            }
            screen.scheduleSettled();
            return;
        }
        beginRowMove();
        for (int i = 0; i < cards.size(); i++) {
            cards.get(i).aimSpring();
        }
        startCardAnimator(cardUnitMs, true);
    }

    private void beginRowMove() {
        rowMoving = true;
        if (screen.shelfOpen()) {
            screen.holdBackdrop();
        }
        for (int i = 0; i < cards.size(); i++) {
            cards.get(i).title.setFocused(false);
        }
    }

    private void endRowMove() {
        if (!rowMoving) {
            return;
        }
        rowMoving = false;
        for (int i = 0; i < cards.size(); i++) {
            cards.get(i).apply();
        }
        if (screen.shelfOpen()) {
            screen.shelf.publishShelfInfo(rowFocus);
        }
    }

    private int shelfCardW() {
        return screen.shelfLandscape() ? SHELF_WIDE_W : SHELF_CARD_W;
    }

    private int shelfCardH() {
        return screen.shelfLandscape() ? SHELF_WIDE_H : SHELF_CARD_H;
    }

    private int shelfCardY() {
        return screen.shelfLandscape() ? SHELF_WIDE_Y : SHELF_CARD_Y;
    }

    private int shelfFocusW() {
        return screen.shelfLandscape() ? SHELF_WIDE_FOCUS_W : SHELF_FOCUS_W;
    }

    private int shelfFocusH() {
        return screen.shelfLandscape() ? SHELF_WIDE_FOCUS_H : SHELF_FOCUS_H;
    }

    private int shelfFocusY() {
        return screen.shelfLandscape() ? SHELF_WIDE_FOCUS_Y : SHELF_FOCUS_Y;
    }

    private static final int SHELF_WINDOW = 13;

    static int shelfWindowStart(int focus, int count) {
        return Math.max(0, Math.min(focus - SHELF_WINDOW / 2, count - SHELF_WINDOW));
    }

    private void moveShelfWindow(int focus) {
        int start = shelfWindowStart(focus, shelfCards.length);
        if (shelfStart == start) {
            return;
        }
        int end = Math.min(shelfCards.length, start + SHELF_WINDOW);
        while (!cards.isEmpty() && shelfStart < start) {
            recycleSlot(cards.remove(0));
            shelfStart++;
        }
        while (!cards.isEmpty() && shelfStart + cards.size() > end) {
            recycleSlot(cards.remove(cards.size() - 1));
        }
        if (cards.isEmpty()) {
            shelfStart = start;
        }
        while (shelfStart > start) {
            cards.add(0, obtainCard(shelfCards[--shelfStart]));
        }
        while (shelfStart + cards.size() < end) {
            cards.add(obtainCard(shelfCards[shelfStart + cards.size()]));
        }
    }

    private void assignShelfTargets(int focus) {
        int pitch = shelfCardW() + SHELF_GAP;
        int extra = shelfFocusW() - shelfCardW();
        float shift = focusShift(focus * pitch, shelfFocusW(),
                (shelfCards.length - 1) * pitch + shelfFocusW(), SHELF_ORIGIN_X);
        for (int i = 0; i < cards.size(); i++) {
            int index = shelfStart + i;
            CardSlot slot = cards.get(i);
            slot.focused = index == focus;
            slot.tx = index * pitch + shift + (index > focus ? extra : 0);
            slot.tw = slot.focused ? shelfFocusW() : shelfCardW();
            slot.th = slot.focused ? shelfFocusH() : shelfCardH();
            slot.ty = slot.focused ? shelfFocusY() : shelfCardY();
            if (slot.fresh) {
                slot.snap();
                slot.fresh = false;
            }
        }
        cards.get(focus - shelfStart).raise();
    }

    private void assignTargets(int focus) {
        int count = cards.size();
        if (count == 0) {
            return;
        }
        if (shelfCards != null) {
            assignShelfTargets(Math.max(0, Math.min(focus, shelfCards.length - 1)));
            return;
        }
        int safeFocus = Math.max(0, Math.min(focus, count - 1));
        float cursor = 0f;
        float focusLocal = 0f;
        for (int i = 0; i < count; i++) {
            CardSlot slot = cards.get(i);
            boolean focused = i == safeFocus;
            slot.focused = focused;
            slot.tw = focused ? FOCUSED_CARD_W : CARD_W;
            slot.th = focused ? FOCUSED_CARD_H : CARD_H;
            slot.ty = focused ? FOCUSED_CARD_Y : CARD_Y;
            if (focused) {
                focusLocal = cursor;
            }
            cursor += slot.tw + CARD_GAP;
        }
        float shift = focusShift(focusLocal, cards.get(safeFocus).tw, cursor - CARD_GAP, CARD_ORIGIN_X);
        cursor = 0f;
        for (int i = 0; i < count; i++) {
            CardSlot slot = cards.get(i);
            slot.tx = cursor + shift;
            cursor += slot.tw + CARD_GAP;
        }
        if (safeFocus >= 0 && safeFocus < count) {
            cards.get(safeFocus).raise();
        }
    }

    /**
     * 整行相对卡片自身位置的水平偏移。中间够放时，焦点卡中心对齐画面中心。
     * 再往左会把第一张拉离起点，或再往右会把最后一张拉出右边界时，就停住，焦点改跟着走。
     */
    static float focusShift(float focusLocal, float focusWidth, float rowEnd, int originX) {
        float anchor = (DesignScaleLayout.DESIGN_WIDTH - focusWidth) / 2f;
        float shift = anchor - focusLocal;
        float maxShift = originX;
        float minShift = DesignScaleLayout.DESIGN_WIDTH - originX - rowEnd;
        if (minShift > maxShift) {
            minShift = maxShift;
        }
        return Math.max(minShift, Math.min(maxShift, shift));
    }

    private void startCardAnimator(final long duration, final boolean horizontal) {
        runCardAnimator(duration, horizontal);
    }

    void prepareFirstSwitch() {
        if (cardsWarmed || !screen.chromeReady || cardHost == null) {
            return;
        }
        cardsWarmed = true;
        screen.menu.setMenuLayers(View.LAYER_TYPE_HARDWARE);
        final ArrayList<CardSlot> warming = new ArrayList<CardSlot>();
        for (int i = 0; i < 8; i++) {
            CardSlot slot = new CardSlot();
            slot.x = -2400f;
            slot.y = 360f;
            slot.w = CARD_W;
            slot.h = CARD_H;
            slot.alpha = 1f;
            slot.apply();
            slot.attach();
            warming.add(slot);
        }
        cardHost.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            private boolean drawn;

            @Override
            public boolean onPreDraw() {
                if (!drawn) {
                    drawn = true;
                    return true;
                }
                ViewTreeObserver observer = cardHost.getViewTreeObserver();
                if (observer.isAlive()) {
                    observer.removeOnPreDrawListener(this);
                }
                for (int i = 0; i < warming.size(); i++) {
                    CardSlot slot = warming.get(i);
                    slot.park();
                    pool.add(slot);
                }
                return true;
            }
        });
    }

    private void runCardAnimator(final long duration, final boolean horizontal) {
        cardStamp = -1L;
        final FrameMotion motion = new FrameMotion(screen.shelfOpen() ? cardHost : null) {
            @Override
            boolean onFrame(long elapsedMs) {
                float dt = cardStamp < 0L ? 0.016f : (elapsedMs - cardStamp) / 1000f;
                cardStamp = elapsedMs;
                float fraction = duration <= 0L ? 1f : Math.min(1f, elapsedMs / (float) duration);
                float exitMs = cardGlide ? cardUnitMs : 180f;
                boolean moving = horizontal ? false : fraction < 1f;
                for (int i = 0; i < exiting.size(); i++) {
                    exiting.get(i).stepExit(Math.min(1f, elapsedMs / exitMs));
                    if (elapsedMs < exitMs) {
                        moving = true;
                    }
                }
                for (int i = 0; i < cards.size(); i++) {
                    CardSlot slot = cards.get(i);
                    if (horizontal) {
                        moving |= slot.stepSpring(dt);
                    } else {
                        slot.stepEnter((float) elapsedMs);
                    }
                }
                return moving;
            }

            @Override
            void onEnd() {
                if (cardAnimator != this) {
                    return;
                }
                cardAnimator = null;
                recycleAll(exiting);
                for (int i = 0; i < cards.size(); i++) {
                    cards.get(i).snap();
                    cards.get(i).apply();
                }
                endRowMove();
                screen.scheduleSettled();
            }
        };
        cardAnimator = motion;
        motion.start();
    }

    private CardSlot obtainCard(LauncherContent.Card card) {
        CardSlot slot = pool.isEmpty() ? new CardSlot() : pool.remove(pool.size() - 1);
        slot.fresh = true;
        slot.bind(card);
        slot.plate.setAlpha(0f);
        slot.title.setAlpha(0f);
        slot.attach();
        return slot;
    }

    private void recycleSlot(CardSlot slot) {
        slot.park();
        pool.add(slot);
    }

    private void recycleAll(ArrayList<CardSlot> slots) {
        for (int i = 0; i < slots.size(); i++) {
            recycleSlot(slots.get(i));
        }
        slots.clear();
    }

    private void stopCardAnimator() {
        stopCardMotion(false);
    }

    /** 只停帧循环并收掉离场卡，避免栏目切换中途左右滑时留下半透明重影。 */
    private void stopCardMotion(boolean continuing) {
        if (cardAnimator != null) {
            cardAnimator.stop();
            cardAnimator = null;
        }
        recycleAll(exiting);
        if (!continuing) {
            endRowMove();
        }
    }

    private final class CardSlot {
        final ImageView shadow;
        final FrameLayout plate;
        final GradientDrawable face;
        final ImageView artwork;
        final CoverLabel title;
        boolean focused;
        boolean fresh;
        final TextView source;
        final TextView scoreView;
        final GradientDrawable scoreFace;
        /** 历史/追更卡片左下角：来源图标 + 观看进度。进度取不到时仍可只画图标。 */
        final LinearLayout progressChip;
        final ImageView originIcon;
        final TextView progressView;
        boolean entering;
        boolean exiting;
        float delay;
        float x;
        float y;
        float w = PLATE_W;
        float h = PLATE_H;
        float alpha = 1f;
        float sx;
        float sy;
        float sw = PLATE_W;
        float sh = PLATE_H;
        float salpha = 1f;
        float tx;
        float ty;
        float tw = PLATE_W;
        float th = PLATE_H;
        final Chase cx = new Chase();
        final Chase cy = new Chase();
        final Chase cw = new Chase();
        final Chase ch = new Chase();

        CardSlot() {
            shadow = new ImageView(screen.getContext());
            shadow.setPivotX(0f);
            shadow.setPivotY(0f);
            shadow.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            shadow.setLayoutParams(LauncherScreen.params(0, 0,
                    (int) PLATE_W + SHADOW_PAD * 2, (int) PLATE_H + SHADOW_PAD * 2));
            bindShadow((int) PLATE_W, (int) PLATE_H);
            plate = new FrameLayout(screen.getContext());
            face = new GradientDrawable();
            face.setColor(fonts.cardColor);
            face.setCornerRadius(COVER_RADIUS);
            plate.setBackground(face);
            plate.setClipToOutline(true);
            plate.setPivotX(0f);
            plate.setPivotY(0f);
            plate.setElevation(0f);
            // 横滑只改 scale/位移。图层固定下来，避免每帧重采样封面，也避免开关图层时整排闪一下。
            plate.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            if (Build.VERSION.SDK_INT >= 28) {
                plate.setOutlineSpotShadowColor(0x29000000);
            }
            plate.setLayoutParams(LauncherScreen.params(0, 0, (int) PLATE_W, (int) PLATE_H));
            artwork = new ImageView(screen.getContext());
            artwork.setScaleType(ImageView.ScaleType.CENTER_CROP);
            artwork.setVisibility(View.GONE);
            plate.addView(artwork, LauncherScreen.params(0, 0, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            source = screen.label("", 16, fonts.medium, fonts.sourceColor);
            source.setVisibility(View.GONE);
            plate.addView(source, LauncherScreen.params(8, 8, FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT));

            title = new CoverLabel(screen.getContext());
            title.setTextColor(fonts.primary);
            title.setTextSizePx(26);
            title.setFace(fonts.medium);
            title.setShadow(2f, 0xE0000000);
            title.setLayoutParams(LauncherScreen.params(0, 0, 360, 48));
            title.setLayerType(View.LAYER_TYPE_HARDWARE, null);

            scoreView = screen.label("", 20, fonts.medium, fonts.primary);
            scoreView.setGravity(Gravity.CENTER);
            scoreView.setPadding(10, 0, 10, 0);
            scoreView.setVisibility(View.GONE);
            scoreFace = new GradientDrawable();
            scoreFace.setColor(0xB3000000);
            scoreFace.setCornerRadii(new float[]{0f, 0f, 8f, 8f, 0f, 0f, 8f, 8f});
            scoreView.setBackground(scoreFace);
            FrameLayout.LayoutParams scoreParams = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, 40, Gravity.BOTTOM | Gravity.START);
            scoreView.setMinimumWidth(70);
            plate.addView(scoreView, scoreParams);

            progressChip = new LinearLayout(screen.getContext());
            progressChip.setOrientation(LinearLayout.HORIZONTAL);
            progressChip.setGravity(Gravity.CENTER_VERTICAL);
            progressChip.setPadding(ORIGIN_PAD_L, 0, ORIGIN_PAD_R, 0);
            GradientDrawable progressFace = new GradientDrawable();
            progressFace.setColor(CHIP_COLOR);
            progressFace.setCornerRadii(progressCorners());
            progressChip.setBackground(progressFace);
            progressChip.setVisibility(View.GONE);

            originIcon = new ImageView(screen.getContext());
            originIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            originIcon.setBackgroundColor(0xFFD9D9D9);
            originIcon.setClipToOutline(true);
            originIcon.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), ORIGIN_ICON_RADIUS);
                }
            });
            originIcon.setVisibility(View.GONE);
            LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(ORIGIN_ICON, ORIGIN_ICON);
            progressChip.addView(originIcon, iconParams);

            progressView = screen.label("", Math.round(ORIGIN_TEXT_PX), fonts.medium, Color.WHITE);
            progressView.setGravity(Gravity.CENTER_VERTICAL);
            progressView.setIncludeFontPadding(false);
            progressView.setSingleLine(true);
            progressChip.addView(progressView, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            plate.addView(progressChip, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, Math.round(PROGRESS_CHIP_H),
                    Gravity.BOTTOM | Gravity.START));
        }

        /** 进度贴在封面左下，外角跟封面圆角重合。 */
        private float[] progressCorners() {
            float inner = ORIGIN_INNER_RADIUS;
            return new float[]{0f, 0f, inner, inner, 0f, 0f, COVER_RADIUS, COVER_RADIUS};
        }

        void bind(LauncherContent.Card card) {
            title.setCaption(card.title);
            if (screen.shelfOpen()) {
                title.setTextSizePx(20);
                title.setFace(fonts.regular);
            } else {
                title.setTextSizePx(26);
                title.setFace(fonts.medium);
            }
            face.setColor(card.plateColor != 0 ? card.plateColor : fonts.cardColor);
            artwork.setPadding(0, 0, 0, 0);
            if (card.artwork != null) {
                artwork.setTag(null);
                artwork.setScaleType(card.wide
                        ? ImageView.ScaleType.CENTER_CROP
                        : ImageView.ScaleType.FIT_CENTER);
                int inset = card.wide ? 0 : 24;
                artwork.setPadding(inset, inset, inset, inset);
                artwork.setImageDrawable(card.artwork);
                artwork.setVisibility(View.VISIBLE);
            } else if (card.picture != null && card.picture.length() > 0) {
                artwork.setScaleType(ImageView.ScaleType.CENTER_CROP);
                PosterLoader.load(artwork, card.picture);
            } else {
                artwork.setTag(null);
                artwork.setImageDrawable(null);
                artwork.setVisibility(View.GONE);
            }
            boolean progressShown = bindProgress(card);
            if (progressShown || card.source == null || screen.shelfOpen()) {
                source.setVisibility(View.GONE);
            } else {
                source.setText(card.source);
                source.setVisibility(View.VISIBLE);
            }
            setScore(screen.shelfOpen() ? card.score : null);
        }

        /** 观看进度，前面带来源图标。文案和图标都没有，或当前在详情横滑，就不画。 */
        private boolean bindProgress(LauncherContent.Card card) {
            if (screen.shelfOpen()) {
                hideProgress();
                return false;
            }
            boolean iconShown = bindOriginIcon(card);
            boolean textShown = card.progress != null && card.progress.length() > 0;
            if (!iconShown && !textShown) {
                hideProgress();
                return false;
            }
            if (textShown) {
                progressView.setText(card.progress);
                progressView.setPadding(iconShown ? ORIGIN_TEXT_GAP : 0, 0, 0, 0);
                progressView.setVisibility(View.VISIBLE);
            } else {
                progressView.setText("");
                progressView.setPadding(0, 0, 0, 0);
                progressView.setVisibility(View.GONE);
            }
            progressChip.setVisibility(View.VISIBLE);
            return true;
        }

        /** 历史/追更站外来源图标。取不到应用图标就不画。 */
        private boolean bindOriginIcon(LauncherContent.Card card) {
            String pkg = historyOriginPackage(card);
            Drawable icon = pkg == null ? null : installedAppIcon(pkg);
            if (icon == null) {
                originIcon.setImageDrawable(null);
                originIcon.setVisibility(View.GONE);
                return false;
            }
            originIcon.setImageDrawable(icon);
            originIcon.setVisibility(View.VISIBLE);
            return true;
        }

        private void hideProgress() {
            originIcon.setImageDrawable(null);
            originIcon.setVisibility(View.GONE);
            progressView.setText("");
            progressView.setVisibility(View.GONE);
            progressChip.setVisibility(View.GONE);
        }

        void setScore(String score) {
            boolean show = screen.shelfOpen() && score != null && score.length() > 0;
            scoreView.setText(show ? score : "");
            scoreView.setVisibility(show ? View.VISIBLE : View.GONE);
        }

        void attach() {
            plate.setVisibility(View.VISIBLE);
            title.setVisibility(View.VISIBLE);
            shadow.setVisibility(View.VISIBLE);
            if (shadow.getParent() == null) {
                cardHost.addView(shadow);
            }
            if (plate.getParent() == null) {
                cardHost.addView(plate);
            }
            if (title.getParent() == null) {
                cardHost.addView(title);
            }
        }

        void capture() {
            sx = x;
            sy = y;
            sw = w;
            sh = h;
            salpha = alpha;
        }

        void snap() {
            x = tx;
            y = ty;
            w = tw;
            h = th;
            alpha = exiting ? 0f : 1f;
            entering = false;
            cx.snap(x);
            cy.snap(y);
            cw.snap(w);
            ch.snap(h);
        }

        void aimSpring() {
            cx.value = x;
            cy.value = y;
            cw.value = w;
            ch.value = h;
            cx.aim(tx);
            cy.aim(ty);
            cw.aim(tw);
            ch.aim(th);
        }

        boolean stepSpring(float dt) {
            boolean moving = false;
            moving |= cx.step(dt, Chase.FOCUS);
            moving |= cy.step(dt, Chase.FOCUS);
            moving |= cw.step(dt, Chase.FOCUS);
            moving |= ch.step(dt, Chase.FOCUS);
            x = cx.value;
            y = cy.value;
            w = cw.value;
            h = ch.value;
            alpha = 1f;
            apply();
            return moving;
        }

        void stepMove(float amount) {
            x = LauncherScreen.lerp(sx, tx, amount);
            y = LauncherScreen.lerp(sy, ty, amount);
            w = LauncherScreen.lerp(sw, tw, amount);
            h = LauncherScreen.lerp(sh, th, amount);
            alpha = LauncherScreen.lerp(salpha, 1f, amount);
            apply();
        }

        void stepEnter(float elapsed) {
            float local = (elapsed - delay) / (float) cardUnitMs;
            if (local <= 0f) {
                x = sx;
                y = sy;
                alpha = 0f;
            } else {
                float amount = LauncherScreen.MOTION.getInterpolation(Math.min(1f, local));
                x = LauncherScreen.lerp(sx, tx, amount);
                y = LauncherScreen.lerp(sy, ty, amount);
                alpha = amount;
            }
            w = tw;
            h = th;
            apply();
        }

        void stepExit(float amount) {
            float eased = LauncherScreen.MOTION.getInterpolation(Math.min(1f, amount));
            x = LauncherScreen.lerp(sx, tx, eased);
            y = LauncherScreen.lerp(sy, ty, eased);
            w = sw;
            h = sh;
            alpha = salpha * (1f - eased);
            apply();
        }

        void apply() {
            FrameLayout.LayoutParams plateParams = (FrameLayout.LayoutParams) plate.getLayoutParams();
            int plateW = screen.shelfOpen() ? shelfFocusW() : (int) PLATE_W;
            int plateH = screen.shelfOpen() ? shelfFocusH() : (int) PLATE_H;
            if (plateParams.width != plateW || plateParams.height != plateH) {
                plateParams.width = plateW;
                plateParams.height = plateH;
                plate.setLayoutParams(plateParams);
            }
            float scaleX = w / plateW;
            float scaleY = h / plateH;
            if (plate.getScaleX() != scaleX) {
                plate.setScaleX(scaleX);
            }
            if (plate.getScaleY() != scaleY) {
                plate.setScaleY(scaleY);
            }
            if (plate.getLayerType() != View.LAYER_TYPE_HARDWARE) {
                plate.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            }
            if (title.getLayerType() != View.LAYER_TYPE_HARDWARE) {
                title.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            }
            if (shadow.getLayerType() != View.LAYER_TYPE_HARDWARE) {
                shadow.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            }
            if (plate.getX() != x) {
                plate.setX(x);
            }
            if (plate.getY() != y) {
                plate.setY(y);
            }
            if (plate.getAlpha() != alpha) {
                plate.setAlpha(alpha);
            }
            boolean onScreen = alpha > 0.01f
                    && x + w > -48f
                    && x < DesignScaleLayout.DESIGN_WIDTH + 48f;
            int vis = onScreen ? View.VISIBLE : View.INVISIBLE;
            if (plate.getVisibility() != vis) {
                plate.setVisibility(vis);
                title.setVisibility(vis);
                shadow.setVisibility(vis);
            }
            if (!onScreen) {
                return;
            }
            bindShadow(plateW, plateH);
            placeShadow();
            if (screen.shelfOpen() && !rowMoving) {
                boolean grown = w >= (shelfFocusW() + shelfCardW()) / 2f;
                title.setTextSizePx(grown ? 24 : 20);
                title.setFace(grown ? fonts.medium : fonts.regular);
            }
            if (!rowMoving) {
                title.setCoverWidth(w);
                title.setFocused(focused && !exiting);
            }
            if (title.getX() != x) {
                title.setX(x);
            }
            float titleY = y + h + 16f;
            if (title.getY() != titleY) {
                title.setY(titleY);
            }
            if (title.getAlpha() != alpha) {
                title.setAlpha(alpha);
            }
            if (scoreView.getVisibility() == View.VISIBLE && !rowMoving) {
                boolean scoreFocus = w >= (shelfFocusW() + shelfCardW()) / 2f;
                int badgeHeight = scoreFocus ? 42 : 40;
                scoreView.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, scoreFocus ? 20 : 18);
                scoreView.setMinimumWidth(scoreFocus ? 76 : 70);
                FrameLayout.LayoutParams scoreParams = (FrameLayout.LayoutParams) scoreView.getLayoutParams();
                if (scoreParams.height != badgeHeight) {
                    scoreParams.height = badgeHeight;
                    scoreView.setLayoutParams(scoreParams);
                }
            }
        }

        void bindShadow(int plateW, int plateH) {
            FrameLayout.LayoutParams shadowParams = (FrameLayout.LayoutParams) shadow.getLayoutParams();
            int width = plateW + SHADOW_PAD * 2;
            int height = plateH + SHADOW_PAD * 2;
            if (shadowParams.width != width || shadowParams.height != height) {
                shadowParams.width = width;
                shadowParams.height = height;
                shadow.setLayoutParams(shadowParams);
            }
            boolean resized = shadowPlateW != plateW || shadowPlateH != plateH || cardShadow == null;
            Bitmap bitmap = cardShadow(plateW, plateH);
            if (resized || shadow.getDrawable() == null) {
                shadow.setImageBitmap(bitmap);
            }
        }

        void placeShadow() {
            if (plate.getElevation() != 0f) {
                plate.setElevation(0f);
            }
            if (shadow.getVisibility() != View.VISIBLE) {
                shadow.setVisibility(View.VISIBLE);
            }
            float scaleX = plate.getScaleX();
            float scaleY = plate.getScaleY();
            float shadowX = x - SHADOW_PAD * scaleX;
            float shadowY = y - SHADOW_PAD * scaleY;
            if (shadow.getX() != shadowX) {
                shadow.setX(shadowX);
            }
            if (shadow.getY() != shadowY) {
                shadow.setY(shadowY);
            }
            if (shadow.getScaleX() != scaleX) {
                shadow.setScaleX(scaleX);
            }
            if (shadow.getScaleY() != scaleY) {
                shadow.setScaleY(scaleY);
            }
            if (shadow.getAlpha() != alpha) {
                shadow.setAlpha(alpha);
            }
        }

        void raise() {
            shadow.bringToFront();
            plate.bringToFront();
            title.bringToFront();
        }

        void park() {
            entering = false;
            exiting = false;
            focused = false;
            alpha = 0f;
            x = -2400f;
            y = 0f;
            apply();
            plate.setVisibility(View.INVISIBLE);
            title.setVisibility(View.INVISIBLE);
            shadow.setVisibility(View.INVISIBLE);
            artwork.setTag(null);
            artwork.setImageDrawable(null);
            hideProgress();
        }
    }

    private Bitmap cardShadow(int plateW, int plateH) {
        if (cardShadow != null && shadowPlateW == plateW && shadowPlateH == plateH) {
            return cardShadow;
        }
        int width = plateW + SHADOW_PAD * 2;
        int height = plateH + SHADOW_PAD * 2;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0x01000000);
        paint.setShadowLayer(14f, 0f, 4f, 0x8C000000);
        RectF card = new RectF(SHADOW_PAD, SHADOW_PAD, SHADOW_PAD + plateW, SHADOW_PAD + plateH);
        canvas.drawRoundRect(card, COVER_RADIUS, COVER_RADIUS, paint);
        Paint clear = new Paint(Paint.ANTI_ALIAS_FLAG);
        clear.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        canvas.drawRoundRect(card, COVER_RADIUS, COVER_RADIUS, clear);
        cardShadow = bitmap;
        shadowPlateW = plateW;
        shadowPlateH = plateH;
        return cardShadow;
    }

    /** 历史条目的来源包名写在 component，且不含 Activity 路径（应用卡片才是 pkg/cls）。 */
    private static String historyOriginPackage(LauncherContent.Card card) {
        if (card == null || card.component == null || card.component.length() == 0) {
            return null;
        }
        if (card.component.indexOf('/') >= 0) {
            return null;
        }
        return card.component;
    }

    /**
     * 来源小图标：用应用 {@code android:icon}（不是 banner）。
     * 优先 xxxhdpi/xxhdpi 资源，再画到 2× 尺寸并开滤波，避免默认密度图硬缩发锯齿。
     */
    private Drawable installedAppIcon(String pkg) {
        Drawable cached = originIcons.get(pkg);
        if (cached != null) {
            return cached.getConstantState() != null
                    ? cached.getConstantState().newDrawable().mutate() : cached;
        }
        try {
            PackageManager pm = screen.getContext().getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            Drawable raw = loadDenseAppIcon(pm, info);
            if (raw == null) {
                raw = pm.getApplicationIcon(info);
            }
            Drawable icon = smoothIcon(raw, ORIGIN_ICON);
            if (icon != null) {
                originIcons.put(pkg, icon);
            }
            return icon;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Drawable loadDenseAppIcon(PackageManager pm, ApplicationInfo info) {
        if (info.icon == 0) {
            return null;
        }
        try {
            Resources res = pm.getResourcesForApplication(info);
            int[] densities = {
                    DisplayMetrics.DENSITY_XXXHIGH,
                    DisplayMetrics.DENSITY_XXHIGH,
                    DisplayMetrics.DENSITY_XHIGH,
                    DisplayMetrics.DENSITY_HIGH,
            };
            for (int i = 0; i < densities.length; i++) {
                Drawable d = res.getDrawableForDensity(info.icon, densities[i], null);
                if (d != null) {
                    return d.mutate();
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private Drawable smoothIcon(Drawable raw, int edgePx) {
        if (raw == null || edgePx <= 0) {
            return raw;
        }
        int draw = Math.max(edgePx * 2, 48);
        Bitmap bitmap = Bitmap.createBitmap(draw, draw, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Drawable copy = raw.getConstantState() != null
                ? raw.getConstantState().newDrawable().mutate() : raw.mutate();
        copy.setBounds(0, 0, draw, draw);
        copy.draw(canvas);
        BitmapDrawable out = new BitmapDrawable(screen.getContext().getResources(), bitmap);
        out.setFilterBitmap(true);
        out.setAntiAlias(true);
        return out;
    }
}
