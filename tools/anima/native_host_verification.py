"""独立 C++ FP32 数据层的宿主执行验证；NPU 分支仍由数学图模拟，不连接手机。"""

from __future__ import annotations

import math
import json
from pathlib import Path
import struct

import torch
from torch.nn import functional as F

from anima_toolchain import ContractError, NeuronHostCompiler, host_elf_dependencies, sha256
from neuron_graph import write_tensor_storage


def write_fixture(path: Path, rows: int, dimension: int, hidden: int, values: tuple) -> None:
    with path.open("xb") as stream:
        stream.write(b"ANIMAH01" + struct.pack("<3I", rows, dimension, hidden))
        for value in values:
            if value.dtype != torch.float32:
                raise ContractError("native host fixture must use FP32 storage")
            write_tensor_storage(stream, value)


def read_output(path: Path, count: int) -> torch.Tensor:
    raw = bytearray(path.read_bytes())
    if len(raw) != count * 4:
        raise ContractError("native host output size mismatch")
    result = torch.frombuffer(raw, dtype=torch.float32).clone()
    if not bool(torch.isfinite(result).all()):
        raise ContractError("non-finite native host output")
    return result


def metrics(actual: torch.Tensor, expected: torch.Tensor) -> dict:
    error = (actual.double() - expected.double()).square().sum()
    signal = expected.double().square().sum()
    relative = float((error / signal).sqrt()) if signal > 0 else (0.0 if error == 0 else math.inf)
    return {"relative_rmse": relative, "max_absolute_error": float((actual - expected).abs().max())}


def verify_native_host(args, lock: dict, plan, inputs: tuple) -> dict:
    root = args.output / "native-host"
    root.mkdir()
    compiler = NeuronHostCompiler(args.sdk, root, args.wsl_distribution, lock)
    binary, build = compiler.build("host_math.cpp", extra_sources=("host_kernels.cpp",), link_neuron=False)
    dependencies = host_elf_dependencies((root / "host_math").read_bytes())
    (root / "dependencies.json").write_text(json.dumps(dependencies, indent=2) + "\n", encoding="utf-8", newline="\n")
    if any("neuron" in name.lower() for name in dependencies):
        raise ContractError("FP32 host math must not link Neuron")
    tests_root = root / "api-tests"
    tests_root.mkdir()
    tests_compiler = NeuronHostCompiler(args.sdk, tests_root, args.wsl_distribution, lock)
    tests_binary, tests_build = tests_compiler.build("host_kernels_test.cpp", extra_sources=("host_kernels.cpp",), link_neuron=False)
    tests_execute = tests_compiler.execute(tests_binary, [tests_compiler.path(tests_root / "report.json")])
    tests_report = json.loads((tests_root / "report.json").read_text(encoding="utf-8"))
    if tests_report != {"valid_cases": 2, "invalid_calls_rejected": 8}:
        raise ContractError("native host API tests did not complete all required cases")
    commands, stages = [], {}

    def invoke(mode: str, source: Path, output: Path, label: str) -> None:
        commands.append(compiler.execute(binary, [mode, compiler.path(source), compiler.path(output)], label + ".log"))

    image, embedding, context, shared, cosine, sine = inputs
    dimension = plan.module.dimension
    rows = image.numel() // dimension
    with torch.inference_mode():
        for name, graph in plan.graphs.items():
            first = plan.module.weight(f"adaln_modulation_{name}.1.weight")
            second = plan.module.weight(f"adaln_modulation_{name}.2.weight")
            source, destination = root / (name + "-prepare.bin"), root / (name + "-prepared.bin")
            write_fixture(source, rows, dimension, first.shape[0], (image, embedding, shared, first, second))
            invoke("prepare", source, destination, name + "-prepare")
            result = read_output(destination, 3 * dimension + image.numel())
            modulation = result[:3 * dimension].reshape(1, 1, 3 * dimension)
            normalized = result[3 * dimension:].reshape(image.shape)
            expected_modulation = torch.cat(plan.module.modulation(embedding, shared, name), dim=-1)
            expected_normalized = F.layer_norm(image, (dimension,), eps=1e-6) * (1 + expected_modulation[..., dimension:2 * dimension]) + expected_modulation[..., :dimension]
            torch.testing.assert_close(modulation, expected_modulation, atol=1e-4, rtol=1e-4)
            torch.testing.assert_close(normalized, expected_normalized, atol=1e-3, rtol=1e-4)
            branch_inputs = ((normalized, cosine, sine) if name == "self_attn" else
                             ((normalized, context) if name == "cross_attn" else (normalized,)))
            branch = graph.evaluate(branch_inputs)
            gate = modulation[..., 2 * dimension:]
            source, destination = root / (name + "-finish.bin"), root / (name + "-finished.bin")
            write_fixture(source, rows, dimension, 0, (image, branch, gate))
            invoke("finish", source, destination, name + "-finish")
            finished = read_output(destination, image.numel()).reshape(image.shape)
            expected_finished = torch.addcmul(image, gate, branch)
            torch.testing.assert_close(finished, expected_finished, atol=2e-5, rtol=2e-6)
            stages[name] = {"modulation": metrics(modulation, expected_modulation),
                            "normalized_input": metrics(normalized, expected_normalized),
                            "gate_add": metrics(finished, expected_finished)}
            image = finished
        expected = plan.evaluate(inputs)
        final = metrics(image, expected)
        if final["relative_rmse"] > 1e-3:
            raise ContractError("native host + branch simulation diverges from the hybrid reference")
        edge_tests = verify_edges(root, invoke)
    return {"executed": True, "execution_host": "Linux x86_64; not Android", "fp32_storage": True,
            "layernorm_statistics": "double accumulation", "linear_accumulation": "explicit FP32 fma",
            "linked_to_neuron": False, "elf_dependencies": dependencies, "stages": stages, "output_vs_same_branch_simulation": final,
            "edge_tests": edge_tests, "commands": {"build": build, "execute": commands},
            "api_tests": {**tests_report, "commands": {"build": tests_build, "execute": tests_execute}},
            "binary_sha256": sha256(root / "host_math"), "device_executed": False}


