"""构建Harem目录安装合同与无损配套资源；不转换、上传或伪装已执行的NPU模型。"""
from __future__ import annotations

import argparse
import gzip
import hashlib
import io
import json
from pathlib import Path

from anima_toolchain import ContractError, HERE, sha256

MODEL_ID = "anima-harem-mt6991-w8a16-1mp"
ASSET_PREFIX = "anima/harem1mp/"
LICENSES = {
    "LICENSE.md": ("Anima-LICENSE.md", 18259, "ee956174133d7c2cdcf220440c7726187eaf4b50e8e48ee32194353a22164d15"),
    "README.md": ("Anima-README.md", 11846, "e7fe7a24e62fa12183082dac2c39ab5cb757a017d170c8cc1d0fba423c1c4b43"),
    "NVIDIA-Open-Model-License-2025-10-24.pdf": ("NVIDIA-Open-Model-License.pdf", 79005, "4d2fb590aa9b30c47f2058bff17291df7fa2aa0c1bd775a20703da9bb267cfab"),
}
TOKENIZER_LICENSES = {
    "Qwen-LICENSE.txt": (11343, "832dd9e00a68dd83b3c3fb9f5588dad7dcf337a0db50f7d9483f310cd292e92e",
        "https://huggingface.co/Qwen/Qwen2.5-0.5B/blob/main/LICENSE"),
    "T5-LICENSE.txt": (11358, "cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30",
        "https://github.com/google-research/text-to-text-transfer-transformer/blob/main/LICENSE"),
}


def encoded(value) -> bytes:
    return (json.dumps(value, ensure_ascii=False, indent=2, allow_nan=False) + "\n").encode("utf-8")


