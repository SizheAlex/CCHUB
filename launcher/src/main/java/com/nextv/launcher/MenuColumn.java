package com.nextv.launcher;

import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.TextPaint;
import android.text.style.ForegroundColorSpan;
import android.text.style.MetricAffectingSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * Left-hand menu column. The selected row stays on a fixed anchor and the
 * other rows glide into the slots above and below it.
 */
final class MenuColumn {
    static final long MENU_MS = 280L;
    private static final long MENU_HOLD_MS = 160L;
    private static final int MENU_ANCHOR_X = 116;
    /** 静止时图标宽 24，以锚点居中。名称在图标右侧，间隔 20。 */
    private static final int ICON_SLOT_IDLE = 24;
    private static final int ICON_TEXT_GAP = 20;
    static final int ICON_LEFT = MENU_ANCHOR_X - ICON_SLOT_IDLE / 2;
    /** 未选中栏目名称的左边缘。 */
    static final int LABEL_LEFT = ICON_LEFT + ICON_SLOT_IDLE + ICON_TEXT_GAP;
    // 焦点卡顶边从 777 抬到 742，上面的栏目整组上移 35，和列表的上间距不变。
    // 卡的底边仍是 921。封面标题从 24 加到 26 后字面再向下 3，下面的栏目到 1014，空隙不变。
    private static final int ABOVE_STEP = 85;
    /** 选中项正上方那一格。再往上每格 {@link #ABOVE_STEP}，栏目变少时顶部跟着上收。 */
    private static final int ABOVE_NEAREST = 569;
    private static final int SELECTED_Y = 662;
    private static final int NEXT_Y = 1014;
    private static final float TEXT_SCALE_IDLE = 26f / 40f;

    private final LauncherScreen screen;
    private final Fonts fonts;
    private final MenuRow[] rows = new MenuRow[LauncherContent.sections().length];
    private FrameMotion menuAnimator;
    private long menuStamp;
    private final Chase menuChase = new Chase();
    private float menuFocus = LauncherContent.HISTORY;
    private int menuIndex = LauncherContent.HISTORY;
    private int menuDirection;
    boolean menuHeld;
    private boolean menuCruise;
    private boolean menuPending;
    private boolean glideArrival;

    MenuColumn(LauncherScreen screen, Fonts fonts) {
        this.screen = screen;
        this.fonts = fonts;
    }

    float menuFocus() {
        return menuFocus;
    }

    void attach() {
        for (int i = 0; i < rows.length; i++) {
            rows[i] = new MenuRow(LauncherContent.sections()[i]);
            rows[i].attach(screen);
        }
    }

    boolean isAnimating() {
        return menuAnimator != null;
    }

    void press(int direction, boolean repeat) {
        menuHeld = true;
        menuDirection = direction;
        if (repeat) {
            menuCruise = true;
            if (menuAnimator == null) {
                beginMenuStep(direction, MENU_HOLD_MS);
            }
            return;
        }
        menuCruise = false;
        if (menuAnimator == null) {
            beginMenuStep(direction, MENU_MS);
        } else {
            menuPending = true;
        }
    }

    void release() {
        menuHeld = false;
        menuCruise = false;
    }

    void snapMenu(int selected) {
        if (menuAnimator != null) {
            menuAnimator.stop();
            menuAnimator = null;
        }
        menuHeld = false;
        menuCruise = false;
        menuPending = false;
        menuIndex = selected;
        menuFocus = selected;
        menuChase.snap(selected);
        glideArrival = false;
        layoutMenu(menuFocus);
        screen.removeCallbacks(screen.reloadRunner);
    }

    private void beginMenuStep(int direction, long duration) {
        final int count = rows.length;
        final int raw = menuIndex + direction;
        final boolean wrap = raw < 0 || raw >= count;
        if (wrap) {
            duration = MENU_MS;
        }
        final int next = Math.floorMod(raw, count);
        final float from = menuFocus;
        final float to = from + direction;
        final boolean glide = menuCruise;
        final long stepMs = duration;
        menuDirection = direction;
        menuIndex = next;
        screen.shownSection = next;
        screen.shownCard = 0;
        glideArrival = glide;
        screen.removeCallbacks(screen.reloadRunner);
        if (screen.sectionChange != null) {
            screen.sectionChange.onSectionChanged(next);
        }
        screen.rail.showSection(LauncherContent.sections()[next], 0, true, direction, glide ? (int) stepMs : 0);
        screen.setContentDescription(LauncherContent.sections()[next].zh);

        setMenuLayers(View.LAYER_TYPE_HARDWARE);
        menuChase.value = menuFocus;
        menuChase.aim(to);
        menuStamp = -1L;
        final FrameMotion motion = new FrameMotion() {
            @Override
            boolean onFrame(long elapsedMs) {
                float dt = menuStamp < 0L ? 0.016f : (elapsedMs - menuStamp) / 1000f;
                menuStamp = elapsedMs;
                boolean moving = menuChase.step(dt, glide ? Chase.SLIDE : Chase.FOCUS);
                menuFocus = menuChase.value;
                layoutMenu(menuFocus);
                return moving;
            }

            @Override
            void onEnd() {
                if (menuAnimator != this) {
                    return;
                }
                menuAnimator = null;
                menuFocus = menuIndex;
                menuChase.snap(menuIndex);
                layoutMenu(menuFocus);
                if (menuHeld && menuCruise) {
                    beginMenuStep(menuDirection, MENU_HOLD_MS);
                } else if (menuPending) {
                    menuPending = false;
                    beginMenuStep(menuDirection, MENU_MS);
                } else if (glideArrival) {
                    glideArrival = false;
                    screen.rail.showSection(LauncherContent.sections()[menuIndex], 0, true, menuDirection);
                    screen.scheduleSettled();
                } else {
                    screen.scheduleSettled();
                }
            }
        };
        menuAnimator = motion;
        motion.start();
    }

