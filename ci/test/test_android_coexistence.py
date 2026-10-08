"""Cross-package installation and routing regressions for the Android comparison app."""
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
        self.assertIn('applicationId = "com.kiyori.android"', build)
        for manifest in ('apps/android/src/main/AndroidManifest.xml', 'libraries/terminal/src/main/AndroidManifest.xml'):
            tree = ET.parse(ROOT / manifest)
            for provider in tree.findall('.//provider'):
                authority = provider.get(ANDROID + 'authorities')
                self.assertTrue(authority.startswith('${applicationId}.'), authority)
        shortcuts = ET.parse(ROOT / 'apps/android/src/main/res/xml/shortcuts.xml')
        for intent in shortcuts.findall('.//intent'):
            self.assertEqual('@string/host_application_id', intent.get(ANDROID + 'targetPackage'))
        self.assertIn('resValue("string", "host_application_id", "com.kiyori.android.clone")', build)

    def test_external_routes_do_not_claim_old_application_callbacks(self):
        tree = ET.parse(ROOT / 'apps/android/src/main/AndroidManifest.xml')
        schemes = {node.get(ANDROID + 'scheme') for node in tree.findall('.//data')}
        self.assertIn('kiyori-android', schemes)
        self.assertNotIn('operit', schemes)
        actions = {node.get(ANDROID + 'name') for node in tree.findall('.//action')}
        self.assertIn('com.kiyori.android.EXTERNAL_CHAT', actions)
        self.assertIn('com.kiyori.android.TRIGGER_WORKFLOW', actions)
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
        target = 'kiyori-shower-com.kiyori.android'
        pattern = '^' + target.replace('.', '[.]') + '( |$)'
        self.assertIsNotNone(re.search(pattern, target))
        for sibling in ('kiyori-shower-com.kiyori', target + '.clone', 'sh -c pkill ' + target):
            self.assertIsNone(re.search(pattern, sibling))

    def test_default_public_root_is_not_shared(self):
        text = (ROOT / 'apps/android/src/main/java/com/kiyori/platform/storage/KiyoriPaths.kt').read_text(encoding='utf-8')
        self.assertIn('KIYORI_DIR_NAME = "Kiyori-Android"', text)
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
            self.assertNotRegex(source.read_text(encoding='utf-8'), r'"Kiyori/(?:browser/downloads|workspace|exports)', str(source))


if __name__ == '__main__':
    unittest.main()
