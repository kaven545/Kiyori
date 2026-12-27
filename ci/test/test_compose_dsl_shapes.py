"""Round shape props must survive generated TypeScript and native renderers."""
import importlib.util
from pathlib import Path
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("compose_generator", ROOT / "tools/compose_dsl/generate_compose_dsl_artifacts.py")
generator = importlib.util.module_from_spec(spec)
sys.modules[spec.name] = generator
spec.loader.exec_module(generator)


class ComposeDslShapesTest(unittest.TestCase):
    def test_group_cards_share_the_product_shape_without_overriding_explicit_props(self):
        for name in ("ElevatedCard", "OutlinedCard"):
            component = generator.ComponentSpec(name, "material3", "androidx.compose.material3", name, ())
            renderer = generator.build_generic_renderer_function(component, [generator.Param("shape", "Shape", True)])
            self.assertIn("props.shapeOrNull() ?: com.kiyori.design.theme.KiyoriUiShapes.groupCard", renderer)


    def test_box_with_constraints_preserves_box_parent_data_for_children(self):
        component = generator.ComponentSpec("BoxWithConstraints", "foundation-layout", "androidx.compose.foundation.layout", "BoxWithConstraints", ())
        renderer = generator.build_generic_renderer_function(component, [
            generator.Param("content", "@Composable BoxWithConstraintsScope.() -> Unit", False),
        ])
        self.assertIn("boxComposeDslModifierResolver(base, slotProps)", renderer)
        self.assertNotIn("defaultComposeDslModifierResolver(base, slotProps)", renderer)
        generated = (ROOT / "apps/android/src/main/java/com/kiyori/ui/common/composedsl/ToolPkgComposeDslGeneratedRenderers.kt").read_text(encoding="utf-8")
        box_renderer = generated.split("internal fun renderBoxWithConstraintsNode(", 1)[1].split("\n@Composable", 1)[0]
        self.assertIn("boxComposeDslModifierResolver(base, slotProps)", box_renderer)

    def test_generated_chip_exposes_shape_and_uses_material_default(self):
        component = generator.ComponentSpec("FilterChip", "material3", "androidx.compose.material3", "FilterChip", ())
        params = [generator.Param("shape", "Shape", True)]
        with tempfile.TemporaryDirectory() as directory:
            output = Path(directory) / "bindings.d.ts"
            generator.build_ts_generated_file({"FilterChip": params}, [component], output)
            self.assertIn("shape?: ComposeShape", output.read_text(encoding="utf-8"))
        renderer = generator.build_generic_renderer_function(component, params)
        self.assertIn("shape = props.shapeOrNull() ?: MaterialTheme.shapes.small", renderer)
        self.assertNotIn("RoundedCornerShape(0.dp)", renderer)

    def test_text_field_passes_shape_through_the_actual_input_wrapper(self):
        component = next(value for value in generator.COMPONENTS if value.dsl_name == "TextField")
        params = [generator.Param("value", "String", False), generator.Param("onValueChange", "(String) -> Unit", False),
                  generator.Param("modifier", "Modifier", True)]
        # Core renderer contracts require real argument names, independent of the source-cache version.
        for name in component.preferred_params:
            if name not in {value.name for value in params}:
                params.append(generator.Param(name, "String", True))
        renderer = generator.build_component_renderer_function(component, params)
        self.assertIn("shape = props.shapeOrNull() ?: com.kiyori.design.theme.KiyoriUiShapes.field", renderer)
        self.assertIn("ComposeDslTextFieldEchoGuard", renderer)


if __name__ == "__main__":
    unittest.main()
