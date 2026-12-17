package com.ai.assistance.shower;

import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyEvent;
import android.view.MotionEvent;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;

class InputController {

    private static final String TAG = "ShowerInput";

    private static final float DEFAULT_TAP_POSITION_JITTER_PX = 1.5f;
    private static final float DEFAULT_MOVE_POSITION_JITTER_PX = 1.0f;
    private static final float DEFAULT_PRESSURE_JITTER = 0.06f;
    private static final float DEFAULT_SIZE_JITTER = 0.06f;
    private static final long DEFAULT_TAP_UP_DELAY_MIN_MS = 25L;
    private static final long DEFAULT_TAP_UP_DELAY_MAX_MS = 60L;
    private static final long DEFAULT_SWIPE_DURATION_JITTER_MS = 45L;
    private static final int DEFAULT_SWIPE_STEPS_MIN = 8;
    private static final int DEFAULT_SWIPE_STEPS_MAX = 14;
    private static final long SLEEP_SLICE_MS = 12L;
    private static final int KEY_EVENT_FLAG_CANCELED = 0x20;

    enum InjectionStatus {
        ACCEPTED,
        REJECTED_BEFORE_SEND,
        REJECTED_BY_SYSTEM,
        OUTCOME_UNKNOWN,
        REVOKED
    }

    interface RevokeToken {
        boolean isRevoked();
    }

    static final RevokeToken NEVER_REVOKED = () -> false;

    static final class InjectionOutcome {
        final InjectionStatus status;
        final String reasonCode;
        final String message;
        final int boundDisplayId;
        final int eventsSent;
        final String firstFailureStage;
        final float requestedX;
        final float requestedY;
        final float emittedX;
        final float emittedY;
        final float requestedEndX;
        final float requestedEndY;
        final float emittedEndX;
        final float emittedEndY;
        final long dispatchedAtUptimeMs;
        final long completedAtUptimeMs;

        InjectionOutcome(
                InjectionStatus status,
                String reasonCode,
                String message,
                int boundDisplayId,
                int eventsSent,
                String firstFailureStage,
                float requestedX,
                float requestedY,
                float emittedX,
                float emittedY,
                float requestedEndX,
                float requestedEndY,
                float emittedEndX,
                float emittedEndY,
                long dispatchedAtUptimeMs,
                long completedAtUptimeMs
        ) {
            this.status = status;
            this.reasonCode = reasonCode;
            this.message = message;
            this.boundDisplayId = boundDisplayId;
            this.eventsSent = eventsSent;
            this.firstFailureStage = firstFailureStage;
            this.requestedX = requestedX;
            this.requestedY = requestedY;
            this.emittedX = emittedX;
            this.emittedY = emittedY;
            this.requestedEndX = requestedEndX;
            this.requestedEndY = requestedEndY;
            this.emittedEndX = emittedEndX;
            this.emittedEndY = emittedEndY;
            this.dispatchedAtUptimeMs = dispatchedAtUptimeMs;
            this.completedAtUptimeMs = completedAtUptimeMs;
        }

        boolean isAccepted() {
            return status == InjectionStatus.ACCEPTED;
        }
    }

    private static final class SingleEventResult {
        final InjectionStatus status;
        final String reasonCode;
        final String message;

        SingleEventResult(InjectionStatus status, String reasonCode, String message) {
            this.status = status;
            this.reasonCode = reasonCode;
            this.message = message;
        }

        boolean isAccepted() {
            return status == InjectionStatus.ACCEPTED;
        }
    }

    private final Random random = new Random();

    private volatile boolean fuzzingEnabled = true;
    private volatile float tapPositionJitterPx = DEFAULT_TAP_POSITION_JITTER_PX;
    private volatile float movePositionJitterPx = DEFAULT_MOVE_POSITION_JITTER_PX;
    private volatile float pressureJitter = DEFAULT_PRESSURE_JITTER;
    private volatile float sizeJitter = DEFAULT_SIZE_JITTER;
    private volatile long tapUpDelayMinMs = DEFAULT_TAP_UP_DELAY_MIN_MS;
    private volatile long tapUpDelayMaxMs = DEFAULT_TAP_UP_DELAY_MAX_MS;
    private volatile long swipeDurationJitterMs = DEFAULT_SWIPE_DURATION_JITTER_MS;
    private volatile int swipeStepsMin = DEFAULT_SWIPE_STEPS_MIN;
    private volatile int swipeStepsMax = DEFAULT_SWIPE_STEPS_MAX;

    private final Object inputManager;
    private final Method injectInputEventMethod;
    private final Method setDisplayIdMethod;
    private volatile int displayId;
    private volatile boolean allowPrimaryDisplay = false;
    private volatile int displayWidth = 0;
    private volatile int displayHeight = 0;

    private final Object pointerStateLock = new Object();
    private final AtomicLong gestureSeq = new AtomicLong(0L);
    private boolean touchActive;
    private long activeGestureId;
    private boolean activeGestureCancelled;
    private long touchDownTime;
    private float lastTouchX;
    private float lastTouchY;

