import struct
import unittest

from audit_apk import components, dex_definitions


class ApkAuditTest(unittest.TestCase):
    def test_class_reference_is_not_mistaken_for_a_definition(self):
        descriptors = [b"Loriginal/Present;", b"Loriginal/ReferencedOnly;"]
        data = bytearray(160)
        data[:8] = b"dex\n035\0"
        struct.pack_into("<II", data, 56, 2, 112)
        struct.pack_into("<II", data, 64, 2, 120)
        struct.pack_into("<II", data, 96, 1, 128)
        struct.pack_into("<II", data, 120, 0, 1)
        for i, descriptor in enumerate(descriptors):
            struct.pack_into("<I", data, 112 + 4 * i, len(data))
            data += bytes([len(descriptor)]) + descriptor + b"\0"
        self.assertEqual({"Loriginal/Present;"}, dex_definitions(data))
        struct.pack_into("<I", data, 128, 2)
        with self.assertRaisesRegex(ValueError, "Invalid DEX class type"):
            dex_definitions(data)

    def test_nested_manifest_text_does_not_count_as_a_component(self):
        tree = '''E: manifest
  E: application
    E: activity
      A: android:name(0x01010003)="original.Main" (Raw: "original.Main")
      A: android:process(0x01010011)=":nightmare" (Raw: ":nightmare")
      E: intent-filter
        E: service
          A: android:name(0x01010003)="original.Fake"
    E: provider
      A: android:name(0x01010003)="original.Provider"
'''
        self.assertEqual([{"kind": "activity", "name": "original.Main", "process": ":nightmare"},
                          {"kind": "provider", "name": "original.Provider"}], components(tree))


if __name__ == "__main__":
    unittest.main()