    void layoutMenu(float focus) {
        for (int i = 0; i < rows.length; i++) {
            rows[i].place(relative(i - focus), menuDirection);
        }
    }

    /** 选中项上方还能放下的栏目数：一格留给下方，其余绕到上面。 */
    private static int aboveCount() {
        return LauncherContent.sections().length - 2;
    }

    private static float menuTop() {
        return ABOVE_NEAREST - (aboveCount() - 1f) * ABOVE_STEP;
    }

    private static float relative(float delta) {
        float count = LauncherContent.sections().length;
        float above = aboveCount();
        float shifted = delta + above;
        float wrapped = shifted - count * (float) Math.floor(shifted / count);
        return wrapped - above;
    }

    private static float yForRel(float rel) {
        if (rel <= -1f) {
            return ABOVE_NEAREST + (rel + 1f) * ABOVE_STEP;
        }
        if (rel <= 0f) {
            return ABOVE_NEAREST + (rel + 1f) * (SELECTED_Y - ABOVE_NEAREST);
        }
        return SELECTED_Y + rel * (NEXT_Y - SELECTED_Y);
    }

    void setMenuLayers(int type) {
        for (int i = 0; i < rows.length; i++) {
            rows[i].setLayer(type);
        }
    }

    boolean menuVisible() {
        for (int i = 0; i < rows.length; i++) {
            if (rows[i] != null) {
                return rows[i].icon.getVisibility() == View.VISIBLE;
            }
        }
        return false;
    }

    void setMenuVisible(boolean shown) {
        for (int i = 0; i < rows.length; i++) {
            if (rows[i] != null) {
                rows[i].setVisible(shown);
            }
        }
    }

    private CharSequence menuLabel(LauncherContent.Section section, boolean selected, float zhSize, float enSize) {
        String text = section.zh + " " + section.en;
        SpannableString span = new SpannableString(text);
        int split = section.zh.length();
        span.setSpan(new FontSpan(selected ? fonts.medium : fonts.light, zhSize), 0, split, SpannableString.SPAN_EXCLUSIVE_EXCLUSIVE);
        span.setSpan(new ForegroundColorSpan(fonts.primary), 0, split, SpannableString.SPAN_EXCLUSIVE_EXCLUSIVE);
        span.setSpan(new FontSpan(selected ? fonts.regular : fonts.thin, enSize), split, text.length(),
                SpannableString.SPAN_EXCLUSIVE_EXCLUSIVE);
        span.setSpan(new ForegroundColorSpan(selected ? fonts.primary : fonts.english), split, text.length(),
                SpannableString.SPAN_EXCLUSIVE_EXCLUSIVE);
        return span;
    }

    private final class MenuRow {
        final LauncherContent.Glyph glyph;
        final LauncherContent.Glyph selectedGlyph;
        final ImageView icon;
        final ImageView selectedIcon;
        final LauncherContent.Section section;
        final TextView idle;
        final TextView active;
        final int iconWidth;
        final int iconHeight;
        final int selectedWidth;
        final int selectedHeight;
        float textTop = SELECTED_Y;
        float emphasis;
        float alpha = 1f;

        MenuRow(LauncherContent.Section section) {
            this.section = section;
            glyph = section.icon;
            selectedGlyph = section.selectedIcon;
            icon = scaledIcon(glyph);
            iconWidth = icon.getLayoutParams().width;
            iconHeight = icon.getLayoutParams().height;
            if (selectedGlyph != null) {
                selectedIcon = scaledIcon(selectedGlyph);
                selectedWidth = selectedIcon.getLayoutParams().width;
                selectedHeight = selectedIcon.getLayoutParams().height;
            } else {
                selectedIcon = null;
                selectedWidth = 0;
                selectedHeight = 0;
            }
            idle = menuText(section, false);
            active = menuText(section, true);
        }

        void attach(FrameLayout parent) {
            parent.addView(icon);
            if (selectedIcon != null) {
                parent.addView(selectedIcon);
            }
            parent.addView(idle);
            parent.addView(active);
        }

        void setVisible(boolean shown) {
            int visibility = shown ? View.VISIBLE : View.GONE;
            icon.setVisibility(visibility);
            if (selectedIcon != null) {
                selectedIcon.setVisibility(visibility);
            }
            idle.setVisibility(visibility);
            active.setVisibility(visibility);
        }

