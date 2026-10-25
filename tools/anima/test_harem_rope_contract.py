from array import array
import math
import sys
import unittest

from harem_containers import ContainerError
from harem_rope_contract import validate_rope


class HaremRopeContractTest(unittest.TestCase):
    scale = 1 / 24000

    def table(self, h=3, w=5):
        values = array("h")
        # 独立按频率轴构建夹具；避免仅将被测函数的输出再输入自己。
        for function in (math.cos, math.sin):
            for y in range(h):
                for x in range(w):
                    row = []
                    for index in range(64):
                        position = 0 if index < 22 else (y if index < 43 else x)
                        frequency_index = index - (22 if index < 43 else 43)
                        frequency = math.pow(10000 * math.pow(4, 42 / 40), -frequency_index / 21)
                        row.append(round(function(position * frequency) / self.scale))
                    values.extend(row + row)
        return values

    def raw(self, values):
        result = array("h", values)
        if sys.byteorder != "little": result.byteswap()
        return result.tobytes()

    def test_rectangular_layout_and_quantization_threshold_tolerance(self):
        values = self.table()
        result = validate_rope(self.raw(values), 3, 5, self.scale, self.scale)
        self.assertEqual(result["maximum_integer_error"], [0, 0])
        self.assertFalse(result["device_executed"])
        values[0] += 1
        values[64] += 1
        self.assertEqual(validate_rope(self.raw(values), 3, 5, self.scale, self.scale)["maximum_integer_error"], [1, 0])

    def test_wrong_planes_endian_frequency_and_duplicate_layout_rejected(self):
        good = self.table()
        mutations = []
        half = len(good) // 2
        mutations.append(good[half:] + good[:half])
        bad = array("h", good); bad[128 + 44] += 8; bad[128 + 108] += 8; mutations.append(bad)
        bad = array("h", good); bad[64] -= 1; mutations.append(bad)
        bad = array("h", good); bad.byteswap(); mutations.append(bad)
        for values in mutations:
            with self.subTest(kind=mutations.index(values)):
                with self.assertRaises(ContainerError): validate_rope(self.raw(values), 3, 5, self.scale, self.scale)
        with self.assertRaises(ContainerError): validate_rope(self.raw(good), 5, 3, self.scale, self.scale)

    def test_invalid_grid_size_and_scale_are_rejected(self):
        good = self.raw(self.table())
        for raw in (good[:-2], good + b"\0\0"):
            with self.assertRaises(ContainerError): validate_rope(raw, 3, 5, self.scale, self.scale)
        for h, w in ((0, 5), (True, 5), (128, 128), (3.0, 5)):
            with self.assertRaises(ContainerError): validate_rope(good, h, w, self.scale, self.scale)
        for scale in (0, -1, math.nan, math.inf, 1e-12, True):
            with self.assertRaises(ContainerError): validate_rope(good, 3, 5, scale, self.scale)


if __name__ == "__main__": unittest.main()
