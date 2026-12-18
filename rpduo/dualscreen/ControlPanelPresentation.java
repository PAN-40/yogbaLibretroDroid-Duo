package com.poketools.gba.emulator.dualscreen;

import android.app.Presentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.content.res.ColorStateList;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/**
 * 下屏控制面板（Material Design 3 · baseline dark）。
 *
 * 结构：64dp 两行顶栏（标题 + 游戏名副标题 + 关闭）→ 336dp 内容区 → 80dp 导航栏。
 * 三页：工具（分段倍速按钮 / 快速存读档 / 游戏控制）、存档（写入行 + 读取行，各 5 槽/屏可横滑）、
 * 金手指（M3 列表 + Switch 开关）。
 *
 * 面板永不获取焦点，物理按键始终作用于上屏游戏；所有模拟器调用经 PanelActions 反射。
 * 尺寸/颜色/字阶见 悠GBA-DS_副屏UI_M3设计规范.md。
 */
public final class ControlPanelPresentation extends Presentation {

    private static final String TAG = "YoGbaDS";

    /* M3 baseline dark color roles (seed purple) */
    private static final int SURFACE = 0xFF141218;
    private static final int SURFACE_C = 0xFF211F26;
    private static final int SURFACE_HIGH = 0xFF2B2930;
    private static final int SURFACE_HIGHEST = 0xFF36343B;
    private static final int ON_SURFACE = 0xFFE6E0E9;
    private static final int ON_SURFACE_VAR = 0xFFCAC4D0;
    private static final int OUTLINE = 0xFF938F99;
    private static final int OUTLINE_VAR = 0xFF49454F;
    private static final int PRIMARY = 0xFFD0BCFF;
    private static final int ON_PRIMARY = 0xFF381E72;
    private static final int SECONDARY_C = 0xFF4A4458;
    private static final int ON_SECONDARY_C = 0xFFE8DEF8;
    private static final int TERTIARY = 0xFFEFB8C0;
    private static final int INVERSE_SURFACE = 0xFFE6E0E9;
    private static final int INVERSE_ON_SURFACE = 0xFF322F35;
    private static final int ERROR = 0xFFF2B8B5;

    private static final Typeface REGULAR = Typeface.create("sans-serif", Typeface.NORMAL);
    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private static final int TAB_TOOLS = 0;
    private static final int TAB_SAVES = 1;
    private static final int TAB_CHEATS = 2;

    private final PanelActions actions;
    private final SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private android.app.Activity activity;

    private FrameLayout root;
    private TextView subtitleView;
    private FrameLayout contentHost;
    private LinearLayout navBar;
    private NavItem[] navItems;
    private TextView snackbar;

    private View toolsPage;
    private View savesPage;
    private View cheatsPage;

    private Segmented speedSegmented;
    private float[] speedValues;
    private float selectedSpeed = 1f;
    private M3Button quickSaveBtn;
    private M3Button quickLoadBtn;
    private M3Button pauseBtn;
    private M3Button menuBtn;

    private LinearLayout saveRow;
    private LinearLayout loadRow;
    private int cardW;

    private ScrollView cheatsScroll;
    private LinearLayout cheatsColumn;

    private int tab = TAB_TOOLS;
    private int slot = 1;
    private boolean dismissing;
    private OnHideListener hideListener;

    private final HashMap<String, Bitmap> iconCache = new HashMap<String, Bitmap>();

    interface OnHideListener {
        void onHideRequested();
    }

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

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        try {
            if (ev != null && ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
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
                GradientDrawable wbg = new GradientDrawable();
                wbg.setColor(SURFACE);
                getWindow().setBackgroundDrawable(wbg);
                // 面板永不获取焦点：物理按键必须继续驱动上屏游戏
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
            Log.e(TAG, "panel onCreate failed", t);
            dismiss();
        }
    }

    /* ----------------------------- chrome ----------------------------- */

    private void buildUi() {
        Context ctx = getContext();
        root = new FrameLayout(ctx);
        root.setBackgroundColor(SURFACE);

        LinearLayout column = new LinearLayout(ctx);
        column.setOrientation(LinearLayout.VERTICAL);
        root.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        /* ---- M3 top app bar with subtitle：64dp ---- */
        FrameLayout appBar = new FrameLayout(ctx);
        column.addView(appBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));

