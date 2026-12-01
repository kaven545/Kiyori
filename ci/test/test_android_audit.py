"""Negative and boundary tests for the actual APK audit, independent of Android tools."""
from __future__ import annotations

from pathlib import Path
import struct
import hashlib
import gzip
import json
import sys
import tempfile
import unittest
from unittest.mock import patch
import zipfile

TOOLS = Path(__file__).resolve().parents[2] / "tools/android"
sys.path.insert(0, str(TOOLS))
import audit_android as audit
sys.path.remove(str(TOOLS))


class FlexibleRuntimeAuditTest(unittest.TestCase):
    def test_client_kernel_binding_and_no_private_build_inputs(self):
        kernel = bytearray(80)
        kernel[:6] = b'\x7fELF\x01\x01'
        struct.pack_into('<H', kernel, 18, 164)
        kernel = bytes(kernel)
        client = b'owned-client'
        packed = gzip.compress(kernel, mtime=0)
        lock = dict(schema=1, profile='kiyori.anima.flexible.v1', dsp_sha256=hashlib.sha256(kernel).hexdigest())
        identity = dict(**lock, client_sha256=hashlib.sha256(client).hexdigest(),
                        packed_dsp_sha256=hashlib.sha256(packed).hexdigest(), dsp_bytes=len(kernel), sourceKey='a'*64,
                        licenses=['licenses/Hexagon-SDK-Community-Readme.pdf'])
        prefix = 'assets/local_image/anima_flexible/'
        with tempfile.TemporaryDirectory() as directory:
            apk = Path(directory)/'test.apk'
            def write(changes=None, broken=False, extra=False):
                with zipfile.ZipFile(apk, 'w') as package:
                    package.writestr(audit.ANIMA_NATIVE_PROGRAM, b'kiyori.anima.flexible.v1')
                    package.writestr('lib/arm64-v8a/libkiyori_attention_client.so', client)
                    package.writestr(prefix+'source.json', json.dumps({**identity, **(changes or {})}))
                    package.writestr(prefix+'libkiyori_hmx_skel.so.gzip', gzip.compress(kernel+b'changed') if broken else packed)
                    package.writestr(prefix+'licenses/Hexagon-SDK-Community-Readme.pdf', b'%PDF-notice')
                    if extra: package.writestr(prefix+'SDK-private.h', b'input')
            exports = {'kiyori_attention_client_'+suffix for suffix in ('open','close','run')}
            with patch.object(audit, 'flexible_runtime_lock', return_value=lock), patch.object(audit, 'inspect_elf', return_value=([16384],exports,set())):
                write()
                self.assertEqual(lock['dsp_sha256'], audit.verify_anima_flexible_profile(apk)['dspSha256'])
                for changes in (dict(client_sha256='b'*64), dict(dsp_sha256='c'*64), dict(sourceKey='invalid'), dict(licenses=[])):
                    write(changes)
                    with self.assertRaises(ValueError): audit.verify_anima_flexible_profile(apk)
                write(broken=True)
                with self.assertRaises(ValueError): audit.verify_anima_flexible_profile(apk)
                write(extra=True)
                with self.assertRaises(ValueError): audit.verify_anima_flexible_profile(apk)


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
    def test_retired_generation_assets_are_rejected_while_original_dsp_is_kept(self):
        with zipfile.ZipFile(self.apk, "w") as package:
            package.writestr("assets/ditlibs/libggml-htp-v85.so", b"original")
        audit.verify_retired_image_runtime(self.apk)
        for entry in (audit.ANIMA_NATIVE_PROGRAM, "lib/arm64-v8a/libstable_diffusion_core.so",
                      "lib/arm64-v8a/libdit_engine.so", "lib/arm64-v8a/libkiyori_attention_client.so",
                      "assets/local_image/runtime/libggml-htp-v85.so",
                      "assets/local_image/anima_native/source.json",
                      "assets/local_image/anima_flexible/source.json"):
            with zipfile.ZipFile(self.apk, "w") as package:
                package.writestr(entry, b"retired")
            with self.subTest(entry=entry), self.assertRaisesRegex(ValueError, "retired image-generation"):
                audit.verify_retired_image_runtime(self.apk)

    def test_host_cannot_borrow_cpp_exports_from_standalone_nightmare(self):
        tiled = {f"_ZN6kiyori5anima{len(name)}{name}Efixture" for name in audit.ANIMA_TILED_FUNCTIONS}
        defined = audit.SEARCH_SYMBOLS | audit.RUNTIME_SYMBOLS | audit.ANIMA_GENERATION_SYMBOLS | tiled
        with zipfile.ZipFile(self.apk, "w") as package:
            for name in ("lib/arm64-v8a/libc++_shared.so", audit.SEARCH_LIBRARY, audit.RUNTIME_LIBRARY, audit.ANIMA_GENERATION_LIBRARY):
                package.writestr(name, b"host")
            package.writestr("lib/arm64-v8a/libnightmare_diffusion_core.so", b"anima")
            package.writestr("classes.dex", "".join(f"L{name};" for name in audit.COMMON_CLASSES).encode())
        def symbols(data):
            return ([16384], {"_ZStanimaOnly"}, set()) if data == b"anima" else ([16384], defined, {"_ZStanimaOnly"})
        with patch.object(audit, "inspect_elf", side_effect=symbols):
            with self.assertRaisesRegex(ValueError, "Unresolved C\\+\\+"):
                audit.verify_native_contents(self.apk)

    def test_anima_native_profile_binds_actual_elf_source_and_license_files(self):
        binary = elf() + b"kiyori.anima.native_global.v1"
        valid = dict(profile="kiyori.anima.native_global.v1", sdkVersion="2.51.0.260929",
                     upstreamCommit="db162df4d9bb6efc6595250423d8df26241f4c27", sourceKey="a" * 64,
                     binarySha256=hashlib.sha256(binary).hexdigest(), cppRuntime="static", ndkVersion="30.0.16248370",
                     ndkNotices={name: hashlib.sha256(b"NDK notice").hexdigest() for name in ("NOTICE", "NOTICE.toolchain")},
                     licenses=["source/LICENSE", "ndk/NOTICE", "ndk/NOTICE.toolchain"])
        def write(changes=None, *, missing=False, extra=False):
            with zipfile.ZipFile(self.apk, "w") as package:
                package.writestr("lib/arm64-v8a/libkiyori_anima_core.so", binary)
                package.writestr("lib/arm64-v8a/libc++_shared.so", elf())
                package.writestr("assets/local_image/anima_native/source.json", json.dumps({**valid, **(changes or {})}))
                if not missing: package.writestr("assets/local_image/anima_native/licenses/source/LICENSE", b"license")
                for name in ("NOTICE", "NOTICE.toolchain"):
                    package.writestr("assets/local_image/anima_native/licenses/ndk/" + name, b"NDK notice")
                if extra: package.writestr("assets/local_image/anima_native/include/QNN.h", b"private build input")
        write()
        self.assertEqual(3, audit.verify_anima_native_profile(self.apk)["licenseFiles"])
        with patch.object(audit, "inspect_elf", return_value=([16384], set(), {"_ZNSt6__ndk113__hash_memoryEPKvm"})):
            with self.assertRaisesRegex(ValueError, "Unresolved C\\+\\+"): audit.verify_anima_native_profile(self.apk)
        for changes in (dict(profile="unknown"), dict(binarySha256="a" * 64), dict(sourceKey="invalid"),
                        dict(cppRuntime="shared"), dict(ndkNotices={}), dict(ndkNotices={"NOTICE": "a" * 64, "NOTICE.toolchain": "b" * 64}),
                        dict(licenses=[]), dict(licenses=["../escape"]), dict(licenses=["source/LICENSE"] * 2)):
            write(changes)
            with self.assertRaises(ValueError): audit.verify_anima_native_profile(self.apk)
        write(missing=True)
        with self.assertRaises(KeyError): audit.verify_anima_native_profile(self.apk)
        write(extra=True)
        with self.assertRaises(ValueError): audit.verify_anima_native_profile(self.apk)

    def test_private_runtime_proof_is_bound_to_actual_apk_and_every_verification_flag(self):
        self.apk.write_bytes(b"APK fixture")
        valid = dict(sha256=audit.sha256(self.apk), isolatedElfCount=13, modelPresets=30, modelWeightsBundled=False,
                     allElf16KB=True, cppClosureVerified=True, runtimeAssetsChecksumVerified=True)
        with patch.object(audit, "execute", return_value=json.dumps(valid)) as execute:
            self.assertEqual(valid, audit.verify_image_process_runtime(self.apk))
            self.assertEqual(execute.call_args.args[0][0], sys.executable)
        for field, value in dict(sha256="a" * 64, isolatedElfCount=12, modelPresets=29, modelWeightsBundled=True,
                                 allElf16KB=False, cppClosureVerified=False, runtimeAssetsChecksumVerified=False).items():
            with self.subTest(field=field), patch.object(audit, "execute", return_value=json.dumps({**valid, field: value})):
                with self.assertRaisesRegex(ValueError, "private runtime audit is incomplete"):
                    audit.verify_image_process_runtime(self.apk)

    def test_host_and_private_processes_cannot_borrow_each_others_cpp_symbols(self):
        tiled = {f"_ZN6kiyori5anima{len(name)}{name}Efixture" for name in audit.ANIMA_TILED_FUNCTIONS}
        exports = audit.SEARCH_SYMBOLS | audit.RUNTIME_SYMBOLS | audit.ANIMA_GENERATION_SYMBOLS | tiled
        with zipfile.ZipFile(self.apk, "w") as package:
            for name in ("lib/arm64-v8a/libc++_shared.so", audit.SEARCH_LIBRARY, audit.RUNTIME_LIBRARY, audit.ANIMA_GENERATION_LIBRARY):
                package.writestr(name, b"host")
            for name in audit.IMAGE_PROCESS_PROGRAMS:
                package.writestr(name, b"private")
            package.writestr("classes.dex", "".join(f"L{name};" for name in audit.COMMON_CLASSES).encode())
        broken_host = False
        def symbols(payload):
            if payload == b"private":
                return [16384], {"_ZStprivateOnly"}, {"_ZStprivateDependency"}
            return [16384], exports, {"_ZStprivateOnly"} if broken_host else set()
        with patch.object(audit, "inspect_elf", side_effect=symbols), patch.object(audit, "verify_image_process_runtime", return_value={"verified": True}) as verifier:
            result = audit.verify_native_contents(self.apk)
            self.assertEqual(result["imageProcessingRuntime"], {"verified": True})
            verifier.assert_called_once_with(self.apk)
            broken_host = True
            with self.assertRaisesRegex(ValueError, "Unresolved C\\+\\+"):
                audit.verify_native_contents(self.apk)
        with patch.object(audit, "inspect_elf", side_effect=symbols), patch.object(audit, "verify_image_process_runtime", side_effect=ValueError("private failure")):
            with self.assertRaisesRegex(ValueError, "private failure"):
                audit.verify_native_contents(self.apk)

    def test_tiled_native_components_must_be_unique_actual_exports(self):
        symbols = {f"_ZN6kiyori5anima{len(name)}{name}Efixture" for name in audit.ANIMA_TILED_FUNCTIONS}
        audit.verify_anima_tiled_exports(symbols)
        for symbol in symbols:
            for invalid in (symbols - {symbol}, symbols | {symbol + "duplicate"},
                            (symbols - {symbol}) | {symbol.replace("kiyori", "otherx")}):
                with self.subTest(symbol=symbol), self.assertRaisesRegex(ValueError, "tiled native function"):
                    audit.verify_anima_tiled_exports(invalid)

    def test_anima_services_require_exact_foreground_types_and_process_isolation(self):
        def service(name, kind, process=''):
            return ('    E: service (line=3)\n'
                    f'      A: android:name(0x01010003)="com.kiyori.runtime.anima.{name}"\n'
                    '      A: android:exported(0x01010010)=(type 0x12)0x0\n'
                    f'      A: android:foregroundServiceType(0x01010599)=(type 0x11)0x{kind:x}\n' +
                    (f'      A: android:process(0x01010011)="{process}"\n' if process else ''))
        worker = service('AnimaGenerationService', 0x2000, ':anima')
        transfer = service('AnimaModelTransferService', 1)
        prefix = 'E: manifest (line=1)\n  E: application (line=2)\n'
        valid = prefix + transfer
        self.assertEqual(audit.verify_anima_services(valid),
                         {'legacyAnimaWorkerRemoved': True, 'animaTransferDataSyncMainProcess': True})
        for invalid in ('', prefix + worker, prefix, valid + transfer, valid + worker,
                        valid.replace('  E: application', '  E: activity'),
                        valid.replace('0x12)0x0', '0x12)0xffffffff', 1),
                        valid.replace('0x11)0x1\n', '0x11)0x2001\n'),
                        prefix + service('AnimaModelTransferService', 1, ':anima'),
                        valid + '      A: android:enabled(0x0101000e)=(type 0x12)0x0\n',
                        valid + '      A: android:exported(0x01010010)=(type 0x12)0x0\n'):
            with self.subTest(tree=invalid[-120:]), self.assertRaises(ValueError):
                audit.verify_anima_services(invalid)

    def test_anima_adapter_must_be_one_optional_direct_application_dependency(self):
        valid = ('E: manifest (line=1)\n  E: application (line=2)\n'
                 '    E: uses-native-library (line=3)\n'
                 '      A: android:name(0x01010003)="libneuronusdk_adapter.mtk.so" (Raw: "libneuronusdk_adapter.mtk.so")\n'
                 '      A: android:required(0x0101028e)=(type 0x12)0x0\n'
                 '    E: uses-native-library (line=4)\n'
                 '      A: android:name(0x01010003)="libcdsprpc.so" (Raw: "libcdsprpc.so")\n'
                 '      A: android:required(0x0101028e)=(type 0x12)0x0\n'
                 '    E: service (line=4)\n')
        self.assertEqual(audit.verify_anima_manifest(valid), {'neuronAdapterDeclared': True, 'neuronAdapterOptional': True,
                                                            'cdspFastRpcDeclared': True, 'cdspFastRpcOptional': True})
        for invalid in ('', valid.replace('0x12)0x0', '0x12)0xffffffff'),
                        valid.replace('  E: application', '  E: activity'),
                        valid.replace('libneuronusdk_adapter.mtk.so', 'libOther.so'),
                        valid.replace('libcdsprpc.so', 'libOther.so'),
                        valid.replace('"libcdsprpc.so")\n      A: android:required(0x0101028e)=(type 0x12)0x0',
                                      '"libcdsprpc.so")\n      A: android:required(0x0101028e)=(type 0x12)0xffffffff'),
                        valid + valid, valid.replace('      A: android:required(0x0101028e)=(type 0x12)0x0\n', '')):
            with self.subTest(tree=invalid[:100]), self.assertRaises(ValueError):
                audit.verify_anima_manifest(invalid)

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
            audit.audit_apk(Path(self.directory.name), self.apk,
                            expected_certificate="a" * 64, tools={})

    def test_actual_zip_and_dex_reject_wrong_mode_retired_or_missing_jni(self):
        def write(*, forbidden=False, missing=False, missing_runtime=False, missing_anima=False, hybrid_dex=False, vendor_runtime=False, legacy_accessibility=False):
            with zipfile.ZipFile(self.apk, "w") as package:
                package.writestr("lib/arm64-v8a/libc++_shared.so", b"runtime")
                if not missing:
                    package.writestr(audit.SEARCH_LIBRARY, b"search")
                if not missing_runtime:
                    package.writestr(audit.RUNTIME_LIBRARY, b"protocol")
                if not missing_anima:
                    package.writestr(audit.ANIMA_GENERATION_LIBRARY, b"generation")
                if vendor_runtime:
                    package.writestr("assets/libneuron_runtime.so.8", b"unapproved vendor SDK")
                classes = [f"L{name};" for name in audit.COMMON_CLASSES]
                if hybrid_dex:
                    classes += [f"L{name};" for name in audit.RETIRED_FLUTTER_CLASSES]
                if legacy_accessibility:
                    classes += [f"L{name};" for name in audit.RETIRED_ACCESSIBILITY_CLASSES]
                if forbidden:
                    classes.append("Lcom/ai/assistance/operit/util/ripgrep/NativeRipgrep;")
                package.writestr("classes.dex", "".join(classes).encode())
        tiled = {f"_ZN6kiyori5anima{len(name)}{name}Efixture" for name in audit.ANIMA_TILED_FUNCTIONS}
        with patch.object(audit, "inspect_elf", return_value=([16384], audit.SEARCH_SYMBOLS | audit.RUNTIME_SYMBOLS | audit.ANIMA_GENERATION_SYMBOLS | tiled, set())):
            write()
            self.assertEqual(audit.verify_native_contents(self.apk)["nativeLibraries"], 4)
            for changes in ({"forbidden": True}, {"missing": True}, {"missing_runtime": True}, {"missing_anima": True}, {"hybrid_dex": True}, {"vendor_runtime": True}, {"legacy_accessibility": True}):
                write(**changes)
                with self.subTest(changes=changes), self.assertRaises(ValueError):
                    audit.verify_native_contents(self.apk)

        # 库文件存在但导出缺失也必须失败，不能由同名库或 DEX 类冒充接线成功。
        with patch.object(audit, "inspect_elf", return_value=([16384], audit.SEARCH_SYMBOLS, set())):
            write()
            with self.assertRaisesRegex(ValueError, "Responses runtime JNI export"):
                audit.verify_native_contents(self.apk)

        for symbol in audit.SEARCH_SYMBOLS:
            with self.subTest(symbol=symbol), patch.object(audit, "inspect_elf", return_value=(
                    [16384], (audit.SEARCH_SYMBOLS - {symbol}) | audit.RUNTIME_SYMBOLS | audit.ANIMA_GENERATION_SYMBOLS | tiled, set())):
                write()
                with self.assertRaisesRegex(ValueError, symbol):
                    audit.verify_native_contents(self.apk)

        for method in ("compileModelRequest", "applyRequestFeatures", "resolveModelProfile", "projectUsage", "observeUsage", "coordinateToolInvocation", "classifyCancellationReceipt"):
            symbol = f"Java_com_kiyori_platform_ai_KiyoriResponsesCore_{method}"
            with self.subTest(method=method), patch.object(audit, "inspect_elf", return_value=(
                    [16384], audit.SEARCH_SYMBOLS | (audit.RUNTIME_SYMBOLS - {symbol}), set())):
                write()
                with self.assertRaisesRegex(ValueError, "Responses runtime JNI export"):
                    audit.verify_native_contents(self.apk)

        for symbol in audit.MEMORY_SYMBOLS | audit.ANIMA_SYMBOLS:
            with self.subTest(symbol=symbol), patch.object(audit, "inspect_elf", return_value=(
                    [16384], audit.SEARCH_SYMBOLS | (audit.RUNTIME_SYMBOLS - {symbol}), set())):
                write()
                with self.assertRaisesRegex(ValueError, "Responses runtime JNI export"):
                    audit.verify_native_contents(self.apk)


        for symbol in audit.ANIMA_GENERATION_SYMBOLS:
            with self.subTest(symbol=symbol), patch.object(audit, "inspect_elf", return_value=(
                    [16384], audit.SEARCH_SYMBOLS | audit.RUNTIME_SYMBOLS | (audit.ANIMA_GENERATION_SYMBOLS - {symbol}), set())):
                write()
                with self.assertRaisesRegex(ValueError, "Anima generation JNI export"):
                    audit.verify_native_contents(self.apk)


if __name__ == "__main__":
    unittest.main()
