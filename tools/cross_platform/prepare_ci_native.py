"""Install hash-pinned CMake/Ninja into the Linux CI job's temporary directory."""
from __future__ import annotations

import hashlib
import json
import os
from pathlib import Path
import subprocess
import tarfile
import urllib.request
import zipfile


def main() -> None:
    if os.name == "nt" or "GITHUB_PATH" not in os.environ:
        raise RuntimeError("This entry requires a Linux GitHub Actions job")
    root = Path(__file__).resolve().parents[2]
    contract = json.loads((root / "toolchains.json").read_text(encoding="utf-8"))
    destination = Path(os.environ["RUNNER_TEMP"]) / "kiyori-native-tools"
    destination.mkdir(exist_ok=True)
    cmake = contract["cmake"]["version"]
    ninja = contract["ninja"]["version"]
    downloads = (
        (f"https://cmake.org/files/v{cmake.rsplit('.', 1)[0]}/cmake-{cmake}-linux-x86_64.tar.gz", "cmake.tar.gz", contract["cmake"]["linuxArchiveSha256"]),
        (f"https://github.com/ninja-build/ninja/releases/download/v{ninja}/ninja-linux.zip", "ninja.zip", contract["ninja"]["linuxArchiveSha256"]),
    )
    for url, filename, expected in downloads:
        archive = destination / filename
        with urllib.request.urlopen(url, timeout=120) as response, archive.open("wb") as output:
            while chunk := response.read(1024 * 1024):
                output.write(chunk)
        with archive.open("rb") as source:
            actual = hashlib.file_digest(source, "sha256").hexdigest()
        if actual != expected:
            raise RuntimeError(f"Archive checksum mismatch: {filename}")
        if filename.endswith(".tar.gz"):
            with tarfile.open(archive) as package:
                package.extractall(destination, filter="data")
        else:
            # The Ninja release requires only this explicitly named executable.
            with zipfile.ZipFile(archive) as package:
                (destination / "ninja").write_bytes(package.read("ninja"))
            (destination / "ninja").chmod(0o755)
    cmake_root = destination / f"cmake-{cmake}-linux-x86_64"
    for executable, version in ((cmake_root / "bin/cmake", cmake), (destination / "ninja", ninja)):
        actual = subprocess.check_output([str(executable), "--version"], text=True)
        if version not in actual:
            raise RuntimeError(f"Unexpected tool version: {executable}")
        print(actual.strip())
    with Path(os.environ["GITHUB_PATH"]).open("a", encoding="utf-8") as output:
        output.write(f"{cmake_root / 'bin'}\n{destination}\n")
    with Path(os.environ["GITHUB_ENV"]).open("a", encoding="utf-8") as output:
        output.write(f"KIYORI_CMAKE_ROOT={cmake_root}\n")


if __name__ == "__main__":
    main()
