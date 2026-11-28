package com.notiisland;

import android.app.Application;
import android.content.Context;
import android.os.Message;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 시스템 UI 프로세스에 들어가 알림 도착/삭제 이벤트를 가로챈다.
 * 1순위: 프레임워크 NotificationListenerService$MyHandler (기기마다 거의 동일)
 * 2순위: 시스템 UI의 NotificationListener (AOSP 클래스 이름)
 */
public class HookEntry implements IXposedHookLoadPackage {
    static final String TAG = "NotiIsland: ";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (!"com.android.systemui".equals(lp.packageName) || !lp.isFirstApplication) return;

        XposedHelpers.findAndHookMethod(Application.class, "onCreate", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                IslandController.init((Context) param.thisObject);
            }
        });

        if (!hookFrameworkHandler()) hookSystemUiListener(lp.classLoader);
        hookHeadsUp(lp.classLoader);
    }

    /** 시스템 배너 차단: 상단 팝업(헤즈업) 여부를 정하는 시스템 UI 함수를 가로챈다 */
    private void hookHeadsUp(ClassLoader cl) {
        String[] classes = {
                "com.android.systemui.statusbar.notification.interruption.NotificationInterruptStateProviderImpl",
                "com.android.systemui.statusbar.notification.interruption.NotificationInterruptStateProviderWrapper",
        };
        boolean any = false;
        for (String name : classes) {
            try {
                Class<?> c = XposedHelpers.findClass(name, cl);
                XposedBridge.hookAllMethods(c, "shouldHeadsUp", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!(param.getResult() instanceof Boolean) || !((Boolean) param.getResult())) return;
                        if (param.args.length == 0) return;
                        StatusBarNotification sbn = sbnOf(param.args[0]);
                        if (IslandController.shouldBlockBanner(sbn)) param.setResult(false);
                    }
                });
                any = true;
            } catch (Throwable ignored) {
            }
        }
        XposedBridge.log(TAG + (any ? "배너 차단 후킹 완료" : "배너 차단 대상을 찾지 못함 (이 기기에서는 배너 차단이 작동하지 않을 수 있음)"));
    }

    private static StatusBarNotification sbnOf(Object entry) {
        if (entry instanceof StatusBarNotification) return (StatusBarNotification) entry;
        try {
            Object o = XposedHelpers.callMethod(entry, "getSbn");
            if (o instanceof StatusBarNotification) return (StatusBarNotification) o;
        } catch (Throwable ignored) {
        }
        try {
            Object o = XposedHelpers.getObjectField(entry, "mSbn");
            if (o instanceof StatusBarNotification) return (StatusBarNotification) o;
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static int staticInt(Class<?> c, String name, int def) {
        try {
            return XposedHelpers.getStaticIntField(c, name);
        } catch (Throwable t) {
            return def;
        }
    }

    private boolean hookFrameworkHandler() {
        try {
            Class<?> h = XposedHelpers.findClass(
                    "android.service.notification.NotificationListenerService$MyHandler", null);
            final int posted = staticInt(h, "MSG_ON_NOTIFICATION_POSTED", 1);
            final int removed = staticInt(h, "MSG_ON_NOTIFICATION_REMOVED", 2);
            XposedHelpers.findAndHookMethod(h, "handleMessage", Message.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        Message m = (Message) param.args[0];
                        if (m == null || m.obj == null) return;
                        if (IslandController.listenerService == null) {
                            try {
                                Object outer = XposedHelpers.getSurroundingThis(param.thisObject);
                                if (outer instanceof NotificationListenerService) {
                                    IslandController.listenerService = (NotificationListenerService) outer;
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                        if (m.what != posted && m.what != removed) return;
                        Object sbn = XposedHelpers.getObjectField(m.obj, "arg1");
                        if (!(sbn instanceof StatusBarNotification)) return;
                        if (m.what == posted) {
                            IslandController.onPosted((StatusBarNotification) sbn);
                        } else {
                            IslandController.onRemoved((StatusBarNotification) sbn);
                        }
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "handleMessage: " + t);
                    }
                }
            });
            XposedBridge.log(TAG + "프레임워크 알림 핸들러 후킹 완료");
            return true;
        } catch (Throwable t) {
            XposedBridge.log(TAG + "프레임워크 후킹 실패, 대체 경로 사용: " + t);
            return false;
        }
    }

    private void hookSystemUiListener(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClass("com.android.systemui.statusbar.NotificationListener", cl);
            XposedBridge.hookAllMethods(c, "onNotificationPosted", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof NotificationListenerService) {
                        IslandController.listenerService = (NotificationListenerService) param.thisObject;
                    }
                    if (param.args.length > 0 && param.args[0] instanceof StatusBarNotification) {
                        IslandController.onPosted((StatusBarNotification) param.args[0]);
                    }
                }
            });
            XposedBridge.hookAllMethods(c, "onNotificationRemoved", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.args.length > 0 && param.args[0] instanceof StatusBarNotification) {
                        IslandController.onRemoved((StatusBarNotification) param.args[0]);
                    }
                }
            });
            XposedBridge.log(TAG + "시스템 UI NotificationListener 후킹 완료");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "알림 후킹 실패: " + t);
        }
    }
}
