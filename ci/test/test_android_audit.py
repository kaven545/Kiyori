"""Negative and boundary tests for the actual APK audit, independent of Android tools."""
from __future__ import annotations

from pathlib import Path
import struct
import sys
import tempfile
import unittest
from unittest.mock import patch
import zipfile

TOOLS = Path(__file__).resolve().parents[2] / "tools/cross_platform"
sys.path.insert(0, str(TOOLS))
import audit_android as audit
sys.path.remove(str(TOOLS))


def elf(*, alignment=16384, hidden=False):
    data = bytearray(512)
    data[:7] = b"\x7fELF\x02\x01\x01"
    struct.pack_into("<H", data, 18, 183)
    struct.pack_into("<Q", data, 32, 64)
    struct.pack_into("<Q", data, 40, 128)
    struct.pack_into("<HH", data, 54, 56, 1)
    struct.pack_into("<HH", data, 58, 64, 3)
    struct.pack_into("<IIQQQQQQ", data, 64, 1, 5, 0, 0, 0, 512, 512, alignment)
    struct.pack_into("<IIQQQQIIQQ", data, 192, 0, 11, 0, 0, 320, 24, 2, 0, 8, 24)
    struct.pack_into("<IIQQQQIIQQ", data, 256, 0, 3, 0, 0, 350, 9, 0, 0, 1, 0)
    struct.pack_into("<IBBHQQ", data, 320, 1, 16, 2 if hidden else 0, 1, 0, 0)
    data[350:359] = b"\0_Znwm\0\0\0"
    return bytes(data)


class AndroidAuditTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.apk = Path(self.directory.name) / "test.apk"

    def test_malformed_elf_and_under_aligned_segments_are_rejected(self):
        for payload in (b"", elf()[:200], elf(alignment=4096), elf(alignment=24576)):
            with self.subTest(size=len(payload)), self.assertRaises(ValueError):
                audit.inspect_elf(payload)
        self.assertEqual(audit.inspect_elf(elf())[0], [16384])

    def test_hidden_symbols_cannot_satisfy_cpp_closure(self):
        public = audit.inspect_elf(elf())[1]
        hidden = audit.inspect_elf(elf(hidden=True))[1]
        audit.verify_cpp_closure({"runtime": public}, {"consumer": {"_Znwm"}})
        with self.assertRaisesRegex(ValueError, "Unresolved C\\+\\+"):
            audit.verify_cpp_closure({"runtime": hidden}, {"consumer": {"_Znwm"}})

    def test_static_executable_is_distinct_from_missing_dynamic_table(self):
        data = bytearray(elf())
        struct.pack_into("<I", data, 196, 0)
        with self.assertRaisesRegex(ValueError, "no dynamic symbol"):
            audit.inspect_elf(bytes(data))
        struct.pack_into("<H", data, 16, 2)
        self.assertEqual(audit.inspect_elf(bytes(data))[1:], (set(), set()))

    def test_signer_anchor_v2_and_single_signer_are_enforced(self):
        digest = "a" * 64
        valid = f"Number of signers: 1\nV2 Signer: certificate SHA-256 digest: {digest}\nVerified using v2 scheme (APK Signature Scheme v2): true\n"
        self.assertEqual(audit.verify_signing(valid, digest), digest)
        self.assertEqual(audit.verify_signing(valid.replace("V2 Signer:", "V3.0 Signer:"), digest), digest)
        for text, expected in ((valid, "b" * 64), (valid.replace("true", "false"), digest),
                               (valid + f"Signer #2 certificate SHA-256 digest: {digest}\n", digest),
                               (valid, "short")):
            with self.subTest(output=text), self.assertRaises(ValueError):
                audit.verify_signing(text, expected)

    def test_actual_identity_sdk_launcher_and_debug_contract(self):
        expected = {"applicationId": "com.kiyori", "versionName": "0.1.0", "versionCode": 1,
                    "minSdk": 26, "targetSdk": 36}
        output = f"sdkVersion:'26'\ntargetSdkVersion:'36'\nlaunchable-activity: name='{audit.LAUNCHER}'\napplication-debuggable\n"
        identity = {key: expected[key] for key in ("applicationId", "versionName", "versionCode")}
        identity["abi"] = "arm64-v8a"
        with patch.object(audit, "inspect_identity", return_value=identity):
            for badging in (output.replace("'26'", "'25'"), output.replace(audit.LAUNCHER, "other.Activity"),
                            output.replace("application-debuggable", "")):
                with patch.object(audit, "execute", return_value=badging), self.assertRaises(ValueError):
                    audit.verify_identity(self.apk, Path("aapt"), expected)
            with patch.object(audit, "execute", return_value=output):
                self.assertEqual(audit.verify_identity(self.apk, Path("aapt"), expected)["launcher"], audit.LAUNCHER)
        with patch.object(audit, "inspect_identity", return_value={**identity, "versionCode": 2}), self.assertRaises(ValueError):
            audit.verify_identity(self.apk, Path("aapt"), expected)

    def test_missing_apk_fails_before_tools_or_reports(self):
        with self.assertRaises(FileNotFoundError):
            audit.audit_apk(Path(self.directory.name), self.apk, foundation=False,
                            expected_certificate="a" * 64, tools={})

    def test_actual_zip_and_dex_reject_wrong_mode_retired_or_missing_jni(self):
        def write(*, forbidden=False, missing=False, missing_runtime=False, hybrid_dex=False):
            with zipfile.ZipFile(self.apk, "w") as package:
                package.writestr("lib/arm64-v8a/libc++_shared.so", b"runtime")
                if not missing:
                    package.writestr(audit.SEARCH_LIBRARY, b"search")
                if not missing_runtime:
                    package.writestr(audit.RUNTIME_LIBRARY, b"protocol")
                classes = [f"L{name};" for name in audit.COMMON_CLASSES]
                if hybrid_dex:
                    classes += [f"L{name};" for name in audit.HYBRID_CLASSES]
                if forbidden:
                    classes.append("Lcom/ai/assistance/operit/util/ripgrep/NativeRipgrep;")
                package.writestr("classes.dex", "".join(classes).encode())
        with patch.object(audit, "inspect_elf", return_value=([16384], {audit.SEARCH_SYMBOL} | audit.RUNTIME_SYMBOLS, set())):
            write()
            self.assertEqual(audit.verify_native_contents(self.apk, foundation=False)["nativeLibraries"], 3)
            for changes in ({"forbidden": True}, {"missing": True}, {"missing_runtime": True}, {"hybrid_dex": True}):
                write(**changes)
                with self.subTest(changes=changes), self.assertRaises(ValueError):
                    audit.verify_native_contents(self.apk, foundation=False)

        # 库文件存在但导出缺失也必须失败，不能由同名库或 DEX 类冒充接线成功。
        with patch.object(audit, "inspect_elf", return_value=([16384], {audit.SEARCH_SYMBOL}, set())):
            write()
            with self.assertRaisesRegex(ValueError, "Responses runtime JNI export"):
                audit.verify_native_contents(self.apk, foundation=False)

        for method in ("compileModelRequest", "applyRequestFeatures", "resolveModelProfile", "projectUsage", "observeUsage", "coordinateToolInvocation", "classifyCancellationReceipt"):
            symbol = f"Java_com_kiyori_platform_ai_KiyoriResponsesCore_{method}"
            with self.subTest(method=method), patch.object(audit, "inspect_elf", return_value=(
                    [16384], {audit.SEARCH_SYMBOL} | (audit.RUNTIME_SYMBOLS - {symbol}), set())):
                write()
                with self.assertRaisesRegex(ValueError, "Responses runtime JNI export"):
                    audit.verify_native_contents(self.apk, foundation=False)

        for symbol in audit.MEMORY_SYMBOLS:
            with self.subTest(symbol=symbol), patch.object(audit, "inspect_elf", return_value=(
                    [16384], {audit.SEARCH_SYMBOL} | (audit.RUNTIME_SYMBOLS - {symbol}), set())):
                write()
                with self.assertRaisesRegex(ValueError, "Responses runtime JNI export"):
                    audit.verify_native_contents(self.apk, foundation=False)


if __name__ == "__main__":
    unittest.main()