def digest(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def checked(path: Path, size: int, expected: str) -> bytes:
    if path.stat().st_size != size or sha256(path) != expected:
        raise ContractError("Harem bundled source identity mismatch")
    return path.read_bytes()


def verify(directory: Path) -> dict:
    manifest = json.loads((directory / "manifest.json").read_bytes())
    provenance = json.loads((directory / "provenance.json").read_bytes())
    source = json.loads((HERE / "harem_1mp_source.json").read_bytes())
    expected_remote = [{"path": row["path"], "bytes": row["size"], "sha256": row["sha256"]}
                       for row in source["files"] if row["path"] != "models/miaomiao8/ctx.bin"]
    remote = [row for row in manifest["files"] if "asset" not in row]
    bundled = [row for row in manifest["files"] if "asset" in row]
    if (manifest.get("model_id") != MODEL_ID or manifest.get("schema_version") != 2 or
        manifest.get("source_sha256") != sha256(HERE / "harem_1mp_source.json") or remote != expected_remote or
        manifest["total_bytes"] != sum(row["bytes"] for row in manifest["files"]) or
        manifest["download_bytes"] != sum(row["bytes"] for row in remote) or len(bundled) != 8 or
        provenance["builder_sha256"] != sha256(Path(__file__))):
        raise ContractError("Harem Android asset contract mismatch")
    names = {"manifest.json", "provenance.json"}
    for row in bundled:
        relative = row["asset"].removeprefix(ASSET_PREFIX)
        if row["asset"] != ASSET_PREFIX + relative or "/" in relative or relative in names:
            raise ContractError("Harem bundled asset path invalid")
        names.add(relative)
        path = directory / relative
        with gzip.GzipFile(fileobj=io.BytesIO(path.read_bytes())) as stream:
            raw = stream.read(row["bytes"] + 1)
            if len(raw) != row["bytes"] or stream.read(1) or digest(raw) != row["sha256"]:
                raise ContractError("Harem bundled gzip/raw identity mismatch")
        if gzip.compress(raw, compresslevel=9, mtime=0) != path.read_bytes():
            raise ContractError("Harem bundled gzip is not reproducible")
        record = provenance["bundled"][row["path"]]
        if record != {"bytes": row["bytes"], "sha256": row["sha256"], "gzip_sha256": sha256(path)}:
            raise ContractError("Harem bundled provenance mismatch")
    if {path.name for path in directory.iterdir()} != names:
        raise ContractError("unexpected Harem APK asset")
    return {"status": "harem_android_assets_verified", "manifest_sha256": sha256(directory / "manifest.json"),
        "download_bytes": manifest["download_bytes"], "installed_bytes": manifest["total_bytes"],
        "bundled_files": len(bundled), "remote_files": len(remote), "device_executed": False}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--fixtures", type=Path)
    parser.add_argument("--model-licenses", type=Path)
    parser.add_argument("--tokenizer-licenses", type=Path)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--verify", action="store_true")
    args = parser.parse_args()
    if args.verify:
        print(json.dumps(verify(args.output)))
        return 0
    if args.output.exists() or not all((args.fixtures, args.model_licenses, args.tokenizer_licenses)):
        raise ContractError("asset build requires sources and a new output directory")
    lock = json.loads((HERE / "source_lock.json").read_bytes())
    fixture = json.loads((args.fixtures / "report.json").read_bytes())
    if (fixture.get("status") != "upstream_tokenizer_fixtures_exported" or
        fixture.get("source_sha256") != sha256(HERE / "export_tokenizer_fixtures.py") or
        fixture.get("upstream_source_sha256") != lock["text_reference"]["files"] or
        fixture.get("tokenizers_version") != "0.22.2"):
        raise ContractError("tokenizer producer/source mismatch")
    payload = {}
    for short in ("qwen", "t5"):
        name = short + "-tokenizer.json"
        row = fixture["artifacts"][name]
        payload[f"tokenizers/{short}.json"] = checked(args.fixtures / name, row["bytes"], row["sha256"])
    for name, (target, size, expected) in LICENSES.items():
        payload["licenses/" + target] = checked(args.model_licenses / name, size, expected)
    for name, (size, expected, _) in TOKENIZER_LICENSES.items():
        payload["licenses/" + name] = checked(args.tokenizer_licenses / name, size, expected)
    payload["NOTICE.txt"] = (
        "Anima Harem W8A16 MT6991 directory integration for Kiyori. Experimental; phone quality/performance not accepted.\n"
        "Quantized graph source: https://www.modelscope.cn/models/ledi123456789/anima-npu-dimensity9400\n"
        "The source model card has only a generic Apache metadata label. This does not replace upstream weight licenses.\n"
        "The CircleStone Model is licensed by CircleStone Labs LLC under the CircleStone Non-Commercial License. Copyright CircleStone Labs LLC.\n"
        "IN NO EVENT SHALL CIRCLESTONE LABS LLC BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH USE OF THIS MODEL.\n"
        "Rights to the CircleStone Models and Derivatives are granted directly by CircleStone Labs LLC under licenses/Anima-LICENSE.md.\n"
        "Licensed by NVIDIA Corporation under the NVIDIA Open Model License\nBuilt on NVIDIA Cosmos\n"
        "Kiyori uses the existing quantized graph files without modifying weights or adding another Turbo LoRA.\n"
        "Tokenizers preserve the locked ComfyUI Qwen2.5/T5 algorithm and JSON bytes; no model weights are bundled here.\n"
        "Qwen tokenizer: Copyright Alibaba Cloud. T5 tokenizer: Copyright Google Research. Apache License 2.0; see licenses/.\n"
    ).encode("utf-8")
    source = json.loads((HERE / "harem_1mp_source.json").read_bytes())
    files = [{"path": row["path"], "bytes": row["size"], "sha256": row["sha256"]}
             for row in source["files"] if row["path"] != "models/miaomiao8/ctx.bin"]
    download_bytes = sum(row["bytes"] for row in files)
    provenance = {"schema_version": 1, "builder_sha256": sha256(Path(__file__)),
        "tokenizer_exporter_sha256": fixture["source_sha256"], "tokenizer_source": lock["text_reference"],
        "tokenizers_version": fixture["tokenizers_version"], "tokenizer_licenses": TOKENIZER_LICENSES, "bundled": {}}
    args.output.mkdir(parents=True)
    for name, raw in payload.items():
        # AAPT2会自动解压.gz并移除后缀；gzip格式使用.gzip名字，由安装器显式解压。
        filename = name.replace("/", "__") + ".gzip"
        compressed = gzip.compress(raw, compresslevel=9, mtime=0)
        (args.output / filename).write_bytes(compressed)
        row = {"path": name, "bytes": len(raw), "sha256": digest(raw), "asset": ASSET_PREFIX + filename}
        files.append(row)
        provenance["bundled"][name] = {"bytes": len(raw), "sha256": row["sha256"], "gzip_sha256": digest(compressed)}
    manifest = {"format": "kiyori.anima.directory", "schema_version": 2, "engine": "anima_harem_fourgraph_v1",
        "model_id": MODEL_ID, "title": "Anima Harem · W8A16 · 1MP", "target": {"soc": "mt6991", "neuron_major": 8},
        "generation": {"canvases": [{"width": c["width"], "height": c["height"]} for c in source["canvases"]],
            "default_width": 896, "default_height": 1152, "steps": [8, 12], "cfg": 1, "sampler": "euler", "schedule": "continuous_shift3"},
        "source_sha256": sha256(HERE / "harem_1mp_source.json"),
        "verification": {"state": "experimental", "device_executed": False, "quality_accepted": False},
        "files": files, "download_bytes": download_bytes, "total_bytes": sum(row["bytes"] for row in files)}
    (args.output / "manifest.json").write_bytes(encoded(manifest))
    (args.output / "provenance.json").write_bytes(encoded(provenance))
    print(json.dumps(verify(args.output)))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
