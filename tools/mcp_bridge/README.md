# MCP TCP 桥接器

本工具将 Android 宿主的行分隔 JSON 命令转给 MCP helper。helper 支持本地 stdio 服务、
远程 Streamable HTTP 和 SSE；工具结果与错误原样返回宿主。TCP 默认只监听
`127.0.0.1:18752`，启动桥接器本身不会启动任何 MCP 服务。

源码位于 `tools/mcp_bridge/`，Android 消费已提交的
`apps/android/src/main/assets/bridge/index.js` 与 `spawn-helper.js`。宿主连接、命令最多
提交一次和取消语义见 [扩展工作区契约](../../docs/doc-src/contracts/extensions_workspace.md)。

## 构建与验证

从仓库根目录执行：

```bash
npm --prefix tools/mcp_bridge ci --ignore-scripts --no-audit --no-fund
npm --prefix tools/mcp_bridge run build
npm --prefix tools/mcp_bridge test
```

`build` 按 `tsconfig.json` 编译，以 ncc 分别打包 bridge/helper，再同步两份 Android 资产。
`test` 的 `pretest` 也会执行这一过程，然后在本机临时端口验证三种传输的握手、工具列表、
成功调用、工具错误与关闭。测试只使用本地夹具，不连接用户服务或读取用户注册表。

修改源码或依赖后必须审阅并提交对应资产；只改 lockfile 不会修复 APK 中的旧分发代码。
`dist/`、`bundle/` 和 `bundle-helper/` 是可再生成输出，不提交。PR 完整 Android 检查与
Android Build 会重建、执行测试并检查已提交资产漂移；远端是否实际运行仍受仓库 Actions 设置约束。

安全依赖核对入口：

```bash
npm --prefix tools/mcp_bridge audit
```

## 启动与协议

在源码工程中启动：

```bash
cd tools/mcp_bridge
npm start -- 18752
```

在 Node.js 环境部署已打包代码时，把 Android 资产中的 `index.js` 与 `spawn-helper.js`
放在同一目录，执行 `node index.js 18752`。需要更改监听地址时，通过代码配置 `host`；
CLI 的端口参数不会注册或启动服务。

TCP 协议每行一个 UTF-8 JSON 对象。它是宿主 bridge 命令，服务内部才使用 MCP JSON-RPC；
不要把原始 `tools/call` JSON-RPC 直接写入这个 TCP 端口。以下示例中的绝对路径需要替换：

```json
{"command":"spawn","id":"1","params":{"name":"example","command":"node","args":["/absolute/path/server.js"],"cwd":"/absolute/path"}}
{"command":"listtools","id":"2","params":{"name":"example"}}
{"command":"toolcall","id":"3","params":{"name":"example","method":"echo","params":{"value":"hello"}}}
{"command":"shutdown","id":"4","params":{"name":"example"}}
```

`spawn` 等待实际工具初始化后返回 ready；`toolcall.params.method` 是工具名，
内层 `params` 是工具参数。响应保留请求 `id`，以 `success` 和 `result` 或 `error` 表达结果。
`shutdown` 关闭并注销指定服务；终止 bridge 进程使用 `SIGINT` 或 `SIGTERM`。
请求失败或超时不能证明远端工具未执行，宿主不得静默重复提交。

本地 `mcpServers` 配置支持 `cwd`。显式目录优先，`~`、`~/` 与 `$HOME/` 在 Linux
终端侧展开；目录不存在时启动失败。指向应用托管 `~/mcp_plugins/` 外的目录或绝对入口
使用已有文件，宿主不再把 Android 插件副本覆盖到该位置。相对入口沿用托管目录的部署规则。
包运行器不复制 Android 插件文件，npm 缓存固定在 `~/.cache/kiyori-mcp/npm`，避免污染服务目录。

远程服务先通过 `register` 提供 `type="remote"`、`endpoint` 和
`connectionType="httpStream"` 或 `"sse"`，再以同一 `name` 调用 `spawn`。
认证支持显式 `bearerToken` 与 `headers`；没有隐含的交互 OAuth 登录流程。
真实端点的证书、认证、网络和工具行为需要独立验收。

## 边界与部署

- bridge 端口本身没有认证或 TLS。保持 loopback 监听；若需要跨机器访问，先完成独立的认证、
  加密、访问控制和暴露范围设计，不能直接改为公网监听。
- 本地 MCP 服务在 helper 子进程运行，路径、环境与执行权限来自明确配置。日志、Bearer Token
  和自定义 header 不应复制到公开问题报告。
- 服务启动失败会按既有上限重试；普通工具调用不因此自动重放。用户操作与真实服务验收
  不能由本地 fixture 或 AndroidTest 编译结果替代。
- SDK 和传递依赖的安全版本由 `package-lock.json` 固定；升级必须同时核对构建、实际桥接
  行为及分发资产。具体本轮告警和验证证据见
  [开发状态审查](../../docs/TODO/documentation_system_refinement/index.md#2026-10-08-架构文档与开发状态深度审查)。
