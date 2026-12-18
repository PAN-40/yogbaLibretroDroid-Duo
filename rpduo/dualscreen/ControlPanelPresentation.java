package com.poketools.gba.emulator.dualscreen;

import android.app.Presentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The bottom-screen control panel of the Retroid Pocket Duo build.
 *
 * Layout: header (title / game / status) + tab content + bottom tab bar.
 * Tabs: 工具 (speed, rewind, quick save, pause, menu), 存档 (save row + load row),
 * 金手指 (inline cheat switch list).
 *
 * The panel never takes focus, so the game keeps receiving key events while it
 * is visible; every emulator call goes through PanelActions by reflection.
 */
public final class ControlPanelPresentation extends Presentation {

    private static final String TAG = "YoGbaDS";

    private static final int BG = 0xFF0B0E14;
    private static final int CARD = 0xFF161B26;
    private static final int CARD_HI = 0xFF1F2637;
    private static final int TXT = 0xFFFFFFFF;
    private static final int SUB = 0xFF8A93A6;
    private static final int ACC = 0xFF4A8CFF;
    private static final int GREEN = 0xFF3DDC84;
    private static final int ORANGE = 0xFFFFB020;
    private static final int PINK = 0xFFFF5C8A;
    private static final int RED = 0xFFFF5A5A;

    private static final int TAB_TOOLS = 0;
    private static final int TAB_SAVES = 1;
    private static final int TAB_CHEATS = 2;

    private final PanelActions actions;
    private final SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private FrameLayout root;
    private TextView gameView;
    private TextView statusView;
    private TextView hintView;
    private FrameLayout contentHost;
    private TextView tab0;
    private TextView tab1;
    private TextView tab2;

    private View toolsPage;
    private View savesPage;
    private View cheatsPage;
    private LinearLayout toolsColumn;
    private LinearLayout saveRow;
    private LinearLayout loadRow;
    private LinearLayout cheatsColumn;

    private int tab = TAB_TOOLS;
    private int slot = 1;
    private int rewindIndex = 0;
    private float selectedSpeed = 1f;
    private boolean dismissing;

    private OnHideListener hideListener;

    interface OnHideListener {
        void onHideRequested();
    }

    private LinearLayout speedsRow;
    private LinearLayout rewindsRow;
    private float[] speedValues;
    private int[] rewindValues;
    private MiniCard quickSaveCard;
    private MiniCard quickLoadCard;
    private MiniCard pauseChip;
    private android.app.Activity activity;

    android.app.Activity hostActivity() {
        return activity;
    }

    ControlPanelPresentation(android.app.Activity activity, Display display) {
        super(activity, display);
        this.actions = new PanelActions(activity);
        this.activity = activity;
        this.prefs = activity.getSharedPreferences(DualScreenManager.PREFS, Context.MODE_PRIVATE);
        this.slot = Math.max(0, Math.min(9, prefs.getInt(DualScreenManager.KEY_SLOT, 1)));
    }

    void setOnHideListener(OnHideListener l) {
        this.hideListener = l;
    }

    /* ------------------------------------------------------------------ */

