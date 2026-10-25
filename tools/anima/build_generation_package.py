"""装配已实测文本/Adapter/VAE 与已审计 DiT 图为实验模型包；不发布或操作手机。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import shutil
import zipfile

from anima_toolchain import ContractError, HERE, sha256
from package_contract import BRANCHES, ENGINE, GENERATION, TARGET, file_bounds, license_name, package_identity, validate_manifest
from verify_calibrated_dit import OUTER_SHAPES, verify_bundle

LICENSE_FILES = {
    "LICENSE.md": (18259, "ee956174133d7c2cdcf220440c7726187eaf4b50e8e48ee32194353a22164d15"),
    "README.md": (11846, "e7fe7a24e62fa12183082dac2c39ab5cb757a017d170c8cc1d0fba423c1c4b43"),
    "NVIDIA-Open-Model-License-2025-10-24.pdf": (79005, "4d2fb590aa9b30c47f2058bff17291df7fa2aa0c1bd775a20703da9bb267cfab"),
}
LORA_LICENSE_FILES = {
    "LICENSE.md": (17688, "3ab19eea6d1a4a08d1256851c32e5df533dfd7b760313c56797b78ee2ee24724"),
    "README.md": (218, "a85e8b30c4bc3dd8ea4655c6d2c013aaf088c8621159e36c314b6ebf5795051f"),
}


def proof(root: Path, status: str) -> dict:
    report = json.loads((root / "report.json").read_text(encoding="utf-8"))
    if report.get("status") != status or report.get("device_executed") is not False:
        raise ContractError("component proof status mismatch")
    for name, digest in report.get("source_sha256", {}).items():
        path = Path(name) if Path(name).is_absolute() else HERE / name
        if sha256(path) != digest:
            raise ContractError("component proof source changed")
    for name, record in report.get("artifacts", {}).items():
        path = root / name
        if Path(name).name != name or path.stat().st_size != record.get("bytes", record.get("size")) or sha256(path) != record["sha256"]:
            raise ContractError("component proof artifact changed")
    return report


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("dit", "qwen", "adapter", "vae", "tokenizers", "tokenizer-fixtures", "licenses", "output"):
        parser.add_argument("--" + name, type=Path, required=True)
    parser.add_argument("--zip", action="store_true", help="另外创建 ZIP64 无压缩安装包，模型仍属实验状态")
    parser.add_argument("--lora-licenses", type=Path, help="Base + Turbo LoRA 配方必需的固定修订 LoRA 许可证及模型卡目录")
    args = parser.parse_args()
    if args.output.exists():
        raise ContractError("generation package output must be new")
    tracked = ("build_generation_package.py", "package_contract.py", "verify_calibrated_dit.py", "source_lock.json")
    hashes = {name: sha256(HERE / name) for name in tracked}
    audit = verify_bundle(args.dit)
    dit = json.loads((args.dit / "report.json").read_text(encoding="utf-8"))
    has_lora = dit["sources"].get("turbo_lora") is not None
    if has_lora != (args.lora_licenses is not None):
        raise ContractError("LoRA license directory must be supplied exactly for the Base + Turbo LoRA recipe")
    if (audit["partition_profile"] != "fp32_host_qk_v1" or dit["latent_shape"] != [1, 16, 64, 64] or
            [row["name"] for row in dit["outer_weights"]["tensors"]] != list(OUTER_SHAPES)):
        raise ContractError("package requires fixed 512 five-graph DiT and canonical raw outer layout")
    reports = {"qwen": proof(args.qwen, "mnn_qwen_native_cpu_verified"),
               "adapter": proof(args.adapter, "mnn_adapter_native_cpu_verified"),
               "vae": proof(args.vae, "mnn_vae_cpu_verified"),
               "tokenizers": proof(args.tokenizers, "rust_tokenizer_corpus_verified")}
    if (reports["adapter"].get("sources") != dit["sources"] or reports["adapter"].get("gelu") != "erf_exact" or
            reports["tokenizers"].get("valid_cases") != 31 or reports["tokenizers"].get("rejected_cases") != 7):
        raise ContractError("component recipe, exact GELU or tokenizer corpus contract mismatch")
    fixtures = json.loads((args.tokenizer_fixtures / "report.json").read_text(encoding="utf-8"))
    if (fixtures.get("status") != "upstream_tokenizer_fixtures_exported" or
            reports["tokenizers"]["input_sha256"].get(str((args.tokenizer_fixtures / "report.json").resolve())) != sha256(args.tokenizer_fixtures / "report.json")):
        raise ContractError("package tokenizer reference differs from verified corpus")
    for name, (size, digest) in LICENSE_FILES.items():
        path = args.licenses / name
        if path.stat().st_size != size or sha256(path) != digest:
            raise ContractError("model license or source model card differs from reviewed revision")
    if has_lora:
        for name, (size, digest) in LORA_LICENSE_FILES.items():
            path = args.lora_licenses / name
            if path.stat().st_size != size or sha256(path) != digest:
                raise ContractError("Turbo LoRA license or model card differs from reviewed revision")
    input_hashes = {str((getattr(args, name) / "report.json").resolve()): sha256(getattr(args, name) / "report.json")
                    for name in ("dit", "qwen", "adapter", "vae", "tokenizers", "tokenizer_fixtures")}
    payload = {"dit/outer.bin": args.dit / "outer-weights.bin", "source-lock.json": HERE / "source_lock.json"}
    host_names = [f"adaln_modulation_{branch}.{layer}.weight" for branch in ("self_attn", "cross_attn", "mlp") for layer in (1, 2)]
    host_names += [f"{branch}.{letter}_norm.weight" for branch in ("self_attn", "cross_attn") for letter in ("q", "k")]
    for block in dit["blocks"]:
        if [row["name"] for row in block["host_weights"]["tensors"]] != host_names:
            raise ContractError("package requires canonical raw block host weight layout")
        directory = block["directory"]
        payload[f"dit/{directory}/host.bin"] = args.dit / directory / "host-weights.bin"
        for branch in BRANCHES:
            payload[f"dit/{directory}/{branch}.dla"] = args.dit / directory / branch / "block.dla"
    for name in reports["qwen"]["artifacts"]:
        payload["qwen/" + name] = args.qwen / name
    for name in reports["adapter"]["artifacts"]:
        payload["adapter/" + name] = args.adapter / name
    # VAE 验证报告将最终模型单列为 artifact，不能把探针/输入夹具装进模型包。
    vae_row = reports["vae"].get("model", reports["vae"].get("artifact"))
    if not isinstance(vae_row, dict):
        raise ContractError("missing verified VAE model record")
    vae_name = vae_row.get("file", vae_row.get("path"))
    if not isinstance(vae_name, str) or Path(vae_name).name != vae_name:
        raise ContractError("invalid VAE model name")
    vae_path = args.vae / vae_name
    if sha256(vae_path) != vae_row["sha256"] or vae_path.stat().st_size != vae_row.get("bytes", vae_row.get("size")):
        raise ContractError("VAE model differs from execution proof")
    payload["vae/vae.mnn"] = vae_path
    for short, name in (("qwen", "qwen-tokenizer.json"), ("t5", "t5-tokenizer.json")):
        path, record = args.tokenizer_fixtures / name, fixtures["artifacts"][name]
        if sha256(path) != record["sha256"] or path.stat().st_size != record["bytes"]:
            raise ContractError("tokenizer file differs from execution fixture")
        payload[f"tokenizers/{short}.json"] = path
    payload.update({"licenses/Anima-LICENSE.md": args.licenses / "LICENSE.md",
        "licenses/Anima-README.md": args.licenses / "README.md",
        "licenses/NVIDIA-Open-Model-License.pdf": args.licenses / "NVIDIA-Open-Model-License-2025-10-24.pdf"})
    if has_lora:
        payload.update({"licenses/Turbo-LoRA-LICENSE.md": args.lora_licenses / "LICENSE.md",
                        "licenses/Turbo-LoRA-README.md": args.lora_licenses / "README.md"})
    if set(payload) | {"NOTICE.txt"} != set(file_bounds(dit["sources"])):
        raise ContractError("complete model package payload coverage mismatch")
    payload_hashes = {str(path.resolve()): sha256(path) for path in payload.values()}
    total = sum(path.stat().st_size for path in payload.values())
    if shutil.disk_usage(args.output.parent).free < total * (2 if args.zip else 1) + 512 * 1024 ** 2:
        raise ContractError("insufficient disk space for model package")
    args.output.mkdir(parents=True)
    root = args.output / "model"
    root.mkdir()
    for name, source in payload.items():
        target = root / name
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(source, target)
        if sha256(target) != payload_hashes[str(source.resolve())]:
            raise ContractError("copied model asset differs")
    # 保留许可证要求的归属及修改说明；不给本工程源码重新套用模型许可。
    notice = ("The CircleStone Model is licensed by CircleStone Labs LLC under the CircleStone Non-Commercial License. Copyright CircleStone Labs LLC.\n"
        "IN NO EVENT SHALL CIRCLESTONE LABS LLC BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH USE OF THIS MODEL.\n\n"
        "Modified for Kiyori: W8A16 quantization and MT6991 graph partition/compilation; FP32 CPU conditioning and VAE conversion. Experimental; device execution and image quality are not approved.\n"
        "Rights to the CircleStone Models and Derivatives are granted directly by CircleStone Labs LLC under licenses/Anima-LICENSE.md.\n"
        "Licensed by NVIDIA Corporation under the NVIDIA Open Model License\nBuilt on NVIDIA Cosmos\n"
        "See licenses/NVIDIA-Open-Model-License.pdf and licenses/Anima-README.md.\n")
    if has_lora:
        notice += ("Turbo LoRA v0.2 was merged at strength 1.0 in FP32 before quantization. "
                   "Its separate CircleStone Labs Non-Commercial License v1.0 and model card are preserved in "
                   "licenses/Turbo-LoRA-LICENSE.md and licenses/Turbo-LoRA-README.md.\n")
    (root / "NOTICE.txt").write_text(notice, encoding="utf-8", newline="\n")
    files = [{"path": name, "bytes": (root / name).stat().st_size, "sha256": sha256(root / name)} for name in sorted(file_bounds(dit["sources"]))]
    model_id, title, archive_name = package_identity(dit["sources"], 2)
    manifest = {"format": "kiyori.anima.package", "schema_version": 1, "engine": ENGINE,
        "model_id": model_id, "title": title,
        "target": TARGET, "generation": GENERATION, "sources": dit["sources"], "license": license_name(dit["sources"]),
        "verification": {"state": "experimental", "device_executed": False, "quality_accepted": False,
            "evidence_sha256": {name: sha256(getattr(args, name) / "report.json") for name in ("dit", "qwen", "adapter", "vae", "tokenizers")}},
        "files": files, "total_bytes": sum(row["bytes"] for row in files)}
    validate_manifest(manifest)
    manifest_path = root / "manifest.json"
    manifest_path.write_text(json.dumps(manifest, indent=2, ensure_ascii=False, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    archive = None
    if args.zip:
        archive_path = args.output / archive_name
        with zipfile.ZipFile(archive_path, "x", compression=zipfile.ZIP_STORED, allowZip64=True) as stream:
            stream.write(manifest_path, "manifest.json")
            for row in files:
                stream.write(root / row["path"], row["path"])
        archive = {"file": archive_path.name, "bytes": archive_path.stat().st_size, "sha256": sha256(archive_path)}
    if (hashes != {name: sha256(HERE / name) for name in tracked} or
            any(sha256(Path(path)) != digest for path, digest in {**input_hashes, **payload_hashes}.items())):
        raise ContractError("package source or input changed during assembly")
    report = {"status": "experimental_generation_package_assembled", "schema_version": 1,
        "source_sha256": hashes, "input_sha256": input_hashes, "dit_audit": audit,
        "model_manifest_sha256": sha256(manifest_path), "total_bytes": manifest["total_bytes"], "file_count": len(files),
        "archive": archive, "device_executed": False, "quality_accepted": False,
        "limits": ["Component host proof and complete payload only; full Android generation needs device validation.",
                   "No hosting, upload or public distribution performed; model license and notices accompany payload."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps(report))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
