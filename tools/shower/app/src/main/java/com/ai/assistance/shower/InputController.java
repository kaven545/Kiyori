package com.ai.assistance.shower;

import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyEvent;
import android.view.MotionEvent;
import java.lang.reflect.Method;
import java.util.Random;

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
    private int displayId;
    private boolean touchActive;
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
            displayId = 0;
            Main.logToFile("InputController initialized, setDisplayIdMethod=" + (setDisplayIdMethod != null), null);
        } catch (Exception e) {
            throw new RuntimeException("Init InputController failed", e);
        }
    }

    void setDisplayId(int displayId) {
        this.displayId = displayId;
        Main.logToFile("InputController.setDisplayId: " + displayId, null);
    }

    void setFuzzingEnabled(boolean enabled) {
        fuzzingEnabled = enabled;
        Main.logToFile("InputController.setFuzzingEnabled: " + enabled, null);
    }

    private float clamp(float v, float min, float max) {
        return v < min ? min : (v > max ? max : v);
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

    private void inject(InputEvent event) {
        try {
            int currentDisplayId = displayId;
            if (setDisplayIdMethod != null && currentDisplayId != 0) {
                try {
                    setDisplayIdMethod.invoke(event, currentDisplayId);
                } catch (Exception e) {
                    Log.e(TAG, "setDisplayId failed", e);
                    Main.logToFile("InputController.setDisplayId failed: " + e.getMessage(), e);
                }
            }

            boolean ok;
            try {
                ok = (Boolean) injectInputEventMethod.invoke(inputManager, event, 0);
            } catch (java.lang.reflect.InvocationTargetException e) {
                Throwable cause = e.getCause();
                if (cause instanceof SecurityException) {
                    String msg = cause.getMessage();
                    Log.e(TAG, "inject SecurityException: " + msg, cause);
                    Main.logToFile("InputController.inject SecurityException: " + msg, cause);
                } else {
                    Log.e(TAG, "inject InvocationTargetException", e);
                    Main.logToFile("InputController.inject InvocationTargetException: " + e.getMessage(), e);
                }
                return;
            }

            if (!ok) {
                Log.e(TAG, "inject returned false");
                Main.logToFile("InputController.inject returned false for event=" + event, null);
            }
        } catch (Exception e) {
            Log.e(TAG, "inject failed", e);
            Main.logToFile("InputController.inject failed: " + e.getMessage(), e);
        }
    }

    void injectKey(int keyCode) {
        injectKeyWithMeta(keyCode, 0);
    }

    void injectKeyWithMeta(int keyCode, int metaState) {
        long now = SystemClock.uptimeMillis();
        KeyEvent down = new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, metaState);
        down.setSource(InputDevice.SOURCE_KEYBOARD);
        inject(down);

        KeyEvent up = new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, metaState);
        up.setSource(InputDevice.SOURCE_KEYBOARD);
        inject(up);
    }

    private static void sleepQuietly(long millis) {
        if (millis <= 0L) return;
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    void injectTap(float x, float y) {
        float px = fuzzingEnabled ? jitter(x, tapPositionJitterPx) : x;
        float py = fuzzingEnabled ? jitter(y, tapPositionJitterPx) : y;
        float pressure = randomPressure();
        float size = randomSize();

        long delayMin = Math.max(0L, tapUpDelayMinMs);
        long delayMax = Math.max(delayMin, tapUpDelayMaxMs);
        long pressDuration = fuzzingEnabled ? nextLong(delayMin, delayMax) : 30L;
        long downTime = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(
                downTime,
                downTime,
                MotionEvent.ACTION_DOWN,
                px,
                py,
                pressure,
                size,
                0,
                1.0f,
                1.0f,
                0,
                0
        );
        try {
            down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            inject(down);
        } finally {
            down.recycle();
        }

        sleepQuietly(Math.min(pressDuration, 120L));

        long upTime = SystemClock.uptimeMillis();
        MotionEvent up = MotionEvent.obtain(
                downTime,
                Math.max(downTime, upTime),
                MotionEvent.ACTION_UP,
                px,
                py,
                randomPressure(),
                randomSize(),
                0,
                1.0f,
                1.0f,
                0,
                0
        );
        try {
            up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            inject(up);
        } finally {
            up.recycle();
        }
    }

    void injectSwipe(float x1, float y1, float x2, float y2, long durationMs) {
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

        float sx = fuzzingEnabled ? jitter(x1, tapPositionJitterPx) : x1;
        float sy = fuzzingEnabled ? jitter(y1, tapPositionJitterPx) : y1;
        float ex = isStationaryHold ? sx : (fuzzingEnabled ? jitter(x2, tapPositionJitterPx) : x2);
        float ey = isStationaryHold ? sy : (fuzzingEnabled ? jitter(y2, tapPositionJitterPx) : y2);

        // 按真实时钟节奏发送 DOWN -> MOVE -> UP，保证列表滚动速度与 800ms 长按均能被系统正确识别。
        long start = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(
                start,
                start,
                MotionEvent.ACTION_DOWN,
                sx,
                sy,
                randomPressure(),
                randomSize(),
                0,
                1.0f,
                1.0f,
                0,
                0
        );
        try {
            down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            inject(down);
        } finally {
            down.recycle();
        }

        for (int i = 1; i <= steps; i++) {
            float t = i / (float) steps;
            long targetTime = start + (long) (actualDuration * t);
            long remaining = targetTime - SystemClock.uptimeMillis();
            if (remaining > 0L) {
                sleepQuietly(remaining);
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

            long eventTime = Math.max(start, SystemClock.uptimeMillis());
            MotionEvent move = MotionEvent.obtain(
                    start,
                    eventTime,
                    MotionEvent.ACTION_MOVE,
                    x,
                    y,
                    randomPressure(),
                    randomSize(),
                    0,
                    1.0f,
                    1.0f,
                    0,
                    0
            );
            try {
                move.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                inject(move);
            } finally {
                move.recycle();
            }
        }

        long upTime = Math.max(start, SystemClock.uptimeMillis());
        MotionEvent up = MotionEvent.obtain(
                start,
                upTime,
                MotionEvent.ACTION_UP,
                ex,
                ey,
                randomPressure(),
                randomSize(),
                0,
                1.0f,
                1.0f,
                0,
                0
        );
        try {
            up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            inject(up);
        } finally {
            up.recycle();
        }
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
                dt,
                et,
                action,
                x,
                y,
                pressure,
                size,
                metaState,
                xPrecision,
                yPrecision,
                deviceId,
                edgeFlags
        );
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        inject(event);
    }

    void touchDown(float x, float y) {
        long now = SystemClock.uptimeMillis();
        touchDownTime = now;
        touchActive = true;
        lastTouchX = x;
        lastTouchY = y;
        MotionEvent down = MotionEvent.obtain(
                touchDownTime,
                now,
                MotionEvent.ACTION_DOWN,
                x,
                y,
                1.0f,
                1.0f,
                0,
                1.0f,
                1.0f,
                0,
                0
        );
        down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        inject(down);
    }

    void touchMove(float x, float y) {
        if (!touchActive) {
            // If move is received without a prior down, start a new sequence.
            touchDown(x, y);
            return;
        }
        long now = SystemClock.uptimeMillis();
        MotionEvent move = MotionEvent.obtain(
                touchDownTime,
                now,
                MotionEvent.ACTION_MOVE,
                x,
                y,
                1.0f,
                1.0f,
                0,
                1.0f,
                1.0f,
                0,
                0
        );
        move.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        inject(move);
    }

    void touchUp(float x, float y) {
        if (!touchActive) {
            // No active touch: fall back to a simple tap at this position.
            long now = SystemClock.uptimeMillis();
            MotionEvent down = MotionEvent.obtain(
                    now,
                    now,
                    MotionEvent.ACTION_DOWN,
                    x,
                    y,
                    1.0f,
                    1.0f,
                    0,
                    1.0f,
                    1.0f,
                    0,
                    0
            );
            down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            inject(down);
            MotionEvent up = MotionEvent.obtain(
                    now,
                    now,
                    MotionEvent.ACTION_UP,
                    x,
                    y,
                    1.0f,
                    1.0f,
                    0,
                    1.0f,
                    1.0f,
                    0,
                    0
            );
            up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            inject(up);
            return;
        }
        long now = SystemClock.uptimeMillis();
        MotionEvent up = MotionEvent.obtain(
                touchDownTime,
                now,
                MotionEvent.ACTION_UP,
                x,
                y,
                1.0f,
                1.0f,
                0,
                1.0f,
                1.0f,
                0,
                0
        );
        up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        inject(up);
        touchActive = false;
    }

    /**
     * 完整多指触控直转（保留 pointerId、压力、历史样本与取消事件），严格限定到本控制器绑定的 displayId。
     */
    boolean injectRawMotionEvent(MotionEvent original) {
        if (original == null) {
            return false;
        }
        MotionEvent copy = MotionEvent.obtain(original);
        try {
            copy.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            int action = copy.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                touchActive = true;
                touchDownTime = copy.getDownTime();
                lastTouchX = copy.getX(0);
                lastTouchY = copy.getY(0);
            } else if (action == MotionEvent.ACTION_MOVE && copy.getPointerCount() > 0) {
                lastTouchX = copy.getX(0);
                lastTouchY = copy.getY(0);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                touchActive = false;
            }
            int currentDisplayId = displayId;
            if (setDisplayIdMethod != null && currentDisplayId != 0) {
                setDisplayIdMethod.invoke(copy, currentDisplayId);
            }
            Object result = injectInputEventMethod.invoke(inputManager, copy, 0);
            return Boolean.TRUE.equals(result);
        } catch (Throwable t) {
            Main.logToFile("InputController.injectRawMotionEvent failed: " + t.getMessage(), t);
            return false;
        } finally {
            copy.recycle();
        }
    }

    /**
     * 在暂停/接管/停止撤销路径中释放尚未抬起的触点，防止在目标应用内残留按下状态。
     */
    boolean cancelActiveTouch() {
        if (!touchActive) {
            return false;
        }
        touchActive = false;
        long now = SystemClock.uptimeMillis();
        long dt = touchDownTime > 0 ? touchDownTime : now;
        MotionEvent cancel = MotionEvent.obtain(
                dt,
                Math.max(dt, now),
                MotionEvent.ACTION_CANCEL,
                lastTouchX,
                lastTouchY,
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
            inject(cancel);
            return true;
        } finally {
            cancel.recycle();
        }
    }
}
