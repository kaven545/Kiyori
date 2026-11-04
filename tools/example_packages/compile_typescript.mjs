import { execFileSync } from 'node:child_process';
import { mkdtempSync, readFileSync, realpathSync, rmSync } from 'node:fs';
import { createRequire } from 'node:module';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const require = createRequire(import.meta.url);
const compiler = path.join(path.dirname(require.resolve('typescript/package.json')), 'bin', 'tsc');
const compiled = new Map();

/** 使用与分发构建相同的稳定 CLI；TypeScript 7 已不再导出旧 transpileModule API。 */
export function compileExample(sourceUrl) {
    const source = fileURLToPath(sourceUrl);
    if (compiled.has(source)) return compiled.get(source);
    const parent = realpathSync(tmpdir());
    const temporary = mkdtempSync(path.join(parent, 'kiyori-example-compile-'));
    try {
        // 与原 transpileModule 一样只做夹具转译；完整类型检查由正式 tsc 工程检查执行。
        execFileSync(process.execPath, [compiler, '--ignoreConfig', '--target', 'ES2020', '--module', 'Node16',
            '--moduleResolution', 'Node16', '--skipLibCheck', '--noCheck',
            '--outDir', temporary, source], { windowsHide: true, stdio: 'pipe' });
        const result = readFileSync(path.join(temporary, path.basename(source, '.ts') + '.js'), 'utf8');
        compiled.set(source, result);
        return result;
    } finally {
        if (path.dirname(realpathSync(temporary)) !== parent || !path.basename(temporary).startsWith('kiyori-example-compile-')) {
            throw new Error('Unexpected compiler temporary directory');
        }
        rmSync(temporary, { recursive: true });
    }
}
