const { copyFileSync } = require('node:fs');
const { resolve } = require('node:path');

const assets = resolve(__dirname, '../../apps/android/src/main/assets/bridge');
const bundles = [
    ['bundle/index.js', 'index.js'],
    ['bundle-helper/index.js', 'spawn-helper.js'],
    ['bundle-helper/spawn-helper.LICENSE.txt', 'spawn-helper.LICENSE.txt'],
];

for (const [source, destination] of bundles) {
    copyFileSync(resolve(__dirname, source), resolve(assets, destination));
}
