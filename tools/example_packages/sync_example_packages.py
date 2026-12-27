from __future__ import annotations

import argparse
import hashlib
import json
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile
from dataclasses import dataclass
from pathlib import Path, PurePosixPath, PureWindowsPath

MANIFEST_FILENAMES = ("manifest.hjson", "manifest.json")
SYNCABLE_SUFFIXES = {".js", ".toolpkg"}
SYNC_MODES = ("normal", "test")
APP_PACKAGE = "com.kiyori"
ACTION_DEBUG_INSTALL_TOOLPKG = "com.ai.assistance.operit.DEBUG_INSTALL_TOOLPKG"
ACTION_DEBUG_REFRESH_PACKAGES = "com.ai.assistance.operit.DEBUG_REFRESH_PACKAGES"
RECEIVER_COMPONENT_TOOLPKG = (
    "com.kiyori/com.ai.assistance.operit.core.tools.packTool.ToolPkgDebugInstallReceiver"
)
RECEIVER_COMPONENT_REFRESH = (
    "com.kiyori/com.ai.assistance.operit.core.tools.packTool.PackageDebugRefreshReceiver"
)
REMOTE_PACKAGES_DIR = f"/sdcard/Android/data/{APP_PACKAGE}/files/packages"
HOT_RELOAD_STATE_FILE = ".sync_example_packages_hot_reload_state.json"
LOCAL_SYNC_STATE_FILE = ".sync_example_packages_local_state.json"


@dataclass(frozen=True)
class SyncPlanItem:
    mode: str  # copy | pack
    source: Path
    destination_name: str


@dataclass(frozen=True)
class SyncLayout:
    plans: tuple[SyncPlanItem, ...]
    state_dir: Path
    assets_dir: Path | None

    @property
    def packages_dir(self) -> Path:
        return self.state_dir / "packages"


def _npm_executable(platform: str = sys.platform) -> str:
    # Windows Python must launch npm.cmd rather than the PowerShell shim or extensionless wrapper.
    return "npm.cmd" if platform == "win32" else "npm"


def _run_checked_command(command: list[str], cwd: Path, *, dry_run: bool) -> None:
    command_text = subprocess.list2cmdline(command)
    if dry_run:
        print(f"DRY-RUN-CMD: (cd {cwd}) {command_text}")
        return

    print(f"RUN-CMD: (cd {cwd}) {command_text}")
    completed = subprocess.run(command, cwd=str(cwd))
    if completed.returncode != 0:
        raise RuntimeError(f"Command failed with exit code {completed.returncode}: {command_text}")


def _load_local_sync_state(path: Path) -> dict[str, dict[str, str]]:
    if not path.is_file():
        return {"prebuild": {}, "outputs": {}}

    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except Exception:
        return {"prebuild": {}, "outputs": {}}

    if not isinstance(data, dict):
        return {"prebuild": {}, "outputs": {}}

    normalized: dict[str, dict[str, str]] = {"prebuild": {}, "outputs": {}}
    for section in ("prebuild", "outputs"):
        entry = data.get(section, {})
        if not isinstance(entry, dict):
            continue
        normalized[section] = {
            str(name): str(signature)
            for name, signature in entry.items()
            if isinstance(name, str) and isinstance(signature, str)
        }
    return normalized


