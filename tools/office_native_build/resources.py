"""从固定 LibreOffice 构建树生成独立办公 assets；不生成或宣称可用 native runtime。"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
from collections.abc import Callable

try:
    from . import prepare
except ImportError:
    import prepare


RESOURCE_SOURCES = {
    "android/source/build.gradle": "1a15e04d41853b2b24d910d1d9b4a2aae9987927401bdb4bea058b89ead58595",
    "android/source/fonts.conf": "b54cb0e21856625aa9fc08972176d8aaddbc2759283100cf93c44b82ffb9a86f",
    "android/mobile-config.py": "da727355711bc8cf1411a5778a15d7390be4c18589811de9781b47ba34a52bf8",
    "i18npool/CustomTarget_breakiterator.mk": "75cd15a72047d249f119d5fdfa546850c9e7e8710ea2013e84d11b4bf2fa9ae8",
    "i18npool/Library_i18npool.mk": "e3c44f09685b854e78c3e945f3e9f9e547538c67da389c5ce437ed055a72eddf",
    "i18npool/source/breakiterator/breakiterator_unicode.cxx": "38cfdcb8a6613a75d725beae5eb65adf9c567e6cc5e362e3bb8f5111c913d304",
}
FONT_PATTERNS = ("Liberation*.ttf", "Caladea-*.ttf", "Carlito-*.ttf", "Gen*.ttf", "opens___.ttf")
UI_FILES = {
    "annotation.ui", "hfmenubutton.ui", "inforeadonlydialog.ui", "pbmenubutton.ui",
    "scrollbars.ui", "tabbuttons.ui", "tabbuttonsmirrored.ui", "tabviewbar.ui",
}


def digest(path: Path) -> str:
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def input_file(source: Path, relative: str) -> Path:
    path = source / relative
    # instdir 可包含上游构建建立的链接，但来源必须仍在这棵构建树内。
    if not path.resolve().is_relative_to(source.resolve()) or not path.is_file():
        raise prepare.BuildInputError(f"缺失或越界的办公资源输入：{relative}")
    if path.stat().st_size == 0:
        raise prepare.BuildInputError(f"办公资源输入为空：{relative}")
    return path


def resource_plan(source: Path) -> dict[str, str]:
    """镜像固定 build.gradle 的 copyAssets/copyUnpackAssets，显式保留每类必要输入。"""
    plan = {
        "unpack/program/offapi.rdb": "instdir/program/types/offapi.rdb",
        "unpack/program/oovbaapi.rdb": "instdir/program/types/oovbaapi.rdb",
        "unpack/program/udkapi.rdb": "instdir/program/types.rdb",
        "program/services.rdb": "instdir/program/services.rdb",
        "program/services/services.rdb": "instdir/program/services/services.rdb",
        "office/licenses/LICENSE": "instdir/LICENSE",
        "office/licenses/NOTICE": "instdir/NOTICE",
        "office/licenses/COPYING": "COPYING",
        "office/licenses/COPYING.MPL": "COPYING.MPL",
        "office/licenses/COPYING.LGPL": "COPYING.LGPL",
    }

    def add_group(directory: str, patterns: tuple[str, ...], target: str) -> None:
        for pattern in patterns:
            matches = sorted((source / directory).glob(pattern))
            files = [p for p in matches if p.is_file()]
            if not files:
                raise prepare.BuildInputError(f"缺少办公资源组：{directory}/{pattern}")
            for path in files:
                relative = path.relative_to(source / directory).as_posix()
                plan[f"{target}/{relative}"] = path.relative_to(source).as_posix()

    # Kiyori bootstraprc 的 UserInstallation 是 data/profile；psp::getFontPath 在它后拼 user/fonts。
    # 保留上游 data/user/fonts 会让随包字体存在却永远不被发现。
    add_group("instdir/share/fonts/truetype", FONT_PATTERNS, "unpack/profile/user/fonts")
    # build.gradle 仍含历史 *.data 通配符，但固定 26.2 源码已通过 ICU 和静态 OpenOffice_dat
    # 提供断词（Library_i18npool + udata_setAppData），CustomTarget 不再生成这些 .data。
    # 保留上游“若存在则复制”的行为；不能把不存在的历史产物当作永远无法通过的必需条件。
    for path in sorted((source / "workdir/CustomTarget/i18npool/breakiterator").glob("*.data")):
        plan[f"share/{path.name}"] = path.relative_to(source).as_posix()
    # 注册表和 drawingML 形状数据是实际导入/排版输入，不能把空目录算作复制成功。
    add_group("instdir/share", ("registry/**/*", "filter/**/*"), "share")
    for excluded in ("share/registry/main.xcd", "share/registry/res/registry_en-US.xcd"):
        plan.pop(excluded, None)
    config = source / "instdir/share/config"
    add_group("instdir/share/config", ("images_*.zip", "**/simpress/**/*.xml"), "share/config")
    for path in sorted(config.rglob("*.ui")):
        if path.name in UI_FILES:
            plan[f"share/config/{path.relative_to(config).as_posix()}"] = path.relative_to(source).as_posix()
    # 新版本常使用 .mo 而无 .res；此项与上游一样可为空，不伪造本地化资源。
    for path in sorted((source / "instdir/program/resource").glob("*en-US.res")):
        plan[f"program/resource/{path.name}"] = path.relative_to(source).as_posix()
    for relative in plan.values():
        input_file(source, relative)
    for relative in ("instdir/share/registry/main.xcd", "instdir/share/registry/res/registry_en-US.xcd"):
        input_file(source, relative)
    return dict(sorted(plan.items()))


def bootstrap_files(commit: str) -> dict[str, str]:
    # cppuhelper/source/paths.cxx 与 desktop/source/app/appinit.cxx 写死 /assets/program/unorc。
    # 只改 bootstrap URL 不能迁移命名空间，必须保持上游 program/share 路径并在 APK 合并时核对冲突。
    return {
        "unpack/program/sofficerc": "[Bootstrap]\nLogo=1\nNativeProgress=1\n"
            "URE_BOOTSTRAP=file:///assets/program/fundamentalrc\n"
            "HOME=$APP_DATA_DIR/cache\nOSL_SOCKET_PATH=$APP_DATA_DIR/cache\n",
        "program/fundamentalrc": "[Bootstrap]\nLO_LIB_DIR=file://$APP_DATA_DIR/lib/\n"
            "BRAND_BASE_DIR=file:///assets\nBRAND_SHARE_SUBDIR=share\n"
            "CONFIGURATION_LAYERS=xcsxcu:${BRAND_BASE_DIR}/share/registry res:${BRAND_BASE_DIR}/share/registry\n"
            "URE_BIN_DIR=file:///assets/ure/bin/dir/nothing-here/we-can/exec-anyway\n",
        "program/bootstraprc": "[Bootstrap]\nInstallMode=<installmode>\nProductKey=LibreOffice 26.2\n"
            "UserInstallation=file://$APP_DATA_DIR/profile\n",
        "program/unorc": "[Bootstrap]\nURE_INTERNAL_LIB_DIR=file://$APP_DATA_DIR/lib/\n"
            "UNO_TYPES=file://$APP_DATA_DIR/program/udkapi.rdb file://$APP_DATA_DIR/program/offapi.rdb "
            "file://$APP_DATA_DIR/program/oovbaapi.rdb\n"
            "UNO_SERVICES=file:///assets/program/services.rdb file:///assets/program/services/services.rdb\n",
        "program/versionrc": f"[Version]\nAllLanguages=en-US\nbuildid={commit}\nReferenceOOoMajorMinor=4.1\n",
        "share/config/soffice.cfg/empty": "",
    }


def generate(source: Path, output: Path, lock: dict, verify_source: Callable[[], None]) -> dict:
    source = source.resolve(strict=True)
    output = output.absolute()
    if output.exists() or output.is_symlink():
        raise prepare.BuildInputError("资源输出必须是新目录，不覆盖已有构建或用户文件")
    if output.resolve().is_relative_to(source):
        raise prepare.BuildInputError("资源输出不得写入上游源码/构建树")
    for relative, expected in RESOURCE_SOURCES.items():
        if digest(input_file(source, relative)) != expected:
            raise prepare.BuildInputError(f"资源生成规则与固定源码不符：{relative}")
    config_path = input_file(source, "config_host.mk")
    config_digest = digest(config_path)
    config = config_path.read_text(encoding="utf-8")
    for key, value in {"OS": "ANDROID", "CPUNAME": "AARCH64", "ANDROID_API_LEVEL": str(lock["android_api"]),
                       "ANDROID_NDK_VERSION": lock["ndk_revision"], "ANDROID_PACKAGE_NAME": "com.kiyori",
                       "ENABLE_ANDROID_EDITING": "TRUE"}.items():
        if re.findall(rf"^export {key}=(.*)$", config, re.MULTILINE) != [value]:
            raise prepare.BuildInputError(f"资源构建配置不匹配：{key}")
    plan = resource_plan(source)
    output.parent.mkdir(parents=True, exist_ok=True)
    # 仅清理本调用独占创建的临时目录。最后一步 rename 才发布，失败不留下半个可消费包。
    temporary = Path(tempfile.mkdtemp(prefix=".office-resources-", dir=output.parent))
    try:
        assets = temporary / "assets"
        provenance = {}

        def write(relative: str, content: bytes, origin: str) -> None:
            path = assets / relative
            path.parent.mkdir(parents=True, exist_ok=True)
            with path.open("xb") as stream:
                stream.write(content)
            provenance[relative] = origin

        input_digests = dict(RESOURCE_SOURCES, **{"config_host.mk": config_digest})
        for target, origin in plan.items():
            original = input_file(source, origin)
            expected = digest(original)
            destination = assets / target
            destination.parent.mkdir(parents=True, exist_ok=True)
            with original.open("rb") as incoming, destination.open("xb") as outgoing:
                shutil.copyfileobj(incoming, outgoing)
            if digest(destination) != expected or digest(original) != expected:
                raise prepare.BuildInputError(f"资源在复制期间发生变化：{origin}")
            input_digests[origin] = expected
            provenance[target] = origin
        for target, value in bootstrap_files(lock["commit"]).items():
            write(target, value.encode("utf-8"), "kiyori:bootstrap")
        for patch in prepare.source_patches(lock):
            write(f"office/licenses/{Path(patch['path']).name}", prepare.locked_patch_file(patch), "kiyori:source-patch")
        fonts_path = input_file(source, "android/source/fonts.conf")
        fonts = fonts_path.read_text(encoding="utf-8")
        if fonts.count("@@APPLICATION_ID@@") != 1:
            raise prepare.BuildInputError("fontconfig application ID 占位符不符合固定输入")
        write("unpack/etc/fonts/fonts.conf", fonts.replace("@@APPLICATION_ID@@", "com.kiyori").encode("utf-8"),
              "android/source/fonts.conf")
        for relative in ("share/registry/main.xcd", "share/registry/res/registry_en-US.xcd"):
            original = input_file(source, f"instdir/{relative}")
            expected = digest(original)
            target = assets / relative
            target.parent.mkdir(parents=True, exist_ok=True)
            # 运行已核验摘要的上游裁剪器，使用调用者的仓库 Python，不复制一套裁剪逻辑。
            subprocess.run([sys.executable, "-B", str(source / "android/mobile-config.py"), str(original), str(target)],
                           check=True, capture_output=True)
            if digest(original) != expected or not target.is_file() or target.stat().st_size == 0:
                raise prepare.BuildInputError("注册表裁剪输入变化或未生成输出")
            input_digests[f"instdir/{relative}"] = expected
            provenance[relative] = f"instdir/{relative} + android/mobile-config.py"
        files = [{"path": relative, "size": (assets / relative).stat().st_size,
                  "sha256": digest(assets / relative), "source": origin,
                  "unpack": relative.startswith("unpack/")}
                 for relative, origin in sorted(provenance.items())]
        manifest = {
            "schema": 1, "artifact": "office_resources", "application_id": "com.kiyori",
            "source_commit": lock["commit"], "source_patches": prepare.source_patches(lock),
            "resource_rules": RESOURCE_SOURCES, "input_sha256": dict(sorted(input_digests.items())),
            "fonts": {"bundled": [f["path"] for f in files if f["path"].startswith("unpack/profile/user/fonts/")],
                      "system_directory": "/system/fonts", "bundled_cjk": False,
                      "limitations": ["SimSun/宋体无 metric 兼容保证；字体替代可能改变换行与分页"]},
            "native_runtime_verified": False, "files": files,
        }
        (assets / "office/manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n",
                                               encoding="utf-8", newline="\n")
        # 必须在发布前重新确认终点不存在，避免重跑覆盖。输出目录只用于本地构建资产。
        if output.exists() or output.is_symlink():
            raise prepare.BuildInputError("资源输出已被其他操作创建")
        for relative, expected in input_digests.items():
            if digest(input_file(source, relative)) != expected:
                raise prepare.BuildInputError(f"资源生成期间输入发生变化：{relative}")
        verify_source()
        temporary.rename(output)
        return manifest
    finally:
        if temporary.exists():
            shutil.rmtree(temporary)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", required=True, help="Linux 源码绝对路径；WSL 下自动映射为只读 UNC")
    parser.add_argument("--wsl-distribution")
    parser.add_argument("--output", required=True, type=Path, help="本机新输出目录")
    args = parser.parse_args()
    try:
        source = prepare.absolute_directory(args.source)
        lock = prepare.load_lock(Path(__file__).with_name("source_lock.json"))
        host = prepare.Host(args.wsl_distribution)
        if prepare.source_patch_state(host, lock, source) != "applied":
            raise prepare.BuildInputError("必须完成固定加载补丁后才生成资源")
        if args.wsl_distribution:
            if os.name != "nt" or not args.wsl_distribution.replace("-", "").replace(".", "").isalnum():
                raise prepare.BuildInputError("WSL 资源读取需要 Windows 和有效的发行版名")
            local_source = Path("//wsl.localhost") / args.wsl_distribution / source.lstrip("/")
        else:
            local_source = Path(source)
        def verify_source() -> None:
            if prepare.source_patch_state(host, lock, source) != "applied":
                raise prepare.BuildInputError("资源生成期间上游源码发生变化")

        result = generate(local_source, args.output, lock, verify_source)
        print(json.dumps({"output": str(args.output.absolute()), "files": len(result["files"]),
                          "native_runtime_verified": False}, ensure_ascii=False))
        return 0
    except (OSError, ValueError, prepare.BuildInputError, subprocess.CalledProcessError) as error:
        print(f"Office resources: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
