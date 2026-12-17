# 2026-12-17 音乐模块重构：LX 2.0 ABI、网易云 EAPI/WEAPI 与 AI 工具升级

## 核心发现与根因

1. **LX 音源脚本兼容性根因**：
   - 旧版 `assets/music/lx_bridge.js` 缺少 `lx.utils`（`crypto.md5/aesEncrypt/rsaEncrypt/randomBytes`、`buffer.from/bufToString`、`zlib.inflate/deflate`）和 `lx.currentScriptInfo`，且 `MusicSourceClient` 每首歌销毁重建隔离进程，导致带环境指纹检测与 `/lx/init` 握手的脚本（如 ikun v4）判定宿主异常、返回短语音提示或初始化失败。
   - 修复方式：在 `:music_script` 隔离进程通过严格白名单纯计算 `HostBridge` 提供加密/编码/压缩原语（零 IO/宿主访问），`lx_bridge.js` 提取私有引用后立即 `delete globalThis.NativeInterface` 并实现完整 LX 2.0.0 ABI 与沙箱锁死；`MusicSourceClient` 按脚本 SHA-256 指纹复用常驻隔离会话并在音源变更时 `invalidate()`；`MusicHttp.sourceResponse` 在逐跳公网 HTTPS 校验和跨域剥离敏感头前提下支持 `follow_max`（<=5）。

2. **网易云搜索失效根因**：
   - 网易云 `/api/search/song/list/page`（原通过 `/eapi/batch` 无 `header` 发送）现返回 `{"code":400,"message":"搜索结果空，请稍后重试"}`。
   - 修复方式：新增 `MusicNeteaseCrypto`（规范 EAPI 真路径 + 完整 `header`/Cookie + WEAPI AES-CBC/RSA），歌曲搜索切至 EAPI `/api/cloudsearch/pc`（`type=1`），歌单与榜单优先走 `eapi /api/v6/playlist/detail` + `weapi /api/v3/song/detail` 分页加载。

3. **默认搜索音源与 AI 工具契约**：
   - `MusicWorkspace` 通过 `settings["search.defaultPlatform"]` 持久化默认搜索音源（`all/wy/tx/kg/kw/mg`），UI 搜索页和 AI `music.search`（省略 `platform` 时）统一消费该唯一所有者。
   - `extensions/music.ts` 编译产物必须与 `tools/example_packages/compile_typescript.mjs` 的 `compileExample` 输出逐字节一致，并同步写入 `extensions/music.js` 与 `apps/android/src/main/assets/packages/music.js`。

## 适用场景

后续排查 LX 自定义音源脚本解析异常、网易云/多平台目录接口失效、或扩展 AI 音乐工具时优先对照本笔记与 `docs/doc-src/architecture/music_player.md`。
