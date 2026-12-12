package com.krishna.lockclock;

import android.app.Activity;
import android.view.MotionEvent;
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
        XposedBridge.log("LockClock 3.0: loaded in System UI");
        final LockScreen screen;
        try {
            screen = new LockScreen(clockType(lp));
        } catch (Throwable t) {
            XposedBridge.log("LockClock: clock class missing: " + t);
            return;
        }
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
                    if (r instanceof Integer) p.setResult(screen.adjustBottom((ViewGroup) p.thisObject, (Integer) r));
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("LockClock: notification hook failed: " + t);
        }
    }

    private static Class<?> clockType(LoadPackageParam lp) {
        return XposedHelpers.findClass("com.miui.clock.MiuiClockController$IClockView", lp.classLoader);
    }

    /** Whatever the editor runs when Apply is pressed, save our layout with it. */
    private void hookApply(LoadPackageParam lp) {
        String base = "com.miui.keyguard.editor.";
        String[][] targets = {
                {base + "data.template.TemplateApiImpl", "writeTemplateInfo"},
                {base + "homepage.util.TemplateApplyController", "applyTemplate"},
                {base + "edit.base.TemplateApplier", "applyTemplate"},
        };
        for (String[] target : targets) {
            try {
                Class<?> c = XposedHelpers.findClass(target[0], lp.classLoader);
                int n = XposedBridge.hookAllMethods(c, target[1], new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        EditorOverlay.commit();
                    }
                }).size();
                XposedBridge.log("LockClock: apply hook " + target[1] + " x" + n);
            } catch (Throwable t) {
                XposedBridge.log("LockClock: apply hook failed: " + t);
            }
        }
    }

    private void editor(LoadPackageParam lp) {
        XposedBridge.log("LockClock 3.0: loaded in lock screen editor");
        hookApply(lp);
        try {
            final Class<?> clockType = clockType(lp);
            XposedHelpers.findAndHookMethod(Activity.class, "onResume", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    String name = p.thisObject.getClass().getName();
                    if (!name.startsWith("com.miui.keyguard.editor.") || !name.contains("EditorActivity")) return;
                    try {
                        Editor.attach((Activity) p.thisObject, clockType);
                    } catch (Throwable t) {
                        XposedBridge.log(t);
                    }
                }
            });
            XposedHelpers.findAndHookMethod(Activity.class, "dispatchTouchEvent", MotionEvent.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        Editor editor = Editor.of((Activity) p.thisObject);
                        if (editor != null && editor.onActivityTouch((MotionEvent) p.args[0])) p.setResult(true);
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
