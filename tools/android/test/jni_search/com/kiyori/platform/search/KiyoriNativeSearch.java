package com.kiyori.platform.search;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/** 实际 JNI ABI/JSON 验证，只读取本测试独占创建的临时夹具。 */
public final class KiyoriNativeSearch {
    private static native String searchJson(String path, String[] patterns, String filePattern,
            boolean caseInsensitive, boolean literal, int contextLines, int maxResults);
    private static native long openSearchCancellation();
    private static native void cancelSearch(long handle);
    private static native void closeSearchCancellation(long handle);
    private static native String searchCancellableJson(long handle, String path, String[] patterns,
            String filePattern, boolean caseInsensitive, boolean literal, int contextLines, int maxResults);

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static String cancellableSearch(long handle, Path sample) {
        return searchCancellableJson(handle, sample.toString(), new String[]{"needle[1]"},
                "*", false, true, 1, 100);
    }

    private static void verifyCancellation(Path sample, String expected) {
        long cancelled = openSearchCancellation();
        long current = openSearchCancellation();
        try {
            require(cancelled > 0 && current > cancelled, "cancellation handles must be distinct");
            CompletableFuture.runAsync(() -> cancelSearch(cancelled)).join();
            String failure = cancellableSearch(cancelled, sample);
            require(failure.contains("\"error\":\"code search cancelled\"")
                    && failure.contains("\"blocks\":[]"), "cancellation returned results: " + failure);
            // 取消在 JNI 编组前已可见，不应继续读取路径、模式数组或分配大字符串。
            String ignored = searchCancellableJson(cancelled, null, null, null, false, true, 1, 100);
            require(failure.equals(ignored), "cancelled handle still parsed the path");
            String[] invalid = new String[1024];
            java.util.Arrays.fill(invalid, "needle");
            invalid[invalid.length - 1] = String.valueOf('\uD800');
            String rejected = searchCancellableJson(cancelled, sample.toString(), invalid, "*", false, true, 1, 100);
            require(failure.equals(rejected), "cancelled handle still parsed pattern strings");
            String active = searchCancellableJson(current, sample.toString(), invalid, "*", false, true, 1, 100);
            require(active.contains("invalid UTF-16 surrogate") && active.contains("\"blocks\":[]"),
                    "active handle skipped pattern validation");
            require(expected.equals(cancellableSearch(current, sample)), "another handle affected the result");
        } finally {
            closeSearchCancellation(cancelled);
            closeSearchCancellation(current);
        }
        long next = openSearchCancellation();
        try {
            require(next > current, "closed cancellation handle was reused");
            cancelSearch(current);
            closeSearchCancellation(current);
            require(cancellableSearch(current, sample).contains("\"error\":\"search cancellation handle is closed\""),
                    "closed handle was accepted");
            require(expected.equals(cancellableSearch(next, sample)), "a stale handle affected another search");
        } finally {
            closeSearchCancellation(next);
        }
    }

    public static void main(String[] args) throws Exception {
        System.load(Path.of(args[0]).toAbsolutePath().toString());
        Path root = Files.createTempDirectory("kiyori-jni-search-");
        Path sample = root.resolve("sample.txt");
        try {
            Files.writeString(sample, "before\nneedle[1]\nneedle1\nend\n");
            String literal = searchJson(sample.toString(), new String[]{"needle[1]"}, "*", false, true, 1, 100);
            require(literal.contains("\"success\":true"), "literal call failed: " + literal);
            require(literal.contains("\"firstMatchLine\":2"), "literal parameter ignored");
            require(literal.contains("\"matchCount\":1"), "wrong match count");
            require(literal.contains("\"matchContext\":\"     1| before\\n     2|>needle[1]\\n     3| needle1\""),
                    "literal context lost original line numbers or match markers");

            String regex = searchJson(sample.toString(), new String[]{"needle[1]"}, "*", false, false, 0, 100);
            require(regex.contains("\"firstMatchLine\":3"), "regex parameter drift");
            require(regex.contains("\"matchContext\":\"     3|>needle1\""), "zero-context preview renumbered match");
            String missing = searchJson(root.resolve("missing").toString(), new String[]{"needle"}, "*", false, false, 1, 100);
            require(missing.contains("\"success\":false") && missing.contains("\"blocks\":[]"), "missing path swallowed");
            String invalid = searchJson(sample.toString(), new String[]{"["}, "*", false, false, 1, 100);
            require(invalid.contains("\"success\":false"), "invalid regex swallowed");
            String[] patterns = new String[1024];
            java.util.Arrays.fill(patterns, "needle");
            String many = searchJson(sample.toString(), patterns, "*", false, false, 0, 100);
            require(many.contains("\"success\":true"), "JNI local reference lifecycle failed");
            String deniedSize = searchJson(sample.toString(), new String[]{"needle"}, "*", false, false, 4097, 100);
            require(deniedSize.contains("\"success\":false"), "context limit silently clamped");
            String tooMany = searchJson(sample.toString(), new String[1025], "*", false, false, 0, 100);
            require(tooMany.contains("\"success\":false"), "pattern count limit ignored");
            String tooLarge = searchJson(sample.toString(), new String[]{"字".repeat(350000)}, "*", false, true, 0, 100);
            require(tooLarge.contains("\"success\":false"), "UTF-8 pattern byte limit ignored");
            String nullPath = searchJson(null, new String[]{"needle"}, "*", false, true, 0, 100);
            require(nullPath.contains("\"success\":false"), "null path accepted");
            String nullPatterns = searchJson(sample.toString(), null, "*", false, true, 0, 100);
            require(nullPatterns.contains("\"success\":false"), "null patterns array accepted");
            String nullElem = searchJson(sample.toString(), new String[]{null}, "*", false, true, 0, 100);
            require(nullElem.contains("\"success\":false"), "null pattern element accepted");
            String loneSurrogate = searchJson(sample.toString(), new String[]{"bad" + '\uD800'}, "*", false, true, 0, 100);
            require(loneSurrogate.contains("\"success\":false"), "lone UTF-16 surrogate silently replaced");
            verifyCancellation(sample, literal);
            Files.writeString(sample, "中😀\r\nx\r\ny\r\n中😀");
            String separated = searchJson(sample.toString(), new String[]{"中😀"}, "*", false, true, 0, 100);
            require(separated.contains("\"matchCount\":2"), "CRLF or unterminated last line lost");
            require(separated.contains("\"matchContext\":\"     1|>中😀\\n--\\n     4|>中😀\""),
                    "separated matches lost Unicode, original line numbers or group boundary");
            System.out.println("Kiyori actual JNI search: numbered previews, limits, encoding and cancellation passed");
        } finally {
            Files.deleteIfExists(sample);
            Files.delete(root);
        }
    }
}
