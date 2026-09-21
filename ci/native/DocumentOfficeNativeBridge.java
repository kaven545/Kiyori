package com.ai.assistance.operit.ui.features.documents;

import java.nio.charset.StandardCharsets;

/** 独立 JVM 只核验生产 JNI 符号和失败传播，不参与 Android 源集。 */
public final class DocumentOfficeNativeBridge {
    private native void initializeNative(byte[] libs, byte[] data, byte[] cache, byte[] apk, Object assets);
    private native int startupPhaseNative();
    private native long[] openNative(byte[] path, int type);
    private native long[] describeNative();
    private native long[] setPartNative(int part);
    private native byte[][] partNamesNative();
    private native byte[][] sheetGeometryNative();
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
        if (bridge.startupPhaseNative() != 0) throw new AssertionError("unexpected initial startup phase");
        byte[] path = bytes("/tmp/中文😀.docx");
        rejects("not initialized", () -> bridge.openNative(path, 0));
        rejects("not initialized", () -> bridge.describeNative());
        rejects("not initialized", () -> bridge.setPartNative(1));
        rejects("not initialized", () -> bridge.partNamesNative());
        rejects("not initialized", () -> bridge.sheetGeometryNative());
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
        if (bridge.startupPhaseNative() != 1) throw new AssertionError("path stage not retained");
        String mode = args[2];
        String expected = mode.equals("null_api") ? "returned no API" : mode.equals("short_api") ? "API version is incomplete"
            : mode.equals("java_exception") ? "probe Java bootstrap failure" : mode.equals("hook_exception") ? "probe hook failure" : "bootstrap failed";
        int phase = mode.equals("success") ? 10 : mode.equals("hook_exception") ? 8 : mode.equals("null_api") || mode.equals("short_api") ? 9 : 7;
        // false/Java 异常都不能继续 hook；空 API/截断接口必须留在接口验证阶段。
        if (mode.equals("success")) bridge.initializeNative(root, root, root, root, new Object());
        else rejects(expected, () -> bridge.initializeNative(root, root, root, root, new Object()));
        if (bridge.startupPhaseNative() != phase) throw new AssertionError("failure stage not retained");
        rejects("already attempted", () -> bridge.initializeNative(root, root, root, root, new Object()));
        if (bridge.startupPhaseNative() != phase) throw new AssertionError("retry erased first failure stage");
        System.out.println(assertions + " JNI boundary assertions PASS");
    }
}
