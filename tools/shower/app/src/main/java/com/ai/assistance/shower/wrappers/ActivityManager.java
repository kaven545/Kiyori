package com.ai.assistance.shower.wrappers;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Bundle;
import android.os.Build;
import android.os.IBinder;
import android.os.IInterface;
import com.ai.assistance.shower.shell.FakeContext;
import java.lang.reflect.Method;

@SuppressLint("PrivateApi,DiscouragedPrivateApi")
public final class ActivityManager {

    private final IInterface manager;
    private IInterface taskManager;
    private Method startActivityAsUserMethod;
    private Method forceStopPackageMethod;

    static ActivityManager create() {
        try {
            // API26 起由框架自身持有 IActivityManager 单例；旧系统使用其原有入口。
            // 不直接反射 Stub.asInterface，避免 API36 对该入口的限制，也不建立第二份 owner。
            Class<?> cls = Build.VERSION.SDK_INT >= 26
                    ? android.app.ActivityManager.class
                    : Class.forName("android.app.ActivityManagerNative");
            Method getter = cls.getDeclaredMethod(Build.VERSION.SDK_INT >= 26 ? "getService" : "getDefault");
            IInterface am = (IInterface) getter.invoke(null);
            return new ActivityManager(am);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private ActivityManager(IInterface manager) {
        this.manager = manager;
        this.taskManager = resolveActivityTaskManager();
    }

    private static IInterface resolveActivityTaskManager() {
        if (Build.VERSION.SDK_INT < 29) {
            return null;
        }
        try {
            // 复用同一 ServiceManager 入口获取 activity_task Binder，避免直接反射 API 36 受限的 ActivityTaskManager.getService()。
            return ServiceManager.getService("activity_task", "android.app.IActivityTaskManager");
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 广播与启动/停止应用共享同一框架接口；仅供本辅助工程的反射协议适配使用。 */
    public IInterface getInterface() {
        return manager;
    }

    private Method getStartActivityAsUserMethod() throws NoSuchMethodException, ClassNotFoundException {
        if (startActivityAsUserMethod == null) {
            Class<?> iApplicationThreadClass = Class.forName("android.app.IApplicationThread");
            Class<?> profilerInfo = Class.forName("android.app.ProfilerInfo");
            startActivityAsUserMethod = manager.getClass()
                    .getMethod("startActivityAsUser", iApplicationThreadClass, String.class, Intent.class, String.class,
                            IBinder.class, String.class, int.class, int.class, profilerInfo, Bundle.class, int.class);
        }
        return startActivityAsUserMethod;
    }

    public int startActivity(Intent intent, Bundle options) {
        try {
            Method method = getStartActivityAsUserMethod();
            Object res = method.invoke(
                    manager,
                    null,
                    FakeContext.PACKAGE_NAME,
                    intent,
                    null,
                    null,
                    null,
                    0,
                    0,
                    null,
                    options,
                    -2
            );
            return (res instanceof Integer) ? (Integer) res : 0;
        } catch (Throwable e) {
            return -1;
        }
    }

    /**
     * 原样将既有后台任务切回前台（不派发新 LAUNCHER Intent，不重置应用当前页面）。
     */
    public boolean moveTaskToFront(int taskId) {
        if (taskId <= 0) {
            return false;
        }
        IInterface[] targets = taskManager != null ? new IInterface[] {taskManager, manager} : new IInterface[] {manager};
        for (IInterface target : targets) {
            if (target == null) continue;
            for (Method method : target.getClass().getMethods()) {
                if (!"moveTaskToFront".equals(method.getName())) continue;
                Class<?>[] paramTypes = method.getParameterTypes();
                try {
                    Object[] args = buildMoveTaskToFrontArgs(paramTypes, taskId);
                    if (args == null) continue;
                    method.setAccessible(true);
                    method.invoke(target, args);
                    return true;
                } catch (Throwable ignored) {
                    // Try next overload / service
                }
            }
        }
        return false;
    }

    private static Object[] buildMoveTaskToFrontArgs(Class<?>[] paramTypes, int taskId) {
        Object[] args = new Object[paramTypes.length];
        int intIndex = 0;
        boolean taskSet = false;
        for (int i = 0; i < paramTypes.length; i++) {
            Class<?> type = paramTypes[i];
            if (type == int.class) {
                if (intIndex == 0) {
                    args[i] = taskId;
                    taskSet = true;
                } else {
                    args[i] = 0; // flags = 0 (preserve task stack as-is)
                }
                intIndex++;
            } else if (type == String.class) {
                args[i] = FakeContext.PACKAGE_NAME;
            } else if (type == Bundle.class) {
                args[i] = null;
            } else {
                // IApplicationThread or nullable caller token
                args[i] = null;
            }
        }
        return taskSet ? args : null;
    }

    /**
     * 将既有后台任务迁移至目标逻辑显示屏（例如虚拟屏 displayId 或主屏 0），保留当前 Activity 栈。
     */
    public boolean moveTaskToDisplay(int taskId, int displayId) {
        if (taskId <= 0 || displayId < 0) {
            return false;
        }
        IInterface[] targets = taskManager != null ? new IInterface[] {taskManager, manager} : new IInterface[] {manager};
        String[] methodNames = new String[] {"moveRootTaskToDisplay", "moveStackToDisplay"};
        for (IInterface target : targets) {
            if (target == null) continue;
            for (String name : methodNames) {
                try {
                    Method method = target.getClass().getMethod(name, int.class, int.class);
                    method.setAccessible(true);
                    method.invoke(target, taskId, displayId);
                    return true;
                } catch (java.lang.reflect.InvocationTargetException uncertain) {
                    // Once invoked, an exception does not prove the move was never applied.
                    return false;
                } catch (Throwable ignored) {
                    // Try next signature
                }
            }
        }
        return false;
    }

    private Method getForceStopPackageMethod() throws NoSuchMethodException {
        if (forceStopPackageMethod == null) {
            forceStopPackageMethod = manager.getClass().getMethod("forceStopPackage", String.class, int.class);
        }
        return forceStopPackageMethod;
    }

    public void forceStopPackage(String packageName) {
        try {
            Method method = getForceStopPackageMethod();
            method.invoke(manager, packageName, -2);
        } catch (Throwable e) {
            // ignore
        }
    }
}
