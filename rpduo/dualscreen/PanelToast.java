package com.poketools.gba.emulator.dualscreen;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

/** Tiny helper so the manager can say things without depending on panel state. */
final class PanelToast {

    private static Toast last;

    private PanelToast() {
    }

    static void show(final Activity activity, final String message) {
        if (activity == null || message == null) return;
        Runnable r = new Runnable() {
            @Override
            public void run() {
                try {
                    if (last != null) last.cancel();
                    // The activity context, not the application context: a Toast needs a
                    // context whose window type matches TYPE_TOAST, and the app context has
                    // no window at all (as does the presentation's, which is type 2037).
                    last = Toast.makeText(activity, message, Toast.LENGTH_SHORT);
                    last.show();
                } catch (Throwable ignored) {
                }
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) r.run();
        else new Handler(Looper.getMainLooper()).post(r);
    }

    static Context appContext(Activity activity) {
        return activity == null ? null : activity.getApplicationContext();
    }
}
