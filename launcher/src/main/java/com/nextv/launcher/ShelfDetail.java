package com.nextv.launcher;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * Category shelf chrome (back arrow, heading, bottom fade) and the detail
 * block shown for the focused shelf card.
 */
final class ShelfDetail {
    private final LauncherScreen screen;
    private final Fonts fonts;
    private boolean shelfOpen;
    private int shelfIndex;
    private ImageView shelfBack;
    private TextView shelfHeading;
    private View shelfFade;
    private TextView detailTitle;
    private TextView detailEpisodes;
    private TextView detailYear;
    private TextView detailArea;
    private TextView detailDirector;
    private TextView detailActors;
    private TextView detailBrief;
    private View playButton;
    private ImageView playIcon;
    private TextView playLabel;

    ShelfDetail(LauncherScreen screen, Fonts fonts) {
        this.screen = screen;
        this.fonts = fonts;
    }

    private String customTitle;

    boolean shelfOpen() {
        return shelfOpen;
    }

    void showShelf(int index) {
        customTitle = null;
        revealShelf(index);
    }

    void showNamed(String title) {
        customTitle = title;
        revealShelf(0);
    }

    private void revealShelf(int index) {
        screen.backdrop.clearBackdrop();
        shelfOpen = true;
        shelfIndex = index;
        screen.menu.setMenuVisible(false);
        screen.leftScrim.setVisibility(View.GONE);
        shelfBack.setVisibility(View.VISIBLE);
        shelfHeading.setVisibility(View.VISIBLE);
        // 底部渐隐已经烘焙进架子背景，卡片下面不再单独铺一层全屏遮罩。
        shelfFade.setVisibility(View.GONE);
        screen.rail.clearAll();
        placeShelf(index);
        showShelfInfo(null);
        screen.status.setClockVisible(false);
        screen.backdrop.fadeBackdrop(null);
    }

    void moveShelf(int index) {
        if (!shelfOpen) {
            return;
        }
        screen.backdrop.clearBackdrop();
        screen.rail.clearAll();
        placeShelf(index);
        showShelfInfo(null);
    }

    void hideShelf() {
        if (!shelfOpen && (shelfBack == null || shelfBack.getVisibility() != View.VISIBLE)) {
            return;
        }
        shelfOpen = false;
        customTitle = null;
        screen.backdrop.clearBackdrop();
        showShelfInfo(null);
        if (shelfBack != null) {
            shelfBack.setVisibility(View.GONE);
            shelfHeading.setVisibility(View.GONE);
            shelfFade.setVisibility(View.GONE);
        }
        if (screen.chromeReady) {
            screen.menu.setMenuVisible(true);
            screen.leftScrim.setVisibility(View.VISIBLE);
            screen.syncColumnScrim();
            screen.menu.layoutMenu(screen.menuFocus());
        }
        screen.status.setClockVisible(true);
    }

    /** Hides the shelf chrome while the play page or search board covers it. */
    void coverChrome() {
        if (shelfFade != null) {
            shelfFade.setVisibility(View.GONE);
        }
        if (shelfHeading != null) {
            shelfHeading.setVisibility(View.GONE);
        }
        if (shelfBack != null) {
            shelfBack.setVisibility(View.GONE);
        }
    }

