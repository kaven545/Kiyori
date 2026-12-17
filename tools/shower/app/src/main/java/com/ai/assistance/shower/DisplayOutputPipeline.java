package com.ai.assistance.shower;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.view.Surface;
import com.ai.assistance.shower.device.DisplayInfo;
import com.ai.assistance.shower.shell.FakeContext;
import com.ai.assistance.shower.wrappers.ServiceManager;
import com.ai.assistance.shower.wrappers.WindowManager;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Shower V2 虚拟屏输出管线：
 * 1. 常驻零拷贝 GPU ImageReader 消费（收起小窗时 0 编码功耗，应用不休眠）；
 * 2. API 33+ 逐屏 WakeLock + 逐屏本地 IME 策略；
 * 3. API 34+ IWindowManager.captureDisplay / API 31-33 mirrorDisplay+captureLayers 零抖动静态截屏；
 * 4. 按需启停 H.264 编码预览与 M5 实验 API 31+ 宿主 Surface 零拷贝直投镜像。
 */
final class DisplayOutputPipeline {

    private static final int CODEC_SIZE_ALIGNMENT = 16;
    private static final int DEFAULT_BIT_RATE = 3_000_000;

    private static final int VIRTUAL_DISPLAY_FLAG_PUBLIC = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC;
    private static final int VIRTUAL_DISPLAY_FLAG_PRESENTATION = DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION;
    private static final int VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY = DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY;
    private static final int VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR = DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR;
    private static final int VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH = 1 << 6;
    private static final int VIRTUAL_DISPLAY_FLAG_ROTATES_WITH_CONTENT = 1 << 7;
    private static final int VIRTUAL_DISPLAY_FLAG_DESTROY_CONTENT_ON_REMOVAL = 1 << 8;
    private static final int VIRTUAL_DISPLAY_FLAG_TRUSTED = 1 << 10;
    private static final int VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP = 1 << 11;
    private static final int VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED = 1 << 12;
    private static final int VIRTUAL_DISPLAY_FLAG_TOUCH_FEEDBACK_DISABLED = 1 << 13;
    private static final int VIRTUAL_DISPLAY_FLAG_OWN_FOCUS = 1 << 14;

    final int displayId;
    final int width;
    final int height;
    final int dpi;
    final int bitrate;
    final boolean perDisplayWakeLockActive;
    final boolean localImeConfigured;
    final boolean zeroJitterCaptureSupported;
    final boolean nativeMirrorSupported;

    private final Object lock = new Object();
    private final AtomicBoolean released = new AtomicBoolean(false);
    private final AtomicLong geometryRevision = new AtomicLong(1L);
    private volatile int lastObservedRotation = 0;
    private volatile int currentLogicalWidth;
    private volatile int currentLogicalHeight;

    private final VirtualDisplay virtualDisplay;
    private final HandlerThread drainThread;
    private final Handler drainHandler;
    private final ImageReader permanentReader;
    private final Surface permanentSurface;
    private final PowerManager.WakeLock displayWakeLock;

    // 按需 H.264 预览状态
    private long activePreviewEpoch = 0L;
    private int activePreviewMode = 0;
    private MediaCodec videoEncoder;
    private Surface encoderSurface;
    private Thread encoderThread;
    private volatile boolean encoderRunning = false;
    private IShowerVideoSink videoSink;
    private IBinder videoSinkBinder;
    private IBinder.DeathRecipient videoSinkDeathRecipient;
    private byte[] cachedCsd0;
    private byte[] cachedCsd1;

    // M5 实验：API 31+ 宿主 Surface 零拷贝镜像状态
    private VirtualDisplay mirrorVirtualDisplay;
    private Surface mirrorHostSurface;