def verify_edges(root: Path, invoke) -> dict:
    rows, dimension, hidden = 2, 8, 2
    image = torch.arange(16, dtype=torch.float32).reshape(1, 2, 8) / 8 + 90000
    embedding = torch.linspace(-1000, 1000, dimension)
    shared = torch.cat((torch.full((dimension,), 0.1), torch.full((dimension,), 0.2), torch.ones(dimension)))
    first, second = torch.zeros(hidden, dimension), torch.zeros(3 * dimension, hidden)
    source, destination = root / "large-prepare.bin", root / "large-prepared.bin"
    write_fixture(source, rows, dimension, hidden, (image, embedding, shared, first, second))
    invoke("prepare", source, destination, "large-prepare")
    result = read_output(destination, 3 * dimension + image.numel())
    torch.testing.assert_close(result[:3 * dimension], shared, atol=0, rtol=0)
    reference = F.layer_norm(image.double(), (dimension,), eps=1e-6).float() * 1.2 + 0.1
    torch.testing.assert_close(result[3 * dimension:].reshape(image.shape), reference, atol=2e-6, rtol=2e-6)
    source, destination = root / "large-finish.bin", root / "large-finished.bin"
    write_fixture(source, rows, dimension, 0, (image, torch.full_like(image, 0.25), torch.ones(dimension)))
    invoke("finish", source, destination, "large-finish")
    torch.testing.assert_close(read_output(destination, image.numel()).reshape(image.shape), image + 0.25, atol=0, rtol=0)
    # 只改变魔数/尾部/数据，所有拒绝都必须返回失败且不生成输出。
    valid = source.read_bytes()
    rejected = []
    nonfinite = bytearray(valid)
    struct.pack_into("<f", nonfinite, 20, float("nan"))
    for label, raw in (("magic", b"BADMAGIC" + valid[8:]), ("truncated", valid[:-4]),
                       ("trailing", valid + b"x"), ("nonfinite", nonfinite)):
        bad_source, bad_output = root / (label + ".bin"), root / (label + "-output.bin")
        bad_source.write_bytes(raw)
        try:
            invoke("finish", bad_source, bad_output, label)
        except ContractError:
            if bad_output.exists():
                raise ContractError("invalid native input published an output")
            rejected.append(label)
        else:
            raise ContractError("invalid native input was accepted")
    return {"large_FP32_residual": "passed", "extreme_silu_embedding": "passed", "invalid_inputs_rejected": rejected}
