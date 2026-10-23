"""MNN 主机验证器共用的固定源码、converter、头文件与静态库身份检查。"""

from __future__ import annotations

import json
from pathlib import Path
import subprocess

from anima_toolchain import ContractError, HERE, sha256
from build_mnn_host import MNN_COMMIT


class MnnHost:
    def __init__(self, root: Path, distribution: str, output: Path):
        self.root, self.output = root, output
        self.prefix = ["wsl.exe", "-d", distribution, "--exec"]
        self.converter, self.library = root / "build/MNNConvert", root / "build/libMNN.a"
        self.source = root / "source"
        report_path, manifest_path = root / "report.json", root / "source-manifest.json"
        report = json.loads(report_path.read_text(encoding="utf-8"))
        contract, builder = HERE.parent.parent / "libraries/mnn/CMakeLists.txt", HERE / "build_mnn_host.py"
        if (report.get("status") != "project_mnn_host_converter_built" or
                report.get("project_declared_commit") != MNN_COMMIT or
                report.get("project_contract_sha256") != sha256(contract) or
                report.get("tool_sha256") != sha256(builder) or
                report.get("source_manifest_sha256") != sha256(manifest_path) or
                report.get("artifact", {}).get("path") != "build/MNNConvert" or
                report["artifact"].get("bytes") != self.converter.stat().st_size or
                report["artifact"].get("sha256") != sha256(self.converter)):
            raise ContractError("MNN host build provenance mismatch")
        paths = [report_path, manifest_path, contract, builder, self.converter, self.library]
        for row in json.loads(manifest_path.read_text(encoding="utf-8")):
            if row["path"].startswith("include/"):
                path = self.source / row["path"]
                if sha256(path) != row["sha256"]:
                    raise ContractError("MNN public header changed after build")
                paths.append(path)
        self.inputs = {str(path.resolve()): sha256(path) for path in paths}

    def linux(self, path: Path) -> str:
        result = subprocess.run(self.prefix + ["wslpath", "-a", path.resolve().as_posix()], capture_output=True, timeout=30)
        with (self.output / "wslpath.log").open("ab") as stream:
            stream.write(result.stderr)
        if result.returncode:
            raise ContractError("MNN WSL path translation failed")
        return result.stdout.decode("utf-8").strip()

    def verify_unchanged(self) -> None:
        if any(sha256(Path(path)) != value for path, value in self.inputs.items()):
            raise ContractError("MNN host build inputs changed during execution")
