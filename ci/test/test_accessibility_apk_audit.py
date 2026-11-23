"""Packaged binary-resource checks must reject unsafe or mismatched service declarations."""
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "tools/android"))
from audit_accessibility import verify_builtin_accessibility

MANIFEST = '''E: manifest (line=1)
  E: application (line=2)
    E: service (line=3)
      A: android:name(0x01010003)="com.kiyori.platform.accessibility.KiyoriAccessibilityService"
      A: android:permission(0x01010006)="android.permission.BIND_ACCESSIBILITY_SERVICE"
      A: android:exported(0x01010010)=(type 0x12)0xffffffff
      E: intent-filter (line=4)
        E: action (line=5)
          A: android:name(0x01010003)="android.accessibilityservice.AccessibilityService"
      E: meta-data (line=6)
        A: android:name(0x01010003)="android.accessibilityservice"
        A: android:resource(0x01010025)=(type 0x1)0x7f100001
'''
CONFIG = '''E: accessibility-service (line=1)
  A: android:canRetrieveWindowContent(0x01010385)=(type 0x12)0xffffffff
  A: android:canPerformGestures(0x0101050d)=(type 0x12)0xffffffff
  A: android:canTakeScreenshot(0x0101060b)=(type 0x12)0xffffffff
  A: android:isAccessibilityTool(0x0101061e)=(type 0x12)0x0
'''
RESOURCES = 'spec resource 0x7f100001 com.kiyori:xml/kiyori_accessibility_service: flags=0x00000000'


class AccessibilityApkAuditTest(unittest.TestCase):
    def test_system_binding_and_the_referenced_binary_config_are_verified(self):
        for reference in ('(type 0x1)0x7f100001', '@0x7f100001'):
            with self.subTest(reference=reference):
                manifest = MANIFEST.replace('(type 0x1)0x7f100001', reference)
                self.assertTrue(verify_builtin_accessibility(manifest, CONFIG, RESOURCES)["builtinAccessibilityVerified"])

    def test_unsafe_binding_wrong_parent_or_duplicate_service_is_rejected(self):
        invalid = (
            MANIFEST.replace('android.permission.BIND_ACCESSIBILITY_SERVICE', 'android.permission.INTERNET'),
            MANIFEST.replace('android:exported(0x01010010)=(type 0x12)0xffffffff', 'android:exported(0x01010010)=(type 0x12)0x0'),
            MANIFEST.replace('    E: service', '    E: activity'),
            MANIFEST + MANIFEST[MANIFEST.index('    E: service'):],
            MANIFEST.replace('      E: intent-filter', '      A: android:process(0x01010011)=":remote"\n      E: intent-filter'),
        )
        for tree in invalid:
            with self.subTest(tree=tree), self.assertRaises(ValueError):
                verify_builtin_accessibility(tree, CONFIG, RESOURCES)

    def test_a_different_metadata_reference_cannot_borrow_valid_config_evidence(self):
        for resources, manifest in ((RESOURCES, MANIFEST.replace('0x7f100001', '0x7f100002')),
                                    ('', MANIFEST), (RESOURCES.replace('kiyori_accessibility_service', 'another_config'), MANIFEST),
                                    (RESOURCES, MANIFEST.replace('(type 0x1)0x7f100001', '@0x7f100002')),
                                    (RESOURCES, MANIFEST.replace('(type 0x1)0x7f100001', '(type 0x10)0x7f100001'))):
            with self.subTest(resources=resources), self.assertRaisesRegex(ValueError, 'reference'):
                verify_builtin_accessibility(manifest, CONFIG, resources)

    def test_missing_capabilities_or_disability_tool_claim_is_rejected(self):
        for config in (CONFIG.replace('0xffffffff', '0x0'),
                       CONFIG.replace('android:isAccessibilityTool(0x0101061e)=(type 0x12)0x0',
                                      'android:isAccessibilityTool(0x0101061e)=(type 0x12)0xffffffff')):
            with self.subTest(config=config), self.assertRaisesRegex(ValueError, 'capabilities'):
                verify_builtin_accessibility(MANIFEST, config, RESOURCES)


if __name__ == '__main__':
    unittest.main()