    InputController() {
        try {
            Object resolvedManager = null;
            Method resolvedInjectMethod = null;
            // Android 14+ (API 34+) 将单实例入口移至 InputManagerGlobal，优先适配并在旧系统回退 InputManager。
            for (String className : new String[] {
                    "android.hardware.input.InputManagerGlobal",
                    "android.hardware.input.InputManager"
            }) {
                try {
                    Class<?> clazz = Class.forName(className);
                    Method getInstance = clazz.getDeclaredMethod("getInstance");
                    getInstance.setAccessible(true);
                    Object instance = getInstance.invoke(null);
                    if (instance != null) {
                        Method injectMethod = clazz.getDeclaredMethod("injectInputEvent", InputEvent.class, int.class);
                        injectMethod.setAccessible(true);
                        resolvedManager = instance;
                        resolvedInjectMethod = injectMethod;
                        Main.logToFile("InputController bound to " + className, null);
                        break;
                    }
                } catch (Throwable ignored) {
                    // Try next candidate
                }
            }
            if (resolvedManager == null || resolvedInjectMethod == null) {
                throw new IllegalStateException("Neither InputManagerGlobal nor InputManager is available");
            }
            inputManager = resolvedManager;
            injectInputEventMethod = resolvedInjectMethod;

            Method m;
            try {
                m = InputEvent.class.getMethod("setDisplayId", int.class);
            } catch (NoSuchMethodException e) {
                m = null;
            }
            setDisplayIdMethod = m;
            displayId = -1;
            Main.logToFile("InputController initialized, setDisplayIdMethod=" + (setDisplayIdMethod != null), null);
        } catch (Exception e) {
            throw new RuntimeException("Init InputController failed", e);
        }
    }

    void setAllowPrimaryDisplay(boolean allow) {
        this.allowPrimaryDisplay = allow;
    }

    void setDisplayBounds(int width, int height) {
        this.displayWidth = Math.max(0, width);
        this.displayHeight = Math.max(0, height);
    }

    void setDisplayId(int displayId) {
        this.displayId = displayId;
        Main.logToFile("InputController.setDisplayId: " + displayId, null);
    }

    int getDisplayId() {
        return displayId;
    }

    boolean canBindVirtualDisplay() {
        return setDisplayIdMethod != null;
    }

    void setFuzzingEnabled(boolean enabled) {
        fuzzingEnabled = enabled;
        Main.logToFile("InputController.setFuzzingEnabled: " + enabled, null);
    }

    private float clamp(float v, float min, float max) {
        return v < min ? min : (v > max ? max : v);
    }

    private float clampX(float x) {
        if (!Float.isFinite(x)) return 0f;
        int w = displayWidth;
        if (w > 0) {
            return clamp(x, 0f, (float) (w - 1));
        }
        return Math.max(0f, x);
    }

    private float clampY(float y) {
        if (!Float.isFinite(y)) return 0f;
        int h = displayHeight;
        if (h > 0) {
            return clamp(y, 0f, (float) (h - 1));
        }
        return Math.max(0f, y);
    }

