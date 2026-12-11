package com.kiyori.platform.memory;

/** 独立 JVM 夹具：实际运行 JNI 字符串/异常边界，无 Android、网络或数据库。 */
public final class KiyoriMemoryCore {
    private static native String planDocument(String source);
    private static native String projectGraph(String source);

    public static void main(String[] args) {
        System.load(java.nio.file.Path.of(args[0]).toAbsolutePath().toString());
        if (!planDocument("中文😀").equals("[[0,4]]")) throw new AssertionError("UTF-16 span");
        if (!planDocument("中".repeat(1799) + "😀x").equals("[[0,1799],[1639,1802]]"))
            throw new AssertionError("chunk end split a surrogate pair");
        if (!planDocument("a".repeat(1639) + "😀" + "x".repeat(161)).equals("[[0,1800],[1641,1802]]"))
            throw new AssertionError("overlap start split a surrogate pair");
        if (!planDocument("x".repeat(900) + "。" + "z".repeat(900)).equals("[[0,901],[741,1801]]"))
            throw new AssertionError("punctuation boundary");
        if (!planDocument("中".repeat(2_000_000)).endsWith(",2000000]]"))
            throw new AssertionError("exact document limit");
        try { planDocument("中".repeat(2_000_001)); throw new AssertionError("oversized document accepted"); }
        catch (IllegalStateException expected) {
            if (!"MEMORY_DOCUMENT_LIMIT".equals(expected.getMessage())) throw expected;
        }
        String request = "{\"version\":1,\"scope\":[9007199254740993,2],"
            + "\"scores\":[{\"id\":9007199254740993,\"score\":1}],"
            + "\"edges\":[{\"source\":9007199254740993,\"target\":2,\"weight\":1}],\"edgeWeight\":1}";
        String result = projectGraph(request);
        if (!result.contains("9007199254740993") || !result.contains("1.03")) throw new AssertionError("graph identity/score");
        try { planDocument("\ud800"); throw new AssertionError("invalid UTF-16 accepted"); }
        catch (IllegalStateException expected) { /* 不替换损坏文本，异常止于桥边界。 */ }
        try { projectGraph("{\"version\":2}"); throw new AssertionError("protocol accepted"); }
        catch (IllegalStateException expected) {
            if (!expected.getMessage().equals("MEMORY_GRAPH_PROTOCOL_MISMATCH")) throw expected;
        }
        System.out.println("Memory JNI UTF-16 / graph identity / error boundary: PASS");
    }
}
