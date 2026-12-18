import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";
import vm from "node:vm";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "../..");
const distPath = path.join(root, "extensions/bilibili_toolkit/dist/packages/bilibili.js");

function createBilibiliHarness(resolveMap) {
  const completions = [];
  const resolveRequests = [];
  return readFile(distPath, "utf8").then((source) => {
    const mod = { exports: {} };
    const context = vm.createContext({
      exports: mod.exports,
      module: mod,
      console: { log() {}, warn() {}, error() {} },
      complete: (value) => completions.push(JSON.parse(JSON.stringify(value))),
      ToolPkg: {
        services: {
          bilibili: {
            async get(req) {
              if (req.mode === "resolve") {
                resolveRequests.push(req.url);
                const final_url = resolveMap[req.url];
                if (!final_url) throw new Error(`Unexpected resolve URL: ${req.url}`);
                return { success: true, http_status: 302, final_url, body: "", cookie_configured: false };
              }
              throw new Error(`Unexpected mode: ${req.mode}`);
            },
          },
        },
      },
    });
    new vm.Script(source, { filename: "bilibili.js" }).runInContext(context);
    return {
      source,
      resolveRequests,
      async invoke(name, params) {
        const before = completions.length;
        const direct = await mod.exports[name](params);
        if (completions.length > before) {
          return completions.at(-1);
        }
        return direct;
      },
    };
  });
}

test("bilibili dist bundle banner contains version 1.0.0 and api_version 1.0.0", async () => {
  const source = await readFile(distPath, "utf8");
  const bannerMatch = source.match(/\/\*\s*METADATA([\s\S]*?)\*\//);
  assert.ok(bannerMatch, "dist/packages/bilibili.js must contain METADATA banner");
  const meta = JSON.parse(bannerMatch[1]);
  assert.equal(meta.name, "bilibili");
  assert.equal(meta.version, "1.0.0");
  assert.equal(meta.api_version, "1.0.0");
  assert.equal(meta.category, "Media");
});

test("bilibili_resolve handles new Bilibili mobile share texts, trailing punctuation, and short-link hosts", async () => {
  const resolveMap = {
    "https://b23.tv/9XOKw92":
      "https://www.bilibili.com/video/BV19iC2zjEKZ?buvid=TEST&from_spmid=creation.hot-tab.0.0&is_story_h5=false&mid=vFCSnmnTq1d%2BT3amXAJ3Ig%3D%3D&p=1&plat_id=114&share_from=ugc&share_medium=android&share_plat=android&share_source=COPY&share_tag=s_i&spmid=united.player-video-detail.0.0&timestamp=1797608461&unique_k=9XOKw92&up_id=59905809",
    "https://b23.tv/vVq4n5o":
      "https://www.bilibili.com/video/BV1qwmmzPEUr?buvid=TEST&is_story_h5=false&p=1&plat_id=114&share_source=COPY&unique_k=vVq4n5o&up_id=1699496602",
    "https://b23.tv/e9ro4AP":
      "https://www.bilibili.com/video/BV1TUUezEE2P?buvid=TEST&is_story_h5=false&p=1&plat_id=114&share_source=COPY&unique_k=e9ro4AP&up_id=1987439458",
    "https://bili2233.cn/9XOKw92":
      "https://www.bilibili.com/festival/2026ai?bvid=BV19iC2zjEKZ&p=2&share_source=copy",
  };
  const harness = await createBilibiliHarness(resolveMap);

  const r1 = await harness.invoke("bilibili_resolve", {
    target: "【胡桃单曲《嗷》最终版【原神旅途正长 × bilibilionly】-哔哩哔哩】 https://b23.tv/9XOKw92",
  });
  assert.equal(r1.success, true, r1.message);
  assert.equal(r1.target.kind, "video");
  assert.equal(r1.target.identifier, "BV19iC2zjEKZ");
  assert.equal(r1.target.url, "https://www.bilibili.com/video/BV19iC2zjEKZ?p=1");
  assert.equal(r1.target.short_link_resolved, true);

  const r2 = await harness.invoke("bilibili_resolve", {
    target: "【《关于AI普及工作这件事》-哔哩哔哩】 https://b23.tv/vVq4n5o",
  });
  assert.equal(r2.success, true);
  assert.equal(r2.target.identifier, "BV1qwmmzPEUr");

  // Trailing Chinese period '。' and nested brackets
  const r3 = await harness.invoke("bilibili_resolve", {
    target: "【在B站就能玩到的搜打撤，点击即玩！【B站AI创造公开赛】-哔哩哔哩】 https://b23.tv/e9ro4AP。",
  });
  assert.equal(r3.success, true);
  assert.equal(r3.target.identifier, "BV1TUUezEE2P");

  // Scheme-less / HTTP short link and festival ?bvid= redirect
  const r4 = await harness.invoke("bilibili_resolve", {
    target: "看这个活动视频 http://bili2233.cn/9XOKw92】",
  });
  assert.equal(r4.success, true, r4.message);
  assert.equal(r4.target.identifier, "BV19iC2zjEKZ");
  assert.equal(r4.target.part, 2);
  assert.equal(r4.target.url, "https://www.bilibili.com/video/BV19iC2zjEKZ?p=2");

  // Direct b23.tv/BV... resolves without network hop
  const r5 = await harness.invoke("bilibili_resolve", {
    target: "b23.tv/BV19iC2zjEKZ",
  });
  assert.equal(r5.success, true);
  assert.equal(r5.target.identifier, "BV19iC2zjEKZ");
});
