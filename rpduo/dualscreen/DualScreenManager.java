package com.poketools.gba.emulator.dualscreen;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;

import java.lang.ref.WeakReference;

/**
 * Entry point injected into MyApplication.onCreate().
 *
 * Registers activity lifecycle callbacks and puts a control panel
 * (a Presentation) on the second display of a dual-screen handheld such as
 * the Retroid Pocket Duo, while the game keeps rendering on the first one.
 *
 * Everything here is defensive: any failure must never break the emulator.
 */
public final class DualScreenManager implements Application.ActivityLifecycleCallbacks {

    private static final String TAG = "YoGbaDS";
    static final String PREFS = "yogba_dualscreen_prefs";
    static final String KEY_ENABLED = "panel_enabled";
    static final String KEY_SLOT = "slot";

    private static DualScreenManager sInstance;

    private final Application app;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WeakReference<Activity> emulator = new WeakReference<Activity>(null);
    private ControlPanelPresentation panel;
    private DisplayManager displayManager;
    private DisplayManager.DisplayListener displayListener;
    private boolean userHidden;
    private int attachGeneration;
    private long lastResumeRelocate;
    private long lastFocusAssert;
    private Intent pendingIntent;
    private Bundle pendingOpts;
    private String pendingName;
    private Activity pendingFrom;

    private DualScreenManager(Application app) {
        this.app = app;
    }

    public static void install(Application app) {
        try {
            if (sInstance != null || app == null) return;
            sInstance = new DualScreenManager(app);
            app.registerActivityLifecycleCallbacks(sInstance);
            sInstance.startWatching();
            Log.e(TAG, "dual screen manager installed");
        } catch (Throwable t) {
            Log.e(TAG, "install failed", t);
        }
    }

    /* ------------------------------------------------------------------ */

    private void startWatching() {
        try {
            displayManager = (DisplayManager) app.getSystemService(Context.DISPLAY_SERVICE);
            if (displayManager == null) return;
            displayListener = new DisplayManager.DisplayListener() {
                @Override
                public void onDisplayAdded(int displayId) {
                    scheduleRecheck();
                }

                @Override
                public void onDisplayRemoved(int displayId) {
                    scheduleRecheck();
                }

                @Override
                public void onDisplayChanged(int displayId) {
                    // brightness / state changes are frequent: only re-check when ours went away
                    if (panel != null && panel.getDisplay() != null
                            && displayId == panel.getDisplay().getDisplayId()) scheduleRecheck();
                }
            };
            displayManager.registerDisplayListener(displayListener, handler);
        } catch (Throwable t) {
            Log.e(TAG, "startWatching failed", t);
        }
    }

    private void scheduleRecheck() {
        handler.removeCallbacks(recheck);
        handler.postDelayed(recheck, 700);
    }

    private final Runnable recheck = new Runnable() {
        @Override
        public void run() {
            Activity a = emulator.get();
            if (a != null && !a.isFinishing()) {
                ensurePanel(a);
            }
        }
    };

    /* ---------------------------- lifecycle ---------------------------- */

