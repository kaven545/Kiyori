from dataclasses import replace
import struct
import unittest

from harem_containers import ContainerError, Npug, Operand, Operation
from harem_host_reference import auxiliary_contract, continuous_sigmas


def graph():
    def tensor(shape, scale):
        return Operand(0, 1, 1, shape, scale, 0, None, (), 0, 0)
    operands = (tensor((1, 16, 4032, 256), .01), tensor((1, 256, 1024), .01),
                tensor((1, 1, 256), 4.1208789852698047e-11),
                Operand(1, 2, 0, (), 0., 0, None, (), 0, 4),
                tensor((1, 16, 4032, 256), .01))
    return Npug(operands, (Operation(0, (0, 2, 3), (4,)),) * 112, (0, 1, 2), (4,), 0, 0, False)


class HaremHostReferenceTest(unittest.TestCase):
    def test_continuous_sigmas_match_independent_known_points(self):
        f32 = lambda value: struct.unpack("<f", struct.pack("<f", value))[0]
        self.assertEqual(continuous_sigmas(8)[1], f32(21 / 22))
        self.assertEqual(continuous_sigmas(12)[1], f32(33 / 34))
        self.assertEqual(continuous_sigmas(6)[1], f32(15 / 16))
        self.assertEqual(continuous_sigmas(10)[1], f32(27 / 28))
        for steps in (6, 8, 10, 12):
            sigmas = continuous_sigmas(steps)
            self.assertEqual(len(sigmas), steps + 1)
            self.assertEqual((sigmas[0], sigmas[-1]), (1., 0.))
            self.assertTrue(all(left > right for left, right in zip(sigmas, sigmas[1:])))
        self.assertNotEqual(continuous_sigmas(12)[1], f32(3 * .917 / (1 + 2 * .917)))

    def test_amod_steps_cannot_be_renamed_or_coerced(self):
        for steps in (0, 7, 9, 11, 1000, -8, 8., True, "8", None):
            with self.subTest(steps=steps), self.assertRaises(ContainerError):
                continuous_sigmas(steps)

    def test_auxiliary_is_live_and_explicitly_zero_bound(self):
        report = auxiliary_contract(graph())
        self.assertEqual(report["binding"], "explicit_all_zero")
        self.assertEqual(report["live_add_consumers"], 112)
        self.assertEqual(report["elements"], 256)
        self.assertFalse(report["input_removed"])

    def test_auxiliary_boundary_rejects_wrong_type_scale_or_shape(self):
        original = graph()
        for mutation in (dict(storage=2), dict(quantization=0), dict(zero_point=1),
                         dict(shape=(256,)), dict(scale=0), dict(scale=float("nan"))):
            operands = list(original.operands)
            operands[2] = replace(operands[2], **mutation)
            with self.subTest(mutation=mutation), self.assertRaises(ContainerError):
                auxiliary_contract(replace(original, operands=tuple(operands)))

    def test_auxiliary_cannot_be_missing_moved_or_used_by_other_operation(self):
        original = graph()
        for operation in (Operation(1, (0, 2, 3), (4,)), Operation(0, (2, 0, 3), (4,)),
                          Operation(0, (0, 2), (4,)), Operation(0, (0, 2, 3), (0, 4))):
            with self.subTest(operation=operation), self.assertRaises(ContainerError):
                auxiliary_contract(replace(original, operations=(operation,) + original.operations[1:]))
        with self.assertRaises(ContainerError):
            auxiliary_contract(replace(original, operations=original.operations[:-1]))

    def test_auxiliary_add_cannot_requantize_other_input(self):
        original = graph()
        for mutation in (dict(scale=.02), dict(storage=2), dict(zero_point=1), dict(quantization=0)):
            operands = list(original.operands)
            operands[4] = replace(operands[4], **mutation)
            with self.subTest(mutation=mutation), self.assertRaises(ContainerError):
                auxiliary_contract(replace(original, operands=tuple(operands)))


if __name__ == "__main__":
    unittest.main()
