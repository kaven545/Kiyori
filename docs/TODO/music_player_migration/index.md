# 内置音乐播放器移植

## 目标与边界

参考 LX-N Music 的功能与操作逻辑，以 Kiyori 原生 Compose 和唯一 PlayerSession/mpv 分阶段实现。[完整方案与来源](../../doc-src/architecture/music_player.md)为架构权威；本页保存进度和证据。

2026-09-26 用户批准代码实施，并将默认入口从软件首页改到工具箱。保留五个底栏和现有首页布局；同日追加授权最终构建后提交推送本阶段全部变更。不操作设备、不访问账号或云端写接口。

基线：Kiyori `main` / `5f59529b49ac987a9e4f51a2aac79d887b5753b2`，LX `main` / `e8c7ec1417a1bd5d302964903973f70cc1fd97e8`。实施起点工作区均干净；续接时保留同一任务的未提交改动。2026-09-26 已执行 `git fetch --prune origin`，起点相对 `origin/main` 为 `0 / 0`，`terminal` 无改动。

## 阶段

| 阶段 | 内容 | 状态 |
| --- | --- | --- |
| P0/P1 | 无 Surface 音频、统一工具、系统媒体控制、音乐视频现场、工具箱音乐页、mini bar、加密恢复 | 实现与本地验证完成；`verification_pending`，设备验收待进行 |
| P2 | 网易云只读在线、账号隔离、搜索/歌单/URL/歌词 | 未开始 |
| P3 | 账号写操作、收藏歌单、历史及独立远端上报开关 | 未开始 |
| P4 | 本地曲库扫描、下载、标签及附件 | 未开始 |
| P5 | 其他平台、受限 LX 脚本兼容 | 未开始 |
| P6 | LX 导入导出、独立 WebDAV、OneDrive | 未开始 |
| P7 | 完整 UI、歌词、无障碍及性能收口 | 未开始 |
| P8 | 原 LX 客户端持续双向同步兼容 | 独立后续阶段 |

## 本轮实现与验收

- 播放 owner 保持 PlayerSession；删除 AI 音乐专用 ExoPlayer。音乐队列与挂起现场由同一 owner 保存。
- 音乐加载经过后台服务/焦点和 Surface 脱离确认；快照与自然结束事件增加加载身份检查。
- 工具箱目录注册内置音乐入口；页面通过 Shell 保存来源，Dialog 隔离系统返回。mini bar 位于有底栏页面上方，收起不停止播放。
- 恢复快照使用 Keystore 加密、原子替换、应用私有 no-backup 路径；损坏和授权失效显式报告。
- 不自动换源、降音质、替换歌曲或远端上报；本轮无网易云接口，也不假设第三方源已能播放。
- 续接审查修正音乐异步服务许可、旧暂停快照、焦点 duck 策略、停止后的 EOF、崩溃恢复焦点、全屏视频 Activity 退出与队尾结束快照。服务启动拒绝显示错误，不切换其他引擎；准备失败后阻止服务申请和迟到回调清除错误，防止旧媒体误恢复。
- 工具箱分组测试按稳定 ID 定位工具，并保留新增音乐项；首轮 167 项中的 1 项遗留失败已修复。当前回归结果和最终构建证据见下节。

## 本轮收尾计划与证据

1. 审阅唯一播放 owner、AIDL 加载身份、Surface 释放、系统服务和 AI 参数兼容；保留已有音乐实现及参考仓库原状。
2. 执行播放器、Surface、协议、音乐许可、Shell 来源和工具箱定向回归；不扩大到无关单元、Lint 或 Release。
3. 检查文档、架构边界与正式准备；架构快照仅接受本轮明确新增的音乐服务、AIDL 命令和 Shell 入口。
4. 串行执行最终 `assembleDebug`，核验 APK 时间、哈希、包标识及媒体服务。
5. 审计精确文件、敏感内容、产物和固定子模块；提交后检查候选树链接与新鲜克隆，再推送 `origin/main` 并核对远端 ref。

风险与回滚：缺少真机音频/生命周期证据，保留 `verification_pending`；没有账号或云端依赖。回滚以本阶段提交的逆向变更为单位，不覆盖其他工作。

2026-09-26（Asia/Shanghai）本地验证结果：

| 检查 | 结果与证据级别 |
| --- | --- |
| 定向 JVM 回归 | `:app:testDebugUnitTest`，168 项，0 失败、0 错误、0 跳过；播放器策略、Surface lease、运行时协议、音乐许可、音乐导航、Shell 状态、工具箱目录七个测试类 |
| 架构边界 | `.venv/Scripts/python.exe -B ci/script/check_architecture_boundaries.py --repository . --ownership config/architecture/package-ownership.toml --require-main`：PASS |
| 文档 | `check_documentation.py --repository . --base 5f59529b49ac987a9e4f51a2aac79d887b5753b2`：541 文件、0 问题；已生成并审阅目录的最小差异 |
| 正式准备 | `check_formal_readiness.py --repository . --require-main`：PASS；项目 `.venv` 执行 |
| 最终构建 | `./gradlew.bat :app:assembleDebug --no-daemon --console=plain`：BUILD SUCCESSFUL，59s，239 个任务（23 执行、216 up-to-date）；包含 launcher、script proxy、player runtime 包体检查 |
| APK 元数据 | `app/build/outputs/apk/debug/app-debug.apk`，588,977,682 字节，2026-09-26 23:23:39；`com.kiyori` / 45 / 0.1.0，minSdk 26、targetSdk 36；媒体服务非导出且声明 mediaPlayback 类型 |
| APK 签名与布局 | `aapt dump badging/xmltree`、`apksigner verify --verbose --print-certs`、`zipalign -c -P 16 -v 4` 通过；v2 签名有效，68 个 ARM64 共享库与 shell launcher 的 ELF PT_LOAD 均至少 16 KB，库 basename 无重复 |

APK SHA-256：`2ed074a66218adbf301304b98d1feb5a7fe6e9cff41b1bb58e04bfafb3524e4b`。

构建仅报告既有 Gradle 10 兼容弃用提示，不包含失败；本轮未运行 Lint、Release、设备安装或账号接口。提交范围为本阶段 37 个源码、测试、架构配置及文档文件，APK 与 `work/` 日志不入库。候选提交的新鲜克隆与远端 ref 结果由最终交付记录核验。

## 必需设备验收

状态 `verification_pending`：MP3/FLAC/M4A 和含封面音频的无画面输出；锁屏 60 分钟；通知与蓝牙/耳机控制；焦点、来电、TTS、录音；音乐→视频→手动恢复；快速切曲/加载时暂停；进程死亡恢复；无权限/损坏文件/过期直链；代理与 VPN；深浅主题、长标题、大字体、横屏、TalkBack、Back 和键盘遮挡。构建和 JVM 测试不能替代这些证据。

## 回滚与下一步

以本轮精确差异逆向回滚，不清理用户工作区。音乐恢复格式独立，旧版本不读取；不改 LX 数据、视频设置和账号。P2 前先取得 P0/P1 设备闭环证据，随后落实网易云适配与账号隔离夹具。