        LinearLayout titles = new LinearLayout(ctx);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("悠GBA · 副屏", 22f, ON_SURFACE, false);
        title.setGravity(Gravity.CENTER_VERTICAL);
        titles.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)));
        subtitleView = text("", 14f, ON_SURFACE_VAR, false);
        subtitleView.setSingleLine(true);
        subtitleView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        subtitleView.setGravity(Gravity.CENTER_VERTICAL);
        titles.addView(subtitleView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(20)));
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.CENTER_VERTICAL);
        titles.setPadding(dp(16), 0, dp(64), 0);
        appBar.addView(titles, tlp);

        ImageView close = iconView(24, "close", ON_SURFACE_VAR);
        close.setPadding(dp(12), dp(12), dp(12), dp(12));
        close.setBackground(rippleOval(circleDrawable(0x00000000), ON_SURFACE_VAR));
        close.setScaleType(ImageView.ScaleType.FIT_CENTER);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (hideListener != null) hideListener.onHideRequested();
                else dismiss();
            }
        });
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                dp(48), dp(48), Gravity.END | Gravity.CENTER_VERTICAL);
        clp.rightMargin = dp(4);
        appBar.addView(close, clp);

        /* ---- content host：64..400dp ---- */
        contentHost = new FrameLayout(ctx);
        column.addView(contentHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        toolsPage = buildToolsPage();
        savesPage = buildSavesPage();
        cheatsPage = buildCheatsPage();
        contentHost.addView(toolsPage);
        contentHost.addView(savesPage);
        contentHost.addView(cheatsPage);

        /* ---- M3 navigation bar：80dp ---- */
        navBar = new LinearLayout(ctx);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setBackgroundColor(SURFACE_C);
        column.addView(navBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(80)));

        navItems = new NavItem[]{
                new NavItem("工具", "tune", "tune_fill"),
                new NavItem("存档", "grid_view", "grid_view_fill"),
                new NavItem("金手指", "star", "star_fill")
        };
        for (int i = 0; i < navItems.length; i++) {
            final int index = i;
            navBar.addView(navItems[i], new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            navItems[i].setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    setTab(index);
                }
            });
        }

        /* ---- M3 snackbar（操作反馈）---- */
        snackbar = text("", 14f, INVERSE_ON_SURFACE, false);
        snackbar.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable sbg = new GradientDrawable();
        sbg.setColor(INVERSE_SURFACE);
        sbg.setCornerRadius(dp(4));
        snackbar.setBackground(sbg);
        snackbar.setVisibility(View.GONE);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        slp.bottomMargin = dp(96);
        slp.leftMargin = dp(16);
        slp.rightMargin = dp(16);
        root.addView(snackbar, slp);
    }

    private void setTab(int which) {
        tab = which;
        toolsPage.setVisibility(which == TAB_TOOLS ? View.VISIBLE : View.GONE);
        savesPage.setVisibility(which == TAB_SAVES ? View.VISIBLE : View.GONE);
        cheatsPage.setVisibility(which == TAB_CHEATS ? View.VISIBLE : View.GONE);
        for (int i = 0; i < navItems.length; i++) {
            navItems[i].setActive(i == which);
        }
        if (which == TAB_SAVES) refreshSaves();
        if (which == TAB_CHEATS) refreshCheats();
    }

    /* ----------------------------- tools ------------------------------ */

    private View buildToolsPage() {
        Context ctx = getContext();
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), 0, dp(16), 0);

        col.addView(sectionHeader("快捷倍速", null), lpTopHeight(24, 20));

        float[] quick = actions.quickSpeeds();
        if (quick == null || quick.length == 0) quick = new float[]{0.5f, 1f, 2f, 3f, 8f, 16f};
        speedValues = quick;
        String[] labels = new String[quick.length];
        for (int i = 0; i < quick.length; i++) labels[i] = formatSpeed(quick[i]);
        speedSegmented = new Segmented(labels, new OnSegmentClick() {
            @Override
            public void onSegmentClick(int index) {
                if (index < 0 || index >= speedValues.length) return;
                final float speed = speedValues[index];
                boolean ok = actions.setSpeed(speed);
                if (ok) selectedSpeed = speed;
                flash(ok ? "倍速 " + formatSpeed(speed) : "倍速切换失败");
                refreshSpeedChips();
            }
        });
        col.addView(speedSegmented, lpTopHeight(8, 40));

        col.addView(sectionHeader("快速存读档", null), lpTopHeight(28, 20));
        LinearLayout row1 = new LinearLayout(ctx);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        col.addView(row1, lpTopHeight(8, 56));

        quickSaveBtn = new M3Button("快速存档", "save", false);
        quickLoadBtn = new M3Button("快速读档", "restore", false);
        LinearLayout.LayoutParams half1 = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        half1.rightMargin = dp(6);
        LinearLayout.LayoutParams half2 = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        half2.leftMargin = dp(6);
        row1.addView(quickSaveBtn, half1);
        row1.addView(quickLoadBtn, half2);

        quickSaveBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean ok = actions.saveState(0);
                if (ok) {
                    slot = 0;
                    persistSlot();
                    refreshSaves();
                }
                flash(ok ? "已写入快速存档" : "快速存档失败");
            }
        });
        quickLoadBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean ok = actions.loadState(0);
                if (ok) {
                    slot = 0;
                    persistSlot();
                    refreshSaves();
                }
                flash(ok ? "已读取快速存档" : "快速读档失败");
            }
        });

        col.addView(sectionHeader("游戏控制", null), lpTopHeight(28, 20));
        LinearLayout row2 = new LinearLayout(ctx);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        col.addView(row2, lpTopHeight(8, 56));

        pauseBtn = new M3Button("暂停", "pause", false);
        menuBtn = new M3Button("菜单", "menu", true);
        LinearLayout.LayoutParams half3 = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        half3.rightMargin = dp(6);
        LinearLayout.LayoutParams half4 = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        half4.leftMargin = dp(6);
        row2.addView(pauseBtn, half3);
        row2.addView(menuBtn, half4);

        pauseBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean ok = actions.togglePause();
                flash(ok ? (actions.isPaused() ? "已暂停" : "已继续") : "暂停切换失败");
                refreshPauseButton();
            }
        });
        menuBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean ok = actions.openMenu();
                flash(ok ? "已打开菜单" : "打开菜单失败");
            }
        });

        return col;
    }

    /** Called when the stock speed bar / hotkey changed the running speed. */
    void onExternalSpeed(final float speed) {
        try {
            if (Math.abs(selectedSpeed - speed) < 0.001f) return;
            selectedSpeed = speed;
            refreshSpeedChips();
        } catch (Throwable t) {
            Log.e(TAG, "onExternalSpeed", t);
        }
    }

    private void refreshSpeedChips() {
        try {
            if (speedSegmented == null || speedValues == null) return;
            int sel = -1;
            for (int i = 0; i < speedValues.length; i++) {
                if (Math.abs(speedValues[i] - selectedSpeed) < 0.001f) {
                    sel = i;
                    break;
                }
            }
            speedSegmented.setSelected(sel);
        } catch (Throwable t) {
            Log.e(TAG, "refreshSpeedChips", t);
        }
    }

    /** 从原生菜单切回来时，如果模拟器还停在暂停状态就恢复运行。 */
    void resumeIfPaused() {
        try {
            if (actions.isPaused()) {
                actions.togglePause();
                Log.e(TAG, "resumed after menu");
            }
            refreshAll();
        } catch (Throwable t) {
            Log.e(TAG, "resumeIfPaused", t);
        }
    }

    private void refreshPauseButton() {
        try {
            if (pauseBtn == null) return;
            boolean paused = actions.isPaused();
            pauseBtn.setLabel(paused ? "继续" : "暂停");
            pauseBtn.setIconName(paused ? "play" : "pause");
        } catch (Throwable ignored) {
        }
    }

    /* ----------------------------- saves ------------------------------ */

    private View buildSavesPage() {
        final Context ctx = getContext();
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);

        col.addView(sectionHeader("存档", "点按写入 · 长按删除"), lpTopHeight(24, 20));

        HorizontalScrollView h1 = pager();
        saveRow = new LinearLayout(ctx);
        saveRow.setOrientation(LinearLayout.HORIZONTAL);
        h1.addView(saveRow);
        col.addView(h1, lpTopHeight(8, 116));

        col.addView(sectionHeader("读档", "点按读取 · 长按删除"), lpTopHeight(12, 20));

        HorizontalScrollView h2 = pager();
        loadRow = new LinearLayout(ctx);
        loadRow.setOrientation(LinearLayout.HORIZONTAL);
        h2.addView(loadRow);
        col.addView(h2, lpTopHeight(8, 116));

        return col;
    }

    private HorizontalScrollView pager() {
        HorizontalScrollView sc = new HorizontalScrollView(getContext());
        sc.setHorizontalScrollBarEnabled(false);
        sc.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sc.setClipToPadding(false);
        sc.setPadding(dp(16), 0, dp(16), 0);
        return sc;
    }

    private void refreshSaves() {
        try {
            if (saveRow == null || loadRow == null) return;
            int widthDp = getContext().getResources().getDisplayMetrics().widthPixels;
            cardW = Math.max(dp(90),
                    (widthDp - dp(16) * 2 - dp(8) * 4) / 5);
            saveRow.removeAllViews();
            loadRow.removeAllViews();
            for (int i = 0; i <= 9; i++) {
                saveRow.addView(slotCard(i, true));
                loadRow.addView(slotCard(i, false));
            }
        } catch (Throwable t) {
            Log.e(TAG, "refreshSaves", t);
        }
    }

    private View slotCard(final int id, final boolean save) {
        final Context ctx = getContext();
        Bitmap bmp = actions.thumbnail(id);
        boolean has = bmp != null;
        long time = has ? actions.slotTime(id) : 0L;
        boolean selected = id == slot;

        FrameLayout card = new FrameLayout(ctx);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(cardW, dp(116));
        clp.rightMargin = dp(8);
        card.setLayoutParams(clp);

        GradientDrawable bgd = new GradientDrawable();
        bgd.setCornerRadius(dp(12));
        if (has) {
            bgd.setColor(SURFACE_HIGH);
        } else {
            bgd.setColor(0x00000000);
        }
        if (selected) {
            bgd.setStroke(dp(2), PRIMARY);
        } else if (!has) {
            bgd.setStroke(dp(1), OUTLINE_VAR);
        }
        card.setBackground(rippleRect(12, bgd, ON_SURFACE));
        card.setClipToOutline(true);
        card.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(12));
            }
        });

        if (has) {
            ImageView img = new ImageView(ctx);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            img.setImageBitmap(bmp);
            card.addView(img, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(72)));
        }

        LinearLayout footer = new LinearLayout(ctx);
        footer.setOrientation(LinearLayout.VERTICAL);
        footer.setPadding(dp(12), dp(4), dp(8), 0);
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = dp(72);
        card.addView(footer, flp);

        TextView label = text(slotLabel(id), 14f,
                has ? ON_SURFACE : ON_SURFACE_VAR, true);
        label.setGravity(Gravity.CENTER_VERTICAL);
        footer.addView(label, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(20)));
        TextView when = text(has ? formatTime(time) : "空", 12f,
                has ? ON_SURFACE_VAR : OUTLINE, false);
        when.setGravity(Gravity.CENTER_VERTICAL);
        footer.addView(when, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(16)));

        if (selected) {
            FrameLayout badge = new FrameLayout(ctx);
            GradientDrawable bbg = new GradientDrawable();
            bbg.setShape(GradientDrawable.OVAL);
            bbg.setColor(PRIMARY);
            badge.setBackground(bbg);
            ImageView chk = iconView(14, "check", ON_PRIMARY);
            FrameLayout.LayoutParams ck = new FrameLayout.LayoutParams(
                    dp(14), dp(14), Gravity.CENTER);
            chk.setScaleType(ImageView.ScaleType.FIT_CENTER);
            badge.addView(chk, ck);
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                    dp(20), dp(20), Gravity.END | Gravity.TOP);
            blp.rightMargin = dp(8);
            blp.topMargin = dp(8);
            card.addView(badge, blp);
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

    /** 长按存档卡：M3 基本对话框二次确认后删除该槽位文件。 */
    private void confirmDelete(final int id) {
        try {
            final Context ctx = getContext();
            final FrameLayout overlay = new FrameLayout(ctx);
            overlay.setBackgroundColor(0x99000000); // M3 scrim 32%
            overlay.setClickable(true);

            LinearLayout box = new LinearLayout(ctx);
            box.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable dbg = new GradientDrawable();
            dbg.setColor(SURFACE_HIGH);
            dbg.setCornerRadius(dp(28));
            box.setBackground(dbg);
            box.setPadding(dp(24), dp(24), dp(24), dp(20));

            TextView title = text("删除「" + slotLabel(id) + "」的存档？", 22f, ON_SURFACE, false);
            box.addView(title);

            TextView sub = text("该槽位的即时存档文件会被删除，无法恢复", 14f, ON_SURFACE_VAR, false);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = dp(14);
            box.addView(sub, slp);

            LinearLayout btns = new LinearLayout(ctx);
            btns.setOrientation(LinearLayout.HORIZONTAL);
            btns.setGravity(Gravity.END);
            LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp2.topMargin = dp(20);
            box.addView(btns, blp2);

            TextView cancel = textButton("取消", PRIMARY);
            TextView ok = textButton("删除", ERROR);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
            btns.addView(cancel, bp);
            LinearLayout.LayoutParams bp2 = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
            bp2.leftMargin = dp(8);
            btns.addView(ok, bp2);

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
            Log.e(TAG, "confirmDelete", t);
        }
    }

    private TextView textButton(String label, int color) {
        TextView t = text(label, 14f, color, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12), 0, dp(12), 0);
        t.setBackground(rippleOval(circleDrawable(0x00000000), color));
        return t;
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
        cheatsScroll = scroll;
        cheatsColumn = new LinearLayout(getContext());
        cheatsColumn.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(cheatsColumn, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private void refreshCheats() {
        try {
            if (cheatsColumn == null) return;
            final Context ctx = getContext();
            cheatsColumn.removeAllViews();
            final List<?> list = actions.cheats();
            cheatsColumn.addView(sectionHeader("金手指", "点按开关 · 修改即生效"), lpTopHeight(24, 20));
            if (list == null || list.isEmpty()) {
                LinearLayout empty = new LinearLayout(ctx);
                empty.setOrientation(LinearLayout.VERTICAL);
                empty.setGravity(Gravity.CENTER_HORIZONTAL);
                ImageView ic = iconView(48, "star", ON_SURFACE_VAR);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                        dp(48), dp(48));
                ilp.topMargin = dp(122);
                empty.addView(ic, ilp);
                TextView t1 = text("本游戏还没有金手指文件", 16f, ON_SURFACE, false);
                t1.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(24));
                l1.topMargin = dp(9);
                empty.addView(t1, l1);
                TextView t2 = text("在悠GBA 原生「作弊」页创建后会自动同步到这里",
                        14f, ON_SURFACE_VAR, false);
                t2.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(20));
                l2.topMargin = dp(9);
                empty.addView(t2, l2);
                cheatsColumn.addView(empty);
                return;
            }
            LinearLayout rows = new LinearLayout(ctx);
            rows.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams rowsLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowsLp.topMargin = dp(8);
            cheatsColumn.addView(rows, rowsLp);

            for (int i = 0; i < list.size(); i++) {
                final int index = i;
                final Object entry = list.get(i);
                String name = actions.cheatName(entry);
                String type = actions.cheatType(entry);
                boolean on = actions.cheatEnabled(entry);

                final FrameLayout row = new FrameLayout(ctx);
                row.setBackground(rippleRect(0, rectDrawable(0x00000000), ON_SURFACE));
                row.setClickable(true);

                LinearLayout texts = new LinearLayout(ctx);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.setPadding(dp(16), dp(14), 0, 0);
                TextView label = text(name == null ? ("金手指 " + (i + 1)) : name,
                        16f, ON_SURFACE, false);
                label.setSingleLine(true);
                label.setEllipsize(TextUtils.TruncateAt.END);
                label.setGravity(Gravity.CENTER_VERTICAL);
                texts.addView(label, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(24)));
                TextView desc = text(type == null ? "" : type, 14f, ON_SURFACE_VAR, false);
                desc.setGravity(Gravity.CENTER_VERTICAL);
                texts.addView(desc, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(20)));
                FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
                row.addView(texts, tl);

                final MSwitch sw = new MSwitch(ctx);
                sw.setOn(on);
                FrameLayout.LayoutParams swlp = new FrameLayout.LayoutParams(
                        dp(52), dp(32), Gravity.END | Gravity.CENTER_VERTICAL);
                swlp.rightMargin = dp(16);
                row.addView(sw, swlp);

                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        boolean nowOn = !actions.cheatEnabled(entry);
                        boolean ok = actions.setCheatEnabled(list, index, nowOn);
                        if (ok) {
                            sw.setOn(nowOn);
                            String n = actions.cheatName(entry);
                            flash((nowOn ? "已开启 " : "已关闭 ") + (n == null ? "" : n));
                        } else {
                            flash("金手指切换失败");
                        }
                    }
                });

                rows.addView(row, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(72)));
                if (i < list.size() - 1) {
                    View div = new View(ctx);
                    div.setBackgroundColor(OUTLINE_VAR);
                    LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
                    dlp.leftMargin = dp(16);
                    dlp.rightMargin = dp(16);
                    rows.addView(div, dlp);
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "refreshCheats", t);
        }
    }

    /* ----------------------------- refresh ---------------------------- */

    private void refreshAll() {
        refreshStatus();
        refreshSaves();
        refreshCheats();
        refreshSpeedChips();
        refreshPauseButton();
        setTab(tab);
    }

    private void refreshStatus() {
        try {
            String name = actions.gameName();
            if (subtitleView != null) {
                subtitleView.setText(name == null ? "" : stripExtension(name));
            }
        } catch (Throwable t) {
            Log.e(TAG, "refreshStatus", t);
        }
    }

    private void flash(String message) {
        Log.e(TAG, "panel: " + message);
        if (snackbar == null) return;
        snackbar.setText(message);
        snackbar.setVisibility(View.VISIBLE);
        snackbar.setAlpha(0f);
        snackbar.animate().alpha(1f).setDuration(120L).start();
        handler.removeCallbacks(snackHide);
        handler.postDelayed(snackHide, 2400L);
    }

    private final Runnable snackHide = new Runnable() {
        @Override
        public void run() {
            if (snackbar == null) return;
            snackbar.animate().alpha(0f).setDuration(160L).withEndAction(new Runnable() {
                @Override
                public void run() {
                    if (snackbar != null) snackbar.setVisibility(View.GONE);
                }
            }).start();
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
                        Log.e(TAG, "dismiss failed", t);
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

    /* ---------------------------- widgets ----------------------------- */

    private LinearLayout sectionHeader(String title, String hint) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), 0, dp(16), 0);
        TextView t = text(title, 14f, ON_SURFACE, true);
        t.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(t, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        if (hint != null) {
            TextView h = text(hint, 12f, ON_SURFACE_VAR, false);
            h.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(h);
        }
        return row;
    }

    /** M3 Segmented Button：40dp 高、1dp outline 全圆角外框、选中段 secondaryContainer + ✓。 */
    private interface OnSegmentClick {
        void onSegmentClick(int index);
    }

    private final class Segmented extends FrameLayout {
        private final String[] labels;
        private final OnSegmentClick listener;
        private final LinearLayout items;
        private int selected = -1;

        Segmented(String[] labels, OnSegmentClick listener) {
            super(ControlPanelPresentation.this.getContext());
            this.labels = labels;
            this.listener = listener;
            this.items = new LinearLayout(getContext());
            this.items.setOrientation(LinearLayout.HORIZONTAL);
            GradientDrawable outline = new GradientDrawable();
            outline.setCornerRadius(dp(20));
            outline.setColor(0x00000000);
            outline.setStroke(Math.max(1, dp(1)), OUTLINE);
            setBackground(outline);
            addView(items, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            rebuild();
        }

        void setSelected(int index) {
            if (index == selected) return;
            selected = index;
            rebuild();
        }

        private void rebuild() {
            items.removeAllViews();
            for (int i = 0; i < labels.length; i++) {
                final int index = i;
                final boolean sel = i == selected;
                FrameLayout cell = new FrameLayout(getContext());
                cell.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (listener != null) listener.onSegmentClick(index);
                    }
                });

                LinearLayout content = new LinearLayout(getContext());
                content.setOrientation(LinearLayout.HORIZONTAL);
                content.setGravity(Gravity.CENTER);
                if (sel) {
                    ImageView chk = iconView(18, "check", ON_SECONDARY_C);
                    content.addView(chk, new LinearLayout.LayoutParams(dp(18), dp(18)));
                    TextView tv = text(labels[i], 14f, ON_SECONDARY_C, true);
                    tv.setGravity(Gravity.CENTER_VERTICAL);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.leftMargin = dp(8);
                    content.addView(tv, lp);
                } else {
                    TextView tv = text(labels[i], 14f, ON_SURFACE, true);
                    tv.setGravity(Gravity.CENTER);
                    content.addView(tv);
                }
                cell.addView(content, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER));

                if (sel) {
                    GradientDrawable sbg = new GradientDrawable();
                    sbg.setColor(SECONDARY_C);
                    if (i == 0) sbg.setCornerRadii(new float[]{
                            dp(20), dp(20), 0, 0, 0, 0, dp(20), dp(20)});
                    else if (i == labels.length - 1) sbg.setCornerRadii(new float[]{
                            0, 0, dp(20), dp(20), dp(20), dp(20), 0, 0});
                    cell.setBackground(sbg);
                }
                if (i > 0 && selected != i && selected != i - 1) {
                    View div = new View(getContext());
                    div.setBackgroundColor(OUTLINE);
                    FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(
                            dp(1), dp(38), Gravity.START | Gravity.CENTER_VERTICAL);
                    cell.addView(div, dlp);
                }
                items.addView(cell, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            }
        }
    }

    /** M3 按钮：56dp 高、full 圆角；tonal（secondaryContainer）或 outlined（1dp outline）。 */
    private final class M3Button extends LinearLayout {
        private final boolean outlined;
        private final int contentColor;
        private final ImageView iconView;
        private final TextView labelView;

        M3Button(String label, String iconName, boolean outlined) {
            super(ControlPanelPresentation.this.getContext());
            this.outlined = outlined;
            this.contentColor = outlined ? PRIMARY : ON_SECONDARY_C;
            setOrientation(LinearLayout.HORIZONTAL);
            setGravity(Gravity.CENTER);
            setClickable(true);
            GradientDrawable shape = new GradientDrawable();
            shape.setCornerRadius(dp(28));
            if (outlined) {
                shape.setColor(0x00000000);
                shape.setStroke(Math.max(1, dp(1)), OUTLINE);
            } else {
                shape.setColor(SECONDARY_C);
            }
            setBackground(rippleRect(28, shape, contentColor));
            iconView = iconView(18, iconName, contentColor);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(18), dp(18));
            ilp.rightMargin = dp(8);
            addView(iconView, ilp);
            labelView = text(label, 14f, contentColor, true);
            labelView.setGravity(Gravity.CENTER_VERTICAL);
            addView(labelView, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        void setLabel(String value) {
            labelView.setText(value);
        }

        void setIconName(String name) {
            iconView.setImageBitmap(iconBitmap(name));
        }
    }

    /** M3 Navigation Bar 项：指示器 64×32（top 14）+ 24 图标 + 12sp 标签（中心 y=58）。 */
    private final class NavItem extends LinearLayout {
        private final FrameLayout indicator;
        private final ImageView icon;
        private final TextView label;
        private final String outlineIcon;
        private final String fillIcon;

        NavItem(String textLabel, String outlineIcon, String fillIcon) {
            super(ControlPanelPresentation.this.getContext());
            this.outlineIcon = outlineIcon;
            this.fillIcon = fillIcon;
            setOrientation(LinearLayout.VERTICAL);
            setGravity(Gravity.CENTER_HORIZONTAL);
            setClickable(true);
            setPadding(0, dp(14), 0, 0);

            indicator = new FrameLayout(getContext());
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(64), dp(32));
            indicator.setLayoutParams(ilp);
            icon = new ImageView(getContext());
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            indicator.addView(icon, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
            addView(indicator);

            label = text(textLabel, 12f, ON_SURFACE_VAR, true);
            label.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(16));
            llp.topMargin = dp(4);
            addView(label, llp);
        }

        void setActive(boolean active) {
            if (active) {
                GradientDrawable g = new GradientDrawable();
                g.setCornerRadius(dp(16));
                g.setColor(SECONDARY_C);
                indicator.setBackground(g);
                icon.setImageBitmap(iconBitmap(fillIcon));
                icon.setColorFilter(new PorterDuffColorFilter(ON_SECONDARY_C,
                        PorterDuff.Mode.SRC_IN));
                label.setTextColor(ON_SURFACE);
            } else {
                indicator.setBackgroundColor(0x00000000);
                icon.setImageBitmap(iconBitmap(outlineIcon));
                icon.setColorFilter(new PorterDuffColorFilter(ON_SURFACE_VAR,
                        PorterDuff.Mode.SRC_IN));
                label.setTextColor(ON_SURFACE_VAR);
            }
        }
    }

    /** M3 Switch：轨道 52×32，开 = primary + 24dp 拇指带 ✓；关 = surfaceHighest + 16dp 拇指。 */
    private final class MSwitch extends View {
        private boolean on;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private Bitmap checkBmp;

        MSwitch(Context c) {
            super(c);
            checkBmp = iconBitmap("check");
            iconPaint.setColorFilter(new PorterDuffColorFilter(0xFFEADFFF, PorterDuff.Mode.SRC_IN));
        }

        void setOn(boolean value) {
            on = value;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float r = h / 2f;
            if (on) {
                paint.setColor(PRIMARY);
                canvas.drawRoundRect(new RectF(0, 0, w, h), r, r, paint);
                float cx = w - h / 2f, cy = h / 2f, hr = h * 0.375f;
                paint.setColor(ON_PRIMARY);
                canvas.drawCircle(cx, cy, hr, paint);
                float iw = dp(14), ih = dp(14);
                canvas.drawBitmap(checkBmp, null,
                        new RectF(cx - iw / 2, cy - ih / 2, cx + iw / 2, cy + ih / 2), iconPaint);
            } else {
                paint.setColor(SURFACE_HIGHEST);
                canvas.drawRoundRect(new RectF(0, 0, w, h), r, r, paint);
                paint.setColor(OUTLINE);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(2));
                canvas.drawRoundRect(new RectF(dp(1), dp(1), w - dp(1), h - dp(1)),
                        r - dp(1), r - dp(1), paint);
                paint.setStyle(Paint.Style.FILL);
                float cx = h / 2f, cy = h / 2f, hr = h * 0.25f;
                paint.setColor(OUTLINE);
                canvas.drawCircle(cx, cy, hr, paint);
            }
        }
    }

    /* ------------------------------ helpers --------------------------- */

    private LinearLayout.LayoutParams lpTopHeight(int topDp, int heightDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp));
        p.topMargin = dp(topDp);
        return p;
    }

    private ImageView iconView(int sizeDp, String name, int color) {
        ImageView iv = new ImageView(getContext());
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setImageBitmap(iconBitmap(name));
        iv.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
        return iv;
    }

    private Bitmap iconBitmap(String name) {
        Bitmap b = iconCache.get(name);
        if (b != null) return b;
        try {
            InputStream in = getContext().getAssets().open("icons/" + name + ".png");
            b = BitmapFactory.decodeStream(in);
            in.close();
        } catch (Throwable t) {
            Log.e(TAG, "missing icon " + name, t);
            b = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
        }
        iconCache.put(name, b);
        return b;
    }

    private GradientDrawable circleDrawable(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    private GradientDrawable rectDrawable(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        return g;
    }

    private static int stateLayer(int color) {
        return (color & 0x00FFFFFF) | 0x1F000000;
    }

    /** content 形状 + 同形状不透明 mask 的 ripple。 */
    private Drawable rippleRect(float radiusDp, Drawable content, int rippleColor) {
        GradientDrawable mask = new GradientDrawable();
        mask.setCornerRadius(dp(radiusDp));
        mask.setColor(0xFFFFFFFF);
        return new RippleDrawable(ColorStateList.valueOf(stateLayer(rippleColor)), content, mask);
    }

    private Drawable rippleOval(Drawable content, int rippleColor) {
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.OVAL);
        mask.setColor(0xFFFFFFFF);
        return new RippleDrawable(ColorStateList.valueOf(stateLayer(rippleColor)), content, mask);
    }

    private TextView text(String value, float sizeSp, int color, boolean medium) {
        TextView t = new TextView(getContext());
        t.setText(value);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        t.setTextColor(color);
        t.setTypeface(medium ? MEDIUM : REGULAR);
        t.setIncludeFontPadding(false);
        return t;
    }

    private int dp(float value) {
        float d = getContext().getResources().getDisplayMetrics().density;
        return (int) (value * d + 0.5f);
    }

    private static String formatSpeed(float value) {
        if (Math.abs(value - Math.round(value)) < 0.01f) {
            return Math.round(value) + "×";
        }
        return String.format(Locale.US, "%.1f×", value);
    }

    private static String stripExtension(String name) {
        String[] exts = {".gba", ".gbc", ".gb", ".sgb", ".zip"};
        for (String ext : exts) {
            int cut = name.length() - ext.length();
            if (cut > 0 && name.regionMatches(true, cut, ext, 0, ext.length())) {
                return name.substring(0, cut);
            }
        }
        return name;
    }
}
