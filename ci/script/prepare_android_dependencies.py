#!/usr/bin/env python3
"""Validate and unpack the fixed Android CI dependency archives."""

from __future__ import annotations

import argparse
import json
import os
import shutil
import stat
import subprocess
import sys
import tempfile
import unicodedata
import zipfile
from pathlib import Path, PurePosixPath

from prepare_mpv_player_dependency import (
    FFMPEGKIT_CLOSURE_MANIFEST_RELATIVE_PATH,
    materialize_ffmpeg_player_dependency,
    materialize_mpv_player_dependency,
    remove_retired_player_native_owners,
    sha256_file,
)


PROFILE_ARCHIVES = {
    "jvm": ("libs.zip",),
    "full": ("libs.zip", "models.zip", "subpack.zip", "jniLibs.zip"),
}
ARCHIVE_ROOTS = {
    "libs.zip": "apps/android/libs",
    "models.zip": "apps/android/src/main/assets/models",
    "subpack.zip": "apps/android/src/main/assets/subpack",
    "jniLibs.zip": "apps/android/src/main/jniLibs",
}
DRIVE_IDS = {
    "libs.zip": "1iiVkHVXLtcK6WX2LHwajTygMESn4bW4D",
    "models.zip": "1UUv500OQLGwUje6zD1VuYZzNV_29CXLh",
    "subpack.zip": "1yD7Xd3apvmNyAQcvfXeaer5WA1zzd97w",
    "jniLibs.zip": "156f7qBnBMwuo8oAyNyF0wgBDN5iGv_Me",
}
MAX_ARCHIVE_MEMBERS = 100_000
MAX_MEMBER_BYTES = 4 * 1024**3
MAX_ARCHIVE_BYTES = 8 * 1024**3
MAX_COMPRESSION_RATIO = 1_000
STALE_JNILIB_NAMES = {"libpl_droidsonroids_gif.so"}


def validate_member(info: zipfile.ZipInfo, allowed_root: str) -> None:
    member = PurePosixPath(info.filename)
    if member.is_absolute() or ".." in member.parts:
        raise ValueError(f"archive member escapes the repository: {info.filename}")
    # Never let ZIP normalization, Windows separators or alternate streams redirect a write.
    if (
        info.orig_filename != info.filename
        or not member.parts
        or info.filename != member.as_posix() + ("/" if info.is_dir() else "")
        or "\\" in info.filename
        or ":" in info.filename
        or any(part.endswith((" ", ".")) for part in member.parts)
        or (os.name == "nt" and any(os.path.isreserved(part) for part in member.parts))
    ):
        raise ValueError(f"archive member has an ambiguous path: {info.filename}")
    root = PurePosixPath(allowed_root)
    is_output = (member == root and info.is_dir()) or root in member.parents
    is_root_ancestor = (
        info.is_dir() and member != PurePosixPath(".") and member in root.parents
    )
    if not is_output and not is_root_ancestor:
        raise ValueError(
            f"archive member is outside the allowed root {allowed_root}: {info.filename}"
        )
    file_type = stat.S_IFMT(info.external_attr >> 16)
    allowed_types = {0, stat.S_IFDIR} if info.is_dir() else {0, stat.S_IFREG}
    if file_type not in allowed_types:
        raise ValueError(f"archive member has an unsafe file type: {info.filename}")
    if info.flag_bits & 0x1:
        raise ValueError(f"archive member is encrypted: {info.filename}")


def validate_archive(stream: zipfile.ZipFile, allowed_root: str) -> int:
    infos = stream.infolist()
    if len(infos) > MAX_ARCHIVE_MEMBERS:
        raise ValueError(f"archive contains too many members: {len(infos)}")

    seen: set[PurePosixPath] = set()
    files: set[PurePosixPath] = set()
    parents: set[PurePosixPath] = set()
    regular_members = 0
    total_size = 0
    for info in infos:
        validate_member(info, allowed_root)
        member = PurePosixPath(unicodedata.normalize("NFC", info.filename).casefold())
        if member in seen:
            raise ValueError(f"archive contains a duplicate member: {info.filename}")
        if (not info.is_dir() and member in parents) or any(parent in files for parent in member.parents):
            raise ValueError(f"archive contains a file/directory conflict: {info.filename}")
        seen.add(member)
        parents.update(member.parents)
        if not info.is_dir():
            files.add(member)

        if info.file_size > MAX_MEMBER_BYTES:
            raise ValueError(f"archive member is too large: {info.filename}")
        total_size += info.file_size
        if total_size > MAX_ARCHIVE_BYTES:
            raise ValueError("archive expands beyond the allowed size")
        if info.file_size > 0 and (
            info.compress_size == 0
            or info.file_size > info.compress_size * MAX_COMPRESSION_RATIO
        ):
            raise ValueError(
                f"archive member exceeds the compression ratio limit: {info.filename}"
            )

        if not info.is_dir() and member.name != ".keep":
            regular_members += 1

    if regular_members == 0:
        raise ValueError("archive has no usable files")
    return regular_members


