package com.poketools.gba.emulator.dualscreen;

import android.app.Activity;
import android.util.Log;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/**
 * Every call into the emulator goes through here, by reflection, so a renamed
 * or missing method can never crash the game: it just logs and reports failure.
 *
 * The signatures below were taken from the 1.8.6 dex:
 *   com.poketools.gba.emulator.activity.EmulatorActivity
 *     getGameFileName()Lcom/peke/tools/top/component/bean/FileNameBean;   (public final)
 *     screenshot()Lcom/swordfish/libretrodroid/ScreenshotInfo;            (public final)
 *     serializeState()[B                                                 (public final)
 *     unserializeState([B)V                                              (public final)
 *     toggleFastForwardFromMenu()V                                       (public final)
 *     pause()V resume()V reset()V                                        (public final)
 *     isGameRunning()Z                                                   (public final)
 *     getMenuDialog()Lcom/poketools/gba/emulator/dialog/EmulatorMenuDialog; (private final)
 *     toCheatsActivity()V                                                (private final)
 *   com.poketools.gba.emulator.utils.SaveSlotUtils
 *     saveGameState(Ljava/lang/String;ILcom/swordfish/libretrodroid/ScreenshotInfo;[B)Z
 *     loadLocalSaveSlot(Ljava/lang/String;I)Lcom/poketools/gba/emulator/bean/SaveSlot;
 *     loadGameStateBytes(Ljava/io/File;)[B
 */
final class PanelActions {

    private static final String TAG = "YoGbaDS";
    private static final String ACTIVITY = "com.poketools.gba.emulator.activity.EmulatorActivity";
    private static final String SAVE_SLOTS = "com.poketools.gba.emulator.utils.SaveSlotUtils";

    private static final Map<String, Method> METHODS = new HashMap<String, Method>();
    private static final Map<String, Field> FIELDS = new HashMap<String, Field>();

    private final Activity activity;

    PanelActions(Activity activity) {
        this.activity = activity;
    }

    /* ------------------------------ query ------------------------------ */

    String gameName() {
        try {
            Object bean = call(activity, "getGameFileName");
            if (bean == null) return null;
            Object name = call(bean, "getName");
            return name instanceof String ? (String) name : null;
        } catch (Throwable t) {
            Log.e(TAG, "gameName", t);
            return null;
        }
    }

    boolean isRunning() {
        try {
            Object v = call(activity, "isGameRunning");
            return v instanceof Boolean && (Boolean) v;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The retro view, which owns the emulation pause state. */
    private Object retroView() {
        try {
            return field(activity, "retroView");
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * True when the core is not running. EmulatorActivity.isOnPaused only tracks the
     * *activity* lifecycle, so it is useless here; GLRetroView.isRunning() reports the
     * actual libretro state set by pauseInternal()/LibretroDroid.pause().
     */
    boolean isPaused() {
        try {
            Object v = call(retroView(), "isRunning");
            return v instanceof Boolean && !((Boolean) v);
        } catch (Throwable t) {
            return false;
        }
    }

    boolean isTurbo() {
        try {
            Object settings = staticField("com.poketools.gba.emulator.settings.AppSettings", "INSTANCE");
            if (settings == null) return false;
            Object v = call(settings, "isFastForwardEnabled");
            return v instanceof Boolean && (Boolean) v;
        } catch (Throwable t) {
            return false;
        }
    }

    /* ----------------------------- actions ----------------------------- */

    /** Quick save into the given slot, exactly like the in-game quick save key. */
    boolean saveState(int slot) {
        try {
            String name = gameName();
            if (name == null || name.length() == 0) return false;
            Object shot = call(activity, "screenshot");
            Object state = call(activity, "serializeState");
            if (shot == null || !(state instanceof byte[]) || ((byte[]) state).length == 0) {
                Log.e(TAG, "saveState slot=" + slot + " aborted shot=" + (shot != null)
                        + " state=" + (state == null ? "null" : String.valueOf(((byte[]) state).length)));
                return false;
            }
            Object ok = staticCall(SAVE_SLOTS, "saveGameState", name, slot, shot, state);
            Log.e(TAG, "saveState slot=" + slot + " bytes=" + ((byte[]) state).length
                    + " shot=" + (shot != null) + " -> " + ok);
            return ok instanceof Boolean && (Boolean) ok;
        } catch (Throwable t) {
            Log.e(TAG, "saveState", t);
            return false;
        }
    }

    /** Quick load from the given slot. */
    boolean loadState(int slot) {
        try {
            String name = gameName();
            if (name == null || name.length() == 0) return false;
            Object saveSlot = staticCall(SAVE_SLOTS, "loadLocalSaveSlot", name, slot);
            Log.e(TAG, "loadState slot=" + slot + " name=" + name + " saveSlot=" + saveSlot);
            if (saveSlot == null) return false;
            Object file = field(saveSlot, "file");
            if (!(file instanceof File)) return false;
            Object bytes = staticCall(SAVE_SLOTS, "loadGameStateBytes", file);
            int len = bytes instanceof byte[] ? ((byte[]) bytes).length : -1;
            Log.e(TAG, "loadState file=" + file + " bytes=" + len);
            if (!(bytes instanceof byte[]) || len == 0) return false;
            call(activity, "unserializeState", bytes);
            Log.e(TAG, "loadState applied");
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "loadState", t);
            return false;
        }
    }

    /** Off <-> the speed configured in settings, like the in-game fast-forward key. */
    boolean toggleTurbo() {
        try {
            call(activity, "toggleFastForwardFromMenu");
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "toggleTurbo", t);
            return false;
        }
    }

    boolean togglePause() {
        try {
            Object rv = retroView();
            if (isPaused()) {
                call(rv, "resume");
            } else {
                // pauseEmulationOnly(): freeze the core without the stock pause menu
                call(rv, "pauseEmulationOnly");
            }
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "togglePause", t);
            return false;
        }
    }

    /** The emulator's own pause menu (opens on the game screen). */
    boolean openMenu() {
        try {
            Object dialog = call(activity, "getMenuDialog");
            if (dialog == null) return false;
            call(dialog, "show");
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "openMenu", t);
            return false;
        }
    }