        void place(float rel, int direction) {
            if (rel > 1f) {
                float progress = direction < 0 ? rel - 1f : 2f - rel;
                progress = Math.max(0f, Math.min(1f, progress));
                emphasis = 0f;
                if (progress < 0.34f) {
                    float amount = progress / 0.34f;
                    textTop = direction < 0 ? NEXT_Y + 36f * amount : menuTop() - 36f * amount;
                    alpha = 1f - amount;
                } else {
                    float amount = (progress - 0.34f) / 0.66f;
                    textTop = direction < 0 ? LauncherScreen.lerp(menuTop() - 42f, menuTop(), amount) : LauncherScreen.lerp(NEXT_Y + 42f, NEXT_Y, amount);
                    alpha = amount;
                }
            } else {
                textTop = yForRel(rel);
                emphasis = Math.max(0f, 1f - Math.abs(rel));
                alpha = 1f;
            }
            apply();
        }

        void apply() {
            float slot = LauncherScreen.lerp(ICON_SLOT_IDLE, 40f, emphasis);
            float iconTop = textTop + LauncherScreen.lerp(11f, 8f, emphasis);
            float iconLeft = MENU_ANCHOR_X - slot / 2f;
            float revealed = alpha * screen.columnReveal();
            float iconAlpha = revealed * LauncherScreen.lerp(0.72f, 1f, emphasis);
            float idleAlpha = iconAlpha * (selectedIcon == null ? 1f : (1f - emphasis));
            placeIcon(icon, glyph, iconWidth, iconHeight, slot, iconLeft, iconTop, idleAlpha);
            if (selectedIcon != null) {
                placeIcon(selectedIcon, selectedGlyph, selectedWidth, selectedHeight, slot, iconLeft, iconTop, revealed * emphasis);
            }
            float textScale = LauncherScreen.lerp(TEXT_SCALE_IDLE, 1f, emphasis);
            float textLeft = iconLeft + slot + ICON_TEXT_GAP;
            float textCenter = textTop + LauncherScreen.lerp(22.5f, 28f, emphasis);
            placeText(idle, textLeft, textCenter, revealed * (1f - emphasis), textScale);
            placeText(active, textLeft, textCenter, revealed * emphasis, textScale);
        }

        void setLayer(int type) {
            icon.setLayerType(type, null);
            if (selectedIcon != null) {
                selectedIcon.setLayerType(type, null);
            }
            idle.setLayerType(type, null);
            active.setLayerType(type, null);
        }

        private ImageView scaledIcon(LauncherContent.Glyph source) {
            int width = Math.max(1, Math.round(source.w * 40f / source.frame));
            int height = Math.max(1, Math.round(source.h * 40f / source.frame));
            ImageView image = new ImageView(screen.getContext());
            image.setImageResource(source.drawable);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            image.setLayoutParams(LauncherScreen.params(0, 0, width, height));
            image.setPivotX(width / 2f);
            image.setPivotY(height / 2f);
            return image;
        }

        private TextView menuText(LauncherContent.Section section, boolean selected) {
            TextView view = new TextView(screen.getContext());
            view.setIncludeFontPadding(false);
            view.setSingleLine(true);
            view.setGravity(Gravity.CENTER_VERTICAL);
            view.setText(menuLabel(section, selected, 40f, 32f));
            view.setShadowLayer(8f, 0f, 1f, 0xCC000000);
            view.setContentDescription(section.zh + " " + section.en);
            view.setLayoutParams(LauncherScreen.params(0, 0, 480, 56));
            view.setPivotX(0f);
            view.setPivotY(28f);
            return view;
        }
    }

    private static void placeIcon(ImageView image, LauncherContent.Glyph glyph, int viewWidth, int viewHeight,
                                   float slot, float iconLeft, float iconTop, float alpha) {
        float scale = slot / 40f;
        float centerX = iconLeft
                + glyph.x * slot / glyph.frame
                + glyph.w * slot / glyph.frame / 2f;
        float centerY = iconTop
                + glyph.y * slot / glyph.frame
                + glyph.h * slot / glyph.frame / 2f;
        image.setScaleX(scale);
        image.setScaleY(scale);
        image.setX(centerX - viewWidth / 2f);
        image.setY(centerY - viewHeight / 2f);
        image.setAlpha(alpha);
    }

    private static void placeText(TextView view, float left, float centerY, float alpha, float scale) {
        view.setScaleX(scale);
        view.setScaleY(scale);
        view.setX(left);
        view.setY(centerY - 28f);
        view.setAlpha(alpha);
    }

    private static final class FontSpan extends MetricAffectingSpan {
        private final Typeface typeface;
        private final float size;

        FontSpan(Typeface typeface, float size) {
            this.typeface = typeface;
            this.size = size;
        }

        @Override
        public void updateDrawState(TextPaint paint) {
            apply(paint);
        }

        @Override
        public void updateMeasureState(TextPaint paint) {
            apply(paint);
        }

        private void apply(TextPaint paint) {
            paint.setTypeface(typeface);
            paint.setTextSize(size);
        }
    }
}