def checked_path(destination: Path) -> Path:
    if ".." in destination.parts:
        raise ValueError(f"ambiguous dependency path: {destination}")
    destination = destination.absolute()
    current = Path(destination.anchor)
    for part in destination.parts[1:]:
        current /= part
        try:
            metadata = current.lstat()
        except FileNotFoundError:
            break
        if stat.S_ISLNK(metadata.st_mode) or (
            getattr(metadata, "st_file_attributes", 0) & stat.FILE_ATTRIBUTE_REPARSE_POINT
        ):
            raise ValueError(f"archive destination contains a symbolic link: {current}")
    return destination


def require_fresh_roots(repository: Path, names: tuple[str, ...]) -> None:
    for name in names:
        root = checked_path(repository / ARCHIVE_ROOTS[name])
        if not root.exists():
            continue
        # Fresh checkouts track apps/android/libs/.keep. Never replace even that file.
        placeholder = root / ".keep"
        if (
            name == "libs.zip"
            and root.is_dir()
            and list(root.iterdir()) == [placeholder]
            and checked_path(placeholder).is_file()
            and placeholder.stat().st_size <= 2
            and placeholder.read_bytes() in (b"\n", b"\r\n")
        ):
            continue
        raise FileExistsError(f"refusing to replace Android dependency root: {root}")


def extract_member(
    stream: zipfile.ZipFile,
    info: zipfile.ZipInfo,
    repository: Path,
) -> Path | None:
    member = PurePosixPath(info.filename)
    destination = repository.joinpath(*member.parts)
    checked_path(destination)

    if info.is_dir():
        destination.mkdir(parents=True, exist_ok=True)
        checked_path(destination)
        return None

    destination.parent.mkdir(parents=True, exist_ok=True)
    checked_path(destination)
    with stream.open(info) as source, destination.open("xb") as target:
        written = 0
        while chunk := source.read(1024 * 1024):
            written += len(chunk)
            if written > info.file_size or written > MAX_MEMBER_BYTES:
                raise ValueError(f"archive member exceeded its declared size: {info.filename}")
            target.write(chunk)
    if written != info.file_size:
        raise ValueError(f"archive member size does not match its metadata: {info.filename}")
    return destination


def extract_archive(archive: Path, repository: Path) -> set[Path]:
    if not checked_path(archive).is_file():
        raise FileNotFoundError(f"required Android dependency archive is missing: {archive}")
    repository = checked_path(repository)
    allowed_root = ARCHIVE_ROOTS[archive.name]
    output_root = checked_path(repository / allowed_root)
    if output_root.exists():
        raise FileExistsError(f"archive extraction requires a fresh root: {output_root}")
    with zipfile.ZipFile(archive) as stream:
        try:
            validate_archive(stream, allowed_root)
        except ValueError as error:
            raise ValueError(f"invalid Android dependency archive {archive}: {error}") from error
        outputs: set[Path] = set()
        for info in stream.infolist():
            # WebToApp owns the source-built Android shell; retain the Windows input only.
            if info.filename == "apps/android/src/main/assets/subpack/android.apk":
                continue
            output = extract_member(stream, info, repository)
            if output is not None:
                outputs.add(output)
    return outputs