    boolean openCheats() {
        try {
            call(activity, "toCheatsActivity");
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "openCheats", t);
            return false;
        }
    }

    /* ---------------------------- save wall ---------------------------- */

    /**
     * The .ssN save file is a PNG whose screenshot is the visible image, so the
     * thumbnail comes straight out of SaveSlotUtils' own decoder.
     */
    android.graphics.Bitmap slotThumbnail(String name, int slotId) {
        try {
            Object slot = staticCall(SAVE_SLOTS, "loadLocalSaveSlot", name, Integer.valueOf(slotId));
            if (slot == null) return null;
            Object file = field(slot, "file");
            if (!(file instanceof File)) return null;
            Object bmp = staticCall(SAVE_SLOTS, "loadGameScreenshot", file);
            return bmp instanceof android.graphics.Bitmap ? (android.graphics.Bitmap) bmp : null;
        } catch (Throwable t) {
            Log.e(TAG, "slotThumbnail " + slotId, t);
            return null;
        }
    }

    /** Milliseconds recorded in the slot's gbAx chunk, or 0 when empty. */
    long slotTime(String name, int slotId) {
        try {
            Object slot = staticCall(SAVE_SLOTS, "loadLocalSaveSlot", name, Integer.valueOf(slotId));
            if (slot == null) return 0L;
            Object file = field(slot, "file");
            if (!(file instanceof File)) return 0L;
            Object t = staticCall(SAVE_SLOTS, "loadMetaTime", file);
            return t instanceof Long ? (Long) t : 0L;
        } catch (Throwable t) {
            Log.e(TAG, "slotTime " + slotId, t);
            return 0L;
        }
    }

    boolean resetGame() {
        try {
            call(activity, "reset");
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "resetGame", t);
            return false;
        }
    }

    /* --------------------------- reflection ---------------------------- */

    /* ------------------------- speed & rewind -------------------------- */

    private static final String APP_SETTINGS = "com.poketools.gba.emulator.settings.AppSettings";
    private static final String FILE_PATHS = "com.poketools.gba.emulator.settings.FilePathConfigs";
    private static final String CHEAT_UTILS = "com.poketools.gba.emulator.utils.CheatUtils";

    /** The six quick speeds the stock speed bar offers, e.g. [0.2,0.5,1,3,8,16]. */
    float[] quickSpeeds() {
        try {
            Object settings = staticField(APP_SETTINGS, "INSTANCE");
            Object v = settings == null ? null : call(settings, "getQuickSpeeds");
            return v instanceof float[] ? (float[]) v : null;
        } catch (Throwable t) {
            Log.e(TAG, "quickSpeeds", t);
            return null;
        }
    }

    float currentSpeed() {
        try {
            Object v = call(activity, "getFastForwardSpeed");
            return v instanceof Float ? ((Float) v).floatValue() : 0f;
        } catch (Throwable t) {
            return 0f;
        }
    }

    /** Same call the stock speed bar makes; false when the core refuses it. */
    boolean setSpeed(float speed) {
        try {
            Object v = call(activity, "setFastForwardSpeed", Float.valueOf(speed));
            boolean ok = v instanceof Boolean && ((Boolean) v).booleanValue();
            Log.e(TAG, "setSpeed " + speed + " -> " + ok);
            return ok;
        } catch (Throwable t) {
            Log.e(TAG, "setSpeed", t);
            return false;
        }
    }

    /** The five rewind durations (seconds) configured in settings. */
    int[] rewindTimes() {
        try {
            Object settings = staticField(APP_SETTINGS, "INSTANCE");
            Object v = settings == null ? null : call(settings, "getRewindConfig");
            return v instanceof int[] ? (int[]) v : null;
        } catch (Throwable t) {
            Log.e(TAG, "rewindTimes", t);
            return null;
        }
    }

    void rewindDown(int index) {
        try {
            staticCall(ACTIVITY, "access$beginRewindTouch", activity, Integer.valueOf(0));
            Log.e(TAG, "rewind begin");
        } catch (Throwable t) {
            Log.e(TAG, "rewindDown", t);
        }
    }

    /** Scrub one step further back (index 0..5, 5 = farthest). */
    void rewindStep(int pos) {
        try {
            staticCall(ACTIVITY, "access$changeRewindPosition", activity, Integer.valueOf(pos));
        } catch (Throwable t) {
            Log.e(TAG, "rewindStep", t);
        }
    }

    void rewindUp(int pos) {
        try {
            staticCall(ACTIVITY, "access$releaseRewindTouch", activity,
                    Integer.valueOf(Math.max(0, Math.min(5, pos))), Boolean.TRUE);
            Log.e(TAG, "rewind commit pos=" + pos);
        } catch (Throwable t) {
            Log.e(TAG, "rewindUp", t);
        }
    }

    /** Delete the state file of one slot (0 = quick). */
    boolean deleteSlot(int id) {
        try {
            File f = slotFile(id);
            if (f == null || !f.exists()) return false;
            boolean ok = f.delete();
            Log.e(TAG, "deleteSlot " + id + " -> " + ok);
            return ok;
        } catch (Throwable t) {
            Log.e(TAG, "deleteSlot", t);
            return false;
        }
    }

    /* ----------------------------- files ------------------------------ */

    private static File dir(String getter) {
        try {
            Object v = staticCall(FILE_PATHS, getter);
            return v instanceof File ? (File) v : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** The .ssN state file of a slot, or null when the slot is empty. */
    File slotFile(int slot) {
        try {
            String name = gameName();
            if (name == null) return null;
            Object saveSlot = staticCall(SAVE_SLOTS, "loadLocalSaveSlot", name, slot);
            if (saveSlot == null) return null;
            Object f = field(saveSlot, "file");
            return f instanceof File ? (File) f : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** The preview bitmap the emulator embeds in the .ssN file (same as its slot list). */
    android.graphics.Bitmap thumbnail(int slot) {
        try {
            File f = slotFile(slot);
            if (f == null) return null;
            Object bmp = staticCall(SAVE_SLOTS, "loadGameScreenshot", f);
            return bmp instanceof android.graphics.Bitmap ? (android.graphics.Bitmap) bmp : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Save timestamp stored in the .ssN file, 0 when unknown. */
    long slotTime(int slot) {
        try {
            File f = slotFile(slot);
            if (f == null) return 0L;
            Object v = staticCall(SAVE_SLOTS, "loadMetaTime", f);
            return v instanceof Long ? ((Long) v).longValue() : 0L;
        } catch (Throwable t) {
            return 0L;
        }
    }

    File cheatFile() {
        String name = gameName();
        File dir = dir("getCheatDirectory");
        if (name == null || dir == null) return null;
        File f = new File(dir, name + ".cht");
        return f.exists() ? f : null;
    }

    /* ----------------------------- cheats ----------------------------- */

    /** All cheat entries of the current ROM (never null; empty when none). */
    java.util.List<?> cheats() {
        try {
            File f = cheatFile();
            if (f == null) return new java.util.ArrayList<Object>();
            Object list = staticCall(CHEAT_UTILS, "loadCheats", f);
            return list instanceof java.util.List ? (java.util.List<?>) list : new java.util.ArrayList<Object>();
        } catch (Throwable t) {
            Log.e(TAG, "cheats", t);
            return new java.util.ArrayList<Object>();
        }
    }

    String cheatName(Object entry) {
        try {
            Object v = field(entry, "name");
            return v instanceof String ? (String) v : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Cheat code type label (GameShark3 -> "GS3 / GameShark" etc.), null when unknown. */
    String cheatType(Object entry) {
        try {
            Object v = field(entry, "type");
            if (v == null) return null;
            String n = String.valueOf(v);
            if ("GameShark3".equals(n)) return "GS3 / GameShark";
            if ("GameShark1or2".equals(n)) return "GS1/2 / GameShark";
            if ("CodeBreaker".equals(n)) return "CodeBreaker";
            if ("RawCode".equals(n)) return "Raw Code";
            if ("AutoDetect".equals(n)) return "自动检测";
            return n;
        } catch (Throwable t) {
            return null;
        }
    }

    boolean cheatEnabled(Object entry) {
        try {
            Object v = field(entry, "enabled");
            return v instanceof Boolean && ((Boolean) v).booleanValue();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Flip one cheat, persist the .cht file and re-apply to the running core. */
    boolean setCheatEnabled(java.util.List<?> list, int index, boolean on) {
        try {
            File f = cheatFile();
            if (f == null || list == null || index < 0 || index >= list.size()) return false;
            Object entry = list.get(index);
            java.lang.reflect.Field fe = entry.getClass().getDeclaredField("enabled");
            fe.setAccessible(true);
            fe.set(entry, Boolean.valueOf(on));
            staticCall(CHEAT_UTILS, "saveCheats", f, list);
            String name = gameName();
            if (name != null) {
                staticCall(ACTIVITY, "access$applyPrimaryCheats", activity, name);
            }
            Log.e(TAG, "cheat " + cheatName(entry) + " -> " + on);
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "setCheatEnabled", t);
            return false;
        }
    }

    private static Method method(Class<?> owner, String name, Object[] args) throws Exception {
        StringBuilder key = new StringBuilder(owner.getName()).append('#').append(name).append('/');
        Class<?>[] types = null;
        if (args != null) {
            types = new Class<?>[args.length];
            for (int i = 0; i < args.length; i++) {
                Class<?> c = args[i] == null ? null : args[i].getClass();
                types[i] = c;
                key.append(i == 0 ? "" : ",").append(c == null ? "null" : c.getName());
            }
        } else {
            key.append("void");
        }
        String k = key.toString();
        Method cached = METHODS.get(k);
        if (cached != null) return cached;

        Method found = null;
        for (Method m : owner.getDeclaredMethods()) {
            if (!m.getName().equals(name)) continue;
            if (args == null) {
                if (m.getParameterTypes().length == 0) {
                    found = m;
                    break;
                }
                continue;
            }
            Class<?>[] p = m.getParameterTypes();
            if (p.length != args.length) continue;
            boolean ok = true;
            for (int i = 0; i < p.length; i++) {
                if (!compatible(p[i], args[i])) {
                    ok = false;
                    break;
                }
            }
            if (ok) {
                found = m;
                break;
            }
        }
        if (found == null) throw new NoSuchMethodException(owner.getName() + "." + name);
        found.setAccessible(true);
        METHODS.put(k, found);
        return found;
    }

    private static Object call(Object target, String name, Object... args) throws Exception {
        if (target == null) throw new NullPointerException(name);
        Method m = method(target.getClass(), name, args);
        return m.invoke(target, args);
    }

    private static Object staticCall(String className, String name, Object... args) throws Exception {
        Class<?> c = Class.forName(className);
        Method m = method(c, name, args);
        return m.invoke(null, args);
    }

    private static Object field(Object target, String name) throws Exception {
        if (target == null) return null;
        Class<?> c = target.getClass();
        String k = c.getName() + '#' + name;
        Field f = FIELDS.get(k);
        if (f == null) {
            f = c.getDeclaredField(name);
            f.setAccessible(true);
            FIELDS.put(k, f);
        }
        return f.get(target);
    }

    private static Object staticField(String className, String name) throws Exception {
        Class<?> c = Class.forName(className);
        String k = className + '#' + name;
        Field f = FIELDS.get(k);
        if (f == null) {
            f = c.getDeclaredField(name);
            f.setAccessible(true);
            FIELDS.put(k, f);
        }
        return f.get(null);
    }

    /** True when the argument can be fed to a parameter of this type. */
    private static boolean compatible(Class<?> param, Object arg) {
        if (arg == null) return !param.isPrimitive();
        Class<?> target = param.isPrimitive() ? wrap(param) : param;
        return arg.getClass() == target || target.isAssignableFrom(arg.getClass());
    }

    private static Class<?> wrap(Class<?> c) {
        if (!c.isPrimitive()) return c;
        if (c == boolean.class) return Boolean.class;
        if (c == int.class) return Integer.class;
        if (c == long.class) return Long.class;
        if (c == float.class) return Float.class;
        if (c == double.class) return Double.class;
        if (c == short.class) return Short.class;
        if (c == byte.class) return Byte.class;
        if (c == char.class) return Character.class;
        return c;
    }
}
