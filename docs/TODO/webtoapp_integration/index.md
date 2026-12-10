---
status: verification_pending
---

# WebToApp 网页打包内置

## 目标与范围

将 `shiaho777/web-to-app@6b5a8469439360c62a9bb0851711b346b0a7400d` 的现有工作台、项目模型、预览和 Android 导出能力内置为工具箱“网页打包”。保留 `toolbox.html_packager`，不从零重写上游功能，不要求安装外部 WebToApp。用户已授权本轮实现、验证、提交和推送。

## 设计与阶段

1. 固定上游源码及文件摘要，保留来源与 Unlicense；适配代码和原始输入分离。
2. 参考阅读及图片生成，以 `:webtoapp` 库和独立进程接入。复用上游业务 owner，隔离数据库、偏好、文件、WebView 与通知，宿主不初始化第二套 AI、浏览器、代理或播放器。
3. 宿主通过纯设计接口注入主题、字体、形状与外观快照。工具箱仍只有一个网页打包入口；返回沿原 Activity 来源。
4. 保留上游独立 shell 模板构建；生成应用不能包含 Kiyori 宿主。模板缺失明确失败，不以宿主 APK 替代。
5. AI 工作区通过显式文件快照交给同一工作台；Windows 导出保留现有实现。退役旧 Android 模板路径须先核对全部消费者。
6. 完成来源/资源/进程/导出链路的定向检查、模块编译与最终 Debug APK，审计精确文件清单后提交推送并核对远端 ref。

## 风险与回滚

- 同 APK 的 AndroidX、Koin、Coil、Cronet 和密码库只能有兼容的一套实现；按构建实际解析及类型错误适配，不无关升级宿主。
- 模块进程只是生命周期与状态隔离，不是同 UID 权限沙箱。上游可选运行时仍使用自己的显式下载与配置，不接管宿主终端。
- 上游资源必须加前缀，Provider、通知和存储必须命名空间隔离；不能通过资源覆盖改变宿主。
- 回滚采用本轮提交的反向提交，不改写历史、不删除用户项目或生成应用。

## 验收

| 项目 | 状态 |
| --- | --- |
| 固定来源与可重复生成 | passed：1,663 个原始文件，逐文件锁及 Git 暂存 blob 一致 |
| 内置工作台与主题接线 | implemented；编译与实包结构通过，视觉/交互待真机 |
| 工具箱与 AI 工作区交接 | implemented；统一 ApkBuilder，Windows owner 保留；IPC 现场待验 |
| 独立 shell 与导出审计 | passed：源码构建模板，JVM 实际生成签名 APK，宿主类未进入模板 |
| 定向检查与 Debug APK | passed，详见本轮证据 |
| 真机创建、预览、签名导出、独立安装、返回与重建 | verification_pending |
| 提交与远端 ref 核对 | 本记录随实现一并提交；具体提交及远端核对结果见 Git 与本轮交付记录 |

## 基线

2026-12-10 起点为 `main@234a8bc8abf8c9bd78075debeebd4494592bca65`，工作区干净。前一轮阅读相关工作已交付，不属于本轮改动。

## 本轮实现与证据（2026-12-10）

- 原始来源共 1,663 个文件、20,479,496 字节，不修改上游快照；生成式适配与宿主桥分层维护。
- 工具箱、AI 抽屉和快捷入口统一启动同 APK 工作台。纯主题快照、独立存储与进程、主进程代理桥沿用阅读/图片生成兼容方式；外观设置交回宿主 owner。普通入口不导出，原版桌面快捷方式保留 HMAC 校验。
- AI 工作区以不可变输入快照调用同一构建服务，保留取消和错误终态；旧签名首次导入，失败明确停止。旧 Android 模板及其编辑器退役，Windows 导出继续共用原 owner。
- 原版独立 shell、musl bridge、四 ABI native 输入与 R8 接线保留。新模板仅来自源码构建，不以 Kiyori APK 替代。Gecko 裁剪仅作用于对应 AAR，不影响 Office 同名 native 库。

| 验证入口 | 实际结果与证据等级 |
| --- | --- |
| `tools/webtoapp/integration.py audit` / `tools/webtoapp/test_integration.py` | 来源审计通过；7 个定向测试通过，覆盖资源、Manifest、模板及适配边界 |
| `:webtoapp:testDebugUnitTest` | 6 个 JVM 测试通过：Context 隔离、签名迁移/坏输入、HTML 真实打包；ApkVerifier 独立校验生成签名，重复导出不覆盖旧产物 |
| `:webtoapp:shell:assembleRelease` / `:webtoapp:buildMuslBridge` | 独立模板与 native 构建通过 |
| `:app:assembleDebug --no-daemon --console=plain` | 最终串行构建通过，429 tasks；应用身份仍为 `com.kiyori / 0.1.0 / 1` |
| `tools/webtoapp/audit_apk.py` | 实包内 32 个组件在模块进程；模板与源码构建输出一致，14,735 个模板类中无宿主/阅读/图片生成类；旧 Android 模板和编辑器类不存在 |
| `tools/android/audit_android.py` | 可信证书锚点、V2 签名、88 个 native 库 ELF/ZIP 16KB 对齐、JNI、唯一 C++ runtime 与符号闭合通过 |
| `tools/nightmare_mobile/audit_apk.py` | 原有图片生成类、组件、native 来源与闭合审计通过；不代表生成性能/设备验收 |
| 文档/依赖准备相关 Python 测试 | 60 个通过；CI 范围测试 22 个通过 |
| `check_documentation.py --base 234a8bc8abf8c9bd78075debeebd4494592bca65 --write-catalogs` | 628 份文档，0 个问题；源码来源文档保持原文，不按宿主排版改写 |
| `check_formal_readiness.py --repository . --require-main` | 通过 |

最终 Debug APK：`build/android/app/outputs/apk/debug/app-debug.apk`，683,547,179 字节；
SHA-256：`5c0ee182e577de15c4e8f03afdfb7dc350af128aa35cbfd74d945569160e2118`。
独立 shell 模板 8,923,371 字节，SHA-256：`60d536110719385dec9a8977d3d3072c89b494b682525bea495aedc2a8f1fdd9`。
实包 JSON 报告位于忽略的 `build/reports/android/webtoapp-*-audit.json`，不提交构建产物。

## 未通过与待验证边界

- 额外执行的全仓架构门禁未通过，存在本轮前已漂移的 ownership/import/历史快照约束；未禁用门禁或将其写成通过。相关 149 个文档/架构单测中 148 个通过，`test_m05a1_design_theme_accepts_pure_owner` 因既有 `KiyoriMinusOneQuickToolsPage` 不再导入 `KiyoriSettingsTheme` 而失败；该文件在起点即如此，本轮未改动。
- 未安装、启动模拟器或修改设备。真实设备上的 URL/HTML/前端项目创建、预览、主题/字体切换、返回/配置重建、IPC 取消、生成应用独立安装及旧签名覆盖升级仍为 `verification_pending`。
- JVM 签名产物证据不能替代 Android 现场；可选 Node/Gecko/Godot 等运行时的下载、安装和性能未执行现场验证。
- 下一验收门槛是在目标设备逐项完成上述路径，记录实际生成应用及覆盖升级结果；回滚通过本轮提交的反向提交，不删除用户工程和签名。
