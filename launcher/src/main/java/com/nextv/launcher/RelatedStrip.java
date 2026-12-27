package com.nextv.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 电影详情页底部：豆瓣「喜欢这部电影的人也喜欢」。
 * 标题比原先「选集」略靠下，离播放按钮远一点、离海报近一点；海报一屏 7 张，平时只露出上沿，焦点进来后介绍、按钮和海报一起上移。
 * 海报钉在硬件层上，圆角预先烘焙；换焦只改位移和缩放。
 */
final class RelatedStrip {
    /** 按钮底边 833，海报上沿 1008；标题落在中间偏下，上留空、下贴近海报。 */
    static final int HEAD_TOP = 904;
    private static final int LEFT = 70;
    private static final int COUNT = 10;
    private static final int CARD_W = 216;
    private static final int CARD_H = 288;
    private static final int FOCUS_W = 240;
    private static final int FOCUS_H = 320;
    private static final int GAP = 32;
    private static final int PEEK = 72;
    private static final int REST_POSTER_TOP = DesignScaleLayout.DESIGN_HEIGHT - PEEK;
    private static final int CAPTION_H = 36;
    private static final int CAPTION_GAP = 8;
    private static final int BOTTOM_PAD = 18;
    private static final int LIFTED_POSTER_BOTTOM =
            DesignScaleLayout.DESIGN_HEIGHT - BOTTOM_PAD - CAPTION_H - CAPTION_GAP;
    private static final int LIFT = REST_POSTER_TOP - (LIFTED_POSTER_BOTTOM - CARD_H);
    private static final float POSTER_RADIUS = 16f;
    private static final float REST_SCALE = CARD_W / (float) FOCUS_W;
    private static final int POSTER = 0xFFD9D9D9;
    private static final int REST = 0xFFD5DAE2;

    private final PlayPicker picker;
    private final TextView title;
    private final FrameLayout host;
    private final Tile[] tiles = new Tile[COUNT];
    private final Map<String, Bitmap> faces = new HashMap<String, Bitmap>();
    private final Set<String> loading = new HashSet<String>();
    private final Chase focusChase = new Chase();
    private final Chase focusFade = new Chase();
    private final Chase scrollChase = new Chase();
    private final Chase liftChase = new Chase();
    private LauncherContent.Card[] cards = new LauncherContent.Card[0];
    private FrameMotion motion;
    private long motionStamp = -1L;
    private boolean chaining;
    private int loadToken;
    private float lastTitleY = Float.NaN;
    int focus;

    RelatedStrip(PlayPicker picker, Context context, FrameLayout chromeHost, Typeface regular, Typeface medium) {
        this.picker = picker;
        title = PickerStyle.text(context, Text.of(context, R.string.detail_related), 26, medium, Color.WHITE);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setVisibility(View.GONE);
        title.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        host = new FrameLayout(context);
        host.setClipChildren(true);
        host.setVisibility(View.GONE);
        // 海报层铺满全屏，必须先加；标题后加，第一次打开才不会被这块透明层盖住。
        chromeHost.addView(host, PickerStyle.params(0, 0,
                DesignScaleLayout.DESIGN_WIDTH, DesignScaleLayout.DESIGN_HEIGHT));
        chromeHost.addView(title, PickerStyle.params(LEFT, HEAD_TOP, 780, 48));
        for (int i = 0; i < COUNT; i++) {
            tiles[i] = new Tile(context, host, medium);
        }
        focusChase.snap(0f);
        focusFade.snap(0f);
        scrollChase.snap(LEFT);
        liftChase.snap(0f);
    }

    void reset() {
        loadToken++;
        stopMotion();
        cards = new LauncherContent.Card[0];
        focus = 0;
        loading.clear();
        PosterFace.recycleAll(faces);
        focusChase.snap(0f);
        focusFade.snap(0f);
        scrollChase.snap(LEFT);
        liftChase.snap(0f);
        lastTitleY = Float.NaN;
        for (int i = 0; i < COUNT; i++) {
            tiles[i].hide();
        }
        bind();
    }

