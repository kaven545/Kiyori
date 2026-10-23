"""质量矩阵的覆盖和输入拒绝契约，不执行模型。"""
import json
import unittest

from anima_toolchain import ContractError, HERE
from quality_matrix import calibration_coverage, matrix


class QualityMatrixTest(unittest.TestCase):
    def test_fixed_coverage(self):
        prompts = json.loads((HERE / 'quality_prompts.json').read_text(encoding='utf-8'))
        cases = matrix(prompts)
        self.assertEqual(len(cases), 36)
        self.assertEqual({(c['prompt_index'], c['seed']) for c in cases},
                         {(p, s) for p in range(12) for s in (7, 19, 42)})
        self.assertEqual([c['index'] for c in cases], list(range(36)))

    def test_invalid_prompt_set_rejected(self):
        valid = [f'prompt {i}' for i in range(12)]
        for prompts in [valid[:-1], ['same'] * 12, [''] + valid[1:], ['bad\0text'] + valid[1:], ['x' * 16385] + valid[1:]]:
            with self.subTest(prompts=prompts[:1]):
                with self.assertRaises(ContractError):
                    matrix(prompts)

    def test_calibration_coverage_keeps_overlap_unknown_and_excluded_separate(self):
        cases = [{'index': i, 'pair': {'reference_was_calibration_input': value}}
                 for i, value in enumerate((False, True, None))]
        self.assertEqual(calibration_coverage(cases), {'calibration_overlap_cases': [1],
            'calibration_excluded_cases': [0], 'calibration_unresolved_cases': [2]})
        for invalid in ([cases[0], cases[0]], [{'index': 36, 'pair': {'reference_was_calibration_input': False}}],
                        [{'index': 0, 'pair': {'reference_was_calibration_input': 0}}]):
            with self.subTest(invalid=invalid), self.assertRaises(ContractError):
                calibration_coverage(invalid)


if __name__ == '__main__':
    unittest.main()
