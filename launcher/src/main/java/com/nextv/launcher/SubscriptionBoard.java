package com.nextv.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 订阅列表。第一行永远是「添加订阅」和「编辑订阅顺序」，下面一行一个订阅，旁边是删除。
 * 添加页同时给出局域网地址、对应二维码，以及电视上直接填写的名称和地址。
 */
final class SubscriptionBoard {
    private static final int NAME_W = 720;
    private static final int DELETE_W = 168;
    private static final int GAP = 28;
    private static final int ROW_H = 96;
    private static final int PITCH = 116;
    private static final int BLOCK_W = NAME_W + GAP + DELETE_W;
    private static final int LEFT = (1920 - BLOCK_W) / 2;
    private static final int TOP = 188;
    private static final int ADD_W = (BLOCK_W - GAP) / 2;
    private static final int WINDOW = 6;
    private static final int IDLE = 0xFFE4EBF3;

    interface Opened {
        void onOpen(String name, String url);
    }

    private final LauncherScreen screen;
    private final Fonts fonts;
    private final List<SubscriptionBook.Item> items = new ArrayList<SubscriptionBook.Item>();
    private final List<TextView> pills = new ArrayList<TextView>();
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
    private FrameLayout addHost;
    private ImageView code;
    private TextView phoneLine;
    private TextView phoneState;
    private EditText nameField;
    private EditText urlField;
    private TextView confirmPill;
    private TextView backPill;
    private TextView[] askPills;
    private String pendingName = "";
    private String pendingUrl = "";
    private PageScan.Result pendingResult;
    private int slot;
    private int addSlot;
    private int askSlot;
    private int scroll;
    private int submitToken;
    private boolean ordering;
    private boolean adding;
    private boolean asking;
    private boolean saving;
    private boolean rewriting;
    private boolean open;
    private boolean pageUp;
    private Opened opened;

    SubscriptionBoard(LauncherScreen screen, Fonts fonts) {
        this.screen = screen;
        this.fonts = fonts;
    }

    void setOpened(Opened opened) {
        this.opened = opened;
    }

    boolean isOpen() {
        return open;
    }

    void open() {
        ensure();
        items.clear();
        items.addAll(SubscriptionBook.open(screen.getContext()));
        slot = 0;
        scroll = 0;
        ordering = false;
        adding = false;
        asking = false;
        open = true;
        pageUp = phone.start();
        layer.setVisibility(View.VISIBLE);
        addHost.setVisibility(View.GONE);
        listHost.setVisibility(View.VISIBLE);
        rebuild();
        layer.bringToFront();
    }

    void close() {
        submitToken++;
        hideKeyboard();
        open = false;
        adding = false;
        asking = false;
        saving = false;
        ordering = false;
        phone.stop();
        if (layer != null) {
            layer.setVisibility(View.GONE);
        }
    }

