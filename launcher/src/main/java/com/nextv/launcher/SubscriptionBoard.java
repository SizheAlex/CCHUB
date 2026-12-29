package com.nextv.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * 订阅管理。左边清单，右边预览；确认打开，右键管理，拿起后上下调序。
 * 添加页同时给出局域网地址、二维码，以及电视上直接填写。
 */
final class SubscriptionBoard {
    private static final int LEFT = 120;
    private static final int LIST_W = 980;
    private static final int DETAIL_X = 1160;
    private static final int DETAIL_W = 640;
    private static final int TOP = 184;
    private static final int ROW_H = 112;
    private static final int PITCH = 140;
    private static final int COVER_W = 144;
    private static final int COVER_H = 81;
    private static final int PINNED = 2;
    private static final int FEED_WINDOW = 4;
    /** 下面还有订阅时，底部再露出半行，让屏幕边缘挡住这一条。 */
    private static final int PEEK = 1;
    private static final int FEED_ABOVE = 1;
    private static final int FEED_BELOW = 1;
    private static final int FEED_SLOTS = FEED_ABOVE + FEED_WINDOW + PEEK + FEED_BELOW;
    private static final int SLOTS = PINNED + FEED_SLOTS;
    private static final int FEED_CLIP_TOP = TOP + PINNED * PITCH - (PITCH - ROW_H);
    private static final float ROW_RADIUS = 16f;
    private static final int PAGE = 0xFF353B45;
    private static final int PANEL = 0xFF3F454E;
    private static final int FIELD = 0xFF6D7A8F;
    private static final int COVER = 0xFFD9D9D9;
    private static final int INK = 0xFF1A1D21;
    private static final int HINT = 0xFFE6EBF2;
    private static final int MUTED = 0xFFADB4C0;
    /** 搜索页强调蓝加深一档，白字和说明都能看清。 */
    private static final int FOCUS = 0xFF486AA0;
    private static final int ADD = 0;
    private static final int SOURCE = 1;
    private static final int ZONE_LIST = 0;
    private static final int ZONE_ACTIONS = 1;
    private static final int ZONE_DELETE = 2;
    private static final int ZONE_ADD = 3;
    private static final int ZONE_SOURCE = 4;
    private static final int ZONE_PREVIEW = 5;
    private static final int ZONE_SCREENS = 6;
    private static final int ZONE_REORDER = 7;
    private static final int PREVIEW_POSTERS = 5;

    interface Opened {
        void onOpen(String name, String url);
    }

    interface SourceSaved {
        void onSourceSaved(String url);
    }

    private final LauncherScreen screen;
    private final Fonts fonts;
    private final List<SubscriptionBook.Item> items = new ArrayList<SubscriptionBook.Item>();
    private final List<SubscriptionBook.Item> reorderBackup = new ArrayList<SubscriptionBook.Item>();
    private final PhoneForm phone = new PhoneForm(new PhoneForm.Session() {
        @Override
        public PhoneForm.Review review(final String name, final String url, final int screens) {
            screen.post(new Runnable() {
                @Override
                public void run() {
                    if (phoneState != null) {
                        phoneState.setText(Text.of(screen.getContext(), R.string.subscription_recognizing, name));
                    }
                }
            });
            PageScan.Result result = PageScan.recognize(url, screens);
            FeedIndex.remember(screen.getContext(), url, result.cards);
            String[] lines = new String[result.cards.length];
            for (int i = 0; i < result.cards.length; i++) {
                LauncherContent.Card card = result.cards[i];
                String line = card.title == null ? "" : card.title;
                if (card.year != null && card.year.length() > 0) {
                    line = line + " · " + card.year;
                }
                if (card.score != null && card.score.length() > 0) {
                    line = line + " · " + card.score;
                }
                lines[i] = line;
            }
            return new PhoneForm.Review(result.kind, result.signature, result.next, result.landscape, result.more, lines);
        }

        @Override
        public void confirm(final String name, final String url, final String kind, final String signature,
                final String next, final boolean landscape, final int screens) {
            screen.post(new Runnable() {
                @Override
                public void run() {
                    accept(name, url, kind, signature, next, landscape, screens);
                }
            });
        }
    });

    private final TextWatcher scheme = new TextWatcher() {
        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
        }