    private boolean isCoordinateInBounds(float x, float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) return false;
        if (x < 0f || y < 0f) return false;
        int w = displayWidth;
        int h = displayHeight;
        if (w > 0 && x >= w) return false;
        if (h > 0 && y >= h) return false;
        return true;
    }

    private float nextFloat(float min, float max) {
        if (max <= min) return min;
        return min + (random.nextFloat() * (max - min));
    }

    private long nextLong(long min, long max) {
        if (max <= min) return min;
        double r = random.nextDouble();
        return min + (long) Math.floor(r * (double) (max - min + 1));
    }

    private float jitter(float value, float range) {
        if (range <= 0f) return value;
        return value + nextFloat(-range, range);
    }

    private float randomPressure() {
        float base = 1.0f;
        float p = fuzzingEnabled ? jitter(base, pressureJitter) : base;
        return clamp(p, 0.05f, 1.0f);
    }

    private float randomSize() {
        float base = 1.0f;
        float s = fuzzingEnabled ? jitter(base, sizeJitter) : base;
        return clamp(s, 0.05f, 1.0f);
    }

    private static float smoothstep(float t) {
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        return t * t * (3f - 2f * t);
    }

    /**
     * 强制验证并绑定目标 displayId 后执行单次事件注入。
     * 虚拟屏（displayId > 0）缺失 setDisplayId 方法或绑定抛出异常时在调用 injectInputEvent 前立即终止，确保零误屏注入；
     * displayId <= 0 仅在显式授权 allowPrimaryDisplay=true 的主屏控制器上允许发送。
     */
    private SingleEventResult injectSingleEvent(InputEvent event) {
        int targetDisplayId = displayId;
        if (targetDisplayId < 0) {
            return new SingleEventResult(
                    InjectionStatus.REJECTED_BEFORE_SEND,
                    "UNBOUND_TARGET_DISPLAY",
                    "输入控制器未绑定合法目标屏幕，已阻止注入。"
            );
        }
        if (targetDisplayId == 0 && !allowPrimaryDisplay) {
            return new SingleEventResult(
                    InjectionStatus.REJECTED_BEFORE_SEND,
                    "PRIMARY_DISPLAY_FORBIDDEN",
                    "虚拟屏输入控制器禁止向主屏(displayId=0)发送事件。"
            );
        }
        if (targetDisplayId > 0) {
            if (setDisplayIdMethod == null) {
                Log.e(TAG, "setDisplayIdMethod unavailable; refusing virtual display injection");
                Main.logToFile("InputController refused injection: setDisplayIdMethod is null for displayId=" + targetDisplayId, null);
                return new SingleEventResult(
                        InjectionStatus.REJECTED_BEFORE_SEND,
                        "DISPLAY_BINDING_UNAVAILABLE",
                        "系统不支持 InputEvent.setDisplayId，已拒绝虚拟屏注入以防止误触主屏。"
                );
            }
            try {
                setDisplayIdMethod.invoke(event, targetDisplayId);
            } catch (InvocationTargetException e) {
                Throwable cause = e.getCause() != null ? e.getCause() : e;
                Log.e(TAG, "setDisplayId failed", cause);
                Main.logToFile("InputController.setDisplayId failed: " + cause.getMessage(), cause);
                return new SingleEventResult(
                        InjectionStatus.REJECTED_BEFORE_SEND,
                        "DISPLAY_BINDING_FAILED",
                        "绑定虚拟屏目标 ID 失败，已终止注入: " + cause.getMessage()
                );
            } catch (Throwable t) {
                Log.e(TAG, "setDisplayId failed", t);
                Main.logToFile("InputController.setDisplayId failed: " + t.getMessage(), t);
                return new SingleEventResult(
                        InjectionStatus.REJECTED_BEFORE_SEND,
                        "DISPLAY_BINDING_FAILED",
                        "绑定虚拟屏目标 ID 失败，已终止注入: " + t.getMessage()
                );
            }
        }

        try {
            Object raw = injectInputEventMethod.invoke(inputManager, event, 0);
            boolean ok = Boolean.TRUE.equals(raw);
            if (!ok) {
                Log.e(TAG, "inject returned false");
                Main.logToFile("InputController.inject returned false for display=" + targetDisplayId, null);
                return new SingleEventResult(
                        InjectionStatus.REJECTED_BY_SYSTEM,
                        "INJECT_RETURNED_FALSE",
                        "系统输入服务拒绝受理该事件。"
                );
            }
            return new SingleEventResult(InjectionStatus.ACCEPTED, null, "事件已被系统受理。");
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            if (cause instanceof SecurityException) {
                String msg = cause.getMessage();
                Log.e(TAG, "inject SecurityException: " + msg, cause);
                Main.logToFile("InputController.inject SecurityException: " + msg, cause);
                return new SingleEventResult(
                        InjectionStatus.REJECTED_BY_SYSTEM,
                        "SECURITY_EXCEPTION",
                        "系统权限拒绝注入输入事件: " + (msg != null ? msg : "SecurityException")
                );
            }
            Log.e(TAG, "inject InvocationTargetException", cause);
            Main.logToFile("InputController.inject InvocationTargetException: " + cause.getMessage(), cause);
            return new SingleEventResult(
                    InjectionStatus.REJECTED_BY_SYSTEM,
                    "INJECT_EXCEPTION",
                    "系统输入注入抛出异常: " + cause.getClass().getSimpleName()
            );
        } catch (Throwable t) {
            Log.e(TAG, "inject failed", t);
            Main.logToFile("InputController.inject failed: " + t.getMessage(), t);
            return new SingleEventResult(
                    InjectionStatus.REJECTED_BY_SYSTEM,
                    "INJECT_FAILED",
                    "输入注入异常: " + t.getClass().getSimpleName()
            );
        }
    }

    private boolean isGestureRevoked(long gestureId, RevokeToken token) {
        if (token != null && token.isRevoked()) {
            return true;
        }
        synchronized (pointerStateLock) {
            return activeGestureId != gestureId || activeGestureCancelled || !touchActive;
        }
    }

    private boolean sleepInterruptibly(long millis, long gestureId, RevokeToken token) {
        if (millis <= 0L) {
            return !isGestureRevoked(gestureId, token);
        }
        long end = SystemClock.uptimeMillis() + millis;
        while (true) {
            if (isGestureRevoked(gestureId, token)) {
                return false;
            }
            long rem = end - SystemClock.uptimeMillis();
            if (rem <= 0L) {
                return !isGestureRevoked(gestureId, token);
            }
            long chunk = Math.min(rem, SLEEP_SLICE_MS);
            try {
                Thread.sleep(chunk);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }

    private boolean cancelGestureIfActive(long gestureId) {
        long dt;
        float cx;
        float cy;
        synchronized (pointerStateLock) {
            if (!touchActive || activeGestureId != gestureId) {
                return false;
            }
            touchActive = false;
            activeGestureCancelled = true;
            dt = touchDownTime > 0L ? touchDownTime : SystemClock.uptimeMillis();
            cx = lastTouchX;
            cy = lastTouchY;
        }
        return emitCancelEvent(dt, cx, cy);
    }

    private boolean emitCancelEvent(long downTime, float x, float y) {
        long now = SystemClock.uptimeMillis();
        long dt = downTime > 0L ? downTime : now;
        MotionEvent cancel = MotionEvent.obtain(
                dt,
                Math.max(dt, now),
                MotionEvent.ACTION_CANCEL,
                clampX(x),
                clampY(y),
                0f,
                0f,
                0,
                1.0f,
                1.0f,
                0,
                0
        );
        try {
            cancel.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            SingleEventResult res = injectSingleEvent(cancel);
            return res.isAccepted();
        } finally {
            cancel.recycle();
        }
    }

    void injectKey(int keyCode) {
        injectKeyResult(keyCode, 0, NEVER_REVOKED);
    }

    void injectKeyWithMeta(int keyCode, int metaState) {
        injectKeyResult(keyCode, metaState, NEVER_REVOKED);
    }

    InjectionOutcome injectKeyResult(int keyCode, int metaState, RevokeToken revokeToken) {
        long dispatchedAt = SystemClock.uptimeMillis();
        int boundDisplay = displayId;
        if (revokeToken != null && revokeToken.isRevoked()) {
            return new InjectionOutcome(
                    InjectionStatus.REVOKED, "REVOKED_BEFORE_SEND", "控制权已撤销，未发送按键。",
                    boundDisplay, 0, "PRE_DOWN", -1f, -1f, -1f, -1f, -1f, -1f, -1f, -1f,
                    dispatchedAt, SystemClock.uptimeMillis()
            );
        }
        if (keyCode <= 0) {
            return new InjectionOutcome(
                    InjectionStatus.REJECTED_BEFORE_SEND, "INVALID_KEYCODE", "无效的按键码。",
                    boundDisplay, 0, "VALIDATE", -1f, -1f, -1f, -1f, -1f, -1f, -1f, -1f,
                    dispatchedAt, SystemClock.uptimeMillis()
            );
        }

        long now = SystemClock.uptimeMillis();
        KeyEvent down = new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, metaState);
        down.setSource(InputDevice.SOURCE_KEYBOARD);
        SingleEventResult downRes = injectSingleEvent(down);
        if (!downRes.isAccepted()) {
            return new InjectionOutcome(
                    downRes.status, downRes.reasonCode, downRes.message,
                    boundDisplay, 0, "KEY_DOWN", -1f, -1f, -1f, -1f, -1f, -1f, -1f, -1f,
                    dispatchedAt, SystemClock.uptimeMillis()
            );
        }

        if (revokeToken != null && revokeToken.isRevoked()) {
            long cancelTime = Math.max(now, SystemClock.uptimeMillis());
            KeyEvent canceledUp = createCanceledKeyUp(now, cancelTime, keyCode, metaState);
            injectSingleEvent(canceledUp);
            return new InjectionOutcome(
                    InjectionStatus.REVOKED, "REVOKED_MID_KEY", "按键按下后控制权被撤销，已尝试发送取消抬起。",
                    boundDisplay, 1, "KEY_UP", -1f, -1f, -1f, -1f, -1f, -1f, -1f, -1f,
                    dispatchedAt, SystemClock.uptimeMillis()
            );
        }

        long upTime = Math.max(now, SystemClock.uptimeMillis());
        KeyEvent up = new KeyEvent(now, upTime, KeyEvent.ACTION_UP, keyCode, 0, metaState);
        up.setSource(InputDevice.SOURCE_KEYBOARD);
        SingleEventResult upRes = injectSingleEvent(up);
        if (!upRes.isAccepted()) {
            KeyEvent canceledUp = createCanceledKeyUp(now, Math.max(upTime, SystemClock.uptimeMillis()), keyCode, metaState);
            injectSingleEvent(canceledUp);
            return new InjectionOutcome(
                    InjectionStatus.OUTCOME_UNKNOWN, "PARTIAL_KEY_UP_FAILED",
                    "按键按下已发送但抬起阶段被拒绝，结果待确认。",
                    boundDisplay, 1, "KEY_UP", -1f, -1f, -1f, -1f, -1f, -1f, -1f, -1f,
                    dispatchedAt, SystemClock.uptimeMillis()
            );
        }

        return new InjectionOutcome(
                InjectionStatus.ACCEPTED, null, "按键事件序列已被系统受理。",
                boundDisplay, 2, null, -1f, -1f, -1f, -1f, -1f, -1f, -1f, -1f,
                dispatchedAt, SystemClock.uptimeMillis()
        );
    }

    private static KeyEvent createCanceledKeyUp(long downTime, long eventTime, int keyCode, int metaState) {
        try {
            java.lang.reflect.Constructor<KeyEvent> ctor = KeyEvent.class.getConstructor(
                    long.class, long.class, int.class, int.class, int.class,
                    int.class, int.class, int.class, int.class, int.class
            );
            return ctor.newInstance(
                    downTime, eventTime, KeyEvent.ACTION_UP, keyCode, 0, metaState,
                    0, 0, KEY_EVENT_FLAG_CANCELED, InputDevice.SOURCE_KEYBOARD
            );
        } catch (Throwable ignored) {
            KeyEvent fallback = new KeyEvent(downTime, eventTime, KeyEvent.ACTION_UP, keyCode, 0, metaState);
            fallback.setSource(InputDevice.SOURCE_KEYBOARD);
            return fallback;
        }
    }

    void injectTap(float x, float y) {
        injectTapResult(x, y, NEVER_REVOKED);
    }

    InjectionOutcome injectTapResult(float x, float y, RevokeToken revokeToken) {
        long dispatchedAt = SystemClock.uptimeMillis();
        int boundDisplay = displayId;
        if (revokeToken != null && revokeToken.isRevoked()) {
            return new InjectionOutcome(
                    InjectionStatus.REVOKED, "REVOKED_BEFORE_SEND", "控制权已撤销，未发送点击。",
                    boundDisplay, 0, "PRE_DOWN", x, y, x, y, x, y, x, y,
                    dispatchedAt, SystemClock.uptimeMillis()
            );
        }
        if (!isCoordinateInBounds(x, y)) {
            return new InjectionOutcome(
                    InjectionStatus.REJECTED_BEFORE_SEND, "COORDINATE_OUT_OF_BOUNDS", "点击坐标超出目标屏幕范围。",
                    boundDisplay, 0, "VALIDATE", x, y, x, y, x, y, x, y,
                    dispatchedAt, SystemClock.uptimeMillis()
            );
        }

        float px = clampX(fuzzingEnabled ? jitter(x, tapPositionJitterPx) : x);
        float py = clampY(fuzzingEnabled ? jitter(y, tapPositionJitterPx) : y);
        float pressure = randomPressure();
        float size = randomSize();

        long delayMin = Math.max(0L, tapUpDelayMinMs);
        long delayMax = Math.max(delayMin, tapUpDelayMaxMs);
        long pressDuration = Math.min(fuzzingEnabled ? nextLong(delayMin, delayMax) : 30L, 120L);
        long downTime = SystemClock.uptimeMillis();
        long gid = gestureSeq.incrementAndGet();

        // 先登记活动触点状态（使 DOWN 回调期或并发撤销能立即感知），若 DOWN 被拒立即回滚。
        synchronized (pointerStateLock) {
            touchActive = true;
            activeGestureId = gid;
            activeGestureCancelled = false;
            touchDownTime = downTime;
            lastTouchX = px;
            lastTouchY = py;
        }

        MotionEvent down = MotionEvent.obtain(
                downTime, downTime, MotionEvent.ACTION_DOWN,
                px, py, pressure, size, 0, 1.0f, 1.0f, 0, 0
        );
        SingleEventResult downRes;
        try {
            down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            downRes = injectSingleEvent(down);
        } finally {
            down.recycle();
        }
        if (!downRes.isAccepted()) {
            synchronized (pointerStateLock) {
                if (activeGestureId == gid) {
                    touchActive = false;
                }
            }
            return new InjectionOutcome(
                    downRes.status, downRes.reasonCode, downRes.message,
                    boundDisplay, 0, "ACTION_DOWN", x, y, px, py, x, y, px, py,
                    dispatchedAt, SystemClock.uptimeMillis()
            );
        }

        if (!sleepInterruptibly(pressDuration, gid, revokeToken)) {
            cancelGestureIfActive(gid);
            return new InjectionOutcome(
                    InjectionStatus.REVOKED, "REVOKED_MID_TAP", "点击保持阶段控制权已撤销，已发送取消事件。",
                    boundDisplay, 1, "PRE_UP", x, y, px, py, x, y, px, py,
                    dispatchedAt, SystemClock.uptimeMillis()
            );
        }

        // 原子争抢 UP 终态：若撤销已抢先执行 CANCEL，则绝不补发 UP。
        synchronized (pointerStateLock) {
            if (!touchActive || activeGestureId != gid || activeGestureCancelled || (revokeToken != null && revokeToken.isRevoked())) {
                boolean needCancel = touchActive && activeGestureId == gid;
                if (needCancel) {
                    touchActive = false;
                    activeGestureCancelled = true;
                }
                if (needCancel) {
                    emitCancelEvent(downTime, px, py);
                }
                return new InjectionOutcome(
                        InjectionStatus.REVOKED, "REVOKED_BEFORE_UP", "抬起前控制权已撤销，已阻止补发 UP。",
                        boundDisplay, 1, "PRE_UP", x, y, px, py, x, y, px, py,
                        dispatchedAt, SystemClock.uptimeMillis()
                );
            }
            touchActive = false;
        }

        long upTime = Math.max(downTime, SystemClock.uptimeMillis());
        MotionEvent up = MotionEvent.obtain(
                downTime, upTime, MotionEvent.ACTION_UP,
                px, py, randomPressure(), randomSize(), 0, 1.0f, 1.0f, 0, 0
        );
        SingleEventResult upRes;
        try {
            up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            upRes = injectSingleEvent(up);
        } finally {
            up.recycle();
        }
        if (!upRes.isAccepted()) {
            emitCancelEvent(downTime, px, py);
            return new InjectionOutcome(
                    InjectionStatus.OUTCOME_UNKNOWN, "PARTIAL_TAP_UP_FAILED",
                    "点击按下已发送但抬起失败，已尽力发送取消事件，结果待确认。",
                    boundDisplay, 1, "ACTION_UP", x, y, px, py, x, y, px, py,
                    dispatchedAt, SystemClock.uptimeMillis()
            );
        }

        return new InjectionOutcome(
                InjectionStatus.ACCEPTED, null, "点击事件序列已被系统受理。",
                boundDisplay, 2, null, x, y, px, py, x, y, px, py,
                dispatchedAt, SystemClock.uptimeMillis()
        );
    }

    void injectSwipe(float x1, float y1, float x2, float y2, long durationMs) {
        injectSwipeResult(x1, y1, x2, y2, durationMs, NEVER_REVOKED);
    }

    InjectionOutcome injectSwipeResult(float x1, float y1, float x2, float y2, long durationMs, RevokeToken revokeToken) {
        long dispatchedAt = SystemClock.uptimeMillis();
        int boundDisplay = displayId;
        if (revokeToken != null && revokeToken.isRevoked()) {
            return new InjectionOutcome(
                    InjectionStatus.REVOKED, "REVOKED_BEFORE_SEND", "控制权已撤销，未发送滑动/长按。",
                    boundDisplay, 0, "PRE_DOWN", x1, y1, x1, y1, x2, y2, x2, y2,
                    dispatchedAt, SystemClock.uptimeMillis()
            );
        }
        if (!isCoordinateInBounds(x1, y1) || !isCoordinateInBounds(x2, y2)) {
            return new InjectionOutcome(
                    InjectionStatus.REJECTED_BEFORE_SEND, "COORDINATE_OUT_OF_BOUNDS", "滑动或长按起终点坐标超出目标屏幕范围。",
                    boundDisplay, 0, "VALIDATE", x1, y1, x1, y1, x2, y2, x2, y2,
                    dispatchedAt, SystemClock.uptimeMillis()
            );
        }

        long baseDuration = Math.max(1L, Math.min(durationMs, 10_000L));
        long jitterMs = Math.max(0L, swipeDurationJitterMs);
        boolean isStationaryHold = Math.abs(x2 - x1) < 2f && Math.abs(y2 - y1) < 2f;
        long actualDuration = (fuzzingEnabled && !isStationaryHold)
                ? Math.max(1L, baseDuration + nextLong(-jitterMs, jitterMs))
                : baseDuration;

        int minSteps = Math.max(1, swipeStepsMin);
        int maxSteps = Math.max(minSteps, swipeStepsMax);
        int steps = isStationaryHold ? 2 : (fuzzingEnabled ? (int) nextLong(minSteps, maxSteps) : 10);
        if (steps < 1) steps = 1;

        float sx = clampX(fuzzingEnabled ? jitter(x1, tapPositionJitterPx) : x1);
        float sy = clampY(fuzzingEnabled ? jitter(y1, tapPositionJitterPx) : y1);
        float ex = isStationaryHold ? sx : clampX(fuzzingEnabled ? jitter(x2, tapPositionJitterPx) : x2);
        float ey = isStationaryHold ? sy : clampY(fuzzingEnabled ? jitter(y2, tapPositionJitterPx) : y2);

        long start = SystemClock.uptimeMillis();
        long gid = gestureSeq.incrementAndGet();
        synchronized (pointerStateLock) {
            touchActive = true;
            activeGestureId = gid;
            activeGestureCancelled = false;
            touchDownTime = start;
            lastTouchX = sx;
            lastTouchY = sy;
        }

        MotionEvent down = MotionEvent.obtain(
                start, start, MotionEvent.ACTION_DOWN,
                sx, sy, randomPressure(), randomSize(), 0, 1.0f, 1.0f, 0, 0
        );
        SingleEventResult downRes;
        try {
            down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            downRes = injectSingleEvent(down);
        } finally {
            down.recycle();
        }
        if (!downRes.isAccepted()) {
            synchronized (pointerStateLock) {
                if (activeGestureId == gid) {
                    touchActive = false;
                }
            }
            return new InjectionOutcome(
                    downRes.status, downRes.reasonCode, downRes.message,
                    boundDisplay, 0, "ACTION_DOWN", x1, y1, sx, sy, x2, y2, ex, ey,
                    dispatchedAt, SystemClock.uptimeMillis()
            );
        }

        int sentCount = 1;
        if (isGestureRevoked(gid, revokeToken)) {
            cancelGestureIfActive(gid);
            return new InjectionOutcome(
                    InjectionStatus.REVOKED, "REVOKED_AFTER_DOWN", "按下后控制权被撤销，已取消后续手势。",
                    boundDisplay, sentCount, "POST_DOWN", x1, y1, sx, sy, x2, y2, ex, ey,
                    dispatchedAt, SystemClock.uptimeMillis()
            );
        }

        for (int i = 1; i <= steps; i++) {
            float t = i / (float) steps;
            long targetTime = start + (long) (actualDuration * t);
            long remaining = targetTime - SystemClock.uptimeMillis();
            if (!sleepInterruptibly(remaining, gid, revokeToken)) {
                cancelGestureIfActive(gid);
                return new InjectionOutcome(
                        InjectionStatus.REVOKED, "REVOKED_MID_SWIPE", "手势进行中控制权已撤销，已中止并发送取消事件。",
                        boundDisplay, sentCount, "MOVE_" + i, x1, y1, sx, sy, x2, y2, ex, ey,
                        dispatchedAt, SystemClock.uptimeMillis()
                );
            }

            float te = smoothstep(t);
            float x = sx + (ex - sx) * te;
            float y = sy + (ey - sy) * te;
            if (fuzzingEnabled && !isStationaryHold) {
                float atten = 1f - Math.abs(2f * t - 1f);
                float jitterRange = movePositionJitterPx * atten;
                x = jitter(x, jitterRange);
                y = jitter(y, jitterRange);
            }
            x = clampX(x);
            y = clampY(y);

            synchronized (pointerStateLock) {
                if (!touchActive || activeGestureId != gid || activeGestureCancelled || (revokeToken != null && revokeToken.isRevoked())) {
                    boolean needCancel = touchActive && activeGestureId == gid;
                    if (needCancel) {
                        touchActive = false;
                        activeGestureCancelled = true;
                    }
                    if (needCancel) {
                        emitCancelEvent(start, lastTouchX, lastTouchY);
                    }
                    return new InjectionOutcome(
                            InjectionStatus.REVOKED, "REVOKED_BEFORE_MOVE", "滑动中控制权已撤销，已停止继续发送移动事件。",
                            boundDisplay, sentCount, "MOVE_" + i, x1, y1, sx, sy, x2, y2, ex, ey,
                            dispatchedAt, SystemClock.uptimeMillis()
                    );
                }
                lastTouchX = x;
                lastTouchY = y;
            }

            long eventTime = Math.max(start, SystemClock.uptimeMillis());
            MotionEvent move = MotionEvent.obtain(
                    start, eventTime, MotionEvent.ACTION_MOVE,
                    x, y, randomPressure(), randomSize(), 0, 1.0f, 1.0f, 0, 0
            );
            SingleEventResult moveRes;
            try {
                move.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                moveRes = injectSingleEvent(move);
            } finally {
                move.recycle();
            }
            if (!moveRes.isAccepted()) {
                cancelGestureIfActive(gid);
                return new InjectionOutcome(
                        InjectionStatus.OUTCOME_UNKNOWN, "PARTIAL_SWIPE_MOVE_FAILED",
                        "手势移动阶段被系统拒绝，已发送取消事件，结果待确认。",
                        boundDisplay, sentCount, "MOVE_" + i, x1, y1, sx, sy, x2, y2, ex, ey,
                        dispatchedAt, SystemClock.uptimeMillis()
                );
            }
            sentCount++;

            if (isGestureRevoked(gid, revokeToken)) {
                cancelGestureIfActive(gid);
                return new InjectionOutcome(
                        InjectionStatus.REVOKED, "REVOKED_AFTER_MOVE", "手势中触发撤销，已立即停止后续移动与抬起。",
                        boundDisplay, sentCount, "POST_MOVE_" + i, x1, y1, sx, sy, x2, y2, ex, ey,
                        dispatchedAt, SystemClock.uptimeMillis()
                );
            }
        }

        // 原子争抢 UP 终态
        synchronized (pointerStateLock) {
            if (!touchActive || activeGestureId != gid || activeGestureCancelled || (revokeToken != null && revokeToken.isRevoked())) {
                boolean needCancel = touchActive && activeGestureId == gid;
                if (needCancel) {
                    touchActive = false;
                    activeGestureCancelled = true;
                }
                if (needCancel) {
                    emitCancelEvent(start, lastTouchX, lastTouchY);
                }
                return new InjectionOutcome(
                        InjectionStatus.REVOKED, "REVOKED_BEFORE_UP", "抬起前控制权已撤销，已阻止发送 UP。",
                        boundDisplay, sentCount, "PRE_UP", x1, y1, sx, sy, x2, y2, ex, ey,
                        dispatchedAt, SystemClock.uptimeMillis()
                );
            }
            touchActive = false;
            lastTouchX = ex;
            lastTouchY = ey;
        }

        long upTime = Math.max(start, SystemClock.uptimeMillis());
        MotionEvent up = MotionEvent.obtain(
                start, upTime, MotionEvent.ACTION_UP,
                ex, ey, randomPressure(), randomSize(), 0, 1.0f, 1.0f, 0, 0
        );
        SingleEventResult upRes;
        try {
            up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            upRes = injectSingleEvent(up);
        } finally {
            up.recycle();
        }
        if (!upRes.isAccepted()) {
            emitCancelEvent(start, ex, ey);
            return new InjectionOutcome(
                    InjectionStatus.OUTCOME_UNKNOWN, "PARTIAL_SWIPE_UP_FAILED",
                    "手势抬起阶段被系统拒绝，已尝试发送取消事件，结果待确认。",
                    boundDisplay, sentCount, "ACTION_UP", x1, y1, sx, sy, x2, y2, ex, ey,
                    dispatchedAt, SystemClock.uptimeMillis()
            );
        }
        sentCount++;

        return new InjectionOutcome(
                InjectionStatus.ACCEPTED, null,
                isStationaryHold ? "长按事件序列已被系统受理。" : "滑动事件序列已被系统受理。",
                boundDisplay, sentCount, null, x1, y1, sx, sy, x2, y2, ex, ey,
                dispatchedAt, SystemClock.uptimeMillis()
        );
    }

    void injectTouchEventFull(
            int action,
            float x,
            float y,
            long downTime,
            long eventTime,
            float pressure,
            float size,
            int metaState,
            float xPrecision,
            float yPrecision,
            int deviceId,
            int edgeFlags
    ) {
        long dt = Math.max(0L, downTime);
        long et = Math.max(dt, eventTime);
        MotionEvent event = MotionEvent.obtain(
                dt, et, action, clampX(x), clampY(y),
                pressure, size, metaState, xPrecision, yPrecision, deviceId, edgeFlags
        );
        try {
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            injectSingleEvent(event);
        } finally {
            event.recycle();
        }
    }

    void touchDown(float x, float y) {
        long now = SystemClock.uptimeMillis();
        float cx = clampX(x);
        float cy = clampY(y);
        long gid = gestureSeq.incrementAndGet();
        synchronized (pointerStateLock) {
            touchDownTime = now;
            touchActive = true;
            activeGestureId = gid;
            activeGestureCancelled = false;
            lastTouchX = cx;
            lastTouchY = cy;
        }
        MotionEvent down = MotionEvent.obtain(
                now, now, MotionEvent.ACTION_DOWN,
                cx, cy, 1.0f, 1.0f, 0, 1.0f, 1.0f, 0, 0
        );
        try {
            down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            SingleEventResult res = injectSingleEvent(down);
            if (!res.isAccepted()) {
                synchronized (pointerStateLock) {
                    if (activeGestureId == gid) touchActive = false;
                }
            }
        } finally {
            down.recycle();
        }
    }

    void touchMove(float x, float y) {
        long dt;
        float cx = clampX(x);
        float cy = clampY(y);
        synchronized (pointerStateLock) {
            if (!touchActive) {
                dt = -1L;
            } else {
                dt = touchDownTime;
                lastTouchX = cx;
                lastTouchY = cy;
            }
        }
        if (dt < 0L) {
            touchDown(cx, cy);
            return;
        }
        long now = Math.max(dt, SystemClock.uptimeMillis());
        MotionEvent move = MotionEvent.obtain(
                dt, now, MotionEvent.ACTION_MOVE,
                cx, cy, 1.0f, 1.0f, 0, 1.0f, 1.0f, 0, 0
        );
        try {
            move.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            injectSingleEvent(move);
        } finally {
            move.recycle();
        }
    }

    void touchUp(float x, float y) {
        float cx = clampX(x);
        float cy = clampY(y);
        long dt;
        synchronized (pointerStateLock) {
            if (!touchActive) {
                dt = -1L;
            } else {
                dt = touchDownTime;
                touchActive = false;
                lastTouchX = cx;
                lastTouchY = cy;
            }
        }
        if (dt < 0L) {
            injectTapResult(cx, cy, NEVER_REVOKED);
            return;
        }
        long now = Math.max(dt, SystemClock.uptimeMillis());
        MotionEvent up = MotionEvent.obtain(
                dt, now, MotionEvent.ACTION_UP,
                cx, cy, 1.0f, 1.0f, 0, 1.0f, 1.0f, 0, 0
        );
        try {
            up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            injectSingleEvent(up);
        } finally {
            up.recycle();
        }
    }

    /**
     * 完整多指触控直转（保留 pointerId、压力、历史样本与取消事件），严格校验目标 displayId 绑定，绝不误注入主屏。
     */
    boolean injectRawMotionEvent(MotionEvent original) {
        if (original == null) {
            return false;
        }
        MotionEvent copy = MotionEvent.obtain(original);
        try {
            copy.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            int action = copy.getActionMasked();
            SingleEventResult res = injectSingleEvent(copy);
            if (!res.isAccepted()) {
                return false;
            }
            synchronized (pointerStateLock) {
                if (action == MotionEvent.ACTION_DOWN) {
                    touchActive = true;
                    activeGestureId = gestureSeq.incrementAndGet();
                    activeGestureCancelled = false;
                    touchDownTime = copy.getDownTime();
                    if (copy.getPointerCount() > 0) {
                        lastTouchX = copy.getX(0);
                        lastTouchY = copy.getY(0);
                    }
                } else if (action == MotionEvent.ACTION_MOVE && copy.getPointerCount() > 0) {
                    lastTouchX = copy.getX(0);
                    lastTouchY = copy.getY(0);
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    touchActive = false;
                }
            }
            return true;
        } catch (Throwable t) {
            Main.logToFile("InputController.injectRawMotionEvent failed: " + t.getMessage(), t);
            return false;
        } finally {
            copy.recycle();
        }
    }

    /**
     * 在暂停/接管/停止撤销路径中释放尚未抬起的触点（覆盖人工触摸与 AI 合成点击/长按/滑动），
     * 保证至多发送一次 ACTION_CANCEL 且绝不被长按或滑动等待阻塞。
     */
    boolean cancelActiveTouch() {
        long dt;
        float cx;
        float cy;
        synchronized (pointerStateLock) {
            if (!touchActive) {
                return false;
            }
            touchActive = false;
            activeGestureCancelled = true;
            dt = touchDownTime > 0L ? touchDownTime : SystemClock.uptimeMillis();
            cx = lastTouchX;
            cy = lastTouchY;
        }
        emitCancelEvent(dt, cx, cy);
        return true;
    }
}
