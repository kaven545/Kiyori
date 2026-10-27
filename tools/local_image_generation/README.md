# Local Dream 固定运行时

此目录保存 Kiyori“本地图片生成”的第三方运行时来源锁，不保存模型、APK、SDK 或机器配置。
Android 侧运行合同见[本地图片生成](../../docs/doc-src/architecture/anima_local_generation.md)。

## 来源与许可

`source.properties` 固定官方 `xororz/local-dream` 的 `v3.0.0-alpha.6` 发布制品，
源码提交为 `db162df4d9bb6efc6595250423d8df26241f4c27`。构建同时验证长度和 SHA-256。
本轮研究的本地仓库 HEAD 与该 tag 指向同一提交；上游后续变化不自动进入构建。

上游源码和发布组件适用 **CC BY-NC 4.0**，包含非商业使用限制；APK 中保留原许可、
QNN 2.51.0.260929 的 LICENSE、NOTICE、QNN_NOTICE、SHA256SUMS 和来源锁。
Kiyori 对该组件的封装不更改上游许可，模型权重还需遵守各自条款。
Solium 的提示词代码与内置双语词库归属见应用的 `assets/local_image/licenses/NOTICE.txt`。
QNN 原始许可独立放在 `assets/local_image/licenses/qnn-2.51.0.260929/`，避免同名归属说明覆盖。
这些归属说明不构成商业分发许可。

## 构建与离线缓存

```powershell
.\gradlew.bat :app:prepareLocalDreamRuntime --no-daemon --console=plain
.\gradlew.bat :buildSrc:test --tests '*PrepareLocalDreamRuntimeTaskTest' --no-daemon --console=plain
```

任务从官方 HTTPS Release 下载固定 APK 到被忽略的 `.cxx/android/app/sources/`。
可预先放入同名官方 APK 用于离线构建，仍需通过完整长度和摘要校验；损坏缓存直接报错，
不静默换版本、换来源或使用另一套引擎。清除已确认损坏的单个缓存后才会重新下载。

仅以下白名单进入生成目录，再由 AGP Variant API 接入 APK：

- `libstable_diffusion_core.so` 与 `libdit_engine.so`：独立子进程输入，不链接到已有 MNNWrapper。
- QNN HTP/System、v68/69/73/75/79/81/85 的运行时、Stub、Skel；DiT v79/v81/v85 DSP Skel。
- 上述第三方许可及来源锁；应用端复制的运行时组件带逐文件 SHA-256。

可在 `build/android/app/generated/localDream/` 检查实际生成目录；路径由应用构建脚本注册。
Arm64 主机 ELF 必须为 AArch64、ELF64 little-endian，PT_LOAD 对齐至少 16 KB。
Hexagon DSP ELF 是另一种架构，不能用 ARM64 检查器判断其兼容性。
最终 APK 还需检查签名、版本、动态依赖、ZIP 对齐及实际字节保留。

## 开发与升级

引擎通过已有 parent-death launcher 启动，只绑定 `127.0.0.1` 随机端口。
启动、推理与退出在同一 worker 线程完成；退出前保持模型 lease。
上游 stdout 含用户描述，因此应用只排空管道，不写日志、不导出原生输出。

完整源码自编译另需上游子模块、QNN SDK 及 Hexagon SDK；此构建不假装具备这些输入。
升级时必须重新研究对应源码、协议、依赖、许可、文件布局和设备矩阵，更新来源锁与行为测试，
再检查实际 APK 和设备。不能仅替换 URL 或宽松接纳未知 SHA。