    /** Even if the system ever focuses this window, hand the key back to the game. */
    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        try {
            if (ev != null && ev.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                DualScreenManager.assertMainDisplayFocus();
            }
        } catch (Throwable ignored) {
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        try {
            if (activity != null && !activity.isFinishing() && activity.dispatchKeyEvent(event)) {
                return true;
            }
            return super.dispatchKeyEvent(event);
        } catch (Throwable t) {
            return super.dispatchKeyEvent(event);
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        try {
            super.onCreate(savedInstanceState);
            if (getWindow() != null) {
                getWindow().setBackgroundDrawable(bg(0, BG, 0, 0));
                // The panel must never take input focus: physical pad keys have to
                // keep driving the emulator window on the main display.
                getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
            }
            buildUi();
            try {
                if (actions.isTurbo()) selectedSpeed = actions.currentSpeed();
            } catch (Throwable ignored) {
            }
            setContentView(root);
            animateIn();
            refreshAll();
        } catch (Throwable t) {
            android.util.Log.e(TAG, "panel onCreate failed", t);
            dismiss();
        }
    }

    /* ----------------------------- chrome ----------------------------- */

    private void buildUi() {
        root = new FrameLayout(getContext());
        root.setBackgroundColor(BG);

        LinearLayout column = new LinearLayout(getContext());
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(14), dp(10), dp(14), dp(10));
        root.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        /* header */
        LinearLayout header = new LinearLayout(getContext());
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titles = new LinearLayout(getContext());
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = text("悠GBA · 副屏", 15f, TXT, true);
        gameView = text("", 11f, SUB, false);
        gameView.setSingleLine(true);
        gameView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        titles.addView(title);
        titles.addView(gameView);
        header.addView(titles, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        statusView = text("", 11f, GREEN, true);
        statusView.setPadding(dp(10), dp(5), dp(10), dp(5));
        statusView.setBackground(bg(20, CARD, 0, 0));
        header.addView(statusView);

        TextView close = text("✕", 14f, SUB, true);
        close.setGravity(Gravity.CENTER);
        close.setPadding(dp(12), dp(6), dp(4), dp(6));
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (hideListener != null) hideListener.onHideRequested();
                else dismiss();
            }
        });
        header.addView(close);
        column.addView(header);

        hintView = text("", 10f, SUB, false);
        hintView.setPadding(0, dp(2), 0, 0);
        column.addView(hintView);

        /* content */
        contentHost = new FrameLayout(getContext());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        lp.topMargin = dp(8);
        column.addView(contentHost, lp);

        toolsPage = buildToolsPage();
        savesPage = buildSavesPage();
        cheatsPage = buildCheatsPage();
        contentHost.addView(toolsPage);
        contentHost.addView(savesPage);
        contentHost.addView(cheatsPage);

        /* tab bar */
        LinearLayout bar = new LinearLayout(getContext());
        bar.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(20);
        column.addView(bar, blp);

        tab0 = tabButton("工具");
        tab1 = tabButton("存档");
        tab2 = tabButton("金手指");
        bar.addView(tab0, weight());
        bar.addView(tab1, weight());
        bar.addView(tab2, weight());

        tab0.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setTab(TAB_TOOLS);
            }
        });
        tab1.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setTab(TAB_SAVES);
            }
        });
        tab2.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setTab(TAB_CHEATS);
            }
        });
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p.leftMargin = dp(4);
        p.rightMargin = dp(4);
        return p;
    }

    private TextView tabButton(String label) {
        TextView t = text(label, 15.5f, SUB, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(15), 0, dp(15));
        t.setBackground(bg(12, CARD, 0, 0));
        return t;
    }

    private void setTab(int which) {
        tab = which;
        toolsPage.setVisibility(which == TAB_TOOLS ? View.VISIBLE : View.GONE);
        savesPage.setVisibility(which == TAB_SAVES ? View.VISIBLE : View.GONE);
        cheatsPage.setVisibility(which == TAB_CHEATS ? View.VISIBLE : View.GONE);
        styleTab(tab0, which == TAB_TOOLS);
        styleTab(tab1, which == TAB_SAVES);
        styleTab(tab2, which == TAB_CHEATS);
        if (which == TAB_SAVES) refreshSaves();
        if (which == TAB_CHEATS) refreshCheats();
    }

    private void styleTab(TextView t, boolean active) {
        t.setTextColor(active ? TXT : SUB);
        t.setBackground(active ? bg(12, CARD_HI, 1, ACC) : bg(12, CARD, 0, 0));
    }

    /* ----------------------------- tools ------------------------------ */

    private View buildToolsPage() {
        LinearLayout col = new LinearLayout(getContext());
        col.setOrientation(LinearLayout.VERTICAL);
        toolsColumn = col;

        col.addView(sectionLabel("快捷倍速"));
        speedsRow = row();
        LinearLayout speeds = speedsRow;
        col.addView(speeds);

        float[] quick = actions.quickSpeeds();
        if (quick == null || quick.length == 0) quick = new float[]{0.5f, 1f, 2f, 3f, 8f, 16f};
        speedValues = quick;
        for (int i = 0; i < quick.length; i++) {
            final float speed = quick[i];
            TextView chip = chip(formatSpeed(speed), false);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    boolean ok = actions.setSpeed(speed);
                    if (ok) selectedSpeed = speed;
                    flash(ok ? "倍速 " + formatSpeed(speed) : "倍速切换失败");
                    refreshStatus();
                    refreshSpeedChips();
                }
            });
            speeds.addView(chip, chipSpan(quick.length));
        }

        col.addView(sectionLabel("快速存读档"));
        LinearLayout quickRow = row();
        col.addView(quickRow);

        quickSaveCard = bigCard("快速存档", "写入快速槽", GREEN);
        quickLoadCard = bigCard("快速读档", "读取快速槽", ACC);
        quickRow.addView(quickSaveCard, tallCardSpan());
        quickRow.addView(quickLoadCard, tallCardSpan());

        quickSaveCard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean ok = actions.saveState(0);
                if (ok) {
                    slot = 0;
                    persistSlot();
                    refreshStatus();
                    refreshSaves();
                }
                flash(ok ? "已写入快速存档" : "快速存档失败");
            }
        });
        quickLoadCard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean ok = actions.loadState(0);
                if (ok) {
                    slot = 0;
                    persistSlot();
                    refreshStatus();
                    refreshSaves();
                }
                flash(ok ? "已读取快速存档" : "快速读档失败");
            }
        });

        col.addView(sectionLabel("游戏控制"));
        LinearLayout ctl = row();
        col.addView(ctl);

        pauseChip = bigCard("暂停", "暂停 / 继续", 0xFFB388FF);
        MiniCard menu = bigCard("菜单", "原生游戏菜单", SUB);
        ctl.addView(pauseChip, tallCardSpan());
        ctl.addView(menu, tallCardSpan());

        pauseChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean ok = actions.togglePause();
                flash(ok ? (actions.isPaused() ? "已暂停" : "已继续") : "暂停切换失败");
                refreshStatus();
                refreshPauseLabel(pauseChip);
            }
        });
        menu.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean ok = actions.openMenu();
                flash(ok ? "已打开菜单" : "打开菜单失败");
            }
        });

        return col;
    }

    private View buildSavesPage() {
        LinearLayout column = new LinearLayout(getContext());
        column.setOrientation(LinearLayout.VERTICAL);

        column.addView(sectionLabel("存档（点按写入 · 长按删除）"));
        saveRow = new LinearLayout(getContext());
        saveRow.setOrientation(LinearLayout.HORIZONTAL);
        column.addView(pager(saveRow), lpWrap(130));

        column.addView(sectionLabel("读档（点按读取 · 长按删除）"));
        loadRow = new LinearLayout(getContext());
        loadRow.setOrientation(LinearLayout.HORIZONTAL);
        column.addView(pager(loadRow), lpWrap(130));

        return column;
    }

    private HorizontalScrollView pager(LinearLayout row) {
        HorizontalScrollView sc = new HorizontalScrollView(getContext());
        sc.setHorizontalScrollBarEnabled(false);
        sc.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sc.setClipToPadding(false);
        sc.addView(row);
        return sc;
    }

    private LinearLayout.LayoutParams chipSpan(int count) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(40), 1f);
        p.leftMargin = dp(2);
        p.rightMargin = dp(2);
        return p;
    }

    private LinearLayout.LayoutParams tallCardSpan() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(82), 1f);
        p.leftMargin = dp(4);
        p.rightMargin = dp(4);
        return p;
    }

    private LinearLayout.LayoutParams cardSpan() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(62), 1f);
        p.leftMargin = dp(3);
        p.rightMargin = dp(3);
        return p;
    }

    private LinearLayout.LayoutParams lpWrap(int heightDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp));
        p.topMargin = dp(2);
        return p;
    }

    /** Called when the stock speed bar / hotkey changed the running speed. */
    void onExternalSpeed(final float speed) {
        try {
            if (Math.abs(selectedSpeed - speed) < 0.001f) return;
            selectedSpeed = speed;
            refreshSpeedChips();
            refreshStatus();
        } catch (Throwable t) {
            android.util.Log.e(TAG, "onExternalSpeed", t);
        }
    }

    private void refreshSpeedChips() {
        try {
            if (speedsRow == null || speedValues == null) return;
            for (int i = 0; i < speedsRow.getChildCount() && i < speedValues.length; i++) {
                View v = speedsRow.getChildAt(i);
                if (v instanceof TextView) {
                    styleChip((TextView) v, Math.abs(speedValues[i] - selectedSpeed) < 0.001f);
                }
            }
        } catch (Throwable t) {
            android.util.Log.e(TAG, "refreshSpeedChips", t);
        }
    }

    private void refreshRewindChips() {
        try {
            if (rewindsRow == null) return;
            for (int i = 0; i < rewindsRow.getChildCount(); i++) {
                View v = rewindsRow.getChildAt(i);
                if (v instanceof TextView) styleChip((TextView) v, i == rewindIndex);
            }
        } catch (Throwable t) {
            android.util.Log.e(TAG, "refreshRewindChips", t);
        }
    }

    /** 从原生菜单切回来时，如果模拟器还停在暂停状态就恢复运行。 */
    void resumeIfPaused() {
        try {
            if (actions.isPaused()) {
                actions.togglePause();
                android.util.Log.e(TAG, "resumed after menu");
            }
            // 菜单关闭后模拟器可能已由 onDismiss 恢复，这里总是刷新一遍状态
            refreshAll();
        } catch (Throwable t) {
            android.util.Log.e(TAG, "resumeIfPaused", t);
        }
    }

    private void refreshPauseLabel(MiniCard card) {
        try {
            if (card == null) return;
            boolean paused = actions.isPaused();
            card.setTitle(paused ? "继续" : "暂停");
            card.setSub(paused ? "当前已暂停" : "暂停 / 继续");
        } catch (Throwable ignored) {
        }
    }

    private void refreshSaves() {
        try {
            if (saveRow == null || loadRow == null) return;
            saveRow.removeAllViews();
            loadRow.removeAllViews();
            for (int i = 0; i <= 9; i++) {
                saveRow.addView(slotCard(i, true));
                loadRow.addView(slotCard(i, false));
            }
        } catch (Throwable t) {
            android.util.Log.e(TAG, "refreshSaves", t);
        }
    }

    private View slotCard(final int id, final boolean save) {
        Bitmap bmp = actions.thumbnail(id);
        boolean has = bmp != null;
        long time = has ? actions.slotTime(id) : 0L;

        LinearLayout card = new LinearLayout(getContext());
        card.setOrientation(LinearLayout.VERTICAL);
        boolean selected = id == slot;
        card.setBackground(bg(10, CARD, selected ? 1 : 0, ACC));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(116),
                ViewGroup.LayoutParams.MATCH_PARENT);
        clp.rightMargin = dp(6);
        card.setLayoutParams(clp);

        ImageView img = new ImageView(getContext());
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (has) img.setImageBitmap(bmp);
        card.addView(img, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView label = text(slotLabel(id) + (has ? "" : " 空"), 10.5f,
                has ? TXT : SUB, true);
        label.setPadding(dp(7), dp(3), dp(7), dp(2));
        card.addView(label);

        if (has && time > 0) {
            TextView when = text(formatTime(time), 9.5f, SUB, false);
            when.setPadding(dp(7), 0, dp(7), dp(4));
            card.addView(when);
        }

        card.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (has) confirmDelete(id);
                else flash(slotLabel(id) + " 没有存档");
                return true;
            }
        });

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (save) {
                    boolean ok = actions.saveState(id);
                    flash(ok ? "已存入" + slotLabel(id) : "写入失败");
                    if (ok) {
                        slot = id;
                        persistSlot();
                    }
                } else {
                    boolean ok = actions.loadState(id);
                    flash(ok ? "已读取" + slotLabel(id) : slotLabel(id) + " 没有存档");
                    if (ok) {
                        slot = id;
                        persistSlot();
                    }
                }
                refreshAll();
            }
        });
        return card;
    }

    private String slotLabel(int id) {
        return id == 0 ? "快速槽" : "槽 " + id;
    }

    /** 长按存档卡：屏内二次确认后删除该槽位文件。 */
    private void confirmDelete(final int id) {
        try {
            final FrameLayout overlay = new FrameLayout(getContext());
            overlay.setBackgroundColor(0xCC000000);
            overlay.setClickable(true);

            LinearLayout box = new LinearLayout(getContext());
            box.setOrientation(LinearLayout.VERTICAL);
            box.setBackground(bg(16, CARD, 1, RED));
            box.setPadding(dp(20), dp(18), dp(20), dp(16));

            TextView title = text("删除" + slotLabel(id) + "的存档？", 15f, TXT, true);
            box.addView(title);

            TextView sub = text("该槽位的即时存档文件会被删除，无法恢复", 11.5f, SUB, false);
            sub.setPadding(0, dp(6), 0, dp(14));
            box.addView(sub);

            LinearLayout btns = new LinearLayout(getContext());
            btns.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            box.addView(btns, blp2);

            TextView cancel = text("取消", 13.5f, SUB, true);
            cancel.setGravity(Gravity.CENTER);
            cancel.setPadding(0, dp(11), 0, dp(11));
            cancel.setBackground(bg(10, CARD_HI, 0, 0));
            TextView ok = text("删除", 13.5f, RED, true);
            ok.setGravity(Gravity.CENTER);
            ok.setPadding(0, dp(11), 0, dp(11));
            ok.setBackground(bg(10, CARD_HI, 1, RED));

            LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            btns.addView(cancel, half);
            LinearLayout.LayoutParams half2 = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            half2.leftMargin = dp(10);
            btns.addView(ok, half2);

            FrameLayout.LayoutParams boxLp = new FrameLayout.LayoutParams(
                    dp(320), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
            overlay.addView(box, boxLp);

            cancel.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    root.removeView(overlay);
                }
            });
            ok.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    boolean done = actions.deleteSlot(id);
                    root.removeView(overlay);
                    flash(done ? "已删除" + slotLabel(id) : "删除失败");
                    refreshAll();
                }
            });
            root.addView(overlay, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } catch (Throwable t) {
            android.util.Log.e(TAG, "confirmDelete", t);
        }
    }

    private static String formatTime(long ms) {
        try {
            return new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date(ms));
        } catch (Throwable t) {
            return "";
        }
    }

    private void persistSlot() {
        try {
            prefs.edit().putInt(DualScreenManager.KEY_SLOT, slot).apply();
        } catch (Throwable ignored) {
        }
    }

    /* ----------------------------- cheats ----------------------------- */

    private View buildCheatsPage() {
        ScrollView scroll = new ScrollView(getContext());
        scroll.setFillViewport(true);
        cheatsColumn = new LinearLayout(getContext());
        cheatsColumn.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(cheatsColumn);
        return scroll;
    }

    private void refreshCheats() {
        try {
            if (cheatsColumn == null) return;
            cheatsColumn.removeAllViews();
            final List<?> list = actions.cheats();
            if (list == null || list.isEmpty()) {
                TextView empty = text("本游戏还没有金手指文件", 13f, SUB, false);
                empty.setPadding(dp(4), dp(16), dp(4), dp(4));
                cheatsColumn.addView(empty);
                TextView path = text("可在「金手指」页里先新建", 11f, SUB, false);
                path.setPadding(dp(4), dp(2), dp(4), dp(4));
                cheatsColumn.addView(path);
                return;
            }
            for (int i = 0; i < list.size(); i++) {
                final int index = i;
                final Object entry = list.get(i);
                String name = actions.cheatName(entry);
                boolean on = actions.cheatEnabled(entry);

                LinearLayout row = new LinearLayout(getContext());
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(12), dp(11), dp(10), dp(11));
                row.setBackground(bg(10, CARD, 0, 0));

                TextView label = text(name == null ? ("金手指 " + (i + 1)) : name, 13f,
                        TXT, false);
                label.setSingleLine(true);
                label.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(label, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                final TextView pill = text(on ? "开" : "关", 11.5f,
                        on ? GREEN : SUB, true);
                pill.setGravity(Gravity.CENTER);
                pill.setPadding(dp(12), dp(4), dp(12), dp(4));
                pill.setBackground(on ? bg(20, 0x2233BB55, 1, GREEN) : bg(20, CARD_HI, 0, 0));
                row.addView(pill);

                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        boolean nowOn = !actions.cheatEnabled(entry);
                        boolean ok = actions.setCheatEnabled(list, index, nowOn);
                        if (ok) {
                            pill.setText(nowOn ? "开" : "关");
                            pill.setTextColor(nowOn ? GREEN : SUB);
                            pill.setBackground(nowOn
                                    ? bg(20, 0x2233BB55, 1, GREEN) : bg(20, CARD_HI, 0, 0));
                            flash((nowOn ? "已开启 " : "已关闭 ")
                                    + (actions.cheatName(entry) == null ? "" : actions.cheatName(entry)));
                        } else {
                            flash("金手指切换失败");
                        }
                    }
                });

                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.bottomMargin = dp(6);
                cheatsColumn.addView(row, rlp);
            }
        } catch (Throwable t) {
            android.util.Log.e(TAG, "refreshCheats", t);
        }
    }

    /* ----------------------------- refresh ---------------------------- */

    private void refreshAll() {
        refreshStatus();
        refreshSaves();
        refreshCheats();
        refreshSpeedChips();
        refreshRewindChips();
        if (pauseChip != null) refreshPauseLabel(pauseChip);
        setTab(tab);
    }

    private void refreshStatus() {
        try {
            String name = actions.gameName();
            if (gameView != null) {
                gameView.setText(name == null ? "" : stripExtension(name));
            }
            StringBuilder sb = new StringBuilder(slotLabel(slot));
            try {
                if (Math.abs(selectedSpeed - 1f) > 0.01f) {
                    sb.append(" · ").append(formatSpeed(selectedSpeed));
                }
            } catch (Throwable ignored) {
            }
            try {
                if (actions.isPaused()) sb.append(" · 暂停");
            } catch (Throwable ignored) {
            }
            if (statusView != null) {
                statusView.setText(sb.toString());
                statusView.setTextColor(actions.isPaused() ? 0xFFB388FF : GREEN);
            }
        } catch (Throwable t) {
            android.util.Log.e(TAG, "refreshStatus", t);
        }
    }

    private String rewindLabel(int pos) {
        int[] t = actions.rewindTimes();
        if (t.length == 0) return pos + "档";
        int i = Math.max(0, Math.min(t.length - 1, t.length - 1 - (pos - 1)));
        return t[i] + "秒";
    }

    private void flash(String message) {
        android.util.Log.e(TAG, "panel: " + message);
        if (hintView == null) return;
        hintView.setText(message);
        handler.removeCallbacks(hintClear);
        handler.postDelayed(hintClear, 1800L);
    }

    private final Runnable hintClear = new Runnable() {
        @Override
        public void run() {
            if (hintView != null) hintView.setText("");
        }
    };

    /* ---------------------------- animation --------------------------- */

    private void animateIn() {
        try {
            root.setAlpha(0f);
            root.setTranslationY(dp(26));
            root.animate().alpha(1f).translationY(0f).setDuration(200L).start();
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void dismiss() {
        if (dismissing) return;
        dismissing = true;
        try {
            if (root != null) {
                root.animate().alpha(0f).translationY(dp(26)).setDuration(150L).start();
            }
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        ControlPanelPresentation.super.dismiss();
                    } catch (Throwable t) {
                        android.util.Log.e(TAG, "dismiss failed", t);
                    }
                }
            }, 150L);
        } catch (Throwable t) {
            try {
                super.dismiss();
            } catch (Throwable ignored) {
            }
        }
    }

    /* ------------------------------ helpers --------------------------- */

    private void section(LinearLayout parent, String title) {
        parent.addView(sectionLabel(title));
    }

    private TextView sectionLabel(String title) {
        TextView t = text(title, 11f, SUB, true);
        t.setPadding(dp(2), dp(6), dp(2), dp(4));
        return t;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(getContext());
        r.setOrientation(LinearLayout.HORIZONTAL);
        return r;
    }

    private LinearLayout.LayoutParams chipLp() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(90), dp(44));
        p.rightMargin = dp(9);
        return p;
    }

    private TextView chip(String label, boolean active) {
        TextView t = text(label, 13.5f, active ? TXT : SUB, true);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        styleChip(t, active);
        return t;
    }

    private void styleChip(TextView t, boolean active) {
        t.setTextColor(active ? TXT : SUB);
        t.setBackground(active ? bg(14, CARD_HI, 1, ACC) : bg(14, CARD, 0, 0));
    }

    private MiniCard bigCard(String title, String sub, int accent) {
        return new MiniCard(title, sub, accent);
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView t = new TextView(getContext());
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private GradientDrawable bg(int radiusDp, int fill, int strokeDp, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(radiusDp));
        g.setColor(fill);
        if (strokeDp > 0) g.setStroke(dp(strokeDp), strokeColor);
        return g;
    }

    private int dp(float value) {
        float d = getContext().getResources().getDisplayMetrics().density;
        return (int) (value * d + 0.5f);
    }

    private static String formatSpeed(float value) {
        if (Math.abs(value - Math.round(value)) < 0.01f) {
            return String.valueOf(Math.round(value)) + "×";
        }
        return String.format(Locale.US, "%.1f×", value);
    }

    private static String formatSeconds(int seconds) {
        if (seconds >= 60 && seconds % 60 == 0) return (seconds / 60) + "分";
        return seconds + "秒";
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /** A two-line tappable card used by the tools page. */
    private final class MiniCard extends LinearLayout {
        private final TextView title;

        MiniCard(String label, String sub, int accent) {
            super(ControlPanelPresentation.this.getContext());
            setOrientation(LinearLayout.VERTICAL);
            setGravity(Gravity.CENTER);
            setPadding(dp(8), dp(12), dp(8), dp(12));
            setBackground(bg(12, CARD, 1, 0x33FFFFFF));
            title = text(label, 14f, accent, true);
            title.setGravity(Gravity.CENTER);
            TextView s = text(sub, 10f, SUB, false);
            s.setGravity(Gravity.CENTER);
            subView = s;
            addView(title);
            addView(s);
        }

        private TextView subView;

        void setTitle(String value) {
            title.setText(value);
        }

        void setSub(String value) {
            if (subView != null) subView.setText(value);
        }
    }
}
