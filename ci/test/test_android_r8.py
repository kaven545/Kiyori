"""Negative checks for the R8 artifact pair and decompiled JNI signatures."""
from __future__ import annotations

import hashlib
from pathlib import Path
import sys
import tempfile
import unittest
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
