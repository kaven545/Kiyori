"""Installation, routing and sibling isolation regressions for the native Kiyori host."""
from pathlib import Path
import re
import unittest
import zipfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
ANDROID = '{http://schemas.android.com/apk/res/android}'


class AndroidCoexistenceTest(unittest.TestCase):
    def test_install_identity_and_provider_authorities_follow_host(self):
        build = (ROOT / 'apps/android/build.gradle.kts').read_text(encoding='utf-8')
        self.assertIn('applicationId = "com.kiyori"', build)
        for manifest in ('apps/android/src/main/AndroidManifest.xml', 'libraries/terminal/src/main/AndroidManifest.xml'):
            tree = ET.parse(ROOT / manifest)
            for provider in tree.findall('.//provider'):
                authority = provider.get(ANDROID + 'authorities')
                self.assertTrue(authority.startswith('${applicationId}.'), authority)
        manifest = ET.parse(ROOT / 'apps/android/src/main/AndroidManifest.xml')
        self.assertFalse(any(node.get(ANDROID + 'name') == 'android.app.shortcuts'
                             for node in manifest.findall('.//meta-data')))
        self.assertIn('resValue("string", "host_application_id", "com.kiyori.clone")', build)
        self.assertIn('applicationIdSuffix = ".clone"', build)

    def test_external_routes_do_not_claim_old_application_callbacks(self):
        tree = ET.parse(ROOT / 'apps/android/src/main/AndroidManifest.xml')
        schemes = {node.get(ANDROID + 'scheme') for node in tree.findall('.//data')}
        self.assertIn('kiyori', schemes)
        self.assertNotIn('kiyori-android', schemes)
        self.assertNotIn('kiyori-flutter', schemes)
        self.assertNotIn('operit', schemes)
        actions = {node.get(ANDROID + 'name') for node in tree.findall('.//action')}
        self.assertIn('com.kiyori.EXTERNAL_CHAT', actions)
        self.assertIn('com.kiyori.TRIGGER_WORKFLOW', actions)
        for action in actions:
            self.assertFalse(action.startswith(('com.kiyori.android.', 'com.kiyori.flutter.')), action)
        self.assertNotIn('com.ai.assistance.operit.EXTERNAL_CHAT', actions)

    def test_shell_service_uses_host_process_and_paths(self):
        folder = ROOT / 'libraries/shower/src/main/java/com/ai/assistance/showerclient'
        manager = (folder / 'ShowerServerManager.kt').read_text(encoding='utf-8')
        self.assertNotIn('pkill -f com.ai.assistance.shower.Main', manager)
        self.assertIn('ShowerHostIdentity(appContext.packageName)', manager)
        self.assertIn('--nice-name=${host.processName}', manager)
        self.assertIn('val remoteJarPath = host.jarPath', manager)
        self.assertIn('val remoteLogPath = host.logPath', manager)
        # Match the actual shell regexp policy: neither the other product nor Clone is a match.
        target = 'kiyori-shower-com.kiyori'
        pattern = '^' + target.replace('.', '[.]') + '( |$)'
        self.assertIsNotNone(re.search(pattern, target))
        for sibling in (target + '.flutter', target + '.android', target + '.clone',
                        'kiyori-shower-comXkiyori', 'sh -c pkill ' + target):
            self.assertIsNone(re.search(pattern, sibling))
        for script in ('run_shower_server.bat', 'kill_shower_server.bat'):
            source = (ROOT / 'tools/shower' / script).read_text(encoding='utf-8')
            patterns = re.findall(r"pkill -f '([^']+)'", source)
            self.assertTrue(patterns, script)
            for command_pattern in patterns:
                self.assertIsNotNone(re.search(command_pattern, target), script)
                for sibling in (target + '.flutter', target + '.android', target + '.clone'):
                    self.assertIsNone(re.search(command_pattern, sibling), script)

    def test_default_public_root_is_not_shared(self):
        text = (ROOT / 'apps/android/src/main/java/com/kiyori/platform/storage/KiyoriPaths.kt').read_text(encoding='utf-8')
        self.assertIn('KIYORI_DIR_NAME = "Kiyori"', text)
        self.assertNotIn('KIYORI_DIR_NAME = "Kiyori-flutter"', text)
        terminal = ET.parse(ROOT / 'libraries/terminal/src/main/AndroidManifest.xml')
        service = terminal.find('.//service')
        self.assertEqual('false', service.get(ANDROID + 'exported'))

    def test_rebuilt_shell_runtime_and_bridge_match_sources(self):
        with zipfile.ZipFile(ROOT / 'libraries/shower/src/main/assets/shower-server.jar') as jar:
            dex = b''.join(jar.read(name) for name in jar.namelist() if name.endswith('.dex'))
        self.assertIn(b'kiyori.shower.log', dex)
        for path in ('tools/mcp_bridge/index.ts', 'apps/android/src/main/assets/bridge/index.js'):
            source = (ROOT / path).read_text(encoding='utf-8')
            self.assertRegex(source, r'\b18752\b')
            self.assertNotRegex(source, r'\b8752\b')

    def test_public_path_changes_preserve_private_backup_layout(self):
        text = (ROOT / 'apps/android/src/main/java/com/kiyori/platform/storage/KiyoriPaths.kt').read_text(encoding='utf-8')
        self.assertIn('PRIVATE_DIR_NAME = "Kiyori"', text)
        for owner in ('filesDir', 'cacheDir', 'noBackupFilesDir'):
            self.assertNotIn(f'context.{owner}, KIYORI_DIR_NAME', text)
        for source in (ROOT / 'apps/android/src/main/java').rglob('*.kt'):
            self.assertNotRegex(source.read_text(encoding='utf-8'), r'"(?:Download/|Pictures/)?Kiyori-Android/(?:browser/downloads|workspace|exports)', str(source))

    def test_private_backup_import_does_not_accept_flutter_snapshots(self):
        source = (ROOT / 'apps/android/src/compatibility/java/com/ai/assistance/operit/data/backup/RawSnapshotBackupManager.kt').read_text(encoding='utf-8')
        contract = source.split('internal fun isSupportedSnapshotPackageName', 1)[1].split('object RawSnapshotBackupManager', 1)[0]
        self.assertIn('packageName == "com.kiyori.android"', contract)
        self.assertIn('packageName == "com.kiyori.android.clone"', contract)
        self.assertNotIn('startsWith("com.kiyori', contract)
        self.assertNotIn('com.kiyori.flutter', contract)


if __name__ == '__main__':
    unittest.main()