    void restoreShelfSurface() {
        screen.rail.setHostVisibility(View.VISIBLE);
        if (shelfFade != null) {
            shelfFade.setVisibility(View.GONE);
        }
        if (shelfHeading != null) {
            shelfHeading.setText(customTitle != null ? customTitle : LauncherContent.shelf()[shelfIndex]);
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) shelfHeading.getLayoutParams();
            lp.width = 420;
            shelfHeading.setLayoutParams(lp);
            shelfHeading.setVisibility(View.VISIBLE);
        }
        if (shelfBack != null) {
            shelfBack.setVisibility(View.VISIBLE);
        }
        screen.backdrop.restoreShelfBackdrop();
        screen.status.setClockVisible(false);
    }

    void raiseChrome() {
        if (shelfBack != null) {
            shelfBack.bringToFront();
        }
        if (shelfHeading != null) {
            shelfHeading.bringToFront();
        }
    }

    void ensureShelf() {
        screen.backdrop.ensureBackdrop();
        shelfBack = new ImageView(screen.getContext());
        shelfBack.setImageResource(R.drawable.ic_back);
        shelfBack.setScaleType(ImageView.ScaleType.FIT_CENTER);
        shelfBack.setContentDescription(Text.of(screen.getContext(), R.string.shelf_back));
        shelfBack.setVisibility(View.GONE);
        screen.addView(shelfBack, LauncherScreen.params(64, 62, 32, 32));
        shelfHeading = screen.label("", 32, fonts.regular, fonts.primary);
        shelfHeading.setShadowLayer(1.6f, 0f, 0f, 0xE0000000);
        shelfHeading.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        shelfHeading.setVisibility(View.GONE);
        screen.addView(shelfHeading, LauncherScreen.params(120, 59, 420, 39));
        shelfFade = ShadeView.topBottom(screen.getContext(), Color.TRANSPARENT, 0xCC000000);
        shelfFade.setVisibility(View.GONE);
        screen.cardHost().addView(shelfFade, 0, LauncherScreen.params(0, 0, DesignScaleLayout.DESIGN_WIDTH, DesignScaleLayout.DESIGN_HEIGHT));
        detailTitle = screen.label("", 56, fonts.medium, fonts.primary);
        detailTitle.setMaxWidth(760);
        detailTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        detailTitle.setGravity(Gravity.CENTER_VERTICAL);
        detailTitle.setShadowLayer(1.6f, 0f, 0f, 0xE0000000);
        detailTitle.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        detailTitle.setVisibility(View.GONE);
        screen.addView(detailTitle, LauncherScreen.params(80, 355, FrameLayout.LayoutParams.WRAP_CONTENT, 78));
        detailEpisodes = screen.label("", 20, fonts.regular, fonts.primary);
        detailEpisodes.setGravity(Gravity.CENTER_VERTICAL);
        detailEpisodes.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        detailEpisodes.setVisibility(View.GONE);
        screen.addView(detailEpisodes, LauncherScreen.params(0, 0, FrameLayout.LayoutParams.WRAP_CONTENT, 31));
        detailYear = screen.label("", 19, fonts.light, fonts.primary);
        detailYear.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        detailYear.setVisibility(View.GONE);
        screen.addView(detailYear, LauncherScreen.params(0, 0, FrameLayout.LayoutParams.WRAP_CONTENT, 31));
        detailArea = screen.label("", 19, fonts.light, fonts.primary);
        detailArea.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        detailArea.setVisibility(View.GONE);
        screen.addView(detailArea, LauncherScreen.params(0, 0, FrameLayout.LayoutParams.WRAP_CONTENT, 31));
        detailDirector = screen.label("", 19, fonts.light, fonts.primary);
        detailDirector.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        detailDirector.setVisibility(View.GONE);
        screen.addView(detailDirector, LauncherScreen.params(0, 0, FrameLayout.LayoutParams.WRAP_CONTENT, 31));
        detailActors = screen.label("", 19, fonts.light, fonts.primary);
        detailActors.setEllipsize(android.text.TextUtils.TruncateAt.END);
        detailActors.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        detailActors.setVisibility(View.GONE);
        screen.addView(detailActors, LauncherScreen.params(0, 0, 880, 31));
        detailBrief = screen.label("", 19, fonts.light, fonts.primary);
        detailBrief.setSingleLine(false);
        detailBrief.setMaxLines(3);
        detailBrief.setEllipsize(android.text.TextUtils.TruncateAt.END);
        detailBrief.setLineSpacing(9f, 1f);
        if (Build.VERSION.SDK_INT >= 28) {
            detailBrief.setLineHeight(31);
        }
        detailBrief.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        detailBrief.setVisibility(View.GONE);
        screen.addView(detailBrief, LauncherScreen.params(0, 0, 880, 93));
        FrameLayout button = new FrameLayout(screen.getContext());
        GradientDrawable playFace = new GradientDrawable();
        playFace.setColor(Color.WHITE);
        playFace.setCornerRadius(8f);
        button.setBackground(playFace);
        button.setElevation(6f);
        if (Build.VERSION.SDK_INT >= 28) {
            button.setOutlineSpotShadowColor(0x29000000);
        }
        button.setVisibility(View.GONE);
        playIcon = new ImageView(screen.getContext());
        playIcon.setImageResource(R.drawable.ic_play);
        playIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        button.addView(playIcon, LauncherScreen.params(54, 13, 30, 30));
        playLabel = screen.label(Text.of(screen.getContext(), R.string.shelf_play), 24, fonts.medium, Color.BLACK);
        playLabel.setGravity(Gravity.CENTER);
        button.addView(playLabel, LauncherScreen.params(106, 11, 64, 34));
        playButton = button;
        screen.addView(playButton, LauncherScreen.params(80, 591, 254, 56));
    }

    void setPlayChecking(boolean checking) {
        if (playButton == null || playIcon == null || playLabel == null) {
            return;
        }
        playIcon.setVisibility(checking ? View.GONE : View.VISIBLE);
        playLabel.setText(checking ? R.string.shelf_checking : R.string.shelf_play);
        FrameLayout.LayoutParams label = (FrameLayout.LayoutParams) playLabel.getLayoutParams();
        label.leftMargin = checking ? 0 : 106;
        label.width = checking ? 254 : 64;
        playLabel.setLayoutParams(label);
    }

    void showShelfInfo(LauncherContent.Card card) {
        if (detailTitle == null) {
            return;
        }
        if (screen.playPageOpen() && card != null) {
            return;
        }
        if (!shelfOpen || card == null) {
            detailTitle.setVisibility(View.GONE);
            playButton.setVisibility(View.GONE);
            hideInfo(detailEpisodes);
            hideInfo(detailYear);
            hideInfo(detailArea);
            hideInfo(detailDirector);
            hideInfo(detailActors);
            hideInfo(detailBrief);
            return;
        }
        detailTitle.setText(card.title);
        detailTitle.setVisibility(View.VISIBLE);
        playButton.setVisibility(View.VISIBLE);
        float titleWidth = Math.min(760f, detailTitle.getPaint().measureText(card.title == null ? "" : card.title));
        placeInfo(detailEpisodes, card.episodes, 80f + titleWidth + 32f, 394f);
        float meta = 80f;
        meta = placeInfo(detailYear, labeled(R.string.detail_year, card.year), meta, 465f);
        meta = placeInfo(detailArea, labeled(R.string.detail_area, card.area), meta, 465f);
        placeInfo(detailDirector, labeled(R.string.detail_director, card.director), meta, 465f);
        placeInfo(detailActors, labeled(R.string.detail_actors, names(card.actor)), 80f, 520f);
        hideInfo(detailBrief);
        screen.rail.setScore(screen.shownCard, card.score);
    }

    void publishShelfInfo(int focus) {
        if (!shelfOpen) {
            return;
        }
        LauncherContent.Card[] row = LauncherContent.sections()[LauncherContent.SUBSCRIPTION].cards;
        showShelfInfo(focus >= 0 && focus < row.length ? row[focus] : null);
    }

    private void placeShelf(int index) {
        shelfIndex = index;
        shelfHeading.setText(customTitle != null ? customTitle : LauncherContent.shelf()[index]);
    }

    private float placeInfo(TextView view, String text, float x, float y) {
        if (text == null || text.length() == 0) {
            view.setVisibility(View.GONE);
            return x;
        }
        view.setText(text);
        view.setShadowLayer(1.6f, 0f, 0f, 0xE0000000);
        if (view.getLayerType() != View.LAYER_TYPE_HARDWARE) {
            view.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }
        view.setX(x);
        view.setY(y);
        view.setVisibility(View.VISIBLE);
        return x + view.getPaint().measureText(text) + 40f;
    }

    private void hideInfo(TextView view) {
        if (view != null) {
            view.setVisibility(View.GONE);
        }
    }

    private String labeled(int label, String value) {
        if (value == null || value.length() == 0) {
            return "";
        }
        return Text.of(screen.getContext(), label, value);
    }

    private static String names(String value) {
        if (value == null || value.length() == 0) {
            return "";
        }
        return value.replace(',', '、').replace('，', '、');
    }
}
