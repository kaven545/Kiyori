package com.kiyori.platform.anima;

/** 独立 JVM 夹具：真实加载 JNI，检查严格字符串边界；可选本地锁定 tokenizer。 */
public final class AnimaTokenizerBridge {
    private static native String nativeTokenize(String qwen, String t5, String prompt);

    private static void rejected(String qwen, String t5, String prompt, String code) {
        try {
            nativeTokenize(qwen, t5, prompt);
            throw new AssertionError("invalid tokenizer call accepted");
        } catch (IllegalStateException expected) {
            if (!code.equals(expected.getMessage())) throw expected;
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1 && args.length != 3) throw new IllegalArgumentException("library [qwen.json t5.json]");
        System.load(java.nio.file.Path.of(args[0]).toAbsolutePath().toString());
        rejected("\ud800", "{}", "a", "ANIMA_JNI_INVALID_STRING");
        rejected("{}", "\udfff", "a", "ANIMA_JNI_INVALID_STRING");
        rejected("{}", "{}", "\ud800", "ANIMA_JNI_INVALID_STRING");
        rejected("{}", "{}", "a".repeat(16385), "ANIMA_JNI_INVALID_STRING");
        rejected("{}", "{}", "猫", "ANIMA_TOKENIZER_CONTRACT_MISMATCH");
        if (args.length == 3) {
            String qwen = java.nio.file.Files.readString(java.nio.file.Path.of(args[1]));
            String t5 = java.nio.file.Files.readString(java.nio.file.Path.of(args[2]));
            String result = nativeTokenize(qwen, t5, "猫");
            // 来自固定 ComfyUI 语料 index 5，不从被测 JNI 生成期望值。
            if (!result.equals("{\"qwenIds\":[100472],\"t5Ids\":[3,2,1],\"t5Weights\":[1.0,1.0,1.0]}")) {
                throw new AssertionError("reference Unicode token IDs differ");
            }
            rejected(qwen, t5, "a\0b", "ANIMA_PROMPT_INVALID");
            rejected(qwen, t5, "(a:NaN)", "ANIMA_PROMPT_WEIGHT_INVALID");
            rejected(qwen, t5, "a ".repeat(256), "ANIMA_PROMPT_TOKEN_LIMIT");
        }
        System.out.println("Anima tokenizer JNI strings / exceptions / optional reference: PASS");
    }
}
