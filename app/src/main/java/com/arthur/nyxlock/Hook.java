package com.arthur.nyxlock;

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
        Stretch.hook(lp.classLoader);
        Liquid.hook();
        XposedBridge.log("NyxLock 7.0: loaded in System UI");
        final LockScreen screen;
        try {
            screen = new LockScreen(clockType(lp));
        } catch (Throwable t) {
            XposedBridge.log("NyxLock: clock class missing: " + t);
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
            XposedBridge.log("NyxLock: clock hook failed: " + t);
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
            XposedBridge.log("NyxLock: notification hook failed: " + t);
        }
    }

    private static Class<?> clockType(LoadPackageParam lp) {
        return XposedHelpers.findClass("com.miui.clock.MiuiClockController$IClockView", lp.classLoader);
    }

    /** Whatever writes the template on Apply, store our style at the same moment. */
    private static void hookApply(LoadPackageParam lp) {
        try {
            Class<?> api = XposedHelpers.findClass("com.miui.keyguard.editor.data.template.TemplateApiImpl", lp.classLoader);
            XposedBridge.hookAllMethods(api, "writeTemplateInfo", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    Editor editor = Editor.current();
                    if (editor != null) {
                        editor.post(editor::commit);
                        editor.post(() -> EditorWidgets.commit(editor.getContext()));
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("NyxLock: apply hook failed: " + t);
        }
    }

    private void editor(LoadPackageParam lp) {
        Stretch.hook(lp.classLoader);
        Liquid.hook();
        hookApply(lp);
        XposedBridge.log("NyxLock 7.0: loaded in lock screen editor");
        try {
            // Xiaomi's own Font tab: add our fonts and width slider to it
            Class<?> fontTab = XposedHelpers.findClass("com.miui.keyguard.editor.view.FontFilterView", lp.classLoader);
            int n = XposedBridge.hookAllMethods(fontTab, "setFontFilterData", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    FontSection.addTo((ViewGroup) p.thisObject);
                    GlassSection.addTo((ViewGroup) p.thisObject);
                }
            }).size();
            XposedBridge.log("NyxLock: font tab hook x" + n);
        } catch (Throwable t) {
            XposedBridge.log("NyxLock: font tab hook failed: " + t);
        }
        try {
            final Class<?> clockType = clockType(lp);
            XposedHelpers.findAndHookMethod(Activity.class, "onResume", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    String name = p.thisObject.getClass().getName();
                    if (!name.startsWith("com.miui.keyguard.editor.") || !name.contains("EditorActivity")) return;
                    try {
                        Editor.attach((Activity) p.thisObject, clockType);
                        EditorWidgets.attach((Activity) p.thisObject);
                    } catch (Throwable t) {
                        XposedBridge.log(t);
                    }
                }
            });
            XposedHelpers.findAndHookMethod(Activity.class, "dispatchTouchEvent", MotionEvent.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        EditorWidgets.touched((Activity) p.thisObject, (MotionEvent) p.args[0]);
                        Editor editor = Editor.of((Activity) p.thisObject);
                        if (editor != null && editor.onActivityTouch((MotionEvent) p.args[0])) p.setResult(true);
                    } catch (Throwable t) {
                        XposedBridge.log(t);
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("NyxLock: editor hook failed: " + t);
        }
    }
}