    /** @return false 表示返回键应该关掉整个列表 */
    boolean onKey(int keyCode) {
        if (!open) {
            return false;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (asking) {
                cancelAsk();
                return true;
            }
            if (adding) {
                showList();
                return true;
            }
            return false;
        }
        if (asking) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                moveAsk(-1);
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                moveAsk(1);
            } else if (isConfirm(keyCode)) {
                chooseAsk();
            }
            return true;
        }
        if (adding) {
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
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            moveColumn(-1);
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            moveColumn(1);
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            vertical(-1);
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            vertical(1);
        } else if (isConfirm(keyCode)) {
            activate();
        }
        return true;
    }

    private void accept(String name, String url, String kind, String signature, String next, boolean landscape, int screens) {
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
        if (adding && phoneState != null) {
            phoneState.setText(Text.of(screen.getContext(), R.string.subscription_added, item.name));
        }
        rebuild();
    }

    private void ensure() {
        if (layer != null) {
            return;
        }
        layer = new FrameLayout(screen.getContext());
        layer.setLayoutParams(LauncherScreen.params(0, 0, 1920, 1080));
        layer.setBackgroundColor(0xFF353B45);
        layer.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        layer.setContentDescription("订阅列表");
        listHost = new FrameLayout(screen.getContext());
        listHost.setLayoutParams(LauncherScreen.params(0, 0, 1920, 1080));
        addHost = new FrameLayout(screen.getContext());
        addHost.setLayoutParams(LauncherScreen.params(0, 0, 1920, 1080));
        layer.addView(listHost);
        layer.addView(addHost);
        screen.addView(layer);
        buildAddHost();
    }

    private void buildAddHost() {
        TextView title = screen.label(Text.of(screen.getContext(), R.string.subscription_add), 36, fonts.medium, Color.WHITE);
        title.setGravity(Gravity.CENTER);
        title.setLayoutParams(LauncherScreen.params(0, 312, 1920, 48));
        TextView hint = screen.label(Text.of(screen.getContext(), R.string.subscription_phone), 24, fonts.regular, Color.WHITE);
        hint.setGravity(Gravity.CENTER);
        hint.setLayoutParams(LauncherScreen.params(160, 368, 1600, 36));
        code = new ImageView(screen.getContext());
        code.setScaleType(ImageView.ScaleType.FIT_XY);
        code.setLayoutParams(LauncherScreen.params(172, 420, 396, 396));
        phoneLine = screen.label("", 28, fonts.medium, Color.WHITE);
        phoneLine.setGravity(Gravity.CENTER);
        phoneLine.setEllipsize(TextUtils.TruncateAt.END);
        phoneLine.setLayoutParams(LauncherScreen.params(50, 834, 640, 44));
        TextView nameLabel = screen.label(Text.of(screen.getContext(), R.string.subscription_name), 22, fonts.regular, Color.WHITE);
        nameLabel.setLayoutParams(LauncherScreen.params(780, 420, 980, 32));
        nameField = field(Text.of(screen.getContext(), R.string.subscription_name), 780, 456, 980);
        TextView urlLabel = screen.label(Text.of(screen.getContext(), R.string.subscription_url), 22, fonts.regular, Color.WHITE);
        urlLabel.setLayoutParams(LauncherScreen.params(780, 576, 980, 32));
        urlField = field("http://", 780, 612, 980);
        urlField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        urlField.addTextChangedListener(scheme);
        confirmPill = pill(Text.of(screen.getContext(), R.string.subscription_confirm), 780, 740, 470, false);
        backPill = pill(Text.of(screen.getContext(), R.string.subscription_back), 1290, 740, 470, false);
        askPills = new TextView[]{
                pill(Text.of(screen.getContext(), R.string.subscription_more_none), 360, 930, 300, false),
                pill(Text.of(screen.getContext(), R.string.subscription_more_one), 684, 930, 200, false),
                pill(Text.of(screen.getContext(), R.string.subscription_more_two), 908, 930, 200, false),
                pill(Text.of(screen.getContext(), R.string.subscription_more_three), 1132, 930, 200, false)
        };
        for (int i = 0; i < askPills.length; i++) {
            askPills[i].setVisibility(View.GONE);
        }
        phoneState = screen.label("", 22, fonts.regular, Color.WHITE);
        phoneState.setLayoutParams(LauncherScreen.params(780, 856, 980, 34));
        addHost.addView(title);
        addHost.addView(hint);
        addHost.addView(code);
        addHost.addView(phoneLine);
        addHost.addView(nameLabel);
        addHost.addView(nameField);
        addHost.addView(urlLabel);
        addHost.addView(urlField);
        addHost.addView(confirmPill);
        addHost.addView(backPill);
        for (int i = 0; i < askPills.length; i++) {
            addHost.addView(askPills[i]);
        }
        addHost.addView(phoneState);
    }

    private void showAdd() {
        adding = true;
        asking = false;
        saving = false;
        hideAsk();
        addSlot = 0;
        String address = null;
        if (pageUp) {
            String ip = DeviceStatus.lanAddress(screen.getContext());
            if (ip != null) {
                address = "http://" + ip + ":" + PhoneForm.PORT;
            }
        }
        Bitmap bitmap = address == null ? null : QrCode.bitmap(address, 400);
        if (bitmap == null) {
            code.setImageBitmap(null);
            code.setVisibility(View.GONE);
            phoneLine.setLayoutParams(LauncherScreen.params(50, 456, 640, 96));
            phoneLine.setText(Text.of(screen.getContext(),
                    pageUp ? R.string.subscription_no_address : R.string.subscription_page_down));
        } else {
            int side = bitmap.getWidth();
            int top = 420;
            code.setImageBitmap(bitmap);
            code.setLayoutParams(LauncherScreen.params(370 - side / 2, top, side, side));
            code.setVisibility(View.VISIBLE);
            phoneLine.setLayoutParams(LauncherScreen.params(50, top + side + 18, 640, 44));
            phoneLine.setText(address);
        }
        phoneState.setText(Text.of(screen.getContext(), R.string.subscription_phone_wait));
        listHost.setVisibility(View.GONE);
        addHost.setVisibility(View.VISIBLE);
        addHost.bringToFront();
        focusAdd();
    }

    private void showList() {
        submitToken++;
        adding = false;
        asking = false;
        saving = false;
        hideAsk();
        hideKeyboard();
        if (nameField != null) {
            nameField.clearFocus();
        }
        if (urlField != null) {
            urlField.clearFocus();
        }
        addHost.setVisibility(View.GONE);
        listHost.setVisibility(View.VISIBLE);
        rebuild();
    }

    private void moveAdd(int direction) {
        int next = addSlot + direction;
        if (next < 0 || next > 3) {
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
        if (edit == null) {
            return;
        }
        int cursor = edit.getSelectionEnd();
        int next = cursor + direction;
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
            submitTyped();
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
                        if (!adding || token != submitToken) {
                            return;
                        }
                        saving = false;
                        if (found == null || found.cards.length == 0) {
                            phoneState.setText(Text.of(screen.getContext(), R.string.subscription_empty));
                            return;
                        }
                        FeedIndex.remember(screen.getContext(), url, found.cards);
                        if (found.more) {
                            showAsk(name, url, found);
                            return;
                        }
                        keep(found, name, url, 0);
                    }
                });
            }
        });
    }

    private void focusAdd() {
        paint(nameField, addSlot == 0);
        paint(urlField, addSlot == 1);
        paint(confirmPill, addSlot == 2);
        paint(backPill, addSlot == 3);
        View target = addSlot == 0 ? nameField : addSlot == 1 ? urlField : addSlot == 2 ? confirmPill : backPill;
        target.setFocusable(true);
        target.setFocusableInTouchMode(true);
        target.requestFocus();
        if (target instanceof EditText) {
            EditText edit = (EditText) target;
            edit.setSelection(edit.getText().length());
        }
    }

    private void hideKeyboard() {
        InputMethodManager manager = (InputMethodManager) screen.getContext()
                .getSystemService(Context.INPUT_METHOD_SERVICE);
        if (manager == null || urlField == null) {
            return;
        }
        manager.hideSoftInputFromWindow(urlField.getWindowToken(), 0);
    }

    private void showAsk(String name, String url, PageScan.Result found) {
        pendingName = name;
        pendingUrl = url;
        pendingResult = found;
        asking = true;
        askSlot = 0;
        phoneState.setText(Text.of(screen.getContext(), R.string.subscription_more));
        for (int i = 0; i < askPills.length; i++) {
            askPills[i].setVisibility(View.VISIBLE);
        }
        focusAsk();
    }

    private void cancelAsk() {
        asking = false;
        hideAsk();
        phoneState.setText(Text.of(screen.getContext(), R.string.subscription_phone_wait));
        addSlot = 2;
        focusAdd();
    }

    private void hideAsk() {
        if (askPills == null) {
            return;
        }
        for (int i = 0; i < askPills.length; i++) {
            askPills[i].setVisibility(View.GONE);
        }
    }

    private void moveAsk(int direction) {
        int next = askSlot + direction;
        if (next < 0 || next >= askPills.length) {
            return;
        }
        askSlot = next;
        focusAsk();
    }

    private void focusAsk() {
        paint(nameField, false);
        paint(urlField, false);
        paint(confirmPill, false);
        paint(backPill, false);
        for (int i = 0; i < askPills.length; i++) {
            paint(askPills[i], i == askSlot);
        }
        askPills[askSlot].setFocusable(true);
        askPills[askSlot].requestFocus();
    }

    private void chooseAsk() {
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
                        if (!adding || token != submitToken) {
                            return;
                        }
                        saving = false;
                        if (found == null || found.cards.length == 0) {
                            phoneState.setText(Text.of(screen.getContext(), R.string.subscription_empty));
                            return;
                        }
                        FeedIndex.remember(screen.getContext(), url, found.cards);
                        keep(found, name, url, screens);
                    }
                });
            }
        });
    }

    private void keep(PageScan.Result found, String name, String url, int screens) {
        accept(name, url, found.kind, found.signature, found.next, found.landscape, screens);
        nameField.setText("");
        urlField.setText("");
        showList();
    }

    private void rebuild() {
        listHost.removeAllViews();
        pills.clear();
        keepSlot();
        pills.add(pill(Text.of(screen.getContext(), R.string.subscription_add), LEFT, TOP, ADD_W, false));
        String reorder = Text.of(screen.getContext(), ordering ? R.string.subscription_done : R.string.subscription_reorder);
        pills.add(pill(reorder, LEFT + ADD_W + GAP, TOP, ADD_W, false));
        for (int i = 0; i < items.size(); i++) {
            int shown = i - scroll;
            int y = TOP + (shown + 1) * PITCH;
            boolean visible = shown >= 0 && shown < WINDOW;
            TextView name = namePill(items.get(i), LEFT, y);
            TextView delete = pill(Text.of(screen.getContext(), R.string.subscription_delete),
                    LEFT + NAME_W + GAP, y, DELETE_W, false);
            if (!visible) {
                name.setVisibility(View.GONE);
                delete.setVisibility(View.GONE);
            }
            pills.add(name);
            pills.add(delete);
        }
        for (int i = 0; i < pills.size(); i++) {
            listHost.addView(pills.get(i));
            paint(pills.get(i), i == slot && !adding);
        }
    }

    /** 换焦只改已有按钮的位置和颜色，窗口没变时不必拆掉整表再铺一遍。 */
    private void refresh() {
        keepSlot();
        int expected = 2 + items.size() * 2;
        if (pills.size() != expected) {
            rebuild();
            return;
        }
        for (int i = 0; i < items.size(); i++) {
            int shown = i - scroll;
            int y = TOP + (shown + 1) * PITCH;
            boolean visible = shown >= 0 && shown < WINDOW;
            TextView name = pills.get(2 + i * 2);
            TextView delete = pills.get(3 + i * 2);
            name.setY(y);
            delete.setY(y);
            name.setVisibility(visible ? View.VISIBLE : View.GONE);
            delete.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
        for (int i = 0; i < pills.size(); i++) {
            paint(pills.get(i), i == slot && !adding);
        }
    }

    private void activate() {
        if (slot == 0) {
            showAdd();
            return;
        }
        if (slot == 1) {
            if (items.isEmpty()) {
                ordering = false;
            } else {
                ordering = !ordering;
                if (ordering) {
                    slot = 2;
                }
            }
            rebuild();
            return;
        }
        if (slot >= 2 && slot % 2 == 0) {
            int index = (slot - 2) / 2;
            if (index >= 0 && index < items.size() && opened != null) {
                opened.onOpen(items.get(index).name, items.get(index).url);
            }
            return;
        }
        if (slot % 2 == 1) {
            int index = (slot - 2) / 2;
            if (index < 0 || index >= items.size()) {
                return;
            }
            items.remove(index);
            SubscriptionBook.save(SubscriptionBook.file(screen.getContext()), items);
            if (items.isEmpty()) {
                ordering = false;
                slot = 0;
            } else if (index >= items.size()) {
                slot = 2 + (items.size() - 1) * 2 + 1;
            }
            rebuild();
        }
    }

    private void vertical(int direction) {
        if (ordering && slot >= 2) {
            int column = slot % 2;
            int index = (slot - 2) / 2;
            int next = SubscriptionBook.move(items, index, direction);
            if (next != index) {
                SubscriptionBook.save(SubscriptionBook.file(screen.getContext()), items);
                slot = 2 + next * 2 + column;
                rebuild();
                return;
            }
            if (direction < 0 && index == 0) {
                slot = 1;
                rebuild();
            }
            return;
        }
        int row = slot < 2 ? 0 : 1 + (slot - 2) / 2;
        int column = slot % 2;
        int nextRow = row + direction;
        if (nextRow < 0) {
            return;
        }
        if (nextRow == 0) {
            slot = column;
        } else {
            int index = nextRow - 1;
            if (index >= items.size()) {
                return;
            }
            slot = 2 + index * 2 + column;
        }
        refresh();
    }

    private void moveColumn(int direction) {
        int column = slot % 2;
        int next = column + direction;
        if (next < 0 || next > 1) {
            return;
        }
        if (slot < 2) {
            slot = next;
        } else {
            slot = slot - column + next;
        }
        refresh();
    }

    private void keepSlot() {
        if (items.isEmpty()) {
            scroll = 0;
        } else if (scroll >= items.size()) {
            scroll = items.size() - 1;
        }
        int max = 1 + items.size() * 2;
        if (slot > max) {
            slot = max;
        }
        if (slot < 0) {
            slot = 0;
        }
        if (slot < 2) {
            return;
        }
        int index = (slot - 2) / 2;
        if (index < scroll) {
            scroll = index;
        }
        if (index >= scroll + WINDOW) {
            scroll = index - WINDOW + 1;
        }
    }

    private TextView namePill(SubscriptionBook.Item item, int x, int y) {
        String url = item.url == null ? "" : item.url;
        String shown = item.name + "\n" + url;
        SpannableString text = new SpannableString(shown);
        int split = item.name.length() + 1;
        text.setSpan(new AbsoluteSizeSpan(18), split, shown.length(), SpannableString.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new ForegroundColorSpan(0xFF5C6B7A), split, shown.length(), SpannableString.SPAN_EXCLUSIVE_EXCLUSIVE);
        TextView view = pill("", x, y, NAME_W, true);
        view.setText(text);
        view.setSingleLine(false);
        view.setMaxLines(2);
        return view;
    }

    private TextView pill(String text, int x, int y, int width, boolean alignStart) {
        TextView view = screen.label(text, 26, fonts.medium, Color.BLACK);
        view.setBackground(pillFace());
        view.setGravity(alignStart ? Gravity.CENTER_VERTICAL | Gravity.START : Gravity.CENTER);
        if (alignStart) {
            view.setPadding(36, 0, 36, 0);
        }
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        view.setLayoutParams(LauncherScreen.params(x, y, width, ROW_H));
        return view;
    }

    private EditText field(String hint, int x, int y, int width) {
        EditText edit = new EditText(screen.getContext());
        edit.setHint(hint);
        edit.setHintTextColor(0xFF8A97A6);
        edit.setTextColor(Color.BLACK);
        edit.setTypeface(fonts.medium);
        edit.setTextSize(TypedValue.COMPLEX_UNIT_PX, 26);
        edit.setIncludeFontPadding(false);
        edit.setMinimumHeight(0);
        edit.setSingleLine(true);
        edit.setGravity(Gravity.CENTER_VERTICAL);
        edit.setPadding(36, 0, 36, 0);
        edit.setEllipsize(TextUtils.TruncateAt.END);
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        edit.setBackground(pillFace());
        edit.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        edit.setLayoutParams(LauncherScreen.params(x, y, width, ROW_H));
        return edit;
    }

    private GradientDrawable pillFace() {
        GradientDrawable face = new GradientDrawable();
        face.setCornerRadius(18f);
        face.setColor(IDLE);
        return face;
    }

    private void paint(TextView view, boolean focused) {
        GradientDrawable face = (GradientDrawable) view.getBackground();
        face.setColor(focused ? Color.WHITE : IDLE);
        view.setAlpha(focused ? 1f : 0.5f);
    }

    private static boolean isConfirm(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
                || keyCode == KeyEvent.KEYCODE_BUTTON_A;
    }
}
