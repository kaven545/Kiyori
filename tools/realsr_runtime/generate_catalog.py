"""从已固定官方 APK 生成模型元数据，不复制模型权重到源码或 APK。"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import struct
import zipfile

ROOT = Path(__file__).resolve().parents[2]
EXPECTED = "d7b68c2589ad1cb9a953ed8ca001f6600217dceb4ee7053bc21e8c3899c4c6e7"
URL = "https://github.com/tumuyan/RealSR-NCNN-Android/releases/download/1.13.2/RealSR-NCNN-Android-GUI-armv8a-1.13.2.apk"


def generate(apk):
    with apk.open("rb") as stream:
        if hashlib.file_digest(stream, "sha256").hexdigest() != EXPECTED:
            raise ValueError("Official APK digest mismatch")
    models = []
    with zipfile.ZipFile(apk) as archive, apk.open("rb") as raw:
        for entry in archive.infolist():
            if not entry.filename.startswith("assets/realsr/models-") or not entry.filename.endswith((".bin", ".mnn")):
                continue
            folder, filename = entry.filename.removeprefix("assets/realsr/").split("/")
            stem = filename.rsplit(".", 1)[0]
            engine = "mnn" if filename.endswith(".mnn") else "realcugan" if folder in ("models-se", "models-pro", "models-nose") else "realsr"
            scale = int(re.search(r"(?:up|x)([234])", stem)[1])
            noise = -1 if "conservative" in stem else int(re.search(r"denoise([123])x", stem)[1]) if re.search(r"denoise([123])x", stem) else 0
            files = []
            names = [entry.filename] if engine == "mnn" else [entry.filename, entry.filename.rsplit(".", 1)[0] + ".param"]
            for name in names:
                info = archive.getinfo(name)
                raw.seek(info.header_offset)
                header = raw.read(30)
                name_len, extra_len = struct.unpack_from("<HH", header, 26)
                files.append(dict(path=name.removeprefix("assets/realsr/"), bytes=info.file_size,
                                  sha256=hashlib.sha256(archive.read(info)).hexdigest(),
                                  offset=info.header_offset + 30 + name_len + extra_len,
                                  compressedBytes=info.compress_size, method=info.compress_type))
            family = {"models-se": "RealCUGAN SE", "models-pro": "RealCUGAN Pro", "models-nose": "RealCUGAN Nose"}.get(folder, folder.removeprefix("models-").replace("-", " "))
            variant = "保守降噪" if noise == -1 else f"降噪 {noise}" if noise else "无降噪"
            title = f"{family} · {scale}×" + (f" · {variant}" if engine == "realcugan" else f" · {stem}" if engine == "mnn" else "")
            models.append(dict(id=f"{folder}-{stem}", name=title, engine=engine, scale=scale, noise=noise,
                               description="照片与通用修复" if any(x in title.lower() for x in ("nomos", "general")) or folder == "models-Real-ESRGAN" else "动漫、插画与线条修复",
                               modelPath=files[0]["path"] if engine == "mnn" else folder, files=files))
    target = ROOT / "apps/android/src/main/assets/image_processing/models.json"
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(json.dumps(dict(version=1, url=URL, archiveBytes=apk.stat().st_size, archiveSha256=EXPECTED,
                                      models=models), ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(f"Generated {len(models)} model presets; weights excluded")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", type=Path, required=True)
    generate(parser.parse_args().apk)
