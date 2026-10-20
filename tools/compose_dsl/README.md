# Compose DSL 制品生成器

生成器从 Gradle 缓存中的 Compose source JAR 提取组件声明，同步 Kotlin 渲染入口与 TypeScript 类型绑定。它会修改源码制品；只在需要更新 Compose DSL 绑定时执行。

## 输出

| 制品 | 路径 |
| --- | --- |
| Kotlin registry | [ToolPkgComposeDslGeneratedRegistry.kt](../../apps/android/src/main/java/com/kiyori/ui/common/composedsl/ToolPkgComposeDslGeneratedRegistry.kt) |
| Kotlin 渲染器 | [ToolPkgComposeDslGeneratedRenderers.kt](../../apps/android/src/main/java/com/kiyori/ui/common/composedsl/ToolPkgComposeDslGeneratedRenderers.kt) |
| TypeScript 绑定 | [compose-dsl.material3.generated.d.ts](../../extensions/types/compose-dsl.material3.generated.d.ts) |

## 运行

在仓库根目录使用项目 `.venv`：

```powershell
.\.venv\Scripts\python.exe -B tools/compose_dsl/generate_compose_dsl_artifacts.py
```

Linux/macOS 使用 `.venv/bin/python`。源 JAR 从 `~/.gradle/caches/modules-2/files-2.1` 解析；缺少时先同步或构建依赖。

## 生成约束

- TextField、Icon、Card、Surface 等复杂核心节点保留专用渲染器。
- 自动发现 Material3/Foundation 的公开 `@Composable` 函数；必需参数可映射时才生成通用渲染器、registry 和 TypeScript props。
- `ToolPkgComposeDslGeneratedRenderers.kt.tpl` 只保留框架与辅助函数，组件实现注入到 `// __GENERATED_COMPONENT_RENDERERS__`。
- 生成后同时审阅三份制品并验证受影响的 Compose DSL 调用，不能仅凭脚本退出码确认运行时兼容。
- `TextField` 与芯片的 `shape` 保留 `ComposeShape` 类型并传入原生组件；芯片缺省使用当前 Material 小圆角。
  生成器回归使用 `python -B -m unittest ci.test.test_compose_dsl_shapes`，仓库 Python 沿用上面的 `.venv`。

## 宿主运行时回归

```powershell
node --test tools/compose_dsl/module_resolution.test.mjs tools/compose_dsl/toolbox_workbenches.test.mjs tools/compose_dsl/toolbox_plugin_forms.test.mjs
```

`host_runtime_support.mjs` 提取生产 Kotlin 中的模块加载、执行前导与 Compose 桥脚本，
在 Node VM 中装配执行。模块资源使用精确路径映射，不借用 Node 的 `require` 解析。
回归覆盖带点模块名、相对路径、JSON、目录入口、错误传播及真实联网搜索 dist 的渲染、
根节点生命周期、初始化重试和动作互斥；不请求真实搜索服务。
Android 构建与 PR 的 ToolPkg 流水线执行同一回归，宿主脚本或本目录变化也会触发该检查。

这属于生产宿主脚本的离线验证，不能替代 QuickJS 原生引擎、Android 界面或真实服务验收。
