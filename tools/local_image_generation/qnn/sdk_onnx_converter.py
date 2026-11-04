"""Run the audited QAIRT ONNX converter in its own Python environment."""

import importlib
from pathlib import Path
import runpy
import sys


def sdk_onnx_command(python: Path, converter: Path) -> list[str]:
    return [str(python.resolve()), str(Path(__file__).resolve()), str(converter.resolve())]


def main() -> None:
    converter = Path(sys.argv[1]).resolve(strict=True)
    if converter.name != "qnn-onnx-converter" or not converter.is_file():
        raise ValueError("Expected the audited QAIRT qnn-onnx-converter script")
    # QAIRT reads onnx.version.version; ONNX 1.23 no longer imports the module eagerly.
    # Import the real module before entering the unchanged vendor script.
    importlib.import_module("onnx.version")
    sys.argv = [str(converter), *sys.argv[2:]]
    sys.path[0] = str(converter.parent)
    runpy.run_path(str(converter), run_name="__main__")


if __name__ == "__main__":
    main()
