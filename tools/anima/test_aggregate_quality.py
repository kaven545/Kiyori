"""离线聚合的覆盖、历史数值及实际输入拒绝边界；不运行大模型。"""
from pathlib import Path
import json
import tempfile
import unittest
from unittest.mock import patch

import torch

from aggregate_quality import read_report, same_pair, select_cases, verify_case
from anima_toolchain import ContractError, sha256


class AggregateQualityTest(unittest.TestCase):
    def test_explicit_selection_is_sorted_and_duplicates_rejected(self):
        base = Path.cwd()
        case = {'index': 3, 'directory': 'case', 'adapter': 'adapter', 'conditions': 'conditions'}
        selected = select_cases({'schema_version': 1, 'cases': [case, dict(case, index=0)]}, base)
        self.assertEqual([entry['index'] for entry in selected], [0, 3])
        self.assertEqual(selected[0]['directory'], (base / 'case').resolve())
        for entries in ([], [case, case], [dict(case, index=True)], [dict(case, index=36)],
                        [dict(case, directory='')], [dict(case, directory='bad\0path')],
                        [dict(case, extra='unexpected')], [None]):
            with self.subTest(entries=entries), self.assertRaises(ContractError):
                select_cases({'schema_version': 1, 'cases': entries}, base)

    def test_metric_roundoff_does_not_allow_wrong_identity_or_nonfinite_values(self):
        pair = {'hash': 'locked', 'quality_accepted': False, 'overlap': None, 'metrics': {'mae': .1}}
        close = dict(pair, metrics={'mae': .1 + 1e-15})
        self.assertTrue(same_pair(close, pair))
        for wrong in (dict(pair, hash='other'), dict(pair, quality_accepted=0),
                      dict(pair, overlap=False), dict(pair, extra=0),
                      dict(pair, metrics={'mae': .10001}), dict(pair, metrics={'mae': float('nan')}),
                      dict(pair, metrics={'mae': True}), dict(pair, metrics={'mae': float('inf')})):
            with self.subTest(wrong=wrong):
                self.assertFalse(same_pair(wrong, pair))

    def test_report_size_and_object_contract(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / 'report.json'
            path.write_text('{}', encoding='utf-8')
            self.assertEqual(read_report(path), {})
            for value in ('', '[]', ' ' * (2 * 1024 ** 2 + 1)):
                path.write_text(value, encoding='utf-8')
                with self.assertRaises(ContractError):
                    read_report(path)

    def test_incorrect_seed_shape_precision_or_calibration_is_rejected_before_decode(self):
        entry = {'index': 0, 'directory': Path('case'), 'adapter': Path('adapter'), 'conditions': Path('conditions')}
        origin = {'steps': 8, 'seed': 7, 'sources': {'recipe': 'locked'}}
        candidate = {'seed': 7, 'precision': 'w8a16_host_simulation', 'experiment': 'w8a16',
                     'partition_profile': 'fp32_host_qk_v1', 'calibration_report_sha256': 'digest'}
        calibration = {'status': 'host_calibration_frozen', 'sources': origin['sources']}
        for altered_origin, altered_candidate, shape in (
                (dict(origin, seed=19), candidate, (1, 16, 64, 64)),
                (origin, dict(candidate, seed=42), (1, 16, 64, 64)),
                (origin, candidate, (1, 16, 32, 32)),
                (origin, dict(candidate, precision='fp32'), (1, 16, 64, 64)),
                (origin, dict(candidate, experiment='w8-only'), (1, 16, 64, 64)),
                (origin, dict(candidate, calibration_report_sha256='different'), (1, 16, 64, 64))):
            with patch('aggregate_quality.sha256', return_value='digest'), \
                    patch('aggregate_quality.load_sampling_trajectory', return_value=(altered_origin, {'noise': torch.zeros(shape)})), \
                    patch('aggregate_quality.read_report', return_value=altered_candidate), \
                    patch('aggregate_quality.compare_pair') as decode:
                with self.assertRaises(ContractError):
                    verify_case(entry, Path('calibration'), calibration, [], {}, [f'prompt{i}' for i in range(12)], {})
                decode.assert_not_called()

    def test_actual_context_prompt_and_comparison_are_bound_and_overlap_is_recomputed(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            case, adapter, conditions, calibration_root = (root / name for name in ('case', 'adapter', 'conditions', 'calibration'))
            for relative in ('reference/report.json', 'reference/trajectory.pt', 'candidate/report.json',
                             'candidate/trajectory.pt', 'reference-decoded/report.json', 'reference-decoded/decoded.pt',
                             'reference-decoded/image.png', 'candidate-decoded/report.json', 'candidate-decoded/decoded.pt',
                             'candidate-decoded/image.png', 'comparison.json'):
                path = case / relative
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text('{}', encoding='utf-8')
            for parent in (adapter, conditions, calibration_root):
                parent.mkdir()
                (parent / 'report.json').write_text('{}', encoding='utf-8')
            for parent in (adapter, conditions):
                (parent / 'condition-00.pt').write_bytes(b'fixture')
            def write(path, value):
                path.write_text(json.dumps(value), encoding='utf-8')
            candidate = {'seed': 7, 'precision': 'w8a16_host_simulation', 'experiment': 'w8a16',
                'partition_profile': 'fp32_host_qk_v1', 'calibration_report_sha256': sha256(calibration_root / 'report.json')}
            write(case / 'candidate/report.json', candidate)
            recorded = {'reference_was_calibration_input': True, 'quality_accepted': False, 'metric': .1}
            write(case / 'comparison.json', {'status': 'paired_host_generation_compared', 'pairs': [recorded]})
            write(adapter / 'report.json', {'comparisons': [{'file': 'condition-00.pt'}]})
            condition_report = {'status': 'upstream_conditions_exported', 'sources': {}, 'text_encoder': {},
                'text_reference': {}, 'conditions': [{'index': 0, 'prompt': 'prompt0', 'file': 'condition-00.pt',
                                                     'sha256': sha256(conditions / 'condition-00.pt')}]}
            write(conditions / 'report.json', condition_report)
            provenance = {'index': 0, 'condition_report_sha256': sha256(conditions / 'report.json')}
            fixture = {'noise': torch.randn(1, 16, 64, 64, generator=torch.Generator().manual_seed(7)),
                       'context': torch.zeros(1, 512, 1024)}
            origin = {'steps': 8, 'seed': 7, 'sources': {}, 'context_origin': provenance}
            entry = {'index': 0, 'directory': case, 'adapter': adapter, 'conditions': conditions}
            calibration = {'status': 'host_calibration_frozen', 'sources': {}}
            lock = {'models': {'text_encoder': {}}, 'text_reference': {}}
            with patch('aggregate_quality.load_sampling_trajectory', return_value=(origin, fixture)), \
                    patch('aggregate_quality.load_verified_context', return_value=(fixture['context'], provenance)), \
                    patch('aggregate_quality.validate_calibration'), \
                    patch('aggregate_quality.compare_pair', side_effect=lambda *args: dict(recorded)), \
                    patch('aggregate_quality.verified_calibration_overlap',
                          return_value=({'detected': False, 'all_calibration_inputs_compared': True}, {})):
                inputs = {}
                result = verify_case(entry, calibration_root, calibration, [], lock,
                                     [f'prompt{i}' for i in range(12)], inputs)
                self.assertTrue(result['legacy_overlap_value'])
                self.assertFalse(result['pair']['reference_was_calibration_input'])
                self.assertFalse(result['pair']['quality_accepted'])
                self.assertEqual(len(inputs), 15)
                # 不能只靠报告中的 condition_index 把其他提示词计入当前矩阵索引。
                condition_report['conditions'][0]['prompt'] = 'different prompt'
                write(conditions / 'report.json', condition_report)
                provenance['condition_report_sha256'] = sha256(conditions / 'report.json')
                with self.assertRaisesRegex(ContractError, 'actual exported prompt'):
                    verify_case(entry, calibration_root, calibration, [], lock, [f'prompt{i}' for i in range(12)], {})
                condition_report['conditions'][0]['prompt'] = 'prompt0'
                write(conditions / 'report.json', condition_report)
                provenance['condition_report_sha256'] = sha256(conditions / 'report.json')
                fixture['noise'].zero_()
                with self.assertRaisesRegex(ContractError, 'initial noise'):
                    verify_case(entry, calibration_root, calibration, [], lock, [f'prompt{i}' for i in range(12)], {})


if __name__ == '__main__':
    unittest.main()