    @Override
    public void onActivityResumed(Activity activity) {
        if (isOurActivity(activity)) relocateOnResume(activity);
        if (!isEmulatorActivity(activity)) return;
        emulator = new WeakReference<Activity>(activity);
        if (userHidden) return;
        final int gen = ++attachGeneration;
        // the window is not fully laid out in onResume: give it a moment
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                Activity a = emulator.get();
                if (gen == attachGeneration && a != null && !a.isFinishing()) ensurePanel(a);
            }
        }, 350L);
    }

    @Override
    public void onActivityPaused(Activity activity) {
        if (!isEmulatorActivity(activity)) return;
        // Leaving the game (HOME / recents / another app): drop the panel at once so the
        // second screen never lags behind the first one.
        try {
            dismissPanel();
            Log.e(TAG, "panel dismissed on pause");
        } catch (Throwable t) {
            Log.e(TAG, "onActivityPaused", t);
        }
    }
    @Override
    public void onActivityStopped(Activity activity) {
        if (!isEmulatorActivity(activity)) return;
        dismissPanel();
    }

    @Override
    public void onActivityDestroyed(Activity activity) {
        Activity current = emulator.get();
        if (current == activity) {
            emulator = new WeakReference<Activity>(null);
            dismissPanel();
        }
        if (pendingIntent != null && pendingFrom == activity) {
            // let the dying instance finish its cleanup (pause/unload) first
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    startPendingRelocate("after-destroy");
                }
            }, 120L);
        }
    }

    private void startPendingRelocate(String why) {
        Intent i = pendingIntent;
        Bundle opts = pendingOpts;
        if (i == null) return;
        pendingIntent = null;
        pendingOpts = null;
        pendingFrom = null;
        try {
            Activity cur = emulator.get();
            if (cur != null && !cur.isFinishing() && cur.getDisplay() != null
                    && cur.getDisplay().getDisplayId() == Display.DEFAULT_DISPLAY) {
                Log.e(TAG, "relocate cancelled: already on display 0");
                return;
            }
            boolean sent = false;
            if (Build.VERSION.SDK_INT >= 34) {
                // Background activity starts are blocked for plain startActivity() once the
                // old instance is gone. A PendingIntent created with the creator opt-in is
                // allowed to start the activity from the background (Android 14+).
                try {
                    android.app.ActivityOptions creator = android.app.ActivityOptions.makeBasic();
                    creator.setPendingIntentCreatorBackgroundActivityStartMode(
                            android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS);
                    android.app.PendingIntent pi = android.app.PendingIntent.getActivity(
                            app, 0, i,
                            Intent.FLAG_ACTIVITY_NEW_TASK
                                    | android.app.PendingIntent.FLAG_IMMUTABLE,
                            creator.toBundle());
                    android.app.ActivityOptions send = android.app.ActivityOptions.makeBasic();
                    send.setLaunchDisplayId(Display.DEFAULT_DISPLAY);
                    send.setPendingIntentBackgroundActivityStartMode(
                            android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
                    pi.send(app, 0, null, null, null, null, send.toBundle());
                    sent = true;
                } catch (Throwable t) {
                    Log.e(TAG, "pending-intent relocate failed, trying startActivity", t);
                }
            }
            if (!sent) {
                if (Build.VERSION.SDK_INT >= 26) {
                    app.startActivity(i, opts);
                } else {
                    app.startActivity(i);
                }
            }
            Log.e(TAG, "delayed relocate (" + why + ") " + pendingName);
        } catch (Throwable t) {
            Log.e(TAG, "startPendingRelocate failed", t);
        }
    }

    @Override
    public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
        // "上屏固定显示游戏本体": if the app was launched from the bottom-screen
        // launcher the whole task lands on display 2, which would put the game on
        // the small screen and fight with our panel. Bounce it back to display 0.
        if (isOurActivity(activity)) maybeRelocate(activity);
    }

    @Override
    public void onActivityStarted(Activity activity) {
        if (!isEmulatorActivity(activity)) return;
        emulator = new WeakReference<Activity>(activity);
    }

    @Override
    public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
    }

    private static boolean isEmulatorActivity(Activity a) {
        if (a == null) return false;
        String n = a.getClass().getName();
        return n.equals("com.poketools.gba.emulator.activity.EmulatorActivity")
                || n.endsWith(".activity.EmulatorActivity");
    }

    /** Any of the emulator's own screens: these must always live on the main display. */
    private static boolean isOurActivity(Activity a) {
        if (a == null) return false;
        String n = a.getClass().getName();
        return n.startsWith("com.poketools.gba.emulator.")
                && !n.startsWith("com.poketools.gba.emulator.dualscreen.");
    }

    /* --------------------------- display 0 lock -------------------------- */

    /**
     * A task that was sent to the background and then brought forward again from the
     * bottom-screen launcher gets reparented to display 2 as a whole (the system does
     * not re-create the activities, so onActivityCreated / maybeRelocate never runs).
     * Pull such a task back to display 0 when it resumes on the second screen.
     */
    private void relocateOnResume(Activity a) {
        try {
            if (a.isFinishing()) return;
            Display own = a.getDisplay();
            int displayId = own != null ? own.getDisplayId() : Display.DEFAULT_DISPLAY;
            if (displayId == Display.DEFAULT_DISPLAY) return;
            if (Build.VERSION.SDK_INT < 26) return;
            long now = SystemClock.uptimeMillis();
            if (now - lastResumeRelocate < 800L) return;
            lastResumeRelocate = now;
            // Ask the system to bring the *existing* task to the main display, the
            // same way the launcher brings it forward on the second display: launch
            // the launcher entry with NEW_TASK | RESET_TASK_IF_NEEDED so the task is
            // reused (no second emulator instance is created) instead of rebuilt.
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_LAUNCHER);
            i.setClassName(a, "com.poketools.gba.emulator.activity.WelcomeActivity");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            final Bundle opts = ActivityOptions.makeBasic()
                    .setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle();
            Log.e(TAG, "relocate-on-resume " + a.getClass().getSimpleName()
                    + " from display " + displayId + " (launcher intent, display 0)");
            a.startActivity(i, opts);
        } catch (Throwable t) {
            Log.e(TAG, "relocateOnResume failed", t);
        }
    }


    /**
     * Opening another app on the lower screen makes the system's "top focused display"
     * switch to display 2: physical key events then go to the lower screen's window
     * instead of the game. Tapping the panel does not fix that by itself, so ask the
     * system to bring our task (already living on display 0) back to focus.
     */
    public static void assertMainDisplayFocus() {
        try {
            final DualScreenManager self = sInstance;
            if (self == null) return;
            Activity a = self.emulator.get();
            if (a == null || a.isFinishing()) return;
            Display own = a.getDisplay();
            if (own != null && own.getDisplayId() != Display.DEFAULT_DISPLAY) return;
            if (Build.VERSION.SDK_INT < 26) return;
            long now = SystemClock.uptimeMillis();
            if (now - self.lastFocusAssert < 350L) return;
            self.lastFocusAssert = now;
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_LAUNCHER);
            i.setClassName(a, "com.poketools.gba.emulator.activity.WelcomeActivity");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            Bundle opts = ActivityOptions.makeBasic()
                    .setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle();
            a.startActivity(i, opts);
            Log.e(TAG, "focus back to main display");
        } catch (Throwable t) {
            Log.e(TAG, "assertMainDisplayFocus failed", t);
        }
    }

    private static final String EXTRA_RELOCATED = "yogba_ds_relocated_to_main";

    private void maybeRelocate(Activity a) {
        try {
            // Activity.getDisplay() can be stale after the task was reparented to the
            // second screen, so read the id from the window manager instead.
            int displayId = Display.DEFAULT_DISPLAY;
            try {
                displayId = a.getWindowManager().getDefaultDisplay().getDisplayId();
            } catch (Throwable ignored) {
            }
            Display d = a.getDisplay();
            if (displayId == Display.DEFAULT_DISPLAY) return;
            if (d == null) d = a.getWindowManager().getDefaultDisplay();
            if (a.getIntent() != null && a.getIntent().getBooleanExtra(EXTRA_RELOCATED, false)) {
                Log.e(TAG, "already relocated once, staying on display " + d.getDisplayId());
                return;
            }
            if (Build.VERSION.SDK_INT < 26) return;
            Intent i = new Intent(a.getIntent());
            i.setClassName(a, a.getClass().getName());
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            i.putExtra(EXTRA_RELOCATED, true);
            Bundle opts = ActivityOptions.makeBasic()
                    .setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle();
            a.startActivity(i, opts);
            Log.e(TAG, "relocated " + a.getClass().getSimpleName()
                    + " from display " + displayId + " to display 0");
            a.finish();
        } catch (Throwable t) {
            Log.e(TAG, "maybeRelocate failed", t);
        }
    }

    /** Hooked from EmulatorActivity.updateSpeedIcon: the stock speed bar (hotkey or tap)
     *  changed the running speed, so mirror it on the panel. */
    public static void onSpeedChanged(final float speed) {
        try {
            final DualScreenManager self = sInstance;
            if (self == null) return;
            self.handler.post(new Runnable() {
                @Override
                public void run() {
                    ControlPanelPresentation p = self.panel;
                    if (p != null) p.onExternalSpeed(speed);
                }
            });
        } catch (Throwable t) {
            Log.e(TAG, "onSpeedChanged", t);
        }
    }

    /* --------------------------- stock menu row --------------------------- */

    private static final int MENU_ACTION_ID = 20;
    private static final int MENU_TEXT_RES = 0x7f0f0262;
    private static final String MENU_LABEL = "\u663e\u793a/\u9690\u85cf\u4e0b\u5c4f";
    private static final String MENU_CLOSE_LABEL = "\u5173\u95ed";

    /**
     * \u628a\u300c\u663e\u793a/\u9690\u85cf\u4e0b\u5c4f\u300d\u8fd9\u4e00\u884c\u585e\u8fdb\u539f\u751f\u83dc\u5355\uff0c\u63d2\u5728\u6700\u540e\u4e00\u884c\uff08\u5173\u95ed\uff09\u4e4b\u524d\u3002
     * \u7531 {@code EmulatorMenuDialog$MenuItems.getMenus()} \u7684 smali \u94a9\u5b50\u8c03\u7528\uff1b\u5165\u53c2/\u8fd4\u56de\u90fd\u5f53 Object \u5904\u7406\uff0c
     * \u907f\u514d\u7f16\u8bd1\u671f\u4f9d\u8d56 APK \u81ea\u5e26\u7684 com.poketools.gba.emulator.bean \u5305\u3002
     */
    public static Object augmentMenus(Object original) {
        try {
            if (original == null || !original.getClass().isArray()) {
                Log.e(TAG, "augmentMenus: not an array " + original);
                return original;
            }
            int len = java.lang.reflect.Array.getLength(original);
            Class<?> itemType = original.getClass().getComponentType();
            for (int i = 0; i < len; i++) {
                if (isOurMenuItem(java.lang.reflect.Array.get(original, i))) return original;
            }
            Object out = java.lang.reflect.Array.newInstance(itemType, len + 1);
            // 放第一行；动作 id 借用「关闭」那一行，点它等同关闭菜单
            int insertAt = 0;
            int closeIdx = -1;
            for (int i = 0; i < len; i++) {
                if (MENU_CLOSE_LABEL.equals(itemLabel(java.lang.reflect.Array.get(original, i)))) {
                    closeIdx = i;
                    break;
                }
            }
            if (closeIdx < 0) closeIdx = len > 0 ? len - 1 : 0;
            for (int i = 0; i < insertAt; i++) {
                java.lang.reflect.Array.set(out, i, java.lang.reflect.Array.get(original, i));
            }
            int actionId = MENU_ACTION_ID;
            if (closeIdx >= 0 && closeIdx < len) {
                try {
                    Object close = java.lang.reflect.Array.get(original, closeIdx);
                    actionId = ((Integer) close.getClass().getField("id").get(close)).intValue();
                } catch (Throwable ignore) {
                }
            }
            Object item = Class.forName("com.poketools.gba.emulator.bean.IdMenuItem")
                    .getConstructor(int.class, int.class)
                    .newInstance(actionId, MENU_TEXT_RES);
            java.lang.reflect.Field label = item.getClass().getField("label");
            label.setAccessible(true);
            label.set(item, MENU_LABEL);
            java.lang.reflect.Array.set(out, insertAt, item);
            for (int i = insertAt; i < len; i++) {
                java.lang.reflect.Array.set(out, i + 1, java.lang.reflect.Array.get(original, i));
            }
            return out;
        } catch (Throwable t) {
            Log.e(TAG, "augmentMenus failed", t);
            return original;
        }
    }

    private static String itemLabel(Object item) {
        try {
            Object v = item.getClass().getField("label").get(item);
            return v == null ? "" : v.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    private static boolean isOurMenuItem(Object item) {
        try {
            if (item == null) return false;
            java.lang.reflect.Field f = item.getClass().getField("id");
            if (((Integer) f.get(item)).intValue() == MENU_ACTION_ID) return true;
            return MENU_LABEL.equals(itemLabel(item));
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * \u539f\u751f\u83dc\u5355\u7684\u70b9\u51fb\u5206\u53d1\u94a9\u5b50\u3002\u8fd4\u56de true \u8868\u793a\u8fd9\u4e00\u884c\u5df2\u88ab\u6211\u4eec\u5904\u7406\uff08\u83dc\u5355\u5df2\u5173\u95ed\uff09\u3002
     * \u7531 {@code EmulatorMenuDialog.onCreate$lambda-3} \u7684 smali \u94a9\u5b50\u8c03\u7528\u3002
     */
    public static boolean onMenuClicked(Object emuDialog, android.app.Dialog dialog, Object item) {
        try {
            if (!isOurMenuItem(item)) return false;
            Activity activity = null;
            try {
                java.lang.reflect.Field f = emuDialog.getClass().getDeclaredField("mActivity");
                f.setAccessible(true);
                Object v = f.get(emuDialog);
                if (v instanceof Activity) activity = (Activity) v;
            } catch (Throwable ignore) {
                // \u5b57\u6bb5\u88ab\u6539\u540d\u65f6\u9000\u56de\u9762\u677f\u6301\u6709\u7684 Activity
            }
            if (activity == null && sInstance != null && sInstance.panel != null) {
                activity = sInstance.panel.hostActivity();
            }
            if (activity != null) {
                final DualScreenManager self = sInstance;
                final ControlPanelPresentation before = (self != null) ? self.panel : null;
                togglePanel(activity);
                if (self != null) {
                    self.handler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                ControlPanelPresentation p = self.panel;
                                if (p == null) p = before;   // 隐藏分支里面板已被置空
                                if (p != null) p.resumeIfPaused();
                            } catch (Throwable t) {
                                Log.e(TAG, "menu resume failed", t);
                            }
                        }
                    }, 450);
                }
                Log.e(TAG, "panel toggled from menu");
            } else {
                Log.e(TAG, "panel toggle from menu: no activity");
            }
            // 不走原生分支：「关闭」分支会调 closeEmulator() 退出游戏。
            // 自己把菜单关掉，并保持 resumeOnDismiss=true，让 onDismiss 恢复模拟。
            try {
                if (emuDialog != null) {
                    java.lang.reflect.Field rf = emuDialog.getClass().getDeclaredField("resumeOnDismiss");
                    rf.setAccessible(true);
                    rf.setBoolean(emuDialog, true);
                }
            } catch (Throwable t) {
                Log.e(TAG, "menu set resumeOnDismiss failed", t);
            }
            try {
                if (dialog != null && dialog.isShowing()) dialog.dismiss();
            } catch (Throwable t) {
                Log.e(TAG, "menu dismiss failed", t);
            }
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "onMenuClicked failed", t);
            return false;
        }
    }

    /** Called from the DUAL_SCREEN pad key: show the panel, or hide it again. */
    public static void togglePanel(Activity activity) {
        try {
            DualScreenManager self = sInstance;
            if (self == null || activity == null) return;
            if (self.panel != null && self.panel.isShowing()) {
                self.hideForever();
                Log.e(TAG, "panel hidden by pad key");
            } else {
                self.userHidden = false;
                self.attachGeneration++;
                self.ensurePanel(activity);
                Log.e(TAG, "panel shown by pad key");
            }
        } catch (Throwable t) {
            Log.e(TAG, "togglePanel failed", t);
        }
    }

    /* ------------------------------ panel ------------------------------ */

    void ensurePanel(Activity activity) {
        try {
            if (userHidden || activity.isFinishing()) return;
            // "上屏固定显示游戏本体": never paint the panel over a game that ended
            // up on the second display - the game must win that screen.
            Display own = activity.getDisplay();
            if (own != null && own.getDisplayId() != Display.DEFAULT_DISPLAY) {
                Log.e(TAG, "game is on display " + own.getDisplayId() + ", panel skipped");
                dismissPanel();
                return;
            }
            Display display = chooseSecondDisplay(activity);
            if (display == null) {
                dismissPanel();
                return;
            }
            if (panel != null) {
                if (panel.getDisplay() != null
                        && panel.getDisplay().getDisplayId() == display.getDisplayId()
                        && panel.isShowing()) return;
                dismissPanel();
            }
            ControlPanelPresentation p = new ControlPanelPresentation(activity, display);
            p.setOnHideListener(new ControlPanelPresentation.OnHideListener() {
                @Override
                public void onHideRequested() {
                    hideForever();
                }
            });
            p.show();
            panel = p;
            assertMainDisplayFocus();
            Log.e(TAG, "panel shown on display " + display.getDisplayId());
        } catch (Throwable t) {
            Log.e(TAG, "ensurePanel failed", t);
            panel = null;
        }
    }

    void dismissPanel() {
        ControlPanelPresentation p = panel;
        panel = null;
        if (p == null) return;
        try {
            p.dismiss();
        } catch (Throwable t) {
            Log.e(TAG, "dismiss failed", t);
        }
    }

    private void hideForever() {
        // session only: a fresh launch of the emulator brings the panel back,
        // so this cannot leave anyone without a way to turn it on again
        userHidden = true;
        Activity a = emulator.get();
        if (a != null) {
            try {
                PanelToast.show(a, "副屏面板已隐藏，重新启动游戏即可恢复");
            } catch (Throwable ignored) {
            }
        }
        dismissPanel();
    }

    /**
     * Same policy as gba-ds GbaDsActivity.chooseSecondDisplay():
     * any display that is not the activity's own and is large enough,
     * preferring one marked for presentations, then one that is on.
     */
    private Display chooseSecondDisplay(Activity activity) {
        if (displayManager == null) return null;
        int own = -1;
        try {
            own = activity.getWindowManager().getDefaultDisplay().getDisplayId();
        } catch (Throwable ignored) {
        }
        Display best = null;
        int bestScore = -1;
        for (Display d : displayManager.getDisplays()) {
            try {
                if (d.getDisplayId() == own) continue;
                android.graphics.Point size = new android.graphics.Point();
                d.getRealSize(size);
                if (size.x < 320 || size.y < 240) continue; // too small to be a screen
                int score = 0;
                // the handheld's real second screen advertises FLAG_PRESENTATION;
                // scrcpy / casting virtual displays are private or simply not it
                if ((d.getFlags() & Display.FLAG_PRESENTATION) != 0) score += 10;
                if ((d.getFlags() & Display.FLAG_PRIVATE) != 0) score -= 5;
                if (d.getState() == Display.STATE_ON) score += 1;
                if (size.x >= 800 && size.y >= 600) score += 1;
                if (score > bestScore) {
                    bestScore = score;
                    best = d;
                }
            } catch (Throwable ignored) {
            }
        }
        return best;
    }

    android.content.SharedPreferences prefs() {
        return app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static void log(String msg) {
        Log.e(TAG, msg);
    }
}