    void setCards(LauncherContent.Card[] next) {
        cards = next == null ? new LauncherContent.Card[0] : next;
        if (focus >= cards.length) {
            focus = Math.max(0, cards.length - 1);
        }
        bind();
    }

    boolean hasCards() {
        return cards.length > 0;
    }

    LauncherContent.Card focused() {
        if (focus < 0 || focus >= cards.length) {
            return null;
        }
        return cards[focus];
    }

    void enterFromAbove() {
        if (!picker.moviePage() || cards.length == 0) {
            return;
        }
        picker.enterZone(PlayPicker.ZONE_RELATED);
        picker.bindFocus();
    }

    void move(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            picker.enterZone(PlayPicker.ZONE_ACTION);
            picker.bindFocus();
            return;
        }
        if (cards.length == 0) {
            return;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            focus = Math.max(0, focus - 1);
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            focus = Math.min(cards.length - 1, focus + 1);
        } else {
            return;
        }
        picker.bindFocus();
    }

    void bind() {
        boolean show = picker.moviePage();
        title.setVisibility(show ? View.VISIBLE : View.GONE);
        host.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) {
            stopMotion();
            picker.applyRelatedLift(0f);
            return;
        }
        title.bringToFront();
        title.invalidate();
        for (int i = 0; i < COUNT; i++) {
            if (i < cards.length) {
                tiles[i].bind(i, cards[i]);
            } else {
                tiles[i].hide();
            }
        }
        aimMotion();
    }

    /** 换焦只改弹簧目标，海报内容和标题保持不动。 */
    void syncFocus() {
        boolean show = picker.moviePage();
        title.setVisibility(show ? View.VISIBLE : View.GONE);
        host.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) {
            stopMotion();
            picker.applyRelatedLift(0f);
            return;
        }
        title.bringToFront();
        title.invalidate();
        aimMotion();
    }

    private boolean relatedZone() {
        return picker.zone() == PlayPicker.ZONE_RELATED && !picker.list.panelOpen;
    }

    private void aimMotion() {
        boolean on = relatedZone() && cards.length > 0;
        focusChase.aim(focus);
        focusFade.aim(on ? 1f : 0f);
        liftChase.aim(on ? 1f : 0f);
        scrollChase.aim(scrollTarget(on ? 1f : 0f, focus));
        chaining = motion != null;
        if (motion != null) {
            return;
        }
        if (settled()) {
            snapToTargets();
            applyMotion();
            return;
        }
        motionStamp = -1L;
        motion = new FrameMotion() {
            @Override
            boolean onFrame(long elapsedMs) {
                float dt = motionStamp < 0L ? 0.016f : (elapsedMs - motionStamp) / 1000f;
                motionStamp = elapsedMs;
                float focusK = chaining ? 640f : Chase.FOCUS;
                float slideK = chaining ? 420f : Chase.SLIDE;
                boolean moving = false;
                moving |= focusChase.step(dt, focusK);
                moving |= focusFade.step(dt, focusK);
                moving |= liftChase.step(dt, slideK);
                moving |= scrollChase.step(dt, slideK);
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

    private boolean settled() {
        return focusChase.settled() && focusFade.settled()
                && liftChase.settled() && scrollChase.settled();
    }

    private void snapToTargets() {
        focusChase.snap(focusChase.target);
        focusFade.snap(focusFade.target);
        liftChase.snap(liftChase.target);
        scrollChase.snap(scrollChase.target);
    }

    private void stopMotion() {
        if (motion != null) {
            motion.stop();
            motion = null;
        }
        chaining = false;
    }

    private float scrollTarget(float fade, int at) {
        if (cards.length == 0) {
            return LEFT;
        }
        float cursor = 0f;
        float focusLocal = 0f;
        float focusWidth = CARD_W;
        int safe = Math.max(0, Math.min(at, cards.length - 1));
        for (int i = 0; i < cards.length; i++) {
            float near = fade * near(i, safe);
            float width = CARD_W + (FOCUS_W - CARD_W) * near;
            if (i == safe) {
                focusLocal = cursor;
                focusWidth = width;
            }
            cursor += width + GAP;
        }
        return CardRail.focusShift(focusLocal, focusWidth, cursor - GAP, LEFT);
    }

    private void applyMotion() {
        float lift = liftChase.value;
        float liftPx = lift * LIFT;
        picker.applyRelatedLift(liftPx);
        // 用 translationY，避免首次 layout 前 setY 把标题顶出屏幕。
        float titleShift = -liftPx;
        if (lastTitleY != titleShift) {
            title.setTranslationY(titleShift);
            lastTitleY = titleShift;
        }
        title.bringToFront();
        if (cards.length == 0) {
            return;
        }
        float restBottom = REST_POSTER_TOP + CARD_H - lift * LIFT;
        float cursor = scrollChase.value;
        Tile raised = null;
        float best = 0f;
        for (int i = 0; i < cards.length; i++) {
            float near = focusFade.value * near(i, focusChase.value);
            float width = CARD_W + (FOCUS_W - CARD_W) * near;
            float height = CARD_H + (FOCUS_H - CARD_H) * near;
            tiles[i].place(cursor, restBottom - height, width, height, restBottom, near, lift);
            if (near > best) {
                best = near;
                raised = tiles[i];
            }
            cursor += width + GAP;
        }
        if (raised != null) {
            raised.raise();
        }
        title.bringToFront();
    }

    private static float near(int index, float focusAt) {
        float dx = Math.abs(index - focusAt);
        return dx >= 1f ? 0f : 1f - dx;
    }

    private void requestPoster(final String picture) {
        if (picture == null || picture.length() == 0) {
            return;
        }
        if (faces.get(picture) != null || !loading.add(picture)) {
            return;
        }
        final int token = loadToken;
        PosterLoader.loadFace(title, picture, 480, 1500000, FOCUS_W, FOCUS_H, POSTER_RADIUS,
                new PosterLoader.Ready() {
                    @Override
                    public void onReady(Bitmap face) {
                        loading.remove(picture);
                        if (token != loadToken) {
                            PosterFace.recycle(face);
                            return;
                        }
                        if (face == null) {
                            return;
                        }
                        faces.put(picture, face);
                        for (int i = 0; i < cards.length; i++) {
                            if (picture.equals(tiles[i].picture)) {
                                tiles[i].refreshPoster();
                            }
                        }
                    }
                });
    }

    private static int blend(int from, int to, float amount) {
        float t = amount < 0f ? 0f : amount > 1f ? 1f : amount;
        int fr = (from >> 16) & 0xff;
        int fg = (from >> 8) & 0xff;
        int fb = from & 0xff;
        int tr = (to >> 16) & 0xff;
        int tg = (to >> 8) & 0xff;
        int tb = to & 0xff;
        int r = Math.round(fr + (tr - fr) * t);
        int g = Math.round(fg + (tg - fg) * t);
        int b = Math.round(fb + (tb - fb) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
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
        int lastCapW = -1;
        int lastCapColor = 0;
        float lastCapAlpha = Float.NaN;

        Tile(Context context, FrameLayout parent, Typeface medium) {
            plate = new FrameLayout(context);
            face = new GradientDrawable();
            face.setColor(POSTER);
            face.setCornerRadius(POSTER_RADIUS);
            plate.setBackground(face);
            plate.setLayoutParams(new FrameLayout.LayoutParams(FOCUS_W, FOCUS_H));
            plate.setPivotX(FOCUS_W / 2f);
            plate.setPivotY(FOCUS_H / 2f);
            plate.setScaleX(REST_SCALE);
            plate.setScaleY(REST_SCALE);
            plate.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            art = new ImageView(context);
            art.setScaleType(ImageView.ScaleType.FIT_XY);
            plate.addView(art, new FrameLayout.LayoutParams(FOCUS_W, FOCUS_H));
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
            plate.addView(score, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, 42, Gravity.BOTTOM | Gravity.START));
            caption = PickerStyle.text(context, "", 24, medium, REST);
            caption.setSingleLine(true);
            caption.setEllipsize(TextUtils.TruncateAt.END);
            caption.setGravity(Gravity.CENTER);
            caption.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            caption.setLayoutParams(new FrameLayout.LayoutParams(CARD_W, CAPTION_H));
            parent.addView(plate);
            parent.addView(caption);
            hide();
        }

        void bind(int next, LauncherContent.Card card) {
            String nextPicture = card == null || card.picture == null ? "" : card.picture;
            String nextCaption = card == null || card.title == null ? "" : card.title;
            String nextScore = card == null || card.score == null ? "" : card.score;
            if (index != next || !picture.equals(nextPicture) || !nextCaption.contentEquals(caption.getText())
                    || !nextScore.contentEquals(score.getText())) {
                index = next;
                picture = nextPicture;
                caption.setText(nextCaption);
                if (nextScore.length() == 0) {
                    score.setText("");
                    score.setVisibility(View.GONE);
                } else {
                    score.setText(nextScore);
                    score.setVisibility(View.VISIBLE);
                }
                refreshPoster();
                requestPoster(picture);
            }
            if (plate.getVisibility() != View.VISIBLE) {
                plate.setVisibility(View.VISIBLE);
            }
            if (caption.getVisibility() != View.VISIBLE) {
                caption.setVisibility(View.VISIBLE);
            }
        }

        void place(float left, float top, float width, float height, float restBottom,
                   float near, float lift) {
            float scale = width / FOCUS_W;
            float plateX = left + width / 2f - FOCUS_W / 2f;
            float plateY = top + height / 2f - FOCUS_H / 2f;
            if (lastX != plateX) {
                plate.setX(plateX);
                lastX = plateX;
            }
            if (lastY != plateY) {
                plate.setY(plateY);
                lastY = plateY;
            }
            if (lastScale != scale) {
                plate.setScaleX(scale);
                plate.setScaleY(scale);
                lastScale = scale;
            }
            float capY = restBottom + CAPTION_GAP;
            if (lastCapX != left) {
                caption.setX(left);
                lastCapX = left;
            }
            if (lastCapY != capY) {
                caption.setY(capY);
                lastCapY = capY;
            }
            int capW = Math.round(width);
            if (lastCapW != capW) {
                FrameLayout.LayoutParams capParams = (FrameLayout.LayoutParams) caption.getLayoutParams();
                capParams.width = capW;
                caption.setLayoutParams(capParams);
                lastCapW = capW;
            }
            int color = blend(REST, Color.WHITE, near);
            if (lastCapColor != color) {
                caption.setTextColor(color);
                lastCapColor = color;
            }
            if (lastCapAlpha != lift) {
                caption.setAlpha(lift);
                lastCapAlpha = lift;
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
            Bitmap bitmap = picture.length() == 0 ? null : faces.get(picture);
            if (bitmap == null || bitmap.isRecycled()) {
                art.setImageDrawable(null);
                art.setVisibility(View.GONE);
            } else {
                art.setImageBitmap(bitmap);
                art.setVisibility(View.VISIBLE);
            }
        }

        void hide() {
            index = -1;
            picture = "";
            lastX = Float.NaN;
            lastY = Float.NaN;
            lastScale = Float.NaN;
            lastCapX = Float.NaN;
            lastCapY = Float.NaN;
            lastCapW = -1;
            lastCapColor = 0;
            lastCapAlpha = Float.NaN;
            plate.setScaleX(REST_SCALE);
            plate.setScaleY(REST_SCALE);
            plate.setVisibility(View.GONE);
            caption.setVisibility(View.GONE);
            score.setText("");
            score.setVisibility(View.GONE);
            art.setImageDrawable(null);
        }
    }
}