        @Override
        public void afterTextChanged(Editable s) {
            if (rewriting || s == null) {
                return;
            }
            String next = null;
            if ("h".contentEquals(s) || "H".contentEquals(s)) {
                next = "http://";
            } else if ("f".contentEquals(s) || "F".contentEquals(s)) {
                next = "file://";
            } else if ("a".contentEquals(s) || "A".contentEquals(s)) {
                next = "assets://";
            }
            if (next == null) {
                return;
            }
            rewriting = true;
            s.replace(0, s.length(), next);
            rewriting = false;
        }
    };

    private FrameLayout layer;
    private FrameLayout listHost;
    private FrameLayout feedHost;
    private FrameLayout feedShift;
    private FrameLayout addHost;
    private TextView hint;
    private GradientDrawable[] plateFaces;
    private final Chase scrollChase = new Chase();
    private FrameMotion scrollMotion;
    private long scrollStamp;
    private boolean scrollReady;
    private int scrollTarget;
    private final HashMap<String, Bitmap> coverBitmaps = new HashMap<String, Bitmap>();
    private final HashMap<String, String> coverPaths = new HashMap<String, String>();
    private String detailCoverUrl = "";
    private int detailLayout = -1;
    private boolean detailRaised;
    private String[] slotUrls;
    private View[] plates;
    private ImageView[] covers;
    private TextView[] names;
    private TextView[] hosts;
    private ImageView detailCover;
    private TextView detailTitle;
    private TextView detailUrl;
    private TextView detailMeta;
    private TextView[] actionPills;
    private TextView deleteAsk;
    private TextView[] deletePills;
    private ImageView code;
    private TextView phoneLine;
    private TextView phoneState;
    private TextView addTitle;
    private TextView addHint;
    private TextView nameLabel;
    private EditText nameField;
    private TextView urlLabel;
    private EditText urlField;
    private TextView confirmPill;
    private TextView backPill;
    private ImageView[] previewPosters;
    private TextView previewTitle;
    private TextView previewMeta;
    private TextView[] previewPills;
    private TextView[] askPills;
    private String pendingName = "";
    private String pendingUrl = "";
    private PageScan.Result pendingResult;
    private int focus;
    private int zone;
    private int action;
    private int deleteSlot;
    private int addSlot;
    private int previewSlot;
    private int askSlot;
    private int scroll;
    private int submitToken;
    private boolean saving;
    private boolean rewriting;
    private boolean open;
    private boolean pageUp;
    private long openedAt;
    private Opened opened;
    private SourceSaved sourceSaved;

    SubscriptionBoard(LauncherScreen screen, Fonts fonts) {
        this.screen = screen;
        this.fonts = fonts;
    }

    void setOpened(Opened opened) {
        this.opened = opened;
    }

    void setSourceSaved(SourceSaved sourceSaved) {
        this.sourceSaved = sourceSaved;
    }

    boolean isOpen() {
        return open;
    }

    void open() {
        ensure();
        items.clear();
        items.addAll(SubscriptionBook.open(screen.getContext()));
        focus = items.isEmpty() ? ADD : PINNED;
        scroll = 0;
        scrollTarget = 0;
        scrollChase.snap(0f);
        zone = ZONE_LIST;
        action = 0;
        open = true;
        openedAt = SystemClock.uptimeMillis();
        pageUp = phone.start();
        phone.setSourceSink(null);
        layer.animate().cancel();
        layer.setAlpha(1f);
        layer.setVisibility(View.VISIBLE);
        showList();
        layer.bringToFront();
        ensureCovers();
    }

    void close() {
        submitToken++;
        hideKeyboard();
        open = false;
        saving = false;
        zone = ZONE_LIST;
        phone.setSourceSink(null);
        phone.stop();
        stopScrollMotion();
        scrollReady = false;
        coverBitmaps.clear();
        coverPaths.clear();
        detailCoverUrl = "";
        if (layer != null) {
            layer.animate().cancel();
            layer.setVisibility(View.GONE);
        }
    }

    void refreshCovers() {
        if (!open || (zone != ZONE_LIST && zone != ZONE_ACTIONS && zone != ZONE_DELETE && zone != ZONE_REORDER)) {
            return;
        }
        coverBitmaps.clear();
        coverPaths.clear();
        detailCoverUrl = "";
        if (slotUrls != null) {
            for (int i = 0; i < slotUrls.length; i++) {
                slotUrls[i] = null;
            }
        }
        bindList();
        paint();
    }

    /** @return false 表示返回键应该关掉整个列表 */
    boolean onKey(int keyCode) {
        if (!open) {
            return false;
        }
        if (isConfirm(keyCode) && SystemClock.uptimeMillis() - openedAt < 800L) {
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            return onBack();
        }
        if (zone == ZONE_DELETE) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                deleteSlot = 0;
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                deleteSlot = 1;
            } else if (isConfirm(keyCode)) {
                if (deleteSlot == 0) {
                    deleteFocused();
                } else {
                    zone = ZONE_ACTIONS;
                    action = 2;
                }
            }
            paint();
            return true;
        }
        if (zone == ZONE_SCREENS) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                askSlot = Math.max(0, askSlot - 1);
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                askSlot = Math.min(askPills.length - 1, askSlot + 1);
            } else if (isConfirm(keyCode)) {
                chooseScreens();
            }
            paint();
            return true;
        }
        if (zone == ZONE_PREVIEW) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                previewSlot = previousPreview(previewSlot);
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                previewSlot = nextPreview(previewSlot);
            } else if (isConfirm(keyCode)) {
                confirmPreview();
            }
            paint();
            return true;
        }
        if (zone == ZONE_ADD || zone == ZONE_SOURCE) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                moveAdd(-1);
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                moveAdd(1);
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                nudge(-1);
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                nudge(1);
            } else if (isConfirm(keyCode)) {
                confirmAdd();
            }
            return true;
        }
        if (zone == ZONE_REORDER) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                moveFeed(-1);
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                moveFeed(1);
            } else if (isConfirm(keyCode)) {
                zone = ZONE_LIST;
                paint();
            }
            return true;
        }
        if (zone == ZONE_ACTIONS) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                action = Math.max(0, action - 1);
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                action = Math.min(actionPills.length - 1, action + 1);
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                zone = ZONE_LIST;
            } else if (isConfirm(keyCode)) {
                chooseAction();
            }
            paint();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            moveFocus(-1);
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            moveFocus(1);
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (feedIndex() >= 0) {
                zone = ZONE_ACTIONS;
                action = 0;
                paint();
            }
        } else if (isConfirm(keyCode)) {
            activate();
        }
        return true;
    }

    private boolean onBack() {
        if (zone == ZONE_DELETE) {
            zone = ZONE_ACTIONS;
            action = 2;
            paint();
            return true;
        }
        if (zone == ZONE_SCREENS) {
            zone = ZONE_PREVIEW;
            showPreview();
            return true;
        }
        if (zone == ZONE_PREVIEW) {
            zone = ZONE_ADD;
            showAdd(false);
            return true;
        }
        if (zone == ZONE_ADD || zone == ZONE_SOURCE) {
            showList();
            return true;
        }
        if (zone == ZONE_REORDER) {
            items.clear();
            items.addAll(reorderBackup);
            SubscriptionBook.save(SubscriptionBook.file(screen.getContext()), items);
            zone = ZONE_LIST;
            bindList();
            paint();
            return true;
        }
        if (zone == ZONE_ACTIONS) {
            zone = ZONE_LIST;
            paint();
            return true;
        }
        return false;
    }

    private void accept(String name, String url, String kind, String signature, String next, boolean landscape,
            int screens) {
        String shape = landscape ? PageScan.WIDE : "";
        SubscriptionBook.Item item = SubscriptionBook.item(name, url, kind, signature, next, shape, screens);
        if (item == null) {
            return;
        }
        int index = SubscriptionBook.indexOfUrl(items, item.url);
        if (index >= 0) {
            items.set(index, item);
        } else {
            items.add(item);
        }
        SubscriptionBook.save(SubscriptionBook.file(screen.getContext()), items);
        if (!open) {
            return;
        }
        if ((zone == ZONE_ADD || zone == ZONE_PREVIEW || zone == ZONE_SCREENS) && phoneState != null) {
            phoneState.setText(Text.of(screen.getContext(), R.string.subscription_added, item.name));
        }
        int found = SubscriptionBook.indexOfUrl(items, item.url);
        focus = found >= 0 ? PINNED + found : ADD;
        showList();
        ensureCovers();
    }

    private void ensure() {
        if (layer != null) {
            return;
        }
        layer = new FrameLayout(screen.getContext());
        layer.setLayoutParams(LauncherScreen.params(0, 0, 1920, 1080));
        layer.setClipChildren(true);
        layer.setBackgroundColor(PAGE);
        layer.setContentDescription(Text.of(screen.getContext(), R.string.subscription_manage));
        TextView title = screen.label(Text.of(screen.getContext(), R.string.subscription_manage), 40, fonts.medium,
                Color.WHITE);
        title.setLayoutParams(LauncherScreen.params(LEFT, 64, 1200, 52));
        hint = screen.label("", 22, fonts.regular, HINT);
        hint.setLayoutParams(LauncherScreen.params(LEFT, 124, 1600, 32));
        listHost = new FrameLayout(screen.getContext());
        listHost.setLayoutParams(LauncherScreen.params(0, 0, 1920, 1080));
        listHost.setClipChildren(true);
        listHost.setClipToPadding(true);
        addHost = new FrameLayout(screen.getContext());
        addHost.setLayoutParams(LauncherScreen.params(0, 0, 1920, 1080));
        plates = new View[SLOTS];
        plateFaces = new GradientDrawable[SLOTS];
        covers = new ImageView[SLOTS];
        names = new TextView[SLOTS];
        hosts = new TextView[SLOTS];
        slotUrls = new String[SLOTS];
        layer.addView(title);
        layer.addView(hint);
        layer.addView(listHost);
        feedHost = new FrameLayout(screen.getContext());
        feedHost.setLayoutParams(LauncherScreen.params(0, 0, 1920, 1080));
        feedHost.setClipChildren(true);
        feedHost.setClipBounds(new Rect(0, FEED_CLIP_TOP, 1920, 1080));
        feedShift = new FrameLayout(screen.getContext());
        feedShift.setLayoutParams(LauncherScreen.params(0, 0, 1920, 1080));
        feedHost.addView(feedShift);
        for (int i = 0; i < plates.length; i++) {
            plateFaces[i] = round(PANEL, ROW_RADIUS);
            plates[i] = plate(plateFaces[i]);
            covers[i] = coverView();
            names[i] = screen.label("", 28, fonts.medium, Color.WHITE);
            names[i].setGravity(Gravity.CENTER_VERTICAL);
            hosts[i] = screen.label("", 20, fonts.regular, MUTED);
            hosts[i].setGravity(Gravity.CENTER_VERTICAL);
            FrameLayout host = i < PINNED ? listHost : feedShift;
            host.addView(plates[i]);
            host.addView(covers[i]);
            host.addView(names[i]);
            host.addView(hosts[i]);
            placeRow(i, rowTop(i), i < PINNED);
        }
        listHost.addView(feedHost);
        detailCover = coverView();
        detailTitle = screen.label("", 32, fonts.medium, Color.WHITE);
        detailUrl = screen.label("", 20, fonts.regular, MUTED);
        detailUrl.setSingleLine(false);
        detailUrl.setMaxLines(3);
        detailMeta = screen.label("", 22, fonts.regular, HINT);
        actionPills = new TextView[]{
                actionPill(R.string.subscription_open),
                actionPill(R.string.subscription_reorder_action),
                actionPill(R.string.subscription_delete)
        };
        deleteAsk = screen.label("", 28, fonts.medium, Color.WHITE);
        deletePills = new TextView[]{
                actionPill(R.string.subscription_delete),
                actionPill(R.string.dialog_cancel)
        };
        listHost.addView(detailCover);
        listHost.addView(detailTitle);
        listHost.addView(detailUrl);
        listHost.addView(detailMeta);
        for (int i = 0; i < actionPills.length; i++) {
            listHost.addView(actionPills[i]);
        }
        listHost.addView(deleteAsk);
        for (int i = 0; i < deletePills.length; i++) {
            listHost.addView(deletePills[i]);
        }
        layer.addView(addHost);
        screen.addView(layer);
        buildAddHost();
        layer.setVisibility(View.GONE);
    }

    private void buildAddHost() {
        addTitle = screen.label("", 36, fonts.medium, Color.WHITE);
        addTitle.setGravity(Gravity.CENTER);
        addTitle.setLayoutParams(LauncherScreen.params(0, 188, 1920, 48));
        addHint = screen.label("", 22, fonts.regular, HINT);
        addHint.setGravity(Gravity.CENTER);
        addHint.setLayoutParams(LauncherScreen.params(160, 244, 1600, 32));
        code = new ImageView(screen.getContext());
        code.setScaleType(ImageView.ScaleType.FIT_XY);
        code.setLayoutParams(LauncherScreen.params(172, 320, 360, 360));
        phoneLine = screen.label("", 24, fonts.medium, Color.WHITE);
        phoneLine.setGravity(Gravity.CENTER);
        phoneLine.setEllipsize(TextUtils.TruncateAt.END);
        phoneLine.setLayoutParams(LauncherScreen.params(50, 698, 640, 40));
        nameLabel = screen.label(Text.of(screen.getContext(), R.string.subscription_name), 22, fonts.regular, HINT);
        nameLabel.setLayoutParams(LauncherScreen.params(780, 320, 980, 32));
        nameField = field(Text.of(screen.getContext(), R.string.subscription_name), 780, 356, 980);
        urlLabel = screen.label(Text.of(screen.getContext(), R.string.subscription_url), 22, fonts.regular, HINT);
        urlLabel.setLayoutParams(LauncherScreen.params(780, 468, 980, 32));
        urlField = field("https://", 780, 504, 980);
        urlField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        urlField.addTextChangedListener(scheme);
        confirmPill = actionPill(R.string.subscription_recognize);
        confirmPill.setLayoutParams(LauncherScreen.params(780, 620, 470, 72));
        backPill = actionPill(R.string.subscription_back);
        backPill.setLayoutParams(LauncherScreen.params(1290, 620, 470, 72));
        phoneState = screen.label("", 22, fonts.regular, HINT);
        phoneState.setLayoutParams(LauncherScreen.params(780, 716, 980, 34));
        previewTitle = screen.label("", 32, fonts.medium, Color.WHITE);
        previewTitle.setLayoutParams(LauncherScreen.params(LEFT, 300, 1680, 44));
        previewPosters = new ImageView[PREVIEW_POSTERS];
        for (int i = 0; i < previewPosters.length; i++) {
            previewPosters[i] = coverView();
            previewPosters[i].setLayoutParams(LauncherScreen.params(LEFT + i * 196, 364, 180, 270));
            addHost.addView(previewPosters[i]);
        }
        previewMeta = screen.label("", 22, fonts.regular, HINT);
        previewMeta.setLayoutParams(LauncherScreen.params(LEFT, 654, 1680, 32));
        previewPills = new TextView[]{
                actionPill(R.string.subscription_save),
                actionPill(R.string.subscription_preview_more),
                actionPill(R.string.subscription_back)
        };
        previewPills[0].setLayoutParams(LauncherScreen.params(LEFT, 710, 280, 72));
        previewPills[1].setLayoutParams(LauncherScreen.params(LEFT + 304, 710, 280, 72));
        previewPills[2].setLayoutParams(LauncherScreen.params(LEFT + 608, 710, 280, 72));
        askPills = new TextView[]{
                actionPill(R.string.subscription_more_none),
                actionPill(R.string.subscription_more_one),
                actionPill(R.string.subscription_more_two),
                actionPill(R.string.subscription_more_three)
        };
        askPills[0].setLayoutParams(LauncherScreen.params(LEFT, 710, 300, 72));
        askPills[1].setLayoutParams(LauncherScreen.params(LEFT + 324, 710, 200, 72));
        askPills[2].setLayoutParams(LauncherScreen.params(LEFT + 548, 710, 200, 72));
        askPills[3].setLayoutParams(LauncherScreen.params(LEFT + 772, 710, 200, 72));
        addHost.addView(addTitle);
        addHost.addView(addHint);
        addHost.addView(code);
        addHost.addView(phoneLine);
        addHost.addView(nameLabel);
        addHost.addView(nameField);
        addHost.addView(urlLabel);
        addHost.addView(urlField);
        addHost.addView(confirmPill);
        addHost.addView(backPill);
        addHost.addView(phoneState);
        addHost.addView(previewTitle);
        addHost.addView(previewMeta);
        for (int i = 0; i < previewPills.length; i++) {
            addHost.addView(previewPills[i]);
        }
        for (int i = 0; i < askPills.length; i++) {
            addHost.addView(askPills[i]);
        }
    }

    private void showList() {
        submitToken++;
        saving = false;
        hideKeyboard();
        phone.setSourceSink(null);
        if (nameField != null) {
            nameField.clearFocus();
        }
        if (urlField != null) {
            urlField.clearFocus();
        }
        zone = ZONE_LIST;
        addHost.setVisibility(View.GONE);
        listHost.setVisibility(View.VISIBLE);
        scrollReady = false;
        detailRaised = false;
        scrollChase.snap(scrollTarget);
        bindList();
        paint();
    }

    private void showAdd(boolean source) {
        zone = source ? ZONE_SOURCE : ZONE_ADD;
        addSlot = source ? 1 : 0;
        saving = false;
        addTitle.setText(Text.of(screen.getContext(), source ? R.string.subscription_source : R.string.subscription_add));
        addHint.setText(Text.of(screen.getContext(),
                source ? R.string.subscription_source_phone : R.string.subscription_phone));
        nameLabel.setVisibility(source ? View.GONE : View.VISIBLE);
        nameField.setVisibility(source ? View.GONE : View.VISIBLE);
        urlLabel.setText(Text.of(screen.getContext(), source ? R.string.subscription_source_url : R.string.subscription_url));
        confirmPill.setText(Text.of(screen.getContext(), source ? R.string.subscription_save : R.string.subscription_recognize));
        if (source) {
            nameField.setText("");
            urlField.setText(SourceConfig.url(screen.getContext()));
            phone.setSourceSink(new PhoneForm.SourceSink() {
                @Override
                public void save(final String url) {
                    screen.post(new Runnable() {
                        @Override
                        public void run() {
                            saveSource(url);
                        }
                    });
                }
            });
        } else {
            nameField.setText("");
            urlField.setText("");
            phone.setSourceSink(null);
        }
        String address = null;
        if (pageUp) {
            String ip = DeviceStatus.lanAddress(screen.getContext());
            if (ip != null) {
                address = "http://" + ip + ":" + PhoneForm.PORT;
            }
        }
        Bitmap bitmap = address == null ? null : QrCode.bitmap(address, 360);
        if (bitmap == null) {
            code.setImageBitmap(null);
            code.setVisibility(View.GONE);
            phoneLine.setLayoutParams(LauncherScreen.params(50, 360, 640, 96));
            phoneLine.setText(Text.of(screen.getContext(),
                    pageUp ? R.string.subscription_no_address : R.string.subscription_page_down));
        } else {
            int side = bitmap.getWidth();
            code.setImageBitmap(bitmap);
            code.setLayoutParams(LauncherScreen.params(370 - side / 2, 320, side, side));
            code.setVisibility(View.VISIBLE);
            phoneLine.setLayoutParams(LauncherScreen.params(50, 320 + side + 18, 640, 40));
            phoneLine.setText(address);
        }
        phoneState.setText(Text.of(screen.getContext(),
                source ? R.string.subscription_source_wait : R.string.subscription_phone_wait));
        hidePreview();
        nameLabel.setVisibility(source ? View.GONE : View.VISIBLE);
        nameField.setVisibility(source ? View.GONE : View.VISIBLE);
        listHost.setVisibility(View.GONE);
        addHost.setVisibility(View.VISIBLE);
        addHost.bringToFront();
        hint.setText("");
        focusAdd();
    }

    private void showPreview() {
        zone = ZONE_PREVIEW;
        previewSlot = 0;
        hideForm();
        previewTitle.setVisibility(View.VISIBLE);
        previewMeta.setVisibility(View.VISIBLE);
        previewTitle.setText(pendingName);
        int count = pendingResult == null ? 0 : pendingResult.cards.length;
        previewMeta.setText(Text.of(screen.getContext(), R.string.subscription_preview_count, count));
        for (int i = 0; i < previewPosters.length; i++) {
            ImageView poster = previewPosters[i];
            if (pendingResult != null && i < pendingResult.cards.length
                    && pendingResult.cards[i].picture != null && pendingResult.cards[i].picture.length() > 0) {
                poster.setVisibility(View.VISIBLE);
                PosterLoader.load(poster, pendingResult.cards[i].picture);
            } else {
                poster.setImageDrawable(null);
                poster.setVisibility(View.GONE);
            }
        }
        boolean more = pendingResult != null && pendingResult.more;
        previewPills[1].setVisibility(more ? View.VISIBLE : View.GONE);
        for (int i = 0; i < previewPills.length; i++) {
            previewPills[i].setVisibility(i == 1 && !more ? View.GONE : View.VISIBLE);
        }
        for (int i = 0; i < askPills.length; i++) {
            askPills[i].setVisibility(View.GONE);
        }
        hint.setText(Text.of(screen.getContext(), R.string.subscription_preview_hint));
        paintPreview();
    }

    private void showScreens() {
        zone = ZONE_SCREENS;
        askSlot = 0;
        previewMeta.setText(Text.of(screen.getContext(), R.string.subscription_more));
        for (int i = 0; i < previewPills.length; i++) {
            previewPills[i].setVisibility(View.GONE);
        }
        for (int i = 0; i < askPills.length; i++) {
            askPills[i].setVisibility(View.VISIBLE);
        }
        hint.setText(Text.of(screen.getContext(), R.string.subscription_more));
        paintScreens();
    }

    private void hideForm() {
        addTitle.setVisibility(View.GONE);
        addHint.setVisibility(View.GONE);
        code.setVisibility(View.GONE);
        phoneLine.setVisibility(View.GONE);
        nameLabel.setVisibility(View.GONE);
        nameField.setVisibility(View.GONE);
        urlLabel.setVisibility(View.GONE);
        urlField.setVisibility(View.GONE);
        confirmPill.setVisibility(View.GONE);
        backPill.setVisibility(View.GONE);
        phoneState.setVisibility(View.GONE);
    }

    private void hidePreview() {
        addTitle.setVisibility(View.VISIBLE);
        addHint.setVisibility(View.VISIBLE);
        phoneLine.setVisibility(View.VISIBLE);
        urlLabel.setVisibility(View.VISIBLE);
        urlField.setVisibility(View.VISIBLE);
        confirmPill.setVisibility(View.VISIBLE);
        backPill.setVisibility(View.VISIBLE);
        phoneState.setVisibility(View.VISIBLE);
        previewTitle.setVisibility(View.GONE);
        previewMeta.setVisibility(View.GONE);
        for (int i = 0; i < previewPosters.length; i++) {
            previewPosters[i].setVisibility(View.GONE);
        }
        for (int i = 0; i < previewPills.length; i++) {
            previewPills[i].setVisibility(View.GONE);
        }
        for (int i = 0; i < askPills.length; i++) {
            askPills[i].setVisibility(View.GONE);
        }
    }

    private void bindList() {
        keepScroll();
        int maxScroll = Math.max(0, items.size() - FEED_WINDOW);
        if (scroll > maxScroll) {
            scroll = maxScroll;
        }
        bindVisibleSlots();
        applyFeedShift();
        bindDetail();
    }

    private void bindSlot(int slot) {
        int row = rowAt(slot);
        boolean visible = row >= 0;
        plates[slot].setVisibility(visible ? View.VISIBLE : View.GONE);
        covers[slot].setVisibility(visible ? View.VISIBLE : View.GONE);
        names[slot].setVisibility(visible ? View.VISIBLE : View.GONE);
        hosts[slot].setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible) {
            return;
        }
        boolean actionRow = row == ADD || row == SOURCE;
        covers[slot].setVisibility(actionRow ? View.GONE : View.VISIBLE);
        if (row == ADD) {
            bindActionRow(slot, Text.of(screen.getContext(), R.string.subscription_add),
                    Text.of(screen.getContext(), R.string.subscription_add_host));
        } else if (row == SOURCE) {
            String url = SourceConfig.url(screen.getContext());
            bindActionRow(slot, Text.of(screen.getContext(), R.string.subscription_source),
                    url.length() == 0 ? Text.of(screen.getContext(), R.string.config_unset) : hostOf(url));
        } else {
            SubscriptionBook.Item item = items.get(row - PINNED);
            setText(names[slot], item.name);
            setText(hosts[slot], hostOf(item.url));
            if (!item.url.equals(slotUrls[slot])) {
                bindCover(covers[slot], item.url);
                slotUrls[slot] = item.url;
            }
        }
    }

    private void bindActionRow(int slot, String name, String host) {
        setText(names[slot], name);
        setText(hosts[slot], host);
        if (slotUrls[slot] != null) {
            covers[slot].setImageDrawable(null);
            slotUrls[slot] = null;
        }
    }

    private void bindCover(ImageView view, String url) {
        Bitmap bitmap = coverBitmap(url);
        if (bitmap == null) {
            view.setImageDrawable(null);
            view.setBackgroundColor(COVER);
            return;
        }
        view.setBackgroundColor(Color.TRANSPARENT);
        view.setImageBitmap(bitmap);
    }

    private static void setText(TextView view, String text) {
        if (text == null) {
            text = "";
        }
        if (!text.contentEquals(view.getText())) {
            view.setText(text);
        }
    }

    private Bitmap coverBitmap(String url) {
        if (url == null || url.length() == 0) {
            return null;
        }
        Bitmap cached = coverBitmaps.get(url);
        if (cached != null && !cached.isRecycled()) {
            return cached;
        }
        String path = coverPaths.get(url);
        if (path == null) {
            path = FeedCover.path(screen.getContext(), url);
            if (path != null) {
                coverPaths.put(url, path);
            }
        }
        if (path == null) {
            return null;
        }
        Bitmap bitmap = BitmapFactory.decodeFile(path);
        if (bitmap != null) {
            coverBitmaps.put(url, bitmap);
        }
        return bitmap;
    }

    private void bindDetail() {
        boolean feed = feedIndex() >= 0;
        boolean deleting = zone == ZONE_DELETE;
        detailCover.setVisibility(feed && !deleting ? View.VISIBLE : View.GONE);
        detailTitle.setVisibility(deleting || feed || focus <= SOURCE ? View.VISIBLE : View.GONE);
        detailUrl.setVisibility(feed && !deleting ? View.VISIBLE : View.GONE);
        detailMeta.setVisibility(!deleting ? View.VISIBLE : View.GONE);
        for (int i = 0; i < actionPills.length; i++) {
            actionPills[i].setVisibility(feed && zone == ZONE_ACTIONS ? View.VISIBLE : View.GONE);
        }
        deleteAsk.setVisibility(deleting ? View.VISIBLE : View.GONE);
        for (int i = 0; i < deletePills.length; i++) {
            deletePills[i].setVisibility(deleting ? View.VISIBLE : View.GONE);
        }
        if (deleting && feed) {
            detailLayout = 3;
            detailAskPlace();
            deleteAsk.setText(Text.of(screen.getContext(), R.string.subscription_delete_ask, items.get(feedIndex()).name));
            return;
        }
        if (focus == ADD) {
            if (detailLayout != 0) {
                detailLayout = 0;
                detailTitle.setLayoutParams(LauncherScreen.params(DETAIL_X, 220, DETAIL_W, 44));
                detailMeta.setLayoutParams(LauncherScreen.params(DETAIL_X, 276, DETAIL_W, 80));
            }
            detailTitle.setText(Text.of(screen.getContext(), R.string.subscription_add));
            detailMeta.setText(Text.of(screen.getContext(), R.string.subscription_add_detail));
            return;
        }
        if (focus == SOURCE) {
            String url = SourceConfig.url(screen.getContext());
            if (detailLayout != 1) {
                detailLayout = 1;
                detailTitle.setLayoutParams(LauncherScreen.params(DETAIL_X, 220, DETAIL_W, 44));
                detailUrl.setLayoutParams(LauncherScreen.params(DETAIL_X, 276, DETAIL_W, 80));
                detailMeta.setLayoutParams(LauncherScreen.params(DETAIL_X, 368, DETAIL_W, 80));
            }
            detailTitle.setText(Text.of(screen.getContext(), R.string.subscription_source));
            detailUrl.setText(url.length() == 0 ? Text.of(screen.getContext(), R.string.config_unset) : url);
            detailMeta.setText(Text.of(screen.getContext(), R.string.subscription_source_detail));
            detailUrl.setVisibility(View.VISIBLE);
            return;
        }
        if (!feed) {
            return;
        }
        SubscriptionBook.Item item = items.get(feedIndex());
        if (detailLayout != 2) {
            detailLayout = 2;
            detailCover.setLayoutParams(LauncherScreen.params(DETAIL_X, TOP, DETAIL_W, 360));
            detailTitle.setLayoutParams(LauncherScreen.params(DETAIL_X, 568, DETAIL_W, 44));
            detailUrl.setLayoutParams(LauncherScreen.params(DETAIL_X, 620, DETAIL_W, 72));
            detailMeta.setLayoutParams(LauncherScreen.params(DETAIL_X, 700, DETAIL_W, 32));
            for (int i = 0; i < actionPills.length; i++) {
                actionPills[i].setLayoutParams(LauncherScreen.params(DETAIL_X, 756 + i * 84, DETAIL_W, 72));
            }
        }
        if (!item.url.equals(detailCoverUrl)) {
            bindCover(detailCover, item.url);
            detailCoverUrl = item.url;
        }
        detailTitle.setText(item.name);
        detailUrl.setText(item.url);
        detailMeta.setText(metaOf(item));
    }

    private void detailAskPlace() {
        deleteAsk.setLayoutParams(LauncherScreen.params(DETAIL_X, 280, DETAIL_W, 80));
        deletePills[0].setLayoutParams(LauncherScreen.params(DETAIL_X, 380, 200, 72));
        deletePills[1].setLayoutParams(LauncherScreen.params(DETAIL_X + 224, 380, 200, 72));
    }

    private void raiseDetail() {
        detailCover.bringToFront();
        detailTitle.bringToFront();
        detailUrl.bringToFront();
        detailMeta.bringToFront();
        for (int i = 0; i < actionPills.length; i++) {
            actionPills[i].bringToFront();
        }
        deleteAsk.bringToFront();
        for (int i = 0; i < deletePills.length; i++) {
            deletePills[i].bringToFront();
        }
    }

    private void paint() {
        if (zone == ZONE_ADD || zone == ZONE_SOURCE) {
            focusAdd();
            return;
        }
        if (zone == ZONE_PREVIEW) {
            paintPreview();
            return;
        }
        if (zone == ZONE_SCREENS) {
            paintScreens();
            return;
        }
        keepScroll();
        if (scrollReady) {
            aimMotion();
        } else {
            snapScroll();
            scrollReady = true;
        }
        for (int i = 0; i < plates.length; i++) {
            boolean focused = rowAt(i) == focus;
            plateFaces[i].setColor(focused ? FOCUS : PANEL);
            names[i].setTextColor(Color.WHITE);
            hosts[i].setTextColor(focused ? HINT : MUTED);
            if (zone == ZONE_REORDER) {
                float scale = focused ? 1.03f : 1f;
                plates[i].setScaleX(scale);
                plates[i].setScaleY(scale);
                covers[i].setScaleX(scale);
                covers[i].setScaleY(scale);
                names[i].setScaleX(scale);
                names[i].setScaleY(scale);
                hosts[i].setScaleX(scale);
                hosts[i].setScaleY(scale);
            } else if (plates[i].getScaleX() != 1f) {
                plates[i].setScaleX(1f);
                plates[i].setScaleY(1f);
                covers[i].setScaleX(1f);
                covers[i].setScaleY(1f);
                names[i].setScaleX(1f);
                names[i].setScaleY(1f);
                hosts[i].setScaleX(1f);
                hosts[i].setScaleY(1f);
            }
        }
        bindDetail();
        if (!detailRaised) {
            raiseDetail();
            detailRaised = true;
        }
        if (zone == ZONE_ACTIONS) {
            for (int i = 0; i < actionPills.length; i++) {
                paintPill(actionPills[i], i == action);
            }
            setHint(R.string.subscription_actions_hint);
        } else if (zone == ZONE_DELETE) {
            paintPill(deletePills[0], deleteSlot == 0);
            paintPill(deletePills[1], deleteSlot == 1);
            setHint(R.string.subscription_delete_hint);
        } else if (zone == ZONE_REORDER) {
            setHint(R.string.subscription_moving);
        } else if (focus == ADD) {
            setHint(R.string.subscription_add_hint);
        } else if (focus == SOURCE) {
            setHint(R.string.subscription_source_hint);
        } else {
            setHint(R.string.subscription_list_hint);
        }
    }

    private void setHint(int stringId) {
        String text = Text.of(screen.getContext(), stringId);
        if (!text.contentEquals(hint.getText())) {
            hint.setText(text);
        }
    }

    private void paintPreview() {
        boolean more = pendingResult != null && pendingResult.more;
        int last = more ? 2 : 2;
        if (!more && previewSlot == 1) {
            previewSlot = 0;
        }
        for (int i = 0; i < previewPills.length; i++) {
            paintPill(previewPills[i], previewPills[i].getVisibility() == View.VISIBLE && i == previewSlot);
        }
        if (previewSlot > last) {
            previewSlot = last;
        }
    }

    private int nextPreview(int slot) {
        boolean more = pendingResult != null && pendingResult.more;
        if (slot == 0) {
            return more ? 1 : 2;
        }
        return 2;
    }

    private int previousPreview(int slot) {
        boolean more = pendingResult != null && pendingResult.more;
        if (slot == 2) {
            return more ? 1 : 0;
        }
        return 0;
    }

    private void paintScreens() {
        for (int i = 0; i < askPills.length; i++) {
            paintPill(askPills[i], i == askSlot);
        }
    }

    private void paintPill(TextView view, boolean focused) {
        view.setBackground(round(focused ? FOCUS : FIELD, 36f));
        view.setTextColor(Color.WHITE);
    }

    private void moveFocus(int direction) {
        int next = focus + direction;
        int max = PINNED + items.size() - 1;
        if (items.isEmpty()) {
            max = SOURCE;
        }
        if (next < 0 || next > max) {
            return;
        }
        focus = next;
        keepScroll();
        paint();
    }

    private void moveFeed(int direction) {
        int index = feedIndex();
        if (index < 0) {
            return;
        }
        int next = SubscriptionBook.move(items, index, direction);
        if (next == index) {
            return;
        }
        SubscriptionBook.save(SubscriptionBook.file(screen.getContext()), items);
        focus = PINNED + next;
        keepScroll();
        bindList();
        paint();
    }

    private void activate() {
        if (focus == ADD) {
            showAdd(false);
            return;
        }
        if (focus == SOURCE) {
            showAdd(true);
            return;
        }
        openFocused();
    }

    private void chooseAction() {
        if (action == 0) {
            openFocused();
            return;
        }
        if (action == 1) {
            reorderBackup.clear();
            reorderBackup.addAll(items);
            zone = ZONE_REORDER;
            paint();
            return;
        }
        zone = ZONE_DELETE;
        deleteSlot = 0;
        paint();
    }

    private void openFocused() {
        int index = feedIndex();
        if (index < 0 || opened == null) {
            return;
        }
        opened.onOpen(items.get(index).name, items.get(index).url);
    }

    private void deleteFocused() {
        int index = feedIndex();
        if (index < 0) {
            return;
        }
        items.remove(index);
        SubscriptionBook.save(SubscriptionBook.file(screen.getContext()), items);
        if (items.isEmpty()) {
            focus = ADD;
        } else if (index >= items.size()) {
            focus = PINNED + items.size() - 1;
        } else {
            focus = PINNED + index;
        }
        zone = ZONE_LIST;
        bindList();
        paint();
    }

    private void moveAdd(int direction) {
        int next = addSlot + direction;
        int min = zone == ZONE_SOURCE ? 1 : 0;
        if (next < min || next > 3) {
            return;
        }
        addSlot = next;
        if (addSlot >= 2) {
            hideKeyboard();
        }
        focusAdd();
    }

    private void nudge(int direction) {
        EditText edit = addSlot == 0 ? nameField : addSlot == 1 ? urlField : null;
        if (edit == null || edit.getVisibility() != View.VISIBLE) {
            if (addSlot == 3 && direction < 0) {
                addSlot = 2;
                focusAdd();
            } else if (addSlot == 2 && direction > 0) {
                addSlot = 3;
                focusAdd();
            }
            return;
        }
        int cursorAt = edit.getSelectionEnd();
        int next = cursorAt + direction;
        if (next < 0 || next > edit.getText().length()) {
            return;
        }
        edit.setSelection(next);
    }

    private void confirmAdd() {
        if (addSlot == 3) {
            showList();
            return;
        }
        if (addSlot == 2) {
            if (zone == ZONE_SOURCE) {
                saveSource(urlField.getText().toString());
            } else {
                submitTyped();
            }
            return;
        }
        EditText edit = addSlot == 0 ? nameField : urlField;
        InputMethodManager manager = (InputMethodManager) screen.getContext()
                .getSystemService(Context.INPUT_METHOD_SERVICE);
        if (manager != null && edit != null) {
            manager.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private void submitTyped() {
        if (saving) {
            return;
        }
        final String name = nameField.getText().toString().trim();
        final String url = urlField.getText().toString().trim();
        if (name.length() == 0 || url.length() == 0) {
            phoneState.setText(Text.of(screen.getContext(), R.string.subscription_need_both));
            return;
        }
        saving = true;
        final int token = ++submitToken;
        phoneState.setText(Text.of(screen.getContext(), R.string.subscription_recognizing, name));
        Tasks.io("subscription", new Runnable() {
            @Override
            public void run() {
                PageScan.Result result = null;
                try {
                    result = PageScan.recognize(url);
                } catch (RuntimeException ignored) {
                    result = null;
                }
                final PageScan.Result found = result;
                screen.post(new Runnable() {
                    @Override
                    public void run() {
                        if (zone != ZONE_ADD || token != submitToken) {
                            return;
                        }
                        saving = false;
                        if (found == null || found.cards.length == 0) {
                            phoneState.setText(Text.of(screen.getContext(), R.string.subscription_empty));
                            return;
                        }
                        FeedIndex.remember(screen.getContext(), url, found.cards);
                        pendingName = name;
                        pendingUrl = url;
                        pendingResult = found;
                        showPreview();
                    }
                });
            }
        });
    }

    private void confirmPreview() {
        if (previewSlot == 2) {
            zone = ZONE_ADD;
            showAdd(false);
            return;
        }
        if (previewSlot == 1 && pendingResult != null && pendingResult.more) {
            showScreens();
            return;
        }
        keep(pendingResult, pendingName, pendingUrl, 0);
    }

    private void chooseScreens() {
        final int screens = askSlot;
        if (screens == 0) {
            keep(pendingResult, pendingName, pendingUrl, 0);
            return;
        }
        if (saving) {
            return;
        }
        saving = true;
        final int token = ++submitToken;
        final String name = pendingName;
        final String url = pendingUrl;
        phoneState.setVisibility(View.VISIBLE);
        phoneState.setText(Text.of(screen.getContext(), R.string.subscription_recognizing, name));
        Tasks.io("subscription-more", new Runnable() {
            @Override
            public void run() {
                PageScan.Result result = null;
                try {
                    result = PageScan.recognize(url, screens);
                } catch (RuntimeException ignored) {
                    result = null;
                }
                final PageScan.Result found = result;
                screen.post(new Runnable() {
                    @Override
                    public void run() {
                        if (zone != ZONE_SCREENS || token != submitToken) {
                            return;
                        }
                        saving = false;
                        if (found == null || found.cards.length == 0) {
                            phoneState.setText(Text.of(screen.getContext(), R.string.subscription_empty));
                            return;
                        }
                        FeedIndex.remember(screen.getContext(), url, found.cards);
                        pendingResult = found;
                        keep(found, name, url, screens);
                    }
                });
            }
        });
    }

    private void keep(PageScan.Result found, String name, String url, int screens) {
        if (found == null) {
            return;
        }
        accept(name, url, found.kind, found.signature, found.next, found.landscape, screens);
        nameField.setText("");
        urlField.setText("");
    }

    private void saveSource(String raw) {
        String url = raw == null ? "" : raw.trim();
        SourceConfig.save(screen.getContext(), url);
        if (sourceSaved != null) {
            sourceSaved.onSourceSaved(url);
        }
        focus = SOURCE;
        showList();
    }

    private void focusAdd() {
        boolean source = zone == ZONE_SOURCE;
        paintField(nameField, !source && addSlot == 0);
        paintField(urlField, addSlot == 1);
        paintPill(confirmPill, addSlot == 2);
        paintPill(backPill, addSlot == 3);
        View target = addSlot == 0 ? nameField : addSlot == 1 ? urlField : addSlot == 2 ? confirmPill : backPill;
        if (source && addSlot == 0) {
            addSlot = 1;
            target = urlField;
        }
        target.setFocusable(true);
        target.setFocusableInTouchMode(true);
        target.requestFocus();
        if (target instanceof EditText) {
            EditText edit = (EditText) target;
            edit.setSelection(edit.getText().length());
        }
        hint.setText(Text.of(screen.getContext(),
                source ? R.string.subscription_source_phone : R.string.subscription_phone));
    }

    private void paintField(EditText edit, boolean focused) {
        edit.setBackground(round(focused ? Color.WHITE : FIELD, 36f));
        edit.setTextColor(focused ? INK : Color.WHITE);
        edit.setHintTextColor(focused ? PANEL : 0xFFECEEF1);
    }

    private void hideKeyboard() {
        InputMethodManager manager = (InputMethodManager) screen.getContext()
                .getSystemService(Context.INPUT_METHOD_SERVICE);
        if (manager == null || urlField == null) {
            return;
        }
        manager.hideSoftInputFromWindow(urlField.getWindowToken(), 0);
    }

    private void ensureCovers() {
        ArrayList<String> feeds = new ArrayList<String>();
        for (int i = 0; i < items.size(); i++) {
            feeds.add(items.get(i).url);
        }
        FeedCover.ensure(screen.getContext(), feeds);
    }

    private void keepScroll() {
        int index = feedIndex();
        int next = scrollTarget;
        if (index >= 0) {
            if (index < next) {
                next = index;
            }
            if (index >= next + FEED_WINDOW) {
                next = index - FEED_WINDOW + 1;
            }
        }
        if (next < 0) {
            next = 0;
        }
        int maxScroll = Math.max(0, items.size() - FEED_WINDOW);
        if (next > maxScroll) {
            next = maxScroll;
        }
        scrollTarget = next;
    }

    private int feedIndex() {
        return focus >= PINNED ? focus - PINNED : -1;
    }

    private int rowAt(int slot) {
        if (slot < PINNED) {
            return slot;
        }
        int index = scroll - FEED_ABOVE + (slot - PINNED);
        if (index < 0 || index >= items.size()) {
            return -1;
        }
        return PINNED + index;
    }

    private int rowTop(int slot) {
        if (slot < PINNED) {
            return TOP + slot * PITCH;
        }
        return TOP + (PINNED + (slot - PINNED) - FEED_ABOVE) * PITCH;
    }

    private void placeRow(int slot, int y, boolean actionRow) {
        int nameH = 34;
        int hostH = 26;
        int textGap = 8;
        int textTop = (ROW_H - nameH - textGap - hostH) / 2;
        int textLeft = actionRow ? LEFT + 36 : LEFT + 20 + COVER_W + 16;
        int textWidth = actionRow ? LIST_W - 72 : LIST_W - (textLeft - LEFT) - 24;
        plates[slot].setLayoutParams(LauncherScreen.params(LEFT, y, LIST_W, ROW_H));
        covers[slot].setLayoutParams(LauncherScreen.params(LEFT + 20, y + (ROW_H - COVER_H) / 2, COVER_W, COVER_H));
        names[slot].setLayoutParams(LauncherScreen.params(textLeft, y + textTop, textWidth, nameH));
        hosts[slot].setLayoutParams(LauncherScreen.params(textLeft, y + textTop + nameH + textGap, textWidth, hostH));
    }

    private View plate(GradientDrawable face) {
        View view = new View(screen.getContext());
        view.setBackground(face);
        return view;
    }

    private void snapScroll() {
        stopScrollMotion();
        keepScroll();
        scroll = scrollTarget;
        scrollChase.snap(scrollTarget);
        bindVisibleSlots();
        applyFeedShift();
        paintRows();
    }

    private void aimMotion() {
        scrollChase.aim(scrollTarget);
        if (scrollMotion != null) {
            return;
        }
        if (scrollChase.settled()) {
            applyFeedShift();
            return;
        }
        if (feedShift != null) {
            feedShift.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }
        scrollStamp = -1L;
        scrollMotion = new FrameMotion() {
            @Override
            boolean onFrame(long elapsedMs) {
                float dt = scrollStamp < 0L ? 0.016f : (elapsedMs - scrollStamp) / 1000f;
                scrollStamp = elapsedMs;
                boolean moving = scrollChase.step(dt, Chase.SLIDE);
                syncBoundScroll();
                applyFeedShift();
                return moving;
            }

            @Override
            void onEnd() {
                if (scrollMotion != this) {
                    return;
                }
                scrollMotion = null;
                scrollChase.snap(scrollChase.target);
                syncBoundScroll();
                applyFeedShift();
                if (feedShift != null) {
                    feedShift.setLayerType(View.LAYER_TYPE_NONE, null);
                }
            }
        };
        scrollMotion.start();
    }

    private void bindVisibleSlots() {
        for (int i = 0; i < plates.length; i++) {
            bindSlot(i);
        }
    }

    private void syncBoundScroll() {
        int next = scroll;
        int maxScroll = Math.max(0, items.size() - FEED_WINDOW);
        while (scrollChase.value >= next + 1 && next < maxScroll) {
            next++;
        }
        while (scrollChase.value <= next - 1 && next > 0) {
            next--;
        }
        if (next == scroll) {
            return;
        }
        scroll = next;
        bindVisibleSlots();
        paintRows();
    }

    private void applyFeedShift() {
        if (feedShift != null) {
            feedShift.setTranslationY(-(scrollChase.value - scroll) * PITCH);
        }
    }

    private void paintRows() {
        for (int i = 0; i < plates.length; i++) {
            boolean focused = rowAt(i) == focus;
            plateFaces[i].setColor(focused ? FOCUS : PANEL);
            names[i].setTextColor(Color.WHITE);
            hosts[i].setTextColor(focused ? HINT : MUTED);
        }
    }

    private void stopScrollMotion() {
        if (scrollMotion != null) {
            scrollMotion.stop();
            scrollMotion = null;
        }
    }

    private ImageView coverView() {
        ImageView view = new ImageView(screen.getContext());
        view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        view.setClipToOutline(true);
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline outline) {
                outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), 8f);
            }
        });
        return view;
    }

    private TextView actionPill(int stringId) {
        TextView view = screen.label(Text.of(screen.getContext(), stringId), 26, fonts.medium, Color.WHITE);
        view.setGravity(Gravity.CENTER);
        view.setBackground(round(FIELD, 36f));
        return view;
    }

    private EditText field(String hintText, int x, int y, int width) {
        EditText edit = new EditText(screen.getContext());
        edit.setHint(hintText);
        edit.setHintTextColor(0xFFECEEF1);
        edit.setTextColor(Color.WHITE);
        edit.setTypeface(fonts.medium);
        edit.setTextSize(TypedValue.COMPLEX_UNIT_PX, 26);
        edit.setIncludeFontPadding(false);
        edit.setMinimumHeight(0);
        edit.setSingleLine(true);
        edit.setGravity(Gravity.CENTER_VERTICAL);
        edit.setPadding(28, 0, 28, 0);
        edit.setEllipsize(TextUtils.TruncateAt.END);
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        edit.setBackground(round(FIELD, 36f));
        edit.setLayoutParams(LauncherScreen.params(x, y, width, 72));
        return edit;
    }

    private static GradientDrawable round(int color, float radius) {
        GradientDrawable face = new GradientDrawable();
        face.setCornerRadius(radius);
        face.setColor(color);
        return face;
    }

    static String hostOf(String url) {
        if (url == null || url.length() == 0) {
            return "";
        }
        try {
            String host = Uri.parse(url).getHost();
            return host == null || host.length() == 0 ? url : host;
        } catch (RuntimeException ignored) {
            return url;
        }
    }

    private String metaOf(SubscriptionBook.Item item) {
        String kind = PageScan.DOUBAN.equals(item.ruleKind)
                ? Text.of(screen.getContext(), R.string.subscription_kind_douban)
                : Text.of(screen.getContext(), R.string.subscription_kind_html);
        String shape = PageScan.WIDE.equals(item.ruleShape)
                ? Text.of(screen.getContext(), R.string.subscription_shape_wide)
                : Text.of(screen.getContext(), R.string.subscription_shape_tall);
        if (item.ruleScreens > 0) {
            return kind + " · " + shape + " · "
                    + Text.of(screen.getContext(), R.string.subscription_screens, item.ruleScreens);
        }
        return kind + " · " + shape;
    }

    private static boolean isConfirm(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
                || keyCode == KeyEvent.KEYCODE_BUTTON_A;
    }
}
