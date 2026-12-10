/* METADATA
{
  "name": "browser_surface_capture_probe",
  "display_name": { "zh": "浏览器像素回归", "en": "Browser Pixel Regression" },
  "description": { "zh": "在新建测试标签验证 Canvas、DOM、合成层、裁剪和整页截图像素，保存 PNG 和报告供人工看图。", "en": "Validate Canvas, DOM, composited layers, cropping and full-page screenshot pixels in a new test tab; save PNGs and a report for visual inspection." },
  "enabledByDefault": false,
  "category": "Development",
  "tools": [{ "name": "run", "description": { "zh": "新建专用测试标签与产物目录，执行真实像素断言；保留测试标签、PNG 和报告，结束后手动关闭测试标签。", "en": "Create a dedicated test tab and artifact directory, run real pixel assertions and retain PNGs/report; close the test tab manually after review." }, "parameters": [] }]
}
*/
async function main() {
    const BitmapFactory = Java.type('android.graphics.BitmapFactory');
    const root = getArtifactPath('android') + '/browser/pixel-regression-' + Date.now();
    await Tools.Files.mkdir(root, true);
    const path = root + '/fixture.html';
    const html = `<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Kiyori Pixel Regression</title><style>
html,body{margin:0;width:100%;height:100%;overflow:hidden;background:#fff}
canvas{position:absolute;inset:0;width:100%;height:100%}
#left,#right{display:none;position:absolute;top:0;bottom:0;width:50%}
#left{left:0;background:#f00}#right{right:0;background:#00f;transform:translateZ(0);will-change:transform}
</style><canvas id="c"></canvas><div id="left"></div><div id="right"></div><script>
const c=document.getElementById('c');c.width=Math.ceil(innerWidth*devicePixelRatio);c.height=Math.ceil(innerHeight*devicePixelRatio);
const ctx=c.getContext('2d');window.paint=color=>{ctx.fillStyle=color;ctx.fillRect(0,0,c.width,c.height)};
window.mode=name=>{c.style.display=name==='canvas'?'block':'none';
document.getElementById('left').style.width=name==='redDom'?'100%':'50%';
document.getElementById('left').style.display=name==='layers'||name==='redDom'?'block':'none';
document.getElementById('right').style.display=name==='layers'?'block':'none';
document.body.style.background=name==='green'?'#0f0':'#fff'};
paint('#f00');mode('canvas');
</script>`;
    await Tools.Files.write(path, html, false);
    await Tools.Net.browserTabs({ action: 'create' });
    await Tools.Net.browserNavigate({ url: encodeURI('file://' + path) });
    const results = [];
    async function evaluate(code) {
        return Tools.Net.browserEvaluate({ function: '() => {' + code + '; return "updated";}' });
    }
    async function screenshot(label, checks, extra) {
        try {
            const result = JSON.parse(await Tools.Net.browserTakeScreenshot({
                filename: root + '/' + label + '.png', structured: true, type: 'png', ...(extra || {}),
            }));
            const bitmap = BitmapFactory.decodeFile(result.path);
            if (!bitmap) throw new Error('PNG decode failed: ' + label);
            const samples = [];
            let ok = true;
            try {
                for (const check of checks) {
                    const x = Math.min(bitmap.getWidth() - 1, Math.floor(bitmap.getWidth() * check.x));
                    const y = Math.min(bitmap.getHeight() - 1, Math.floor(bitmap.getHeight() * check.y));
                    const pixel = bitmap.getPixel(x, y);
                    const actual = [(pixel >>> 16) & 255, (pixel >>> 8) & 255, pixel & 255];
                    const passed = actual.every((value, i) => Math.abs(value - check.rgb[i]) <= 12);
                    ok = ok && passed;
                    samples.push({ x, y, actual, expected: check.rgb, passed });
                }
            } finally { bitmap.recycle(); }
            results.push({ label, ok, result, samples });
        } catch (error) {
            results.push({ label, ok: false, error: error && error.message ? error.message : '' + error });
        }
        // 即使后续步骤失败，也保留已执行探测的证据，不丢掉第一处原生截图错误。
        await Tools.Files.write(root + '/report.json', JSON.stringify({ ok: false, running: true, root, results }, null, 2), false);
    }
    const red = [{ x: .5, y: .5, rgb: [255, 0, 0] }];
    const blue = [{ x: .5, y: .5, rgb: [0, 0, 255] }];
    await screenshot('A-canvas-red', red);
    await evaluate("paint('#00f')");
    await screenshot('A-canvas-blue-new-frame', blue);
    await screenshot('A-selector-canvas', blue, { selector: '#c' });
    await evaluate("mode('redDom')");
    await screenshot('B-red-dom', red);
    await evaluate("mode('layers')");
    await screenshot('C-dom-and-transform', [{ x: .25, y: .5, rgb: [255, 0, 0] }, { x: .75, y: .5, rgb: [0, 0, 255] }]);
    await evaluate("mode('green')");
    await screenshot('D-hidden-canvas-green-dom', [{ x: .5, y: .5, rgb: [0, 255, 0] }]);
    // 不改 canvas 缓冲，只创建三屏高的确定性 DOM，验证拼接尾部和滚动恢复。
    await evaluate(`document.documentElement.style.overflow='auto';document.body.style.overflow='visible';
document.body.style.height='300vh';document.body.style.background='linear-gradient(to bottom,#f00 0%,#f00 33.333%,#0f0 33.333%,#0f0 66.666%,#00f 66.666%,#00f 100%)';window.scrollTo(0,0)`);
    await screenshot('full-page-three-bands', [{ x: .5, y: .15, rgb: [255, 0, 0] }, { x: .5, y: .5, rgb: [0, 255, 0] }, { x: .5, y: .85, rgb: [0, 0, 255] }], { fullPage: true });
    await Tools.Net.browserWaitFor({ time: .1 });
    const scrollAfter = await Tools.Net.browserEvaluate({ function: '() => { if(scrollX!==0||scrollY!==0)throw Error("Scroll was not restored");return {x:scrollX,y:scrollY}; }' });
    const report = { ok: results.every(value => value.ok), root, results, scrollAfter,
        next: 'Open every PNG with read_file(direct_image=true). Confirm scrollAfter x/y=0. Close the dedicated Kiyori Pixel Regression tab after review.' };
    await Tools.Files.write(root + '/report.json', JSON.stringify(report, null, 2), false);
    return report;
}

exports.run = main;
