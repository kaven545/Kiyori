from __future__ import annotations

import sys
import re
import tempfile
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path


REPO_ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO_ROOT / "ci" / "script"))
from check_architecture_boundaries import (  # noqa: E402
    MAIN_MANIFEST_PATH,
    M05A1_BROWSER_THEME_PATH,
    M05A1_SETTINGS_THEME_PATH,
    M05A3_DESIGN_THEME_PATH,
    M05A3_FLOATING_THEME_PATH,
    M05A3_THEME_RESOURCE_PATHS,
    M05A3_UTILITY_THEME_PATH,
    check_design_theme_contracts,
)


ADAPTERS = (
    M05A1_BROWSER_THEME_PATH, M05A1_SETTINGS_THEME_PATH, M05A3_DESIGN_THEME_PATH,
    M05A3_UTILITY_THEME_PATH, M05A3_FLOATING_THEME_PATH,
)


class DesignThemeContractsTest(unittest.TestCase):
    def test_reader_view_theme_matches_the_host_compose_palette(self) -> None:
        """原生子页与 Compose 两种资源入口不能演变成两套颜色。"""
        source = (REPO_ROOT / "apps/android/src/main/java/com/kiyori/design/theme/KiyoriColorSchemes.kt").read_text(encoding="utf-8")
        host = (REPO_ROOT / "apps/android/src/main/java/com/kiyori/app/KiyoriApplication.kt").read_text(encoding="utf-8")
        reader = host.split("io.legado.app.embedded.ReaderDesign(", 1)[1].split("typography =", 1)[0]
        self.assertIn(
            "if(darkTheme)com.kiyori.design.theme.KiyoriNeutralDarkColorScheme"
            "elsecom.kiyori.design.theme.KiyoriNeutralLightColorScheme",
            re.sub(r"\s+", "", reader),
        )
        for mode, qualifier in (("Light", "values"), ("Dark", "values-night")):
            def colors(declaration: str) -> dict[str, str]:
                section = source.split(f"val {declaration} =", 1)[1].split("\nval ", 1)[0].split("\nfun ", 1)[0]
                return dict(re.findall(r"(\w+) = Color\(0x([0-9A-Fa-f]{8})\)", section))
            expected = colors(f"KiyoriBrowser{mode}ColorScheme") | colors(f"KiyoriNeutral{mode}ColorScheme")
            folder = REPO_ROOT / "apps/android/src/main/res" / qualifier
            resources = {item.attrib["name"]: item.text.lstrip("#").upper()
                         for item in ET.parse(folder / "colors.xml").getroot()}
            style = ET.parse(folder / "kiyori_reader_theme.xml").getroot().find("style")
            self.assertEqual(style.attrib["parent"], "Base.AppTheme")
            self.assertGreaterEqual(len(style), 20)
            for item in style:
                name, value = item.attrib["name"], item.text
                if name in ("android:windowLightStatusBar", "android:windowLightNavigationBar"):
                    self.assertEqual(value, "true" if mode == "Light" else "false")
                    continue
                if name in ("android:windowActivityTransitions", "android:windowContentTransitions"):
                    self.assertEqual(value, "false")
                    continue
                if name == "android:windowAnimationStyle":
                    self.assertEqual(value, "@null")
                    continue
                role = "background" if name in ("android:colorBackground", "android:windowBackground") else name.removeprefix("color")
                role = role[0].lower() + role[1:]
                actual = resources[value.removeprefix("@color/")] if value.startswith("@color/") else value.lstrip("#").upper()
                self.assertEqual(actual, expected[role], f"{qualifier}/{name}")

    def check(self, changes: dict[str, str] | None = None) -> list[str]:
        paths = (*ADAPTERS, *M05A3_THEME_RESOURCE_PATHS, MAIN_MANIFEST_PATH)
        sources = {path: (REPO_ROOT / path).read_text(encoding="utf-8") for path in paths}
        sources.update(changes or {})
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for relative, text in sources.items():
                path = root / relative
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(text, encoding="utf-8")
            errors: list[str] = []
            check_design_theme_contracts(root, errors)
            return errors

    def mutated(self, path: str, before: str, after: str) -> list[str]:
        source = (REPO_ROOT / path).read_text(encoding="utf-8")
        self.assertIn(before, source)
        return self.check({path: source.replace(before, after)})

    def test_actual_theme_contracts_pass(self) -> None:
        self.assertEqual(self.check(), [])

    def test_settings_cannot_reintroduce_a_local_typography_or_material_theme(self) -> None:
        for injection in ("val typography = KiyoriTypography", "MaterialTheme(typography = KiyoriTypography) {}"):
            source = (REPO_ROOT / M05A1_SETTINGS_THEME_PATH).read_text(encoding="utf-8")
            changed = source.replace("    val colors =", injection + "\n    val colors =", 1)
            errors = self.check({M05A1_SETTINGS_THEME_PATH: changed})
            self.assertTrue(any("inherit typography" in error for error in errors))

    def test_source_comments_spacing_and_xml_order_are_not_frozen(self) -> None:
        changes = {}
        for path in ADAPTERS:
            source = (REPO_ROOT / path).read_text(encoding="utf-8")
            changes[path] = "// Theme documentation\n" + source.replace("    ", "  ")
        for path in M05A3_THEME_RESOURCE_PATHS:
            root = ET.parse(REPO_ROOT / path).getroot()
            for node in root.iter():
                node.attrib = dict(reversed(list(node.attrib.items())))
                node[:] = reversed(node[:])
            changes[path] = ET.tostring(root, encoding="unicode")
        self.assertEqual(self.check(changes), [])

    def test_every_adapter_must_use_shared_shapes(self) -> None:
        for path in ADAPTERS:
            if path == M05A1_SETTINGS_THEME_PATH:
                continue  # Settings inherits shapes without another MaterialTheme.
            with self.subTest(path=path):
                errors = self.mutated(path, "shapes = KiyoriMaterialShapes,", "")
                self.assertTrue(any("shared shapes" in error for error in errors))

    def test_comments_cannot_supply_a_missing_shape_binding(self) -> None:
        errors = self.mutated(M05A1_BROWSER_THEME_PATH, "shapes = KiyoriMaterialShapes,", "// shapes = KiyoriMaterialShapes,")
        self.assertTrue(any("shared shapes" in error for error in errors))

    def test_browser_must_inherit_parent_typography(self) -> None:
        for path in (M05A1_BROWSER_THEME_PATH,):
            with self.subTest(path=path):
                errors = self.mutated(path, "val parentTypography = MaterialTheme.typography", "val parentTypography = KiyoriTypography")
                self.assertTrue(any("inherit typography" in error for error in errors))

    def test_child_theme_must_use_shared_parent_surface_polarity(self) -> None:
        for path in (M05A1_BROWSER_THEME_PATH,):
            with self.subTest(path=path):
                errors = self.mutated(path, "resolveKiyoriIsDarkSurface(parentColorScheme)", "parentColorScheme.background.luminance() < 0.5f")
                self.assertTrue(any("parent surface polarity" in error for error in errors))

    def test_browser_dark_palette_cannot_be_replaced_with_light(self) -> None:
        errors = self.mutated(M05A1_BROWSER_THEME_PATH, "KiyoriBrowserDarkColorScheme", "KiyoriBrowserLightColorScheme")
        self.assertTrue(any("neutral dark and light" in error for error in errors))

    def test_settings_palette_and_provider_must_feed_the_content(self) -> None:
        for before, after in (
            ("resolveKiyoriSettingsColors(MaterialTheme.colorScheme)", "resolveKiyoriSettingsColors(false)"),
            ("LocalKiyoriSettingsColors provides colors", "LocalKiyoriSettingsColors provides otherColors"),
            ("content = content,", "content = {},"),
        ):
            with self.subTest(change=before):
                errors = self.mutated(M05A1_SETTINGS_THEME_PATH, before, after)
                self.assertTrue(any("provide colors to content" in error for error in errors))

    def test_settings_semantic_roles_cannot_drift(self) -> None:
        errors = self.mutated(M05A1_SETTINGS_THEME_PATH,
                              "pageBackground = resolveKiyoriSurfaceColors(scheme).groupedPage",
                              "pageBackground = scheme.background")
        self.assertTrue(any("semantic projection" in error for error in errors))
        for field, role in (("cardBackground", "surfaceContainerLow"),
                            ("primaryText", "onSurface"), ("accentContent", "onPrimary")):
            errors = self.mutated(M05A1_SETTINGS_THEME_PATH, f"{field} = scheme.{role}", f"{field} = scheme.primary")
            self.assertTrue(any("semantic projection" in error for error in errors))

    def test_root_theme_requires_expressive_motion(self) -> None:
        errors = self.mutated(M05A3_DESIGN_THEME_PATH, "MotionScheme.expressive()", "MotionScheme.standard()")
        self.assertTrue(any("shared shapes" in error for error in errors))

    def test_root_theme_cannot_drop_the_content(self) -> None:
        errors = self.mutated(M05A3_DESIGN_THEME_PATH, "content()", "Unit")
        self.assertTrue(any("render content inside" in error for error in errors))

    def test_root_theme_must_supply_accessible_default_content_color(self) -> None:
        errors = self.mutated(M05A3_DESIGN_THEME_PATH, "LocalContentColor provides colorScheme.onBackground",
                              "LocalContentColor provides colorScheme.background")
        self.assertTrue(any("render content inside" in error for error in errors))

    def test_settings_colors_must_require_provider_and_match_dark_mode(self) -> None:
        for before, after in (
            ('error("KiyoriSettingsTheme is not available")', "KiyoriSettingsColors()"),
            ("resolveKiyoriSettingsColors(resolveKiyoriColorScheme(isDark))", "resolveKiyoriSettingsColors(resolveKiyoriColorScheme(false))"),
        ):
            with self.subTest(change=before):
                errors = self.mutated(M05A1_SETTINGS_THEME_PATH, before, after)
                self.assertTrue(any("require a provider" in error for error in errors))

    def test_utility_theme_must_use_shared_preferences_and_honor_system_mode(self) -> None:
        for before, after in (
            ("UserPreferencesManager.getInstance(context)", "UserPreferencesManager(context)"),
            ("if (useSystemTheme)", "if (true)"),
            ("themeMode == UserPreferencesManager.THEME_MODE_DARK", "false"),
        ):
            with self.subTest(change=before):
                errors = self.mutated(M05A3_UTILITY_THEME_PATH, before, after)
                self.assertTrue(any("existing user and system preferences" in error for error in errors))

    def test_floating_theme_must_remain_independent_of_activity(self) -> None:
        source = (REPO_ROOT / M05A3_FLOATING_THEME_PATH).read_text(encoding="utf-8")
        errors = self.check({M05A3_FLOATING_THEME_PATH: source + "\nval context = LocalContext.current\n"})
        self.assertTrue(any("independent of Activity" in error for error in errors))

    def test_floating_theme_keeps_supplied_values_and_root_typography(self) -> None:
        for before, after in (
            ("colorScheme ?: KiyoriLightColorScheme", "KiyoriLightColorScheme"),
            ("typography ?: KiyoriTypography", "KiyoriTypography"),
        ):
            with self.subTest(change=before):
                self.assertTrue(any("static defaults" in error for error in self.mutated(M05A3_FLOATING_THEME_PATH, before, after)))
        errors = self.mutated(M05A3_FLOATING_THEME_PATH, "val finalTypography = typography ?: KiyoriTypography",
                              "val finalTypography = typography ?: KiyoriTypography.copy(bodyMedium = KiyoriTypography.bodyMedium.copy(fontSize = 9.sp))")
        self.assertTrue(any("floating typography" in error for error in errors))

    def test_every_android_qualifier_preserves_parent_and_bar_contract(self) -> None:
        for path in M05A3_THEME_RESOURCE_PATHS:
            with self.subTest(path=path):
                errors = self.mutated(path, 'parent="@style/KiyoriThemeBase"', 'parent="Theme.MaterialComponents.DayNight.NoActionBar"')
                self.assertTrue(any("style contract differs" in error for error in errors))

    def test_night_status_bar_and_splash_contract_cannot_drift(self) -> None:
        path = 'apps/android/src/main/res/values-night/themes.xml'
        for before, after in (
            ('name="android:windowLightStatusBar">false', 'name="android:windowLightStatusBar">true'),
            ("@drawable/ic_kiyori_splash_transparent", "@drawable/other"),
            ('tools:targetApi="s"', 'tools:targetApi="q"'),
        ):
            with self.subTest(change=before):
                self.assertTrue(any("style contract differs" in error for error in self.mutated(path, before, after)))

    def test_cropper_cancel_and_confirm_require_action_bar_in_both_themes(self) -> None:
        for path in M05A3_THEME_RESOURCE_PATHS[:2]:
            with self.subTest(path=path):
                errors = self.mutated(path, "Theme.MaterialComponents.DayNight.DarkActionBar", "Theme.MaterialComponents.DayNight.NoActionBar")
                self.assertTrue(any("style contract differs" in error for error in errors))

    def test_cropper_manifest_cannot_lose_override_or_gain_exposure(self) -> None:
        for before, after in (
            ('android:theme="@style/Theme.Kiyori.Cropper"', 'android:theme="@style/Theme.Kiyori"'),
            ('tools:replace="android:theme" />', 'tools:replace="android:theme" android:exported="true" />'),
            ('tools:replace="android:theme" />', '/>'),
        ):
            with self.subTest(change=before):
                errors = self.mutated(MAIN_MANIFEST_PATH, before, after)
                self.assertTrue(any("one explicit ActionBar" in error for error in errors))

    def test_missing_theme_owner_is_rejected(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            errors: list[str] = []
            check_design_theme_contracts(Path(directory), errors)
            self.assertEqual(errors, ["ARCH050 theme contract owners are missing"])


if __name__ == "__main__":
    unittest.main()