def verify_outputs(profile: str, repository: Path, extracted_files: set[Path]) -> None:
    library_root = repository / "apps/android" / "libs"
    libraries = [
        path
        for path in extracted_files
        if path.parent == library_root
        and path.suffix in {".aar", ".jar"}
        and path.is_file()
        and not path.is_symlink()
    ]
    if not libraries:
        raise ValueError("libs.zip did not provide an AAR or JAR in apps/android/libs")
    if profile == "full":
        for relative_path in (
            "apps/android/src/main/assets/models",
            "apps/android/src/main/assets/subpack",
            "apps/android/src/main/jniLibs",
        ):
            output_root = repository / relative_path
            if not output_root.is_dir():
                raise ValueError(f"Android dependency output is missing: {relative_path}")
            files = [
                path
                for path in extracted_files
                if path.is_relative_to(output_root)
                and path.is_file()
                and not path.is_symlink()
                and path.name != ".keep"
            ]
            if not files:
                raise ValueError(f"Android dependency output contains no usable files: {relative_path}")


def synchronize_native_runtime(
    repository: Path,
    android_ndk: Path,
    extracted_files: set[Path],
) -> None:
    """Remove manual native copies now owned by resolved Maven dependencies."""

    if not android_ndk.is_dir():
        raise FileNotFoundError(f"Android NDK is missing: {android_ndk}")

    jni_root = repository / "apps/android" / "src" / "main" / "jniLibs"
    for path in tuple(extracted_files):
        if path.is_relative_to(jni_root) and (
            path.name in STALE_JNILIB_NAMES or path.name == "libc++_shared.so"
        ):
            path.unlink()
            extracted_files.remove(path)


def preflight_archives(profile: str, archives: Path) -> dict[Path, str]:
    # These fingerprints detect changes during preparation. They cannot authenticate
    # the download or a cache hit without independently reviewed archive digests.
    fingerprints = {}
    for name in PROFILE_ARCHIVES[profile]:
        archive = checked_path(archives / name)
        if not archive.is_file():
            raise FileNotFoundError(f"required Android dependency archive is missing: {archive}")
        with zipfile.ZipFile(archive) as stream:
            validate_archive(stream, ARCHIVE_ROOTS[name])
        fingerprints[archive] = sha256_file(archive)
    return fingerprints


def check_ndk(repository: Path, android_ndk: Path | None) -> Path:
    if android_ndk is None:
        raise ValueError("--android-ndk is required for the full profile")
    properties = checked_path(android_ndk / "source.properties")
    if not properties.is_file():
        raise FileNotFoundError(f"Android NDK source.properties is missing: {properties}")
    toolchains = checked_path(repository / "toolchains.json")
    expected = json.loads(toolchains.read_text(encoding="utf-8"))["android"]["ndk"]
    revisions = [
        value.strip()
        for line in properties.read_text(encoding="utf-8").splitlines()
        for key, sep, value in [line.partition("=")]
        if sep and key.strip() == "Pkg.Revision"
    ]
    if not isinstance(expected, str) or not expected or revisions != [expected]:
        raise ValueError(f"Android NDK revision mismatch: expected {expected}")
    return properties.parent


def publish_files(stage: Path, destination: Path, outputs: set[Path]) -> None:
    # Staging is on the same volume. link() creates an exclusive name and never
    # replaces an existing file. Keep the source until rollback is no longer needed.
    published: list[tuple[Path, Path]] = []
    created: dict[Path, os.stat_result | None] = {}
    try:
        for source in sorted(outputs):
            relative = source.relative_to(stage)
            for parent in reversed(relative.parents):
                directory = checked_path(destination / parent)
                if not directory.exists():
                    directory.mkdir()
                    created[directory] = None
                    created[directory] = directory.lstat()
            target = checked_path(destination / relative)
            if not checked_path(source).is_file():
                raise ValueError(f"invalid staged dependency: {source}")
            os.link(source, target)
            published.append((source, target))
    except BaseException as failure:
        # A locked or replaced path cannot prevent cleanup of other owned paths.
        # Keep the publication error as the primary exception, including its traceback.
        for source, target in reversed(published):
            try:
                if not checked_path(target).exists():
                    continue
                if not target.is_file() or not target.samefile(source):
                    raise ValueError("file identity changed")
                target.unlink()
            except Exception as cleanup_error:
                failure.add_note(f"Rollback retained file {target}: {cleanup_error}")
        for directory, identity in reversed(created.items()):
            try:
                if not checked_path(directory).exists():
                    continue
                if identity is None or not os.path.samestat(directory.lstat(), identity):
                    raise ValueError("directory identity changed")
                directory.rmdir()
            except Exception as cleanup_error:
                failure.add_note(f"Rollback retained directory {directory}: {cleanup_error}")
        raise


