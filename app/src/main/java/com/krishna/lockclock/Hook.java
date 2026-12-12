package com.krishna.lockclock;

import android.app.Activity;
import android.view.ViewGroup;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;

/** System UI only displays the saved layout; all editing happens in Xiaomi's lock screen editor. */
public class Hook implements IXposedHookLoadPackage {
    private static final String CONTAINER = "com.android.keyguard.clock.KeyguardClockContainer";

    @Override
    public void handleLoadPackage(LoadPackageParam lp) {
        if ("com.android.systemui".equals(lp.packageName)) systemUi(lp);
        if ("com.miui.aod".equals(lp.packageName)) editor(lp);
    }

    private void systemUi(LoadPackageParam lp) {
        XposedBridge.log("LockClock 2.0: loaded in System UI");
        final LockScreen screen = new LockScreen();
        try {
            XposedHelpers.findAndHookMethod(CONTAINER, lp.classLoader, "onAttachedToWindow", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    screen.attach((ViewGroup) p.thisObject);
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("LockClock: clock hook failed: " + t);
        }
        try {
            XposedHelpers.findAndHookMethod(CONTAINER, lp.classLoader, "getClockBottom", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    Object r = p.getResult();
                    if (r instanceof Integer) p.setResult(screen.adjustBottom((Integer) r));
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("LockClock: notification hook failed: " + t);
        }
    }

    private void editor(LoadPackageParam lp) {
        XposedBridge.log("LockClock 2.0: loaded in lock screen editor");
        try {
            final Class<?> clockType = XposedHelpers.findClass("com.miui.clock.MiuiClockController$IClockView", lp.classLoader);
            XposedHelpers.findAndHookMethod(Activity.class, "onResume", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    String name = p.thisObject.getClass().getName();
                    if (!name.startsWith("com.miui.keyguard.editor.") || !name.contains("EditorActivity")) return;
                    try {
                        EditorOverlay.attach((Activity) p.thisObject, clockType);
                    } catch (Throwable t) {
                        XposedBridge.log(t);
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("LockClock: editor hook failed: " + t);
        }
    }
}
