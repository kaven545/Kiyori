#!/usr/bin/env python3
"""Negative & positive self-tests for tools/example_packages/audit_packages.py."""
from __future__ import annotations

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import audit_packages as ap


VALID_META = """/* METADATA
{
  "name": "demo_pkg",
  "version": "1.0.0",
  "api_version": "1.0.0",
  "display_name": { "zh": "示例包", "en": "Demo Package" },
  "description": { "zh": "用于审计自测。", "en": "Used for auditor self-test." },
  "category": "Life",
  "tools": [
    {
      "name": "ping",
      "description": { "zh": "测试连通。", "en": "Ping test." },
      "parameters": [
        { "name": "target", "type": "string", "required": true, "description": { "zh": "目标", "en": "Target" } }
      ]
    },
    {
      "name": "usage_advice",
      "advice": true,
      "description": { "zh": "仅宿主建议。", "en": "Host advice only." },
      "parameters": []
    }
  ]
}
*/"""


class AuditPackagesSelfTest(unittest.TestCase):
    def test_valid_package_passes(self) -> None:
        errors: list[str] = []
        warnings: list[str] = []
        stats = {"tools": 0, "advice_tools": 0, "params": 0}
        ap.audit_metadata_document("demo", VALID_META, "exports.ping = async () => {};", errors, warnings, stats)
        self.assertEqual(errors, [])
        self.assertEqual(stats["tools"], 2)
        self.assertEqual(stats["advice_tools"], 1)
        self.assertEqual(stats["params"], 1)

    def test_missing_js_export_fails(self) -> None:
        errors: list[str] = []
        warnings: list[str] = []
        stats = {"tools": 0, "advice_tools": 0, "params": 0}
        ap.audit_metadata_document("demo", VALID_META, "exports.other = async () => {};", errors, warnings, stats)
        self.assertTrue(any("not exported" in e for e in errors), errors)

    def test_duplicate_tool_name_fails(self) -> None:
        dup_meta = VALID_META.replace('"name": "usage_advice"', '"name": "ping"')
        errors: list[str] = []
        warnings: list[str] = []
        stats = {"tools": 0, "advice_tools": 0, "params": 0}
        ap.audit_metadata_document("demo", dup_meta, "exports.ping = async () => {};", errors, warnings, stats)
        self.assertTrue(any("Duplicate tool name" in e for e in errors), errors)

    def test_duplicate_param_name_fails(self) -> None:
        dup_param = VALID_META.replace(
            '{ "name": "target", "type": "string", "required": true, "description": { "zh": "目标", "en": "Target" } }',
            '{ "name": "target", "type": "string", "required": true, "description": { "zh": "目标", "en": "Target" } },'
            '{ "name": "target", "type": "string", "required": false, "description": { "zh": "重复", "en": "Dup" } }',
        )
        errors: list[str] = []
        warnings: list[str] = []
        stats = {"tools": 0, "advice_tools": 0, "params": 0}
        ap.audit_metadata_document("demo", dup_param, "exports.ping = async () => {};", errors, warnings, stats)
        self.assertTrue(any("Duplicate parameter name" in e for e in errors), errors)

    def test_invalid_api_version_and_unsafe_pattern_fail(self) -> None:
        bad = VALID_META.replace('"api_version": "1.0.0"', '"api_version": "9.9.9"') + "\nconst x = 'back_flashlight_state';"
        errors: list[str] = []
        warnings: list[str] = []
        stats = {"tools": 0, "advice_tools": 0, "params": 0}
        ap.audit_metadata_document("demo", bad, "exports.ping = async () => {};", errors, warnings, stats)
        self.assertTrue(any("api_version" in e for e in errors), errors)
        self.assertTrue(any("Unsafe pattern" in e for e in errors), errors)


if __name__ == "__main__":
    unittest.main()
