import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const root = new URL('../../', import.meta.url);
const directory = 'apps/android/src/main/java/com/kiyori/runtime/tools/javascript/';

// Read shipped Kotlin JS bodies so tests exercise the Android loader, not Node's require.
export function kotlinScript(file, name) {
  const source = readFileSync(new URL(file, root), 'utf8');
  const start = source.indexOf(`fun ${name}(`);
  assert.notEqual(start, -1, name);
  const opening = source.indexOf('"""', start);
  const closing = source.indexOf('"""', opening + 3);
  assert.ok(opening > start && closing > opening, name);
  return source.slice(opening + 3, closing);
}

export function executionHost(modules = {}, globals = {}) {
  const completions = new Map(), reads = [], logs = [], intermediate = [];
  let sequence = 0;
  const context = vm.createContext({ ...globals });
  context.NativeInterface = {
    readToolPkgTextResource(packageName, path) { reads.push({ packageName, path }); return modules[path] ?? null; },
    setCallResult(id, result) { completions.get(id)({ success: true, result: JSON.parse(result) }); },
    setCallError(id, result) { completions.get(id)({ success: false, result: JSON.parse(result) }); },
    logInfoForCall(_id, message) { logs.push(message); },
    logWarnForCall(_id, message) { logs.push(message); },
    logErrorForCall(_id, message) { logs.push(message); },
    getEnvForCall() { return ''; },
    sendCallIntermediateResult(_id, value) { intermediate.push(JSON.parse(value)); },
  };
  const run = (source, filename) => vm.runInContext(source, context, { filename, timeout: 2000 });
  for (const name of ['buildRuntimeExposeScript', 'buildRuntimeCallRegistryScript', 'buildRuntimeErrorScript']) {
    run(kotlinScript(directory + 'JsInitRuntimeScriptBuilder.kt', name), name + '.js');
  }
  const prelude = kotlinScript(directory + 'JsExecutionScriptBuilder.kt', 'buildExecutionPreludeSource');
  run(kotlinScript(directory + 'JsExecutionScriptBuilder.kt', 'buildExecutionRuntimeBridgeScript')
    .replaceAll('$TOOLPKG_EXECUTION_ENTRY_FUNCTION', '__operitExecuteScriptFunction')
    .replace('$preludeSource', JSON.stringify(prelude)), 'quickjs/init/execution-runtime.js');
  run(kotlinScript(directory + 'JsComposeDslBridge.kt', 'buildComposeDslContextBridgeDefinition'), 'compose-context.js');
  return {
    context, reads, logs, intermediate,
    execute(source, name = 'run', parameters = {}, path = 'dist/main.js') {
      const id = `fixture-${++sequence}`;
      return new Promise(resolve => {
        completions.set(id, resolve);
        context.__operitExecuteScriptFunction(id, {
          __operit_ui_package_name: 'fixture', __operit_script_screen: path,
          __operit_package_lang: 'zh', ...parameters,
        }, source, name, null, null);
      });
    },
    render(source, path, options = {}) {
      const wrapped = kotlinScript(directory + 'JsComposeDslRuntimeScript.kt', 'buildComposeDslRuntimeWrappedScript')
        .replace('$script', () => source);
      return this.execute(wrapped, '__operit_render_compose_dsl', options, path);
    },
    action(action, payload = null) {
      assert.equal(typeof action?.__actionId, 'string', 'serialized action');
      return this.execute('', '__operit_dispatch_compose_dsl_action', { __action_id: action.__actionId, __action_payload: payload });
    },
  };
}

export function nodes(root) {
  if (!root || typeof root !== 'object') return [];
  return [root, ...[...(root.children ?? []), ...Object.values(root.props ?? {}), ...Object.values(root.slots ?? {})]
    .flatMap(value => Array.isArray(value) ? value.flatMap(nodes) : nodes(value))];
}

export function packageModules(packageName) {
  return path => readFileSync(new URL(`extensions/${packageName}/${path}`, root), 'utf8');
}