def _save_local_sync_state(path: Path, state: dict[str, dict[str, str]]) -> None:
    with tempfile.TemporaryDirectory(dir=path.parent, prefix=".state-") as directory:
        scratch = Path(directory) / path.name
        scratch.write_text(json.dumps(state, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
        scratch.replace(path)


def _iter_signature_files(paths: list[Path]) -> list[Path]:
    seen: set[Path] = set()
    files: list[Path] = []
    for path in paths:
        if not path.is_file():
            continue
        if path in seen:
            continue
        seen.add(path)
        files.append(path)
    files.sort(key=lambda p: p.as_posix().lower())
    return files


def _compute_paths_signature(base_dir: Path, paths: list[Path]) -> str:
    digest = hashlib.sha256()
    for file_path in _iter_signature_files(paths):
        relative_path = file_path.relative_to(base_dir).as_posix()
        digest.update(relative_path.encode("utf-8"))
        digest.update(b"\0")
        with file_path.open("rb") as handle:
            for chunk in iter(lambda: handle.read(1024 * 1024), b""):
                digest.update(chunk)
        digest.update(b"\0")
    return digest.hexdigest()


def _collect_root_prebuild_inputs(examples_dir: Path) -> list[Path]:
    paths: list[Path] = []
    tsconfig = examples_dir / "tsconfig.json"
    if tsconfig.is_file():
        paths.append(tsconfig)

    for child in examples_dir.iterdir():
        if child.is_file() and child.suffix.lower() in {".ts", ".d.ts"}:
            paths.append(child)

    types_dir = examples_dir / "types"
    if types_dir.is_dir():
        for file_path in types_dir.rglob("*"):
            if file_path.is_file() and file_path.suffix.lower() in {".ts", ".d.ts"}:
                paths.append(file_path)

    return paths


def _collect_child_prebuild_inputs(examples_dir: Path, child_dir: Path) -> list[Path]:
    paths: list[Path] = []
    tsconfig = child_dir / "tsconfig.json"
    if tsconfig.is_file():
        paths.append(tsconfig)

    for file_path in child_dir.rglob("*"):
        if "node_modules" in file_path.parts:
            continue
        if file_path.is_file() and file_path.suffix.lower() in {".ts", ".d.ts"}:
            paths.append(file_path)

    types_dir = examples_dir / "types"
    if types_dir.is_dir():
        for file_path in types_dir.rglob("*"):
            if file_path.is_file() and file_path.suffix.lower() in {".ts", ".d.ts"}:
                paths.append(file_path)

    for build_name in ("build.js", "build.mjs", "package.json", "manifest.json", "manifest.hjson"):
        candidate = child_dir / build_name
        if candidate.is_file():
            paths.append(candidate)

    return paths


def _needs_root_prebuild(examples_dir: Path, plans: list[SyncPlanItem]) -> bool:
    for plan in plans:
        if plan.mode != "copy":
            continue
        if plan.source.parent != examples_dir:
            continue
        sibling_ts = plan.source.with_suffix(".ts")
        sibling_dts = plan.source.with_suffix(".d.ts")
        if sibling_ts.is_file() or sibling_dts.is_file():
            return True
    return False


def _prebuild_signature(
    root: Path, inputs: str, copies: list[Path], package: Path | None = None,
) -> str | None:
    # Each selection has its own cache, but all compilers write into extensions/. A
    # different selection can replace the JS even if this one's TS is unchanged.
    outputs = list(copies)
    if package is not None:
        try:
            outputs.extend(_manifest_runtime_files(package))
        except FileNotFoundError:
            return None  # The compiler may still need to produce the entry point.
    if not outputs:
        return None  # No verifiable output (e.g. an HJSON manifest). Never reuse it.
    for output in outputs:
        if not output.is_file() or output.stat().st_size == 0:
            return None
        _validate_package_file(root, output, "prebuild output")
    return f"{inputs}:{_compute_paths_signature(root, outputs)}"


def _prebuild_examples(
    repo_root: Path,
    examples_dir: Path,
    plans: list[SyncPlanItem],
    *,
    dry_run: bool,
    local_state: dict[str, dict[str, str]],
) -> None:
    root_tsconfig = examples_dir / "tsconfig.json"
    if not root_tsconfig.is_file():
        raise FileNotFoundError(f"Missing tsconfig.json: {root_tsconfig}")

    prebuild_state = local_state.setdefault("prebuild", {})
    tool_inputs = [
        repo_root / "package-lock.json",
        repo_root / "node_modules/typescript/package.json",
        repo_root / "node_modules/esbuild/package.json",
    ]
    planned_child_dirs = [examples_dir / name for name in sorted(_prebuild_planned_child_names(examples_dir, plans))]
    for child_dir in planned_child_dirs:
        if not (child_dir / "tsconfig.json").is_file():
            raise FileNotFoundError(f"Missing tsconfig.json: {child_dir}")

    if _needs_root_prebuild(examples_dir, plans):
        root_inputs = _compute_paths_signature(repo_root, _collect_root_prebuild_inputs(examples_dir) + tool_inputs)
        root_copies = [plan.source for plan in plans if _needs_root_prebuild(examples_dir, [plan])]
        root_signature = _prebuild_signature(repo_root, root_inputs, root_copies)
        if root_signature is not None and prebuild_state.get("root") == root_signature:
            print(f"SKIP-PREBUILD(ROOT): {examples_dir}")
        else:
            _run_checked_command(
                [_npm_executable(), "exec", "--", "tsc", "-p", str(root_tsconfig)],
                cwd=repo_root,
                dry_run=dry_run,
            )
            if not dry_run:
                built = _prebuild_signature(repo_root, root_inputs, root_copies)
                if built is None:
                    raise ValueError("Missing root JS after prebuild")
                prebuild_state["root"] = built
    else:
        print("SKIP-PREBUILD(ROOT): no planned root TS outputs")

    for child_dir in planned_child_dirs:
        tsconfig = child_dir / "tsconfig.json"

        child_inputs = _compute_paths_signature(
            repo_root,
            _collect_child_prebuild_inputs(examples_dir, child_dir) + tool_inputs + [child_dir / "package-lock.json"],
        )
        child_key = f"child:{child_dir.name}"
        manifest = _find_manifest_file(child_dir)
        copies = [p.source for p in plans if p.mode == "copy" and p.source == examples_dir / f"{child_dir.name}.js"]
        child_signature = _prebuild_signature(repo_root, child_inputs, copies, child_dir)
        if child_signature is not None and prebuild_state.get(child_key) == child_signature:
            print(f"SKIP-PREBUILD: {child_dir}")
            continue

        _run_checked_command(
            [_npm_executable(), "exec", "--", "tsc", "-p", str(tsconfig)],
            cwd=repo_root,
            dry_run=dry_run,
        )
        build_mjs = child_dir / "build.mjs"
        if build_mjs.is_file():
            # Trusted repo-local ToolPkg bundler (e.g. bilibili_toolkit uses tsconfig noEmit + build.mjs).
            _run_checked_command(["node", str(build_mjs)], cwd=child_dir, dry_run=dry_run)
        elif manifest is None and (child_dir / "package.json").is_file():
            _run_checked_command(
                [_npm_executable(), "run", "build"],
                cwd=child_dir,
                dry_run=dry_run,
            )
        if not dry_run:
            built = _prebuild_signature(repo_root, child_inputs, copies, child_dir)
            if built is not None:
                prebuild_state[child_key] = built
            elif copies or (manifest is not None and manifest.suffix.lower() == ".json"):
                raise ValueError(f"Missing runtime output after prebuild: {child_dir}")
            else:
                prebuild_state.pop(child_key, None)


def _compute_plan_signature(repo_root: Path, plan: SyncPlanItem) -> str:
    if plan.mode == "copy":
        return _compute_paths_signature(repo_root, [plan.source])

    return _compute_paths_signature(repo_root, _iter_files_for_pack(repo_root, plan.source))


def _prune_local_sync_state_prebuild(
    prebuild_state: dict[str, str],
    planned_child_names: set[str],
    keep_root: bool,
) -> None:
    for key in list(prebuild_state.keys()):
        if key == "root":
            if not keep_root:
                prebuild_state.pop(key, None)
            continue
        if not key.startswith("child"):
            continue
        _, _, child_name = key.partition(":")
        if child_name not in planned_child_names:
            prebuild_state.pop(key, None)


def _prebuild_planned_child_names(examples_dir: Path, plans: list[SyncPlanItem]) -> set[str]:
    names = {
        plan.source.name
        for plan in plans
        if plan.source.is_dir() and plan.source.parent == examples_dir and plan.source.name != "types"
    }
    # github.js 这类入口由同名子项目打包，根 tsc 不会生成它；复制前必须构建真实源码。
    for plan in plans:
        if plan.mode != "copy" or plan.source.parent != examples_dir or plan.source.suffix != ".js":
            continue
        child = examples_dir / plan.source.stem
        if (child / "tsconfig.json").is_file() and (child / "package.json").is_file():
            names.add(child.name)
    return names


def _read_whitelist_file(path: Path) -> list[str]:
    if not path.exists():
        raise FileNotFoundError(str(path))

    if path.suffix.lower() == ".json":
        data = json.loads(path.read_text(encoding="utf-8"))
        if not isinstance(data, list) or not all(isinstance(x, str) for x in data):
            raise ValueError(f"Whitelist json must be a string array: {path}")
        return [x.strip() for x in data if x.strip()]

    items: list[str] = []
    for line in path.read_text(encoding="utf-8").splitlines():
        s = line.strip()
        if not s:
            continue
        if s.startswith("#"):
            continue
        items.append(s)
    return items


def _normalize_item(item: str) -> str:
    return item.strip().replace("\\", "/").strip().strip("/")


def _collect_all_example_items(examples_dir: Path) -> list[str]:
    if not examples_dir.exists():
        return []

    items: list[str] = []

    for child in sorted(examples_dir.iterdir(), key=lambda p: p.name.lower()):
        if child.name == "types":
            continue

        if child.is_file() and child.suffix.lower() in SYNCABLE_SUFFIXES:
            items.append(child.name)
            continue

        if child.is_dir() and _find_manifest_file(child):
            items.append(child.name)

    return items


def _find_manifest_file(folder: Path) -> Path | None:
    for file_name in MANIFEST_FILENAMES:
        manifest = folder / file_name
        if manifest.is_file():
            return manifest
    return None


def _manifest_runtime_files(folder: Path) -> list[Path]:
    manifest = _find_manifest_file(folder)
    if manifest is None or manifest.suffix.lower() != ".json":
        return []

    try:
        parsed = json.loads(manifest.read_text(encoding="utf-8"))
    except json.JSONDecodeError as error:
        raise ValueError(f"Invalid ToolPkg manifest JSON: {manifest}: {error}") from error
    if not isinstance(parsed, dict):
        raise ValueError(f"ToolPkg manifest root must be an object: {manifest}")

    required_values: list[tuple[str, object]] = [("main", parsed.get("main"))]
    subpackages = parsed.get("subpackages", [])
    if not isinstance(subpackages, list):
        raise ValueError(f"manifest.subpackages must be an array: {manifest}")
    for index, package in enumerate(subpackages):
        if not isinstance(package, dict):
            raise ValueError(f"manifest.subpackages[{index}] must be an object: {manifest}")
        required_values.append((f"subpackages[{index}].entry", package.get("entry")))
    wasm_modules = parsed.get("wasm_modules", [])
    if not isinstance(wasm_modules, list):
        raise ValueError(f"manifest.wasm_modules must be an array: {manifest}")
    for index, module in enumerate(wasm_modules):
        if not isinstance(module, dict):
            raise ValueError(f"manifest.wasm_modules[{index}] must be an object: {manifest}")
        required_values.append((f"wasm_modules[{index}].path", module.get("path")))

    runtime_files: list[Path] = []
    seen: set[Path] = set()
    for field, value in required_values:
        if not isinstance(value, str) or not value.strip():
            raise ValueError(f"manifest.{field} must be a non-empty path: {manifest}")
        relative_path = PurePosixPath(value.replace("\\", "/"))
        if PureWindowsPath(value).anchor or ".." in relative_path.parts:
            raise ValueError(f"manifest.{field} escapes the package directory: {value}")
        file_path = folder.joinpath(*relative_path.parts)
        if not file_path.is_file():
            raise FileNotFoundError(f"Missing ToolPkg runtime file for {field}: {file_path}")
        _validate_package_file(folder, file_path, f"manifest.{field}")
        if file_path.stat().st_size == 0:
            raise ValueError(f"ToolPkg runtime file is empty for {field}: {file_path}")
        if file_path not in seen:
            seen.add(file_path)
            runtime_files.append(file_path)
    return runtime_files


def _validate_package_file(folder: Path, file_path: Path, label: str) -> None:
    package_root = folder.resolve(strict=True)
    current = folder
    for part in file_path.relative_to(folder).parts:
        current /= part
        if current.is_symlink():
            raise ValueError(f"ToolPkg {label} is a symbolic link: {file_path}")
    resolved = file_path.resolve(strict=True)
    if not resolved.is_relative_to(package_root):
        raise ValueError(f"ToolPkg {label} escapes the package directory: {file_path}")


def _resolve_existing_path(path: Path) -> SyncPlanItem | None:
    if path.is_file() and path.suffix.lower() in SYNCABLE_SUFFIXES:
        return SyncPlanItem(mode="copy", source=path, destination_name=path.name)

    if path.is_dir() and _find_manifest_file(path):
        return SyncPlanItem(mode="pack", source=path, destination_name=f"{path.name}.toolpkg")

    return None


def _resolve_plan_item(examples_dir: Path, item: str) -> SyncPlanItem | None:
    normalized = _normalize_item(item)
    if not normalized:
        return None

    stem = normalized
    lower_stem = stem.lower()
    if lower_stem.endswith(".js"):
        # An explicit JS allowlist entry must never change type or fall back to a sibling archive.
        candidate = examples_dir / normalized
        return _resolve_existing_path(candidate) if candidate.is_file() else None
    elif lower_stem.endswith(".toolpkg"):
        stem = stem[:-8]

    stem = stem.rstrip("/")

    # Prefer manifest folder over flat .js/.toolpkg with the same stem.
    if stem:
        folder_candidate = examples_dir / stem
        if folder_candidate.is_dir() and _find_manifest_file(folder_candidate):
            return SyncPlanItem(mode="pack", source=folder_candidate, destination_name=f"{folder_candidate.name}.toolpkg")

    direct_path = examples_dir / normalized
    direct_result = _resolve_existing_path(direct_path)
    if direct_result is not None:
        return direct_result

    if not stem:
        return None

    js_candidate = examples_dir / f"{stem}.js"
    if not lower_stem.endswith(".toolpkg") and js_candidate.is_file():
        return SyncPlanItem(mode="copy", source=js_candidate, destination_name=js_candidate.name)

    toolpkg_candidate = examples_dir / f"{stem}.toolpkg"
    if toolpkg_candidate.is_file():
        return SyncPlanItem(mode="copy", source=toolpkg_candidate, destination_name=toolpkg_candidate.name)

    return None


def _resolve_plan_item_from_roots(source_roots: list[Path], item: str) -> SyncPlanItem | None:
    for source_root in source_roots:
        plan = _resolve_plan_item(source_root, item)
        if plan is not None:
            return plan
    return None


def _check_output_root(root: Path, folder: Path) -> None:
    # Never follow an existing symlink or Windows junction into another output scope.
    current = root
    for part in folder.relative_to(root).parts:
        current /= part
        if current.is_symlink() or current.is_junction() or (current.exists() and not current.is_dir()):
            raise ValueError(f"Unsafe package output directory: {current}")


def plan_outputs(
    root: Path, mode: str, *, whitelist: Path | None = None, include: tuple[str, ...] = (),
) -> SyncLayout:
    if mode not in SYNC_MODES:
        raise ValueError(f"Unknown sync mode: {mode}")
    root = root.resolve(strict=True)
    examples = root / "extensions"
    if not examples.is_dir():
        raise FileNotFoundError(f"Missing example sources: {examples}")
    default = root / "tools/example_packages/packages_whitelist.txt"
    production = mode == "normal" and whitelist is None and not include
    items = _collect_all_example_items(examples) if mode == "test" else _read_whitelist_file(whitelist or default)
    if not items:
        raise ValueError("Empty package selection")

    plans: dict[str, SyncPlanItem] = {}
    for item in [*items, *include]:
        normalized = _normalize_item(item)
        if not normalized or PureWindowsPath(item.strip()).anchor or ".." in PurePosixPath(normalized).parts:
            raise ValueError(f"Invalid package source: {item}")
        # Only explicitly named root JS files from the committed allowlist can enter Android assets.
        roots = [examples] if production else [examples, root]
        plan = _resolve_plan_item_from_roots(roots, normalized)
        if plan is None:
            raise FileNotFoundError(f"Missing package source: {item}")
        if plan.source.resolve(strict=True) != plan.source or not plan.source.is_relative_to(root):
            raise ValueError(f"Package source is not a local repository path: {item}")
        if production and (plan.source.parent != examples or
                           (plan.mode == "copy" and (plan.destination_name != normalized or not normalized.endswith(".js")))):
            raise ValueError(f"Invalid production package selection: {item}")
        if plan.mode == "copy" and plan.source.stat().st_size == 0:
            raise ValueError(f"Empty package source: {item}")
        key = plan.destination_name.casefold()
        if key in plans and plans[key] != plan:
            raise ValueError(f"Conflicting package destination: {plan.destination_name}")
        plans[key] = plan

    # Explicit selections get their own state even when the current list happens to match normal.
    scope = mode
    if whitelist is not None or include:
        selector = [str(whitelist.resolve()) if whitelist is not None else None, sorted(include)]
        key = hashlib.sha256(json.dumps(selector).encode("utf-8")).hexdigest()[:16]
        scope += ("-custom-" if whitelist is not None else "-include-") + key
    layout = SyncLayout(
        tuple(plans.values()), root / "build/example_packages" / scope,
        root / "apps/android/src/main/assets/packages" if production else None,
    )
    _check_output_root(root, layout.packages_dir)
    if layout.assets_dir is not None:
        _check_output_root(root, layout.assets_dir)
    return layout


def _iter_files_for_pack(repo_root: Path, folder: Path) -> list[Path]:
    repository_root = repo_root.resolve(strict=True)
    package_root = folder.resolve(strict=True)
    if folder.is_symlink() or not package_root.is_relative_to(repository_root):
        raise ValueError(f"ToolPkg folder escapes the repository: {folder}")
    folder_rel = folder.relative_to(repo_root).as_posix()
    completed = subprocess.run(
        ["git", "ls-files", "-z", "--cached", "--others", "--exclude-standard", "--", folder_rel],
        cwd=str(repo_root),
        capture_output=True,
        check=False,
    )
    if completed.returncode != 0:
        raise RuntimeError(f"git ls-files failed for: {folder_rel}")

    files: list[Path] = []
    seen: set[Path] = set()
    for raw_path in completed.stdout.split(b"\x00"):
        if not raw_path:
            continue
        repo_relative = Path(raw_path.decode("utf-8"))
        file_path = repo_root / repo_relative
        if not file_path.is_file():
            continue
        _validate_package_file(folder, file_path, "source file")
        if file_path in seen:
            continue
        seen.add(file_path)
        files.append(file_path)

    for file_path in _manifest_runtime_files(folder):
        if file_path in seen:
            continue
        seen.add(file_path)
        files.append(file_path)

    files.sort(key=lambda x: x.relative_to(folder).as_posix())
    return files


def _pack_toolpkg_folder(repo_root: Path, source_folder: Path, destination_file: Path) -> None:
    if _find_manifest_file(source_folder) is None:
        raise ValueError(f"Missing manifest.hjson or manifest.json: {source_folder}")

    destination_file.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(destination_file, mode="w", compression=zipfile.ZIP_DEFLATED) as zf:
        for file_path in _iter_files_for_pack(repo_root, source_folder):
            arcname = file_path.relative_to(source_folder).as_posix()
            zf.write(file_path, arcname)


def _run_command(
    command: list[str],
    *,
    capture_output: bool = False,
    check: bool = True,
) -> subprocess.CompletedProcess[str]:
    completed = subprocess.run(
        command,
        text=True,
        capture_output=capture_output,
    )
    if check and completed.returncode != 0:
        output = f"{completed.stdout or ''}{completed.stderr or ''}".strip()
        raise RuntimeError(
            f"Command failed ({completed.returncode}): {' '.join(command)}\n{output}"
        )
    return completed


def _list_adb_devices() -> list[str]:
    completed = _run_command(["adb", "devices"], capture_output=True)
    devices: list[str] = []
    for line in completed.stdout.splitlines()[1:]:
        parts = line.split()
        if len(parts) >= 2 and parts[1] == "device":
            devices.append(parts[0])
    return devices


def _resolve_hot_reload_device(explicit_serial: str | None) -> str | None:
    try:
        _run_command(["adb", "version"], capture_output=True)
    except Exception:
        print("SKIP-HOT-RELOAD: adb not available in PATH")
        return None

    try:
        devices = _list_adb_devices()
    except Exception as exc:
        print(f"SKIP-HOT-RELOAD: failed to query adb devices: {exc}")
        return None

    if explicit_serial:
        if explicit_serial not in devices:
            print(
                "SKIP-HOT-RELOAD: requested device not available: "
                f"{explicit_serial} (available: {', '.join(devices) or 'none'})"
            )
            return None
        return explicit_serial

    if len(devices) == 1:
        return devices[0]

    if not devices:
        print("SKIP-HOT-RELOAD: no authorized adb devices found")
    else:
        print(
            "SKIP-HOT-RELOAD: multiple adb devices detected, use --device to choose one: "
            + ", ".join(devices)
        )
    return None


def _adb_command(
    device_serial: str,
    *args: str,
    capture_output: bool = False,
    check: bool = True,
) -> subprocess.CompletedProcess[str]:
    return _run_command(
        ["adb", "-s", device_serial, *args],
        capture_output=capture_output,
        check=check,
    )


def _parse_toolpkg_manifest_text(text: str, manifest_path: Path) -> str:
    package_id = ""
    try:
        parsed = json.loads(text)
    except json.JSONDecodeError:
        parsed = None

    if isinstance(parsed, dict):
        package_id = str(parsed.get("toolpkg_id", "")).strip()

    if not package_id:
        for line in text.splitlines():
            if "toolpkg_id" not in line:
                continue
            _, _, value = line.partition(":")
            package_id = value.strip().strip('",\'')
            if package_id:
                break

    if not package_id:
        raise ValueError(f"manifest.toolpkg_id is required: {manifest_path}")
    return package_id


def _read_toolpkg_package_id(archive_path: Path) -> str:
    with zipfile.ZipFile(archive_path, "r") as archive:
        manifest_name = next(
            (name for name in archive.namelist() if Path(name).name in MANIFEST_FILENAMES),
            None,
        )
        if manifest_name is None:
            raise ValueError(
                f"Archive does not contain manifest.json or manifest.hjson: {archive_path}"
            )
        text = archive.read(manifest_name).decode("utf-8")
        return _parse_toolpkg_manifest_text(text, archive_path / manifest_name)


def _compute_file_sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def _load_hot_reload_state(path: Path) -> dict[str, dict[str, str]]:
    if not path.is_file():
        return {}
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except Exception:
        return {}
    if not isinstance(data, dict):
        return {}
    normalized: dict[str, dict[str, str]] = {}
    for device, entry in data.items():
        if not isinstance(device, str) or not isinstance(entry, dict):
            continue
        normalized[device] = {
            str(name): str(signature)
            for name, signature in entry.items()
            if isinstance(name, str) and isinstance(signature, str)
        }
    return normalized


def _save_hot_reload_state(path: Path, state: dict[str, dict[str, str]]) -> None:
    _save_local_sync_state(path, state)


def _broadcast_refresh_packages(device_serial: str) -> None:
    _adb_command(
        device_serial,
        "shell",
        "am",
        "broadcast",
        "-a",
        ACTION_DEBUG_REFRESH_PACKAGES,
        "-n",
        RECEIVER_COMPONENT_REFRESH,
        "--include-stopped-packages",
        "--ez",
        "reactivate_active_packages",
        "true",
        capture_output=True,
    )


def _broadcast_debug_install_toolpkg(
    device_serial: str,
    *,
    package_name: str,
    remote_file_path: str,
) -> None:
    _adb_command(
        device_serial,
        "shell",
        "am",
        "broadcast",
        "-a",
        ACTION_DEBUG_INSTALL_TOOLPKG,
        "-n",
        RECEIVER_COMPONENT_TOOLPKG,
        "--include-stopped-packages",
        "--es",
        "package_name",
        package_name,
        "--es",
        "file_path",
        remote_file_path,
        "--ez",
        "reset_subpackage_states",
        "false",
        capture_output=True,
    )


def _hot_reload_packages(
    *,
    state_dir: Path,
    packages_dir: Path,
    plans: list[SyncPlanItem],
    device_serial: str,
) -> None:
    state_file = state_dir / HOT_RELOAD_STATE_FILE
    state = _load_hot_reload_state(state_file)
    # The device has a single package directory. Switching scopes invalidates any older
    # skip/delete decisions even if that scope's own content has not changed.
    active_file = state_dir.parent / ".active_hot_reload.json"
    active = _load_hot_reload_state(active_file)
    same_scope = active.get(device_serial, {}).get("scope") == state_dir.name
    previous_signatures = state.get(device_serial, {}) if same_scope else {}

    current_signatures: dict[str, str] = {}
    for plan in plans:
        destination_path = packages_dir / plan.destination_name
        if not re.fullmatch(r"[\w.-]+", plan.destination_name) or not destination_path.is_file():
            raise ValueError(f"Invalid hot reload output: {destination_path}")
        current_signatures[plan.destination_name] = _compute_file_sha256(destination_path)

    changed_names = sorted(
        [
            destination_name
            for destination_name, signature in current_signatures.items()
            if previous_signatures.get(destination_name) != signature
        ]
    )
    deleted_names = sorted(
        [
            destination_name
            for destination_name in previous_signatures.keys()
            if destination_name not in current_signatures
        ]
    )

    if not changed_names and not deleted_names:
        print(f"SKIP-HOT-RELOAD: no package content changes for device {device_serial}")
        return

    print(f"HOT-RELOAD: device={device_serial}, changed={len(changed_names)}, deleted={len(deleted_names)}")
    active.pop(device_serial, None)
    _save_hot_reload_state(active_file, active)
    _adb_command(device_serial, "shell", "mkdir", "-p", REMOTE_PACKAGES_DIR)

    for destination_name in deleted_names:
        if not re.fullmatch(r"[\w.-]+", destination_name) or Path(destination_name).suffix.lower() not in SYNCABLE_SUFFIXES:
            raise ValueError("Invalid cached device package name")
        remote_path = f"{REMOTE_PACKAGES_DIR}/{destination_name}"
        result = _adb_command(device_serial, "shell", "sha256sum", remote_path, capture_output=True, check=False)
        if result.returncode or result.stdout.split()[:1] != [previous_signatures[destination_name]]:
            print(f"KEEP-HOT: cannot confirm ownership of {remote_path}")
            continue
        print(f"HOT-DELETE: {remote_path}")
        _adb_command(device_serial, "shell", "rm", "-f", remote_path)

    changed_toolpkgs: list[tuple[str, str]] = []
    for destination_name in changed_names:
        local_path = packages_dir / destination_name
        remote_path = f"{REMOTE_PACKAGES_DIR}/{destination_name}"
        print(f"HOT-PUSH: {local_path} -> {remote_path}")
        _adb_command(device_serial, "push", str(local_path), remote_path)
        if destination_name.lower().endswith(".toolpkg"):
            package_id = _read_toolpkg_package_id(local_path)
            changed_toolpkgs.append((package_id, remote_path))

    print("HOT-RELOAD: broadcasting package refresh")
    _broadcast_refresh_packages(device_serial)

    for package_id, remote_path in changed_toolpkgs:
        print(f"HOT-INSTALL: {package_id} -> {remote_path}")
        _broadcast_debug_install_toolpkg(
            device_serial,
            package_name=package_id,
            remote_file_path=remote_path,
        )

    state[device_serial] = current_signatures
    _save_hot_reload_state(state_file, state)
    active[device_serial] = {"scope": state_dir.name}
    _save_hot_reload_state(active_file, active)


def _check_existing_outputs(layout: SyncLayout, owned: dict[str, str]) -> None:
    # State from the old shared assets directory is deliberately never imported. Only a
    # byte-for-byte match with this scope's own output can authorize a future deletion.
    if layout.packages_dir.is_dir():
        for path in layout.packages_dir.iterdir():
            if path.suffix.lower() not in SYNCABLE_SUFFIXES:
                continue
            expected = owned.get(path.name, "").partition(":")[2]
            if path.is_symlink() or not path.is_file() or not expected or _compute_file_sha256(path) != expected:
                raise ValueError(f"Unowned or modified staging output: {path}")

    if layout.assets_dir is not None and layout.assets_dir.is_dir():
        allowed = {plan.destination_name for plan in layout.plans if plan.mode == "copy"}
        for path in layout.assets_dir.iterdir():
            if path.suffix.lower() not in SYNCABLE_SUFFIXES:
                continue
            if path.is_symlink() or not path.is_file() or path.name not in allowed:
                raise ValueError(f"Unexpected production asset; inspect it before syncing: {path}")


def _delete_unplanned_outputs(
    packages_dir: Path,
    planned_destination_names: set[str],
    *,
    owned: dict[str, str],
    dry_run: bool,
) -> int:
    if not packages_dir.exists():
        return 0
    deleted = 0
    for path in packages_dir.iterdir():
        if path.name in planned_destination_names or path.suffix.lower() not in SYNCABLE_SUFFIXES:
            continue
        expected = owned.get(path.name, "").partition(":")[2]
        if path.is_symlink() or not path.is_file() or not expected or _compute_file_sha256(path) != expected:
            raise ValueError(f"Refusing deletion of unverified output: {path}")
        print(f"{'DRY-DELETE' if dry_run else 'DELETE'}: {path}")
        if not dry_run:
            path.unlink()
        deleted += 1
    return deleted


def _sync_outputs(root: Path, layout: SyncLayout, *, dry_run: bool) -> None:
    root = root.resolve(strict=True)
    examples = root / "extensions"
    plans = list(layout.plans)
    names = {plan.destination_name for plan in plans}
    state_file = layout.state_dir / LOCAL_SYNC_STATE_FILE
    if state_file.is_symlink() or (state_file.exists() and not state_file.is_file()):
        raise ValueError(f"Unexpected sync state path: {state_file}")
    state = _load_local_sync_state(state_file)
    prior = state["outputs"]
    _check_existing_outputs(layout, prior)
    _prebuild_examples(root, examples, plans, dry_run=dry_run, local_state=state)
    _prune_local_sync_state_prebuild(
        state["prebuild"], _prebuild_planned_child_names(examples, plans),
        keep_root=_needs_root_prebuild(examples, plans),
    )

    if dry_run:
        for plan in plans:
            print(f"DRY-{plan.mode.upper()}: {plan.source} -> {layout.packages_dir / plan.destination_name}")
            if layout.assets_dir is not None and plan.mode == "copy":
                print(f"DRY-ASSET: {layout.assets_dir / plan.destination_name}")
        _delete_unplanned_outputs(layout.packages_dir, names, owned=prior, dry_run=True)
        return

    _check_output_root(root, layout.packages_dir)
    layout.state_dir.mkdir(parents=True, exist_ok=True)
    next_outputs: dict[str, str] = {}
    replacements: list[tuple[Path, Path]] = []
    assets: list[tuple[Path, Path]] = []
    # Resolve and verify every archive in a fresh, private directory first. A failure in
    # the last package must leave the prior output set and source assets untouched.
    with tempfile.TemporaryDirectory(prefix=".sync-", dir=layout.state_dir) as temp:
        staging = Path(temp)
        for plan in plans:
            name = plan.destination_name
            dest = layout.packages_dir / name
            signature = _compute_plan_signature(root, plan)
            previous, _, previous_hash = prior.get(name, "").partition(":")
            if dest.is_file() and previous == signature and previous_hash == _compute_file_sha256(dest):
                print(f"SKIP-{plan.mode.upper()}: {dest}")
                payload = dest
                digest = previous_hash
            else:
                payload = staging / name
                print(f"{plan.mode.upper()}: {plan.source} -> {dest}")
                if plan.mode == "copy":
                    shutil.copy2(plan.source, payload)
                else:
                    _pack_toolpkg_folder(root, plan.source, payload)
                digest = _compute_file_sha256(payload)
                replacements.append((payload, dest))
            if plan.mode == "copy" and _compute_file_sha256(plan.source) != digest:
                raise ValueError(f"Package source changed during sync: {plan.source}")
            next_outputs[name] = f"{signature}:{digest}"
            if layout.assets_dir is not None and plan.mode == "copy":
                asset = layout.assets_dir / name
                if asset.is_file():
                    current = _compute_file_sha256(asset)
                    if current == digest:
                        continue
                    if previous_hash and previous_hash != current:
                        raise ValueError(f"Production asset changed independently: {asset}")
                mirror = staging / "assets" / name
                mirror.parent.mkdir(exist_ok=True)
                shutil.copy2(payload, mirror)
                assets.append((mirror, asset))

        _check_output_root(root, layout.packages_dir)
        if layout.assets_dir is not None:
            _check_output_root(root, layout.assets_dir)
        _check_existing_outputs(layout, prior)
        layout.packages_dir.mkdir(exist_ok=True)
        for payload, destination in replacements:
            payload.replace(destination)
        deleted = _delete_unplanned_outputs(layout.packages_dir, names, owned=prior, dry_run=False)
        for payload, destination in assets:
            destination.parent.mkdir(parents=True, exist_ok=True)
            payload.replace(destination)
            print(f"ASSET: {destination}")
        state["outputs"] = next_outputs
        _save_local_sync_state(state_file, state)
    print(f"Done. scope={layout.state_dir.name}, resolved={len(plans)}, changed={len(replacements)}, "
          f"assets={len(assets)}, deleted={deleted}")


def main() -> int:
    tools_dir = Path(__file__).resolve().parent
    repo_root = tools_dir.parent.parent

    parser = argparse.ArgumentParser(
        description=(
            "Stage packages under build/example_packages/. Only an unmodified normal selection "
            "also updates allowlisted Android JS assets. Gradle owns bundled archives."
        )
    )
    parser.add_argument(
        "--mode",
        choices=SYNC_MODES,
        default="normal",
        help=(
            "Sync mode. "
            "'normal' syncs by whitelist. "
            "'test' syncs every syncable example from extensions/. "
            "Only verified stale outputs in the current staging scope may be deleted."
        ),
    )
    parser.add_argument(
        "--whitelist",
        type=str,
        default=None,
        help=(
            "Custom .txt or .json selection for normal mode (staging only). "
            "Default: tools/example_packages/packages_whitelist.txt."
        ),
    )
    parser.add_argument(
        "--include",
        action="append",
        default=[],
        help=(
            "Add an extra item to whitelist (e.g. github.js, github, windows_control, or a manifest folder path). "
            "Can be provided multiple times. The entire selection is staged outside Android assets."
        ),
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="Show what would be copied/packed without writing files.",
    )
    parser.add_argument(
        "--device",
        type=str,
        default=None,
        help=(
            "adb device serial for post-sync hot reload. "
            "If omitted and exactly one device is connected, that device is used automatically."
        ),
    )
    parser.add_argument(
        "--no-hot-reload",
        action="store_true",
        help=(
            "Disable post-sync adb hot reload. "
            "By default the script will try to push changed packages to the device and refresh the app when adb is available."
        ),
    )
    parser.add_argument(
        "--delete-extra",
        action="store_true",
        help="Deprecated. Does not permit deletion outside the current managed staging scope.",
    )

    args = parser.parse_args()

    try:
        layout = plan_outputs(
            repo_root, args.mode,
            whitelist=Path(args.whitelist) if args.whitelist is not None else None,
            include=tuple(args.include),
        )
    except (OSError, ValueError) as exc:
        print(f"ERROR: package planning failed: {exc}", file=sys.stderr)
        return 1

    try:
        _sync_outputs(repo_root, layout, dry_run=args.dry_run)
    except (OSError, ValueError, RuntimeError, zipfile.BadZipFile) as exc:
        print(f"ERROR: package sync failed: {exc}", file=sys.stderr)
        return 3

    if not args.dry_run and not args.no_hot_reload:
        device_serial = _resolve_hot_reload_device(args.device)
        if device_serial is not None:
            try:
                _hot_reload_packages(
                    state_dir=layout.state_dir,
                    packages_dir=layout.packages_dir,
                    plans=list(layout.plans),
                    device_serial=device_serial,
                )
            except Exception as exc:
                print(f"SKIP-HOT-RELOAD: {exc}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