def download_dependencies(profile: str, destination: Path, runner_temp: Path) -> None:
    destination = checked_path(destination)
    if destination.exists():
        raise FileExistsError(f"refusing to replace Android dependency cache: {destination}")
    destination.parent.mkdir(parents=True, exist_ok=True)
    with (
        tempfile.TemporaryDirectory(dir=checked_path(runner_temp), prefix="gdown-") as env,
        tempfile.TemporaryDirectory(dir=checked_path(destination.parent), prefix=".android-download-") as temp,
    ):
        stage = Path(temp)
        python = Path(env) / ("Scripts/python.exe" if os.name == "nt" else "bin/python")
        subprocess.run([sys.executable, "-m", "venv", env], check=True)
        subprocess.run(
            [python, "-m", "pip", "install", "--disable-pip-version-check", "gdown==6.1.0"],
            check=True,
        )
        for name in PROFILE_ARCHIVES[profile]:
            url = f"https://drive.google.com/uc?id={DRIVE_IDS[name]}"
            subprocess.run([python, "-m", "gdown", url, "--output", stage / name], check=True)
        archives = preflight_archives(profile, stage)
        if destination.exists():
            raise FileExistsError(f"refusing to replace Android dependency cache: {destination}")
        publish_files(stage, destination, set(archives))


def prepare_dependencies(
    profile: str, archives: Path, repository: Path, android_ndk: Path | None = None
) -> None:
    repository = checked_path(repository)
    if not repository.is_dir() or repository == repository.parent:
        raise ValueError(f"invalid Android build workspace: {repository}")
    names = PROFILE_ARCHIVES[profile]
    require_fresh_roots(repository, names)
    if profile == "full":
        android_ndk = check_ndk(repository, android_ndk)
    manifest = checked_path(repository / FFMPEGKIT_CLOSURE_MANIFEST_RELATIVE_PATH)
    if not manifest.is_file():
        raise FileNotFoundError(f"missing FFmpegKit closure manifest: {manifest}")
    fingerprints = preflight_archives(profile, archives)
    with tempfile.TemporaryDirectory(dir=repository, prefix=".android-dependencies-") as temp:
        stage = Path(temp)
        # The existing AAR validator reads its selected product from this exact path.
        staged_manifest = stage / FFMPEGKIT_CLOSURE_MANIFEST_RELATIVE_PATH
        staged_manifest.parent.mkdir(parents=True)
        shutil.copyfile(manifest, staged_manifest)
        outputs = stage_dependencies(profile, stage, fingerprints, android_ndk)
        require_fresh_roots(repository, names)
        placeholder = Path(ARCHIVE_ROOTS["libs.zip"]) / ".keep"
        if (repository / placeholder).is_file():
            outputs.discard(stage / placeholder)
        publish_files(stage, repository, outputs)


def stage_dependencies(
    profile: str, stage: Path, fingerprints: dict[Path, str], android_ndk: Path | None
) -> set[Path]:
    extracted_files: set[Path] = set()
    for archive, digest in fingerprints.items():
        extracted_files.update(extract_archive(archive, stage))
        if sha256_file(checked_path(archive)) != digest:
            raise ValueError(f"Android dependency archive changed during preparation: {archive}")
    for removed in remove_retired_player_native_owners(stage):
        extracted_files.discard(removed)
    if profile == "full":
        if android_ndk is None:
            raise ValueError("--android-ndk is required for the full profile")
        synchronize_native_runtime(stage, android_ndk, extracted_files)
    extracted_files.add(materialize_mpv_player_dependency(stage))
    extracted_files.add(materialize_ffmpeg_player_dependency(stage))
    verify_outputs(profile, stage, extracted_files)
    return extracted_files


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--profile", choices=tuple(PROFILE_ARCHIVES), required=True)
    parser.add_argument("--archives", type=Path, required=True)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--repository", type=Path)
    mode.add_argument("--download", type=Path, metavar="RUNNER_TEMP")
    parser.add_argument("--android-ndk", type=Path)
    args = parser.parse_args()
    if args.download is not None:
        download_dependencies(args.profile, args.archives, args.download)
        return 0
    prepare_dependencies(args.profile, args.archives, args.repository, args.android_ndk)
    print(f"Prepared Android {args.profile} dependencies from {args.archives}.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
