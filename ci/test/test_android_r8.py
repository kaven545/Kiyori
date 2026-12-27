"""Negative checks for the R8 artifact pair and decompiled JNI signatures."""
from __future__ import annotations

import hashlib
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch
import zipfile

ROOT = Path(__file__).resolve().parents[2]
sys.path[:0] = [str(ROOT / "ci/script"), str(ROOT / "tools/android")]
try:
    import audit_android
    import check_android_r8 as r8
finally:
    del sys.path[:2]


class AndroidR8Test(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.mapping = Path(temporary.name) / "mapping.txt"
        self.apk = Path(temporary.name) / "test.zip"

    def test_dex_methods_and_the_native_export_audit_cover_the_same_surface(self):
        expected = audit_android.RUNTIME_SYMBOLS | audit_android.SEARCH_SYMBOLS | audit_android.ANIMA_GENERATION_SYMBOLS
        actual = {f"Java_{owner.replace('.', '_')}_{name}"
                  for owner, methods in r8.JNI_METHODS.items() for name in methods}
        self.assertEqual(actual, expected)

    def test_mapping_checks_the_actual_body_and_not_only_the_id(self):
        body = b"test.Example -> a:\n"
        digest = hashlib.sha256(body).hexdigest()
        header = f"# compiler: R8\n# pg_map_id: {digest}\n# pg_map_hash: SHA-256 {digest}\n".encode()
        self.mapping.write_bytes(header + body)
        self.assertEqual(r8.mapping_id(self.mapping), digest)
        for data in (b"", header, header + body + b"\n", header.replace(b"R8", b"D8") + body,
                     header.replace(digest.encode(), b"0" * 64, 1) + body, header + body[:-1]):
            with self.subTest(data=data), self.assertRaises(ValueError):
                self.mapping.write_bytes(data)
                r8.mapping_id(self.mapping)

    def test_final_hash_covers_compose_and_l8_while_id_stays_bound_to_r8(self):
        # 分隔行跨越读取块边界。L8 的空行不属于原始 R8，Compose 前不额外加空行。
        raw = b"a" * (1024 * 1024 - 9) + b" -> b:\n"
        l8 = b"\n# L8 Desugaring Mapping\nj$.util.Stream -> j$.util.Stream:\n"
        compose = b"ComposeStackTrace -> $$compose:\n    1:1:void app.render():1 -> m$1\n"
        identifier = hashlib.sha256(raw).hexdigest()

        def build(body, expected=identifier):
            digest = hashlib.sha256(body).hexdigest()
            return f"# compiler: R8\n# pg_map_id: {expected}\n# pg_map_hash: SHA-256 {digest}\n".encode() + body

        for suffix in (l8, compose, l8 + compose):
            with self.subTest(suffix=suffix):
                self.mapping.write_bytes(build(raw + suffix))
                self.assertEqual(r8.mapping_id(self.mapping), identifier)
        full = raw + l8 + compose
        for broken in (
                build(full).replace(b"app.render", b"app.change"),
                build(full.replace(b" -> b:", b" -> c:")),
                build(full, hashlib.sha256(full).hexdigest()),
                build(raw + l8 + l8), build(raw + compose + compose),
                build(raw + b"\n# L8 Desugaring Mapping\n"),
                build(raw + b"ComposeStackTrace -> $$compose:\n"),
                build(full + b"unrelated.Other -> x:\n")):
            with self.assertRaises(ValueError):
                self.mapping.write_bytes(broken)
                r8.mapping_id(self.mapping)

    def test_marker_must_belong_to_release_dex_and_match_the_mapping(self):
        magic = b"dex\n039\0"
        marker = b'~~R8{"backend":"dex","compilation-mode":"release","pg-map-id":"abcdef0"}\0'
        with zipfile.ZipFile(self.apk, "w") as archive:
            archive.writestr("classes.dex", magic)
            archive.writestr("classes10.dex", magic + b"x" * (1024 * 1024 - 2) + marker)
        r8.check_marker(self.apk, "abcdef0")
        with self.assertRaises(ValueError):
            r8.check_marker(self.apk, "1234567")
        for payload in (magic, marker, magic + marker.replace(b"release", b"debug"),
                        magic + marker.replace(b"~~R8", b"~~D8"), magic + b"~~R8{bad}\0"):
            with zipfile.ZipFile(self.apk, "w") as archive:
                archive.writestr("classes.dex", payload)
                archive.writestr("assets/classes2.dex", magic + marker)
            with self.subTest(payload=payload), self.assertRaises(ValueError):
                r8.check_marker(self.apk, "abcdef0")

    def test_real_descriptor_flags_and_overload_ambiguity(self):
        owner = "com.kiyori.platform.memory.KiyoriMemoryCore"
        smali = """.class public final Lcom/kiyori/platform/memory/KiyoriMemoryCore;
.method private static final native planDocument(Ljava/lang/String;)Ljava/lang/String;
.end method
.method private static final native projectGraph(Ljava/lang/String;)Ljava/lang/String;
.end method
"""
        r8.check_class(owner, smali)
        for changed in (smali.replace("MemoryCore", "Renamed"), smali.replace("static ", ""),
                        smali.replace("native ", ""), smali.replace("projectGraph", "a"),
                        smali.replace("(Ljava/lang/String;)", "(J)"),
                        smali + ".method private static native projectGraph(J)I\n"):
            with self.subTest(smali=changed), self.assertRaises(ValueError):
                r8.check_class(owner, changed)

    def test_callbacks_are_public_instance_methods(self):
        smali = f""".class public interface abstract {r8.OBSERVER_TYPE}
.method public abstract onPerformance(IJJJ)V
.end method
.method public abstract onProgress(III)V
.end method
"""
        r8.check_class(r8.OBSERVER, smali)
        for changed in (smali.replace("public", "private"), smali.replace("abstract", "static"),
                        smali.replace("(IJJJ)", "(IJJ)"), smali.replace("onProgress", "a")):
            with self.subTest(smali=changed), self.assertRaises(ValueError):
                r8.check_class(r8.OBSERVER, changed)

    def test_mapping_selects_binary_classes_but_not_members_or_find_class_names(self):
        site = next(iter(r8.TOKEN_SITES)) + "callback$1"
        lines = [f"{site} -> x.a:\n", "    boolean onToken(java.lang.String) -> t\n",
                 f"{r8.HOST} -> x.b:\n", "kotlin.Pair -> x.c:\n", "other.Helper -> x.d:\n"]
        self.assertEqual(r8._reverse_names(lines), {site: "x.a", r8.HOST: "x.b"})
        for bad in ("x.c", "x!bad"):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                r8._reverse_names(lines + [f"{site} -> {bad}:\n"])

    @staticmethod
    def reverse_fixture():
        def header(owner, flags="final"):
            return f".class public {flags} L{owner.replace('.', '/')};\n"

        def implementation(owner, interface, name, signature):
            return (header(owner) + f".implements L{interface.replace('.', '/')};\n"
                    + f".method public final {name}{signature}\n.end method\n")

        names = {r8.HOST: "q.h", r8.DISPATCHER: "q.d", r8.LLAMA_TOKEN: "t.l", r8.WEB_CONFIG: "w.c"}
        code = {}
        for interface, (name, descriptor) in r8.INTERFACES.items():
            owner = names.get(interface, interface)
            code[owner] = (header(owner, "interface abstract")
                           + f".method public abstract {name}{descriptor}\n.end method\n")
        for index, (prefix, interface) in enumerate(r8.TOKEN_SITES.items()):
            owner = f"callbacks.t{index}"
            names[prefix + "callback$1"] = owner
            code[owner] = implementation(owner, names.get(interface, interface), "onToken", "(Ljava/lang/String;)Z")
        code["q.d"] = implementation("q.d", "q.h", "onCall",
                                     "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;")
        code[r8.NODE] = header(r8.NODE) + ".method public final onOutput(Ljava/lang/String;Z)V\n.end method\n"
        code[r8.PAIR] = (header(r8.PAIR) + ".method public getFirst()Ljava/lang/Object;\n.end method\n"
                         + ".method public getSecond()Ljava/lang/Object;\n.end method\n")
        code["w.c"] = (header("w.c") + ".field private final javaScriptEnabled:Z\n"
                       + ".field private final domStorageEnabled:Z\n.field private final allowFileAccess:Z\n"
                       + ".method public constructor <init>()V\n.end method\n")
        return names, code

    def test_actual_dex_must_retain_concrete_implementations_fields_and_erased_getters(self):
        names, code = self.reverse_fixture()
        self.assertEqual([], r8.reverse_contract_gaps(names, code.__getitem__))
        for owner, before, after in (
            ("callbacks.t0", "onToken", "a"),
            ("callbacks.t1", "public final onToken", "public static onToken"),
            ("callbacks.t2", "public final onToken", "public abstract onToken"),
            ("callbacks.t2", ".implements", "# .implements"),
            ("q.d", "Lq/h;", "Lq/other;"),
            ("q.d", "onCall", "a"),
            (r8.AUDIO, "([FZ)", "(Z[F)"),
            (r8.NODE, "(Ljava/lang/String;Z)", "(ZLjava/lang/String;)"),
            (r8.PAIR, "getSecond", "b"),
            (r8.PAIR, "getFirst()Ljava/lang/Object;", "getFirst()Ljava/lang/String;"),
            ("w.c", "allowFileAccess:Z", "a:Z"),
            ("w.c", "domStorageEnabled:Z", "domStorageEnabled:I"),
            ("w.c", "final javaScriptEnabled", "static javaScriptEnabled"),
            ("w.c", "<init>()V", "<init>(Z)V"),
        ):
            with self.subTest(owner=owner, before=before):
                changed = {**code, owner: code[owner].replace(before, after)}
                self.assertEqual(1, len(r8.reverse_contract_gaps(names, changed.__getitem__)))

    def test_baseline_reports_missing_callback_sites_and_strict_mode_rejects_them(self):
        names, code = self.reverse_fixture()
        del names[next(iter(r8.TOKEN_SITES)) + "callback$1"]
        body = "".join(f"{source} -> {target}:\n" for source, target in names.items()).encode()
        digest = hashlib.sha256(body).hexdigest()
        self.mapping.write_bytes(
            f"# compiler: R8\n# pg_map_id: {digest}\n# pg_map_hash: SHA-256 {digest}\n".encode() + body
        )
        with zipfile.ZipFile(self.apk, "w") as archive:
            archive.writestr("classes.dex", b"dex\n039\0" + b'~~R8{"backend":"dex","compilation-mode":"release",'
                             + b'"pg-map-id":"' + digest.encode() + b'"}\0')

        def analyzer(executable, args, apk):
            owner = args[-1]
            if owner == r8.NODE:
                raise RuntimeError("sensitive analyzer output")
            if owner in code:
                return code[owner]
            methods = r8.JNI_METHODS.get(owner) or r8.CALLBACKS[owner]
            flags = "static native" if owner in r8.JNI_METHODS else "public abstract"
            return f".class public L{owner.replace('.', '/')};\n" + "".join(
                f".method {flags} {name}{signature}\n.end method\n" for name, signature in methods.items())

        with patch.object(r8, "_run_apkanalyzer", analyzer):
            report = r8.audit(self.apk, self.mapping, Path(__file__))
            self.assertEqual(28, report["jniMethods"])
            self.assertEqual(2, report["callbacks"])
            self.assertEqual([r8.NODE + ": analyzer unavailable", next(iter(r8.TOKEN_SITES)) + ": missing mapping"],
                             report["reverseContractGaps"])
            with self.assertRaisesRegex(ValueError, "Unverified reverse contracts"):
                r8.audit(self.apk, self.mapping, Path(__file__), require_reverse=True)
