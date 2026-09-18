package com.ai.assistance.operit.ui.features.documents;

import java.nio.charset.StandardCharsets;

/** 独立 JVM 只核验生产 JNI 符号和失败传播，不参与 Android 源集。 */
public final class DocumentOfficeNativeBridge {
    private native void initializeNative(byte[] libs, byte[] data, byte[] cache, byte[] apk, Object assets);
    private native long[] openNative(byte[] path, int type);
    private native long[] describeNative();
    private native long[] setPartNative(int part);
    private native byte[][] partNamesNative();
    private native void postCommandNative(byte[] command, byte[] arguments);
    private native void commitTextNative(byte[] command, byte[] text);
    private native byte[][] takeCommandResultsNative();
    private native byte[][] interactionNative();
    private native void selectTextNative(int type, int x, int y);
    private native long[] inspectNative(byte[] path, int type);
    private native boolean saveNative(byte[] path, byte[] format);
    private native byte[] paintNative(int part, int left, int top, int width, int height, int pw, int ph, long[] metadata);
    private native long revisionNative();
    private native void closeNative();
    private static int assertions;

    private static byte[] bytes(String value) { return value.getBytes(StandardCharsets.UTF_8); }
    private static void rejects(String message, Runnable action) {
        try { action.run(); throw new AssertionError("Expected native failure: " + message); }
        catch (IllegalStateException failure) {
            if (!failure.getMessage().contains(message)) throw new AssertionError(failure);
            assertions++;
        }
    }
    public static void main(String[] args) {
        System.load(args[0]);
        var bridge = new DocumentOfficeNativeBridge();
        byte[] path = bytes("/tmp/中文😀.docx");
        rejects("not initialized", () -> bridge.openNative(path, 0));
        rejects("not initialized", () -> bridge.describeNative());
        rejects("not initialized", () -> bridge.setPartNative(1));
        rejects("not initialized", () -> bridge.partNamesNative());
        rejects("not initialized", () -> bridge.postCommandNative(bytes(".uno:Bold?KiyoriInvocation:string=abc"), bytes("{}")));
        rejects("not initialized", () -> bridge.takeCommandResultsNative());
        rejects("not initialized", () -> bridge.interactionNative());
        rejects("not initialized", () -> bridge.selectTextNative(2, 10, 10));
        rejects("not initialized", () -> bridge.commitTextNative(bytes(".uno:Paste?KiyoriInvocation:string=abc"), bytes("中文😀")));
        rejects("not initialized", () -> bridge.inspectNative(path, 0));
        rejects("not initialized", () -> bridge.saveNative(path, bytes("docx")));
        rejects("not initialized", () -> bridge.revisionNative());
        rejects("not initialized", () -> bridge.closeNative());
        rejects("metadata", () -> bridge.paintNative(0, 0, 0, 100, 100, 32, 32, new long[1]));
        rejects("not initialized", () -> bridge.paintNative(0, 0, 0, 100, 100, 32, 32, new long[2]));
        byte[] root = bytes(args[1]);
        rejects("Missing office path", () -> bridge.initializeNative(null, root, root, root, new Object()));
        // probe 的 initialize 返回 false；若 bridge 仍然调用 hook，子进程会立即 abort。
        rejects("bootstrap failed", () -> bridge.initializeNative(root, root, root, root, new Object()));
        rejects("already attempted", () -> bridge.initializeNative(root, root, root, root, new Object()));
        System.out.println(assertions + " JNI boundary assertions PASS");
    }
}
