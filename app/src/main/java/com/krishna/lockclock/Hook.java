package com.krishna.lockclock;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;

public class Hook implements IXposedHookLoadPackage {
    private static final String CONTAINER = "com.android.keyguard.clock.KeyguardClockContainer";
    private static final String WINDOW = "com.android.systemui.shade.NotificationShadeWindowView";

    @Override
    public void handleLoadPackage(LoadPackageParam lp) {
        if (!"com.android.systemui".equals(lp.packageName)) return;
        final ClockEditor editor = new ClockEditor();
        XposedBridge.log("LockClock 1.1: loaded in System UI");
        try {
            XposedHelpers.findAndHookMethod(CONTAINER, lp.classLoader, "onAttachedToWindow", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    editor.attach((ViewGroup) p.thisObject);
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("LockClock: clock hook failed: " + t);
        }
        try {
            XposedHelpers.findAndHookMethod(WINDOW, lp.classLoader, "dispatchTouchEvent", MotionEvent.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        if (editor.onTouch((View) p.thisObject, (MotionEvent) p.args[0])) p.setResult(true);
                    } catch (Throwable t) {
                        XposedBridge.log(t);
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("LockClock: touch hook failed: " + t);
        }
        try {
            // Lets notifications follow the clock. Optional: v1 still works without it.
            XposedHelpers.findAndHookMethod(CONTAINER, lp.classLoader, "getClockBottom", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    Object r = p.getResult();
                    if (r instanceof Integer) p.setResult(editor.adjustBottom((Integer) r));
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("LockClock: notification hook failed: " + t);
        }
    }
}
