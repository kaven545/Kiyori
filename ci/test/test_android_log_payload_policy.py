"""Guard the four diagnostic call sites. Runtime parser and native checks remain separate."""

from pathlib import Path
import re
import unittest


ROOT = Path(__file__).resolve().parents[2]
BOOK = ROOT / "libraries/reader/modules/book/src/main/java/me/ag2s"
UMD = BOOK / "umdlib/umd/UmdReader.java"
NCX = BOOK / "epublib/epub/NCXDocumentV3.java"
MNN = ROOT / "libraries/mnn/src/main/java/com/ai/assistance/mnn/MNNLlmSession.kt"
PROVIDER = ROOT / (
    "apps/android/src/compatibility/java/com/ai/assistance/operit/provider/"
    "MemoryDocumentsProvider.kt"
)

# Accept only standalone, two-argument calls with a literal message and the fixed class tag.
# A third argument, interpolation, concatenation or an alias must fail even across newlines.
FIXED_LOG = re.compile(
    r'^[ \t]*Log\s*\.\s*[vdiwe]\s*\(\s*TAG\s*,\s*"[^"\\$\r\n]+"\s*\);?[ \t]*$',
    re.MULTILINE,
)
DIAGNOSTIC = re.compile(
    r"\b(?:Log|AppLogger|KiyoriLogger|Timber)\b"
    r"|\bSystem\s*\.\s*(?:out|err)\b"
    r"|\b(?:print|println|printf|printStackTrace)\s*\("
)


def unexpected_output(source: str, *, allow_literals: bool = False) -> bool:
    if allow_literals:
        source = re.sub(r"(?m)^[ \t]*import android\.util\.Log;?[ \t]*$", "", source)
        source = FIXED_LOG.sub("", source)
    return DIAGNOSTIC.search(source) is not None


class AndroidLogPayloadPolicyTest(unittest.TestCase):
    def test_fixed_messages_only_for_independent_libraries(self):
        self.assertFalse(unexpected_output(UMD.read_text(encoding="utf-8")))
        for path, tag in (
            (NCX, "private static final String TAG = NCXDocumentV3.class.getName();"),
            (MNN, 'private const val TAG = "MNNLlmSession"'),
        ):
            with self.subTest(path=path):
                source = path.read_text(encoding="utf-8")
                self.assertIn(tag, source)
                self.assertFalse(unexpected_output(source, allow_literals=True))

    def test_rule_rejects_raw_values_and_throwables(self):
        literal = 'Log.e(TAG, "NCX_PARSE_FAILED");'
        self.assertFalse(unexpected_output(literal, allow_literals=True))
        self.assertTrue(unexpected_output(literal))
        for source in (
            "System.out.println(header.getTitle());",
            "System . err . print(header.getAuthor());",
            "println(configJson)",
            "error.printStackTrace()",
            "Log.d(TAG, tableOfContents.toString());",
            'Log.d(TAG, "config: $configJson")',
            'Log.e(TAG,\n "missing " + href);',
            'Log.e(TAG, "failed",\n exception)',
            'Log.e(path, "failed")',
            "import android.util.Log as Logger\nLogger.d(TAG, token)",
            "AppLogger.d(TAG, displayName)",
        ):
            with self.subTest(source=source):
                self.assertTrue(unexpected_output(source, allow_literals=True))

    def test_provider_routes_events_through_the_typed_helper_only(self):
        source = PROVIDER.read_text(encoding="utf-8")
        helper = re.search(
            r"(?ms)^    private fun recordOperation\(operation: Operation, result: Outcome,"
            r" count: Int\? = null\) \{.*?^    \}",
            source,
        )
        self.assertIsNotNone(helper)
        body = helper.group()
        self.assertIn(
            'val event = "operation=$operation result=$result" + (count?.let { " count=$it" } ?: "")\n',
            body,
        )
        self.assertEqual(3, body.count("AppLogger."))
        for level in "dwe":
            body = body.replace(f"AppLogger.{level}(TAG, event)", "")
        self.assertFalse(unexpected_output(body))
        outside = source[:helper.start()] + source[helper.end():]
        outside = re.sub(r"(?m)^[ \t]*//.*$", "", outside)
        outside = re.sub(r"(?m)^import com\.kiyori\.platform\.util\.AppLogger$", "", outside)
        outside = outside.replace("AppLogger.bindContext(context)", "")
        self.assertFalse(unexpected_output(outside))

    def test_discarded_umd_fields_still_consume_their_bytes(self):
        source = UMD.read_text(encoding="utf-8")
        for section, consumption in (
            (10, "reader.readHex(length);"),
            (12, "reader.readIntLe();"),
            (241, "reader.readHex(16);"),
        ):
            with self.subTest(section=section):
                body = source.split(f"case {section}:", 1)[1].split("break;", 1)[0]
                self.assertEqual(1, body.count(consumption))

    def test_model_configuration_is_still_forwarded(self):
        source = MNN.read_text(encoding="utf-8")
        self.assertIn("MNNLlmNative.nativeSetConfig(llmPtr, config)", source)
        self.assertIn("MNNLlmNative.nativeSetConfig(ptr, configJson)", source)
        for field in ("systemPrompt", "template"):
            self.assertIn(f"JSONObject.quote({field})", source)


if __name__ == "__main__":
    unittest.main()
