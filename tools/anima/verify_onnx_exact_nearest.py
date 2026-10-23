"""用固定 ComfyUI 运行时独立检验 exact-2x ONNX 索引表达，保留不支持输入的失败。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path

from anima_toolchain import ContractError, HERE, sha256


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists():
        raise ContractError("nearest verification output exists")
    import torch
    import onnxruntime as ort
    from onnx_exact_nearest import register_exact_2x
    register_exact_2x(torch)
    torch.set_num_threads(2)
    args.output.mkdir(parents=True)

    class Upsample(torch.nn.Module):
        def __init__(self, factor):
            super().__init__()
            self.factor = factor

        def forward(self, value):
            return torch.nn.functional.interpolate(value, scale_factor=self.factor, mode="nearest-exact")

    records = []
    generator = torch.Generator().manual_seed(73)
    for index, shape in enumerate(((1, 1, 1, 1), (2, 3, 3, 5), (1, 4, 64, 64))):
        value = torch.randn(shape, generator=generator)
        module = Upsample(2).eval()
        output = args.output / f"valid-{index}.onnx"
        torch.onnx.export(module, (value,), str(output), input_names=["input"], output_names=["output"],
                          opset_version=17, dynamo=False, external_data=False)
        options = ort.SessionOptions()
        options.intra_op_num_threads = 2
        session = ort.InferenceSession(str(output), sess_options=options, providers=["CPUExecutionProvider"])
        expected = module(value)
        actual = torch.from_numpy(session.run(["output"], {"input": value.numpy()})[0])
        torch.testing.assert_close(actual, expected, rtol=0, atol=0)
        records.append({"shape": list(shape), "bitexact": True, "onnx_sha256": sha256(output)})
    rejected = []
    for factor in (1.5, 3):
        try:
            torch.onnx.export(Upsample(factor), (torch.zeros(1, 1, 4, 4),), str(args.output / f"invalid-{factor}.onnx"),
                              opset_version=17, dynamo=False)
        except ValueError:
            rejected.append(factor)
        else:
            raise ContractError("unsupported nearest-exact factor accepted")
    report = {"status": "fixed_2x_nearest_onnx_verified", "records": records,
        "unsupported_factors_rejected": rejected, "device_executed": False,
        "source_sha256": {name: sha256(HERE / name) for name in ("onnx_exact_nearest.py", "verify_onnx_exact_nearest.py")}}
    (args.output / "report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps(report))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
