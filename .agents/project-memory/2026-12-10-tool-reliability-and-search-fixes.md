# QuickJS 扩展运行时与文件/搜索工具约束

## 学到的事实

1. **QuickJS 无 ECMA-402 `Intl` 支持**：内置 JS 扩展运行于 QuickJS，`Date.prototype.toLocaleDateString(locale, options)` 会忽略全部选项并恒返回 `MM/DD/YYYY`。日期格式化和星期名称必须基于 `getDay()` / `getFullYear()` / `getMonth()` / `getDate()` 及 `getLang()` 显式格式化，并在测试中模拟忽略 options 的 `Date` 子类。
2. **文件读取行号与末尾换行合同**：
   - `StandardFileSystemTools.addLineNumbers(content, startLine, totalLines)` 接收 **0-based** `startLine`；`DebuggerFileSystemTools.readFilePart` 曾误传 1-based `startLine` 导致行号整体 +1，同时 `wc -l` 漏计无末尾换行的末行（已改为 `sed -n '$='`）。
   - `SSHFileSystemProvider.readFileLines` 每行附带 `\n`，而 `LocalFileSystemProvider.readFileLines` 用 `\n` 连接不带末尾换行；行编号需按单一末尾换行规则与期望行数区分，避免幽灵空行也不吞掉真实空行。
3. **`kiyori_search` 搜索上下文契约**：`crates/kiyori_search` 直接输出 1-based 预编号行（`%6d|>` 命中行、`%6d| ` 上下文行、`--` 非连续块分隔符），`NativeCodeSearch` 透传 `matchCount` 汇总真实命中数，`CodeContextSearch` 保留 `filesSearched` 并按文件合并重叠行区间。
4. **搜索扩展凭据脱敏**：凡是将 API Key 放入 URL 查询参数或由上游响应回显 `api_key` 的包（`serpapi_search`、`openalex_search`、`pubmed_search` 等），返回载荷、嵌套 URL、错误消息与 `console.error` 日志都必须统一脱敏。

## 何时应用

- 编写或修改 `extensions/*.ts` 中的日期/时间、网页抓取与外部 API 包时（编译后必须同步 `apps/android/src/main/assets/packages/*.js` 保持字节一致）。
- 修改 `StandardFileSystemTools` / `DebuggerFileSystemTools` / `LinuxFileSystemTools` / `SafFileSystemTools` 或 `crates/kiyori_search` 与 `GrepResultData` 时。