    private DisplayOutputPipeline(
            int displayId,
            int width,
            int height,
            int dpi,
            int bitrate,
            VirtualDisplay virtualDisplay,
            HandlerThread drainThread,
            Handler drainHandler,
            ImageReader permanentReader,
            Surface permanentSurface,
            PowerManager.WakeLock displayWakeLock,
            boolean localImeConfigured
    ) {
        this.displayId = displayId;
        this.width = width;
        this.height = height;
        this.currentLogicalWidth = width;
        this.currentLogicalHeight = height;
        this.dpi = dpi;
        this.bitrate = bitrate;
        this.virtualDisplay = virtualDisplay;
        this.drainThread = drainThread;
        this.drainHandler = drainHandler;
        this.permanentReader = permanentReader;
        this.permanentSurface = permanentSurface;
        this.displayWakeLock = displayWakeLock;
        this.perDisplayWakeLockActive = displayWakeLock != null;
        this.localImeConfigured = localImeConfigured;
        this.zeroJitterCaptureSupported = Build.VERSION.SDK_INT >= 31;
        this.nativeMirrorSupported = Build.VERSION.SDK_INT >= 31;
    }

    static DisplayOutputPipeline create(Context context, int reqWidth, int reqHeight, int reqDpi, int bitrateKbps) {
        int alignedW = align16(Math.max(160, reqWidth));
        int alignedH = align16(Math.max(160, reqHeight));
        int safeDpi = Math.max(120, Math.min(640, reqDpi));
        int actualBitRate = bitrateKbps > 0 ? bitrateKbps * 1000 : DEFAULT_BIT_RATE;

        HandlerThread drainThread = new HandlerThread("ShowerDrain-" + System.nanoTime());
        drainThread.start();
        Handler drainHandler = new Handler(drainThread.getLooper());

        ImageReader reader = createPermanentGpuReader(alignedW, alignedH);
        Surface readerSurface = reader.getSurface();
        reader.setOnImageAvailableListener(r -> {
            Image img = null;
            try {
                img = r.acquireLatestImage();
            } catch (Throwable ignored) {
            } finally {
                if (img != null) {
                    try {
                        img.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }, drainHandler);

        int flags = VIRTUAL_DISPLAY_FLAG_PUBLIC
                | VIRTUAL_DISPLAY_FLAG_PRESENTATION
                | VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
                | VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH
                | VIRTUAL_DISPLAY_FLAG_ROTATES_WITH_CONTENT
                | VIRTUAL_DISPLAY_FLAG_DESTROY_CONTENT_ON_REMOVAL
                | VIRTUAL_DISPLAY_FLAG_TRUSTED;

        if (Build.VERSION.SDK_INT >= 33) {
            flags |= VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP
                    | VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED
                    | VIRTUAL_DISPLAY_FLAG_TOUCH_FEEDBACK_DISABLED;
        }
        if (Build.VERSION.SDK_INT >= 34) {
            flags |= VIRTUAL_DISPLAY_FLAG_OWN_FOCUS;
        }

        VirtualDisplay vd = null;
        try {
            vd = com.ai.assistance.shower.wrappers.DisplayManager.createPrivilegedVirtualDisplay(
                    FakeContext.get(),
                    "KiyoriVirtualDisplay-" + (System.currentTimeMillis() % 10_000),
                    alignedW,
                    alignedH,
                    safeDpi,
                    readerSurface,
                    flags
            );
        } catch (Throwable t) {
            Main.logToFile("DisplayOutputPipeline createPrivilegedVirtualDisplay failed: " + t.getMessage(), t);
            closeQuietly(reader, drainThread);
            return null;
        }

        if (vd == null || vd.getDisplay() == null || vd.getDisplay().getDisplayId() <= 0) {
            if (vd != null) {
                try {
                    vd.release();
                } catch (Throwable ignored) {
                }
            }
            closeQuietly(reader, drainThread);
            return null;
        }

        int displayId = vd.getDisplay().getDisplayId();
        boolean imeOk = configureLocalImePolicy(displayId);
        PowerManager.WakeLock wakeLock = acquirePerDisplayWakeLock(context, displayId);

        Main.logToFile(
                "DisplayOutputPipeline ready displayId=" + displayId
                        + " size=" + alignedW + "x" + alignedH
                        + " dpi=" + safeDpi
                        + " imeLocal=" + imeOk
                        + " wakeLock=" + (wakeLock != null),
                null
        );

        return new DisplayOutputPipeline(
                displayId,
                alignedW,
                alignedH,
                safeDpi,
                actualBitRate,
                vd,
                drainThread,
                drainHandler,
                reader,
                readerSurface,
                wakeLock,
                imeOk
        );
    }

    boolean isAlive() {
        if (released.get()) return false;
        try {
            return virtualDisplay != null && virtualDisplay.getDisplay() != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    long getGeometryRevision() {
        return geometryRevision.get();
    }

    /**
     * 检查目标虚拟屏的逻辑旋转角或输出尺寸是否发生真实变化，发生变化时真正递增 geometryRevision。
     */
    long refreshGeometryIfChanged() {
        if (released.get()) {
            return geometryRevision.get();
        }
        try {
            DisplayInfo info = ServiceManager.getDisplayManager().getDisplayInfo(displayId);
            if (info != null) {
                int rot = info.getRotation();
                int lw = info.getSize() != null ? info.getSize().getWidth() : width;
                int lh = info.getSize() != null ? info.getSize().getHeight() : height;
                if (rot != lastObservedRotation
                        || (lw > 0 && lw != currentLogicalWidth)
                        || (lh > 0 && lh != currentLogicalHeight)) {
                    synchronized (lock) {
                        if (rot != lastObservedRotation
                                || (lw > 0 && lw != currentLogicalWidth)
                                || (lh > 0 && lh != currentLogicalHeight)) {
                            lastObservedRotation = rot;
                            if (lw > 0) currentLogicalWidth = lw;
                            if (lh > 0) currentLogicalHeight = lh;
                            long nextRev = geometryRevision.incrementAndGet();
                            Main.logToFile(
                                    "DisplayOutputPipeline geometry changed displayId=" + displayId
                                            + " rot=" + rot + " size=" + currentLogicalWidth + "x" + currentLogicalHeight
                                            + " rev=" + nextRev,
                                    null
                            );
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return geometryRevision.get();
    }

    int getCurrentLogicalWidth() {
        return currentLogicalWidth > 0 ? currentLogicalWidth : width;
    }

    int getCurrentLogicalHeight() {
        return currentLogicalHeight > 0 ? currentLogicalHeight : height;
    }

    int getCurrentRotation() {
        refreshGeometryIfChanged();
        return lastObservedRotation;
    }

    boolean isMirrorDisplayId(int candidateDisplayId) {
        synchronized (lock) {
            if (mirrorVirtualDisplay != null && mirrorVirtualDisplay.getDisplay() != null) {
                return mirrorVirtualDisplay.getDisplay().getDisplayId() == candidateDisplayId;
            }
            return false;
        }
    }

    boolean attachPreview(long previewEpoch, int mode, IBinder sinkBinder, Surface hostSurface) {
        if (released.get()) {
            return false;
        }
        synchronized (lock) {
            if (previewEpoch < activePreviewEpoch) {
                return false;
            }
            detachPreviewLocked();
            activePreviewEpoch = previewEpoch;
            if (mode == IShowerSessionV2.PREVIEW_MODE_NATIVE_MIRROR) {
                if (hostSurface == null || !hostSurface.isValid() || Build.VERSION.SDK_INT < 31) {
                    return false;
                }
                boolean ok = startNativeSurfaceMirrorLocked(hostSurface);
                if (ok) {
                    activePreviewMode = IShowerSessionV2.PREVIEW_MODE_NATIVE_MIRROR;
                }
                return ok;
            }
            if (mode == IShowerSessionV2.PREVIEW_MODE_H264) {
                if (sinkBinder == null || !sinkBinder.isBinderAlive()) {
                    return false;
                }
                boolean ok = startH264PreviewLocked(sinkBinder);
                if (ok) {
                    activePreviewMode = IShowerSessionV2.PREVIEW_MODE_H264;
                }
                return ok;
            }
            return false;
        }
    }

    boolean detachPreview(long previewEpoch) {
        synchronized (lock) {
            if (previewEpoch > 0 && activePreviewEpoch != previewEpoch) {
                return false;
            }
            detachPreviewLocked();
            return true;
        }
    }

    void requestSyncFrame() {
        synchronized (lock) {
            MediaCodec codec = videoEncoder;
            if (codec == null || !encoderRunning) return;
            try {
                Bundle params = new Bundle();
                params.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
                codec.setParameters(params);
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * 零抖动静态截屏（独立于预览窗与编码器，收起小窗时依然 100% 可用）：
     * - API 34+: IWindowManager.captureDisplay -> HardwareBuffer -> Bitmap
     * - API 31-33: IWindowManager.mirrorDisplay + SurfaceControl.captureLayers -> HardwareBuffer -> Bitmap
     * - 回退: DisplayCapture.captureDisplay
     */
    byte[] captureStillBytes(int maxBytes) {
        if (released.get()) {
            return null;
        }
        int effectiveMax = maxBytes > 0 ? maxBytes : 4 * 1024 * 1024;
        Bitmap bitmap = null;
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                bitmap = captureDisplayApi34(displayId);
            }
            if (bitmap == null && Build.VERSION.SDK_INT >= 31) {
                bitmap = captureDisplayMirrorApi31(displayId, width, height);
            }
            if (bitmap != null) {
                return encodeBoundedImage(bitmap, effectiveMax);
            }
        } catch (Throwable t) {
            Main.logToFile("DisplayOutputPipeline zero-jitter capture fallback: " + t.getMessage(), t);
        } finally {
            if (bitmap != null) {
                bitmap.recycle();
            }
        }
        byte[] fallback = DisplayCapture.captureDisplay(displayId);
        if (fallback != null && fallback.length > effectiveMax) {
            Bitmap decoded = android.graphics.BitmapFactory.decodeByteArray(fallback, 0, fallback.length);
            if (decoded != null) {
                try {
                    return encodeBoundedImage(decoded, effectiveMax);
                } finally {
                    decoded.recycle();
                }
            }
        }
        return fallback;
    }

    void release() {
        if (!released.compareAndSet(false, true)) {
            return;
        }
        synchronized (lock) {
            detachPreviewLocked();
        }
        if (displayWakeLock != null) {
            try {
                if (displayWakeLock.isHeld()) {
                    displayWakeLock.release();
                }
            } catch (Throwable ignored) {
            }
        }
        try {
            virtualDisplay.release();
        } catch (Throwable t) {
            Main.logToFile("DisplayOutputPipeline virtualDisplay.release failed: " + t.getMessage(), t);
        }
        closeQuietly(permanentReader, drainThread);
        Main.logToFile("DisplayOutputPipeline released displayId=" + displayId, null);
    }

    // ── H.264 按需编码预览 ────────────────────────────────────────────────────

    private boolean startH264PreviewLocked(IBinder sinkBinder) {
        try {
            MediaFormat format = MediaFormat.createVideoFormat("video/avc", width, height);
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            format.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
            format.setInteger(MediaFormat.KEY_FRAME_RATE, 30);
            format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);

            MediaCodec codec = MediaCodec.createEncoderByType("video/avc");
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            Surface surface = codec.createInputSurface();
            codec.start();

            videoEncoder = codec;
            encoderSurface = surface;
            cachedCsd0 = null;
            cachedCsd1 = null;
            videoSinkBinder = sinkBinder;
            videoSink = IShowerVideoSink.Stub.asInterface(sinkBinder);
            final long boundEpoch = activePreviewEpoch;
            videoSinkDeathRecipient = () -> detachPreview(boundEpoch);
            try {
                sinkBinder.linkToDeath(videoSinkDeathRecipient, 0);
            } catch (Throwable ignored) {
            }

            virtualDisplay.setSurface(surface);
            encoderRunning = true;
            encoderThread = new Thread(() -> encodeLoop(codec), "ShowerV2Enc-" + displayId);
            encoderThread.start();
            requestSyncFrame();
            return true;
        } catch (Throwable t) {
            Main.logToFile("startH264PreviewLocked failed: " + t.getMessage(), t);
            stopH264PreviewLocked();
            return false;
        }
    }

    private void stopH264PreviewLocked() {
        encoderRunning = false;
        if (videoSinkBinder != null && videoSinkDeathRecipient != null) {
            try {
                videoSinkBinder.unlinkToDeath(videoSinkDeathRecipient, 0);
            } catch (Throwable ignored) {
            }
        }
        videoSink = null;
        videoSinkBinder = null;
        videoSinkDeathRecipient = null;

        if (!released.get()) {
            try {
                virtualDisplay.setSurface(permanentSurface);
            } catch (Throwable ignored) {
            }
        }

        MediaCodec codec = videoEncoder;
        videoEncoder = null;
        if (codec != null) {
            try {
                codec.signalEndOfInputStream();
            } catch (Throwable ignored) {
            }
        }
        Thread thread = encoderThread;
        encoderThread = null;
        if (thread != null && thread != Thread.currentThread()) {
            try {
                thread.join(800);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        if (codec != null) {
            try {
                codec.stop();
            } catch (Throwable ignored) {
            }
            try {
                codec.release();
            } catch (Throwable ignored) {
            }
        }
        if (encoderSurface != null) {
            try {
                encoderSurface.release();
            } catch (Throwable ignored) {
            }
            encoderSurface = null;
        }
    }

    private void encodeLoop(MediaCodec codec) {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        while (encoderRunning) {
            int index;
            try {
                index = codec.dequeueOutputBuffer(info, 10_000);
            } catch (Throwable t) {
                break;
            }
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                continue;
            }
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                MediaFormat outFmt = codec.getOutputFormat();
                byte[] c0 = copyByteBuffer(outFmt.getByteBuffer("csd-0"));
                byte[] c1 = copyByteBuffer(outFmt.getByteBuffer("csd-1"));
                synchronized (lock) {
                    if (c0 != null) cachedCsd0 = c0;
                    if (c1 != null) cachedCsd1 = c1;
                }
                if (c0 != null) dispatchVideoFrame(c0);
                if (c1 != null) dispatchVideoFrame(c1);
            } else if (index >= 0) {
                if (info.size > 0) {
                    ByteBuffer buf = codec.getOutputBuffer(index);
                    if (buf != null) {
                        buf.position(info.offset);
                        buf.limit(info.offset + info.size);
                        byte[] packet = new byte[info.size];
                        buf.get(packet);
                        if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                            synchronized (lock) {
                                if (cachedCsd0 == null) cachedCsd0 = packet;
                                else if (cachedCsd1 == null) cachedCsd1 = packet;
                            }
                        }
                        dispatchVideoFrame(packet);
                    }
                }
                try {
                    codec.releaseOutputBuffer(index, false);
                } catch (Throwable ignored) {
                    break;
                }
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    break;
                }
            }
        }
    }

    private void dispatchVideoFrame(byte[] data) {
        IShowerVideoSink sink;
        synchronized (lock) {
            sink = videoSink;
        }
        if (sink != null) {
            try {
                sink.onVideoFrame(data);
            } catch (Throwable e) {
                synchronized (lock) {
                    videoSink = null;
                }
            }
        }
    }

    // ── M5 实验：API 31+ 宿主 Surface 零拷贝直投镜像 ──────────────────────────

    private boolean startNativeSurfaceMirrorLocked(Surface hostSurface) {
        if (Build.VERSION.SDK_INT < 31) {
            return false;
        }
        try {
            Class<?> builderCls = Class.forName("android.hardware.display.VirtualDisplayConfig$Builder");
            Constructor<?> ctor = builderCls.getConstructor(String.class, int.class, int.class, int.class);
            Object builder = ctor.newInstance("KiyoriMirror-" + displayId, width, height, dpi);
            builderCls.getMethod("setSurface", Surface.class).invoke(builder, hostSurface);
            builderCls.getMethod("setFlags", int.class).invoke(builder, VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR);
            builderCls.getMethod("setDisplayIdToMirror", int.class).invoke(builder, displayId);
            try {
                builderCls.getMethod("setWindowManagerMirroringEnabled", boolean.class).invoke(builder, false);
            } catch (NoSuchMethodException ignored) {
                // 部分 Android 12/13 机型尚无该开关
            }
            Object config = builderCls.getMethod("build").invoke(builder);

            Constructor<DisplayManager> dmCtor = DisplayManager.class.getDeclaredConstructor(Context.class);
            dmCtor.setAccessible(true);
            DisplayManager dm = dmCtor.newInstance(FakeContext.get());
            Class<?> configCls = Class.forName("android.hardware.display.VirtualDisplayConfig");
            Method createMethod = DisplayManager.class.getMethod("createVirtualDisplay", configCls);
            VirtualDisplay mirror = (VirtualDisplay) createMethod.invoke(dm, config);
            if (mirror == null) {
                return false;
            }
            mirrorVirtualDisplay = mirror;
            mirrorHostSurface = hostSurface;
            Main.logToFile("Native surface mirror attached for displayId=" + displayId, null);
            return true;
        } catch (Throwable t) {
            Main.logToFile("startNativeSurfaceMirrorLocked failed: " + t.getMessage(), t);
            stopNativeSurfaceMirrorLocked();
            return false;
        }
    }

    private void stopNativeSurfaceMirrorLocked() {
        if (mirrorVirtualDisplay != null) {
            try {
                mirrorVirtualDisplay.release();
            } catch (Throwable ignored) {
            }
            mirrorVirtualDisplay = null;
        }
        if (mirrorHostSurface != null) {
            try {
                mirrorHostSurface.release();
            } catch (Throwable ignored) {
            }
            mirrorHostSurface = null;
        }
    }

    private void detachPreviewLocked() {
        stopH264PreviewLocked();
        stopNativeSurfaceMirrorLocked();
        activePreviewMode = 0;
    }

    // ── 静态截屏辅助实现 ──────────────────────────────────────────────────────

    private static Bitmap captureDisplayApi34(int displayId) {
        try {
            Object wm = resolveWindowManagerService();
            if (wm == null) return null;
            Method captureMethod = null;
            for (Method m : wm.getClass().getMethods()) {
                if ("captureDisplay".equals(m.getName())
                        && m.getParameterCount() == 3
                        && m.getParameterTypes()[0] == int.class
                        && m.getReturnType() == void.class) {
                    captureMethod = m;
                    break;
                }
            }
            if (captureMethod == null) return null;
            Class<?> captureOwner = captureMethod.getParameterTypes()[2].getDeclaringClass();
            if (captureOwner == null) return null;
            Method createSync = captureOwner.getMethod("createSyncCaptureListener");
            Object listener = createSync.invoke(null);
            if (listener == null) return null;
            captureMethod.invoke(wm, displayId, null, listener);
            Object screenshotBuffer = listener.getClass().getMethod("getBuffer").invoke(listener);
            return convertScreenshotHardwareBuffer(screenshotBuffer);
        } catch (Throwable t) {
            Main.logToFile("captureDisplayApi34 failed: " + t.getMessage(), null);
            return null;
        }
    }

    private static Bitmap captureDisplayMirrorApi31(int displayId, int width, int height) {
        Object mirrorSc = null;
        try {
            Object wm = resolveWindowManagerService();
            if (wm == null) return null;
            Class<?> scCls = Class.forName("android.view.SurfaceControl");
            mirrorSc = scCls.getConstructor().newInstance();
            Method mirrorMethod = wm.getClass().getMethod("mirrorDisplay", int.class, scCls);
            Object mirrored = mirrorMethod.invoke(wm, displayId, mirrorSc);
            if (!Boolean.TRUE.equals(mirrored)) return null;
            Method captureLayers = scCls.getMethod("captureLayers", scCls, Rect.class, float.class);
            Object screenshotBuffer = captureLayers.invoke(null, mirrorSc, new Rect(0, 0, width, height), 1.0f);
            return convertScreenshotHardwareBuffer(screenshotBuffer);
        } catch (Throwable t) {
            Main.logToFile("captureDisplayMirrorApi31 failed: " + t.getMessage(), null);
            return null;
        } finally {
            if (mirrorSc != null) {
                try {
                    mirrorSc.getClass().getMethod("release").invoke(mirrorSc);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static Bitmap convertScreenshotHardwareBuffer(Object screenshotBuffer) throws Exception {
        if (screenshotBuffer == null) return null;
        HardwareBuffer hwBuffer = null;
        Bitmap wrapped = null;
        try {
            hwBuffer = (HardwareBuffer) screenshotBuffer.getClass().getMethod("getHardwareBuffer").invoke(screenshotBuffer);
            wrapped = (Bitmap) screenshotBuffer.getClass().getMethod("asBitmap").invoke(screenshotBuffer);
            if (wrapped == null) return null;
            return wrapped.copy(Bitmap.Config.ARGB_8888, false);
        } finally {
            if (wrapped != null) {
                wrapped.recycle();
            }
            if (hwBuffer != null) {
                hwBuffer.close();
            }
        }
    }

    private static Object resolveWindowManagerService() {
        try {
            Class<?> wmg = Class.forName("android.view.WindowManagerGlobal");
            return wmg.getMethod("getWindowManagerService").invoke(null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static byte[] encodeBoundedImage(Bitmap source, int maxBytes) {
        Bitmap current = source;
        boolean ownsCurrent = false;
        try {
            for (int attempt = 0; attempt < 3; attempt++) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                Bitmap.CompressFormat format = attempt == 0 ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG;
                int quality = attempt == 0 ? 100 : (attempt == 1 ? 85 : 70);
                if (current.compress(format, quality, out)) {
                    byte[] bytes = out.toByteArray();
                    if (bytes.length <= maxBytes || attempt == 2) {
                        return bytes;
                    }
                }
                int nextW = Math.max(240, (int) (current.getWidth() * 0.75f));
                int nextH = Math.max(240, (int) (current.getHeight() * 0.75f));
                Bitmap scaled = Bitmap.createScaledBitmap(current, nextW, nextH, true);
                if (ownsCurrent) {
                    current.recycle();
                }
                current = scaled;
                ownsCurrent = true;
            }
            return null;
        } finally {
            if (ownsCurrent && current != source) {
                current.recycle();
            }
        }
    }

    private static ImageReader createPermanentGpuReader(int width, int height) {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                return ImageReader.newInstance(
                        width,
                        height,
                        ImageFormat.PRIVATE,
                        2,
                        HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE
                );
            } catch (Throwable t) {
                Main.logToFile("PRIVATE ImageReader unavailable, using RGBA fallback: " + t.getMessage(), null);
            }
        }
        return ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2);
    }

    private static boolean configureLocalImePolicy(int displayId) {
        try {
            WindowManager wm = ServiceManager.getWindowManager();
            wm.setDisplayImePolicy(displayId, WindowManager.DISPLAY_IME_POLICY_LOCAL);
            return true;
        } catch (Throwable t) {
            Main.logToFile("configureLocalImePolicy failed: " + t.getMessage(), null);
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    private static PowerManager.WakeLock acquirePerDisplayWakeLock(Context context, int displayId) {
        if (Build.VERSION.SDK_INT < 33 || context == null) {
            return null;
        }
        try {
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            if (pm == null) return null;
            Method m = PowerManager.class.getMethod("newWakeLock", int.class, String.class, int.class);
            int flags = PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP;
            PowerManager.WakeLock wl = (PowerManager.WakeLock) m.invoke(pm, flags, "kiyori:shower:d" + displayId, displayId);
            if (wl != null) {
                wl.setReferenceCounted(false);
                wl.acquire();
            }
            return wl;
        } catch (Throwable t) {
            Main.logToFile("Per-display WakeLock unavailable: " + t.getMessage(), null);
            return null;
        }
    }

    private static void closeQuietly(ImageReader reader, HandlerThread thread) {
        if (reader != null) {
            try {
                reader.setOnImageAvailableListener(null, null);
            } catch (Throwable ignored) {
            }
            try {
                reader.close();
            } catch (Throwable ignored) {
            }
        }
        if (thread != null) {
            try {
                thread.quitSafely();
            } catch (Throwable ignored) {
            }
        }
    }

    private static int align16(int value) {
        return ((value + CODEC_SIZE_ALIGNMENT - 1) / CODEC_SIZE_ALIGNMENT) * CODEC_SIZE_ALIGNMENT;
    }

    private static byte[] copyByteBuffer(ByteBuffer buffer) {
        if (buffer == null || !buffer.hasRemaining()) return null;
        ByteBuffer dup = buffer.duplicate();
        dup.position(0);
        byte[] data = new byte[dup.remaining()];
        dup.get(data);
        return data;
    }
}
