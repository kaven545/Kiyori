"""Materialize the reviewed MD3 library as repository-owned, reproducible sources.

The staging tree is created from verified Git blobs by prepare_library_probe.py.
Only its source/build allowlist enters libraries/reader; caches and local settings
are never copied. The resulting project builds without the staging tree.
"""

import argparse
import hashlib
import json
from pathlib import Path
import sys

from audit_upstream import KIYORI, LOCK
from prepare_library_probe import replace_once, write


DIRECTORIES = ("app/src", "app/aboutlibraries", "app/cronetlib", "app/schemas",
               "modules/book", "modules/rhino", "modules/web")
FILES = ("LICENSE", "app/build.gradle.kts", "app/proguard-rules.pro",
         "app/cronet-proguard-rules.pro", "app/proguard-manga-engine.pro",
         "gradle/libs.versions.toml", "kiyori-resource-overlay.json")
EXCLUDED = {"build", ".gradle", ".kotlin", "node_modules", "local.properties"}


def vendor(staged: Path, source_inventory: Path) -> dict:
    staged = staged.resolve(strict=True)
    work = KIYORI / "work"
    if work.resolve() != work or work not in staged.parents:
        raise ValueError("Use a newly verified staging tree under work/")
    lock = json.loads(LOCK.read_text(encoding="utf-8"))
    overlay = json.loads((staged / "kiyori-resource-overlay.json").read_text(encoding="utf-8"))
    if overlay["commit"] != lock["commit"]:
        raise ValueError("Staging does not match the pinned source")
    pending = {}
    for directory in DIRECTORIES:
        for file in sorted((staged / directory).rglob("*")):
            path = file.relative_to(staged)
            if any(part in EXCLUDED for part in path.parts):
                continue
            if file.resolve() != file:
                raise ValueError(f"Refusing linked source: {path}")
            if file.is_file():
                pending[path.as_posix()] = file.read_bytes()
    for name in FILES:
        pending[name] = (staged / name).read_bytes()

    for name in ("app/build.gradle.kts", "modules/book/build.gradle.kts", "modules/rhino/build.gradle.kts"):
        text = pending[name].decode("utf-8").replace("libs.", "readerLibs.")
        # 自有宿主仍用 JVM 17；第三方源码也在同一字节码合同下验证，不复制工具链。
        text = text.replace("VERSION_21", "VERSION_17").replace("jvmToolchain(21)", "jvmToolchain(27)")
        text = text.replace("JavaLanguageVersion.of(21)", "JavaLanguageVersion.of(27)")
        if name == "app/build.gradle.kts":
            text = text.replace('project(":modules:book")', 'project(":reader:book")')
            text = text.replace('project(":modules:rhino")', 'project(":reader:rhino")')
            text = text.replace('${project.findProperty("CronetVersion")}', '128.0.6613.40')
            text = text.replace('${project.findProperty("CronetMainVersion")}', '128.0.0.0')
            text = replace_once(text, '    implementation(files("libs/reader-jsoup.jar"))\n',
                                '    implementation(files(relocateReaderJsoup.flatMap { it.outputJar }).builtBy(relocateReaderJsoup))\n')
            header = '''import com.kiyori.buildlogic.tasks.RelocateReaderJsoupTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

'''
            text = header + text
            text = replace_once(text, "aboutLibraries {", '''val readerParserInputs = configurations.create("readerParserInputs") {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}
dependencies {
    readerParserInputs(readerLibs.jsoup)
    readerParserInputs(readerLibs.jsoupxpath)
}
val relocateReaderJsoup = tasks.register<RelocateReaderJsoupTask>("relocateReaderJsoup") {
    jsoupJar.set(layout.file(readerParserInputs.elements.map { files -> files.single { it.asFile.name == "jsoup-1.16.2.jar" }.asFile }))
    xpathJar.set(layout.file(readerParserInputs.elements.map { files -> files.single { it.asFile.name == "JsoupXpath-2.5.5.jar" }.asFile }))
    outputJar.set(layout.buildDirectory.file("generated/readerParser/reader-jsoup.jar"))
}

aboutLibraries {''')
            text = text.replace("kotlin.jvmToolchain(27)", "kotlin {\n    jvmToolchain(27)\n    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }\n}")
            text = text.replace('    debugImplementation(readerLibs.androidx.compose.ui.test.manifest)\n', '')
            text = replace_once(text, '    sourceSets {\n', '    testOptions { unitTests.isIncludeAndroidResources = true }\n\n    sourceSets {\n')
        else:
            text = "import org.jetbrains.kotlin.gradle.dsl.JvmTarget\n\n" + text
            text += '\nkotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }\n'
        pending[name] = text.encode("utf-8")

    # provenance 保留原始逐文件摘要与资源改名；后续补丁的差异由 Git 和源码审计追踪。
    inventory = json.loads(source_inventory.read_text(encoding="utf-8"))
    if inventory["commit"] != lock["commit"] or inventory["tree"] != lock["tree"]:
        raise ValueError("Unexpected original source inventory")
    provenance = {**lock, "original_files": inventory["files"],
                  "resource_map": overlay["resource_map"],
                  "imported_files": [{"path": name, "sha256": hashlib.sha256(content).hexdigest()}
                                     for name, content in sorted(pending.items())]}
    target = KIYORI / "libraries/reader"
    target.mkdir(exist_ok=False)
    for name, content in pending.items():
        path = target / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(content)
    write(target / "upstream.json", json.dumps(provenance, ensure_ascii=False, indent=2) + "\n")
    return {"target": str(target), "commit": lock["commit"], "files": len(pending),
            "bytes": sum(map(len, pending.values()))}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--staged", type=Path, required=True)
    parser.add_argument("--source-inventory", type=Path, required=True)
    args = parser.parse_args()
    try:
        print(json.dumps(vendor(args.staged, args.source_inventory), indent=2))
    except (OSError, ValueError) as error:
        print(f"Reader source import failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
