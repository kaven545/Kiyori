from pathlib import Path
import json
import shutil
import subprocess
import unittest


class BrowserPageDiagnosticsTest(unittest.TestCase):
    def test_real_script_collects_errors_without_changing_page_event_behavior(self) -> None:
        node = shutil.which("node")
        if node is None:
            self.skipTest("Node.js is required for the browser diagnostic script contract")
        source = (Path(__file__).resolve().parents[2] / "apps/android/src/main/java/com/kiyori/runtime/browser/browser/BrowserPageDiagnosticSupport.kt").read_text(encoding="utf-8")
        script = source.split('String = """', 1)[1].split('""".trimIndent()', 1)[0]
        harness = r'''
const assert = require('node:assert/strict');
const vm = require('node:vm');
const records = [];
const handlers = {};
const window = {KiyoriPageDiagnosticBridge: {report: p => records.push(JSON.parse(p))},
  addEventListener: (name, fn) => handlers[name] = fn};
window.top = window;
const context = vm.createContext({window, location: {href: 'https://example.test/#/login'}, Error});
const script = __DIAGNOSTIC_SOURCE__;
vm.runInContext(script, context);
const firstHandler = handlers.error;
vm.runInContext(script, context);
assert.equal(handlers.error, firstHandler);
const error = new Error('ChunkLoadError');
error.stack = 'ChunkLoadError\n' + 'frame\n'.repeat(500) + 'STACK_END';
handlers.error({target: window, error, filename: 'https://cdn.test/chunk.js', lineno: 6, colno: 10,
  preventDefault: () => {throw Error('must not consume page event');}});
assert.equal(records[0].message, error.stack);
assert.equal(records[0].details.columnNumber, '10');
handlers.error({target: {src: 'https://cdn.test/missing.js', tagName: 'SCRIPT'}});
assert.equal(records[1].event, 'JS_RESOURCE_ERROR');
handlers.unhandledrejection({reason: error});
assert.equal(records[2].message, error.stack);
handlers.unhandledrejection({reason: {get password() {throw Error('must not read private object');}}});
assert.equal(records[3].message, '[non-Error rejection object]');
handlers.securitypolicyviolation({blockedURI: 'https://cdn.test/frame', effectiveDirective: 'frame-src'});
assert.equal(records[4].details.directive, 'frame-src');
assert.equal(records.every(r => r.frameUrl === 'https://example.test/#/login'), true);
window.KiyoriPageDiagnosticBridge.report = () => {throw Error('bridge unavailable');};
assert.doesNotThrow(() => handlers.unhandledrejection({reason: 'failure'}));
console.log('page diagnostic contract: PASS (8 assertions groups)');
'''.replace("__DIAGNOSTIC_SOURCE__", json.dumps(script))
        result = subprocess.run([node, "-e", harness], capture_output=True, text=True, timeout=20)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
