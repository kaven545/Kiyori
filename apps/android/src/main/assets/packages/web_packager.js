"use strict";
/* METADATA
{
    "name": "web_packager",
    "api_version": "1.0.0",
    "display_name": {
        "zh": "应用工坊",
        "en": "Kiyori App Studio"
    },
    "description": {
        "zh": "与 Kiyori 工具箱「应用工坊」共用唯一项目库、独立签名器与 APK/Windows 构建引擎，全程后台无打扰运行（无需先打开界面）：支持一步到位 pack_apk、相对工作区路径（如 workspace/my-app）、创建与管理网址/多网页/本地或内联 HTML 应用、预检、签名 APK 构建与公开导出、Windows 应用导出及直达工坊界面。",
        "en": "Collaborate with Kiyori App Studio completely in the background: one-shot pack_apk from URLs or local/inline HTML (supports relative workspace paths like workspace/my-app), list/inspect/create/update/delete projects, preflight checks, signed Android APK builds exported to configured export directory/WebApps/, Windows desktop exports, service diagnostics, and opening the studio UI."
    },
    "enabledByDefault": true,
    "category": "Development",
    "tools": [
        {
            "name": "help",
            "description": { "zh": "阅读应用工坊操作说明与推荐工作流。", "en": "Read workflow instructions and capabilities for Kiyori App Studio." },
            "parameters": []
        },
        {
            "name": "diagnose",
            "description": { "zh": "检查应用工坊后台打包服务连接状态、项目数量与工作区检索路径。", "en": "Verify background App Studio service health, project count, and workspace search roots." },
            "parameters": []
        },
        {
            "name": "pack_apk",
            "description": { "zh": "一步到位创建或更新项目并直接构建已签名 Android APK，自动导出至当前导出目录/WebApps/。支持传入 source_dir（可填相对路径如 workspace/my-game）、html_file、内联 html_content、url 或已有 project_id。", "en": "One-shot create/update project, run preflight, build signed Android APK, and export to configured export directory/WebApps/. Accepts source_dir (supports relative workspace paths), html_file, inline html_content, url, or project_id." },
            "parameters": [
                { "name": "name", "description": { "zh": "应用名称（未提供 project_id 时必填）", "en": "App display name (required unless project_id is provided)" }, "type": "string", "required": false },
                { "name": "project_id", "description": { "zh": "可选已有项目 ID；传入则更新并直接重新打包", "en": "Optional existing project ID to update and rebuild" }, "type": "number", "required": false },
                { "name": "source_dir", "description": { "zh": "可选本地 HTML/网页工程目录（支持绝对路径或相对工作区路径如 workspace/my-app）", "en": "Optional local HTML/web directory (absolute or relative workspace path)" }, "type": "string", "required": false },
                { "name": "html_file", "description": { "zh": "可选单个本地 HTML 文件路径", "en": "Optional single local HTML file path" }, "type": "string", "required": false },
                { "name": "html_content", "description": { "zh": "可选直接内联写入的 HTML 正文", "en": "Optional inline HTML source" }, "type": "string", "required": false },
                { "name": "css_content", "description": { "zh": "可选附带的 styles.css 内容", "en": "Optional inline styles.css" }, "type": "string", "required": false },
                { "name": "js_content", "description": { "zh": "可选附带的 script.js 内容", "en": "Optional inline script.js" }, "type": "string", "required": false },
                { "name": "entry_file", "description": { "zh": "入口文件名，默认 index.html", "en": "Entry HTML filename, default index.html" }, "type": "string", "required": false },
                { "name": "url", "description": { "zh": "可选网址（打包在线网页应用时使用）", "en": "Optional target URL for web apps" }, "type": "string", "required": false },
                { "name": "package_name", "description": { "zh": "可选 Android 包名（如 com.kiyori.demo）", "en": "Optional Android package name" }, "type": "string", "required": false },
                { "name": "icon_path", "description": { "zh": "可选本地图标路径（支持相对工作区路径）", "en": "Optional local icon path" }, "type": "string", "required": false },
                { "name": "fullscreen", "description": { "zh": "是否全屏模式（默认 true）", "en": "Enable fullscreen mode (default true)" }, "type": "boolean", "required": false },
                { "name": "orientation", "description": { "zh": "屏幕方向：PORTRAIT / LANDSCAPE / AUTO（默认 PORTRAIT）", "en": "Screen orientation: PORTRAIT / LANDSCAPE / AUTO" }, "type": "string", "required": false },
                { "name": "landscape", "description": { "zh": "是否锁定横屏（与 orientation 二选一）", "en": "Lock landscape orientation" }, "type": "boolean", "required": false },
                { "name": "version_name", "description": { "zh": "版本号字符串，默认 1.0.0", "en": "Version name, default 1.0.0" }, "type": "string", "required": false },
                { "name": "version_code", "description": { "zh": "版本整数编码，默认 1", "en": "Version code, default 1" }, "type": "number", "required": false },
                { "name": "reuse_existing", "description": { "zh": "存在同名同类型项目时是否直接复用更新（默认 true）", "en": "Reuse existing project with same name/type (default true)" }, "type": "boolean", "required": false },
                { "name": "export_to_public", "description": { "zh": "是否自动导出到当前导出目录/WebApps/（默认 true）", "en": "Export signed APK to public downloads (default true)" }, "type": "boolean", "required": false },
                {"name": "browser_toolbar_enabled", "description": {"zh": "是否显示浏览器工具栏，与全屏独立", "en": "Show browser toolbar independently of fullscreen"}, "type": "boolean", "required": false},
                {"name": "enable_javascript", "description": {"zh": "是否启用 JavaScript", "en": "Enable JavaScript"}, "type": "boolean", "required": false},
                {"name": "enable_local_storage", "description": {"zh": "是否启用本地存储", "en": "Enable local storage"}, "type": "boolean", "required": false},
                {"name": "user_agent", "description": {"zh": "自定义 User-Agent，空字符串恢复默认", "en": "Custom User-Agent; empty resets to default"}, "type": "string", "required": false},
                {"name": "ad_block_enabled", "description": {"zh": "启用基础广告规则，可另外提供规则或订阅", "en": "Enable basic ad rules with optional custom rules"}, "type": "boolean", "required": false},
                {"name": "ad_block_rules", "description": {"zh": "自定义广告规则数组", "en": "Custom ad rules"}, "type": "array", "required": false},
                {"name": "ad_block_subscriptions", "description": {"zh": "规则订阅 URL 数组", "en": "Rule subscription URLs"}, "type": "array", "required": false},
                {"name": "auto_version_bump", "description": {"zh": "是否显式采用设备已安装版本升级建议；AI 构建默认不自动改号", "en": "Explicit installed-version bump; AI builds default to exact versions"}, "type": "boolean", "required": false},
                {"name": "sites", "description": {"zh": "多网页站点数组 [{name,url}]", "en": "Multi-web sites [{name,url}]"}, "type": "array", "required": false},
                {"name": "display_mode", "description": {"zh": "TABS / CARDS / DRAWER", "en": "TABS / CARDS / DRAWER"}, "type": "string", "required": false},
                {"name": "operation_id", "description": {"zh": "可选幂等操作 ID（1–128 无空白字符），服务断连后避免重复执行副作用", "en": "Optional idempotency key (1-128 non-whitespace chars) to avoid replaying side effects"}, "type": "string", "required": false}
            ]
        },
        {
            "name": "list_projects",
            "description": { "zh": "列出应用工坊中的所有项目、分类及当前构建状态，支持按关键词、类型或分类筛选。", "en": "List saved projects, categories, and active build phases with optional filtering." },
            "parameters": [
                { "name": "query", "description": { "zh": "可选搜索关键词（匹配名称、网址或包名）", "en": "Optional search query" }, "type": "string", "required": false },
                { "name": "app_type", "description": { "zh": "可选类型过滤：WEB / MULTI_WEB / HTML / FRONTEND / GALLERY / NODEJS_APP / PYTHON_APP / PHP_APP / WORDPRESS / GO_APP", "en": "Optional app type filter" }, "type": "string", "required": false },
                { "name": "category_id", "description": { "zh": "可选分类 ID", "en": "Optional category ID" }, "type": "number", "required": false }
            ]
        },
        {
            "name": "get_project",
            "description": { "zh": "读取指定项目的完整配置、解析包名、建议版本号、本机安装状态、本地 HTML 目录及最近 APK 构建历史。", "en": "Inspect full project configuration, resolved package name, suggested version, install status, local HTML dir, and recent build history." },
            "parameters": [
                { "name": "project_id", "description": { "zh": "项目 ID", "en": "Project ID" }, "type": "number", "required": true }
            ]
        },
        {
            "name": "create_web_project",
            "description": { "zh": "创建一个单网址打包项目（自动补全 https://，可配置包名、图标、全屏、桌面版、方向、广告拦截与版本）。", "en": "Create a single-URL web app project." },
            "parameters": [
                { "name": "name", "description": { "zh": "应用名称", "en": "App display name" }, "type": "string", "required": true },
                { "name": "url", "description": { "zh": "目标网址", "en": "Target URL" }, "type": "string", "required": true },
                { "name": "package_name", "description": { "zh": "可选 Android 包名（例如 com.example.myapp）", "en": "Optional Android package name" }, "type": "string", "required": false },
                { "name": "icon_path", "description": { "zh": "可选本地图标路径（支持相对工作区路径）", "en": "Optional local icon file path" }, "type": "string", "required": false },
                { "name": "category_id", "description": { "zh": "可选分类 ID", "en": "Optional category ID" }, "type": "number", "required": false },
                { "name": "fullscreen", "description": { "zh": "是否启用全屏模式（默认 true）", "en": "Enable fullscreen mode" }, "type": "boolean", "required": false },
                { "name": "hide_toolbar", "description": { "zh": "是否隐藏顶部浏览器工具栏（默认 true）", "en": "Hide browser toolbar" }, "type": "boolean", "required": false },
                { "name": "desktop_mode", "description": { "zh": "是否启用桌面版 UA（默认 false）", "en": "Enable desktop mode" }, "type": "boolean", "required": false },
                { "name": "orientation", "description": { "zh": "屏幕方向：PORTRAIT / LANDSCAPE / AUTO", "en": "Screen orientation: PORTRAIT / LANDSCAPE / AUTO" }, "type": "string", "required": false },
                { "name": "landscape", "description": { "zh": "是否锁定横屏（默认 false）", "en": "Enable landscape orientation" }, "type": "boolean", "required": false },
                { "name": "ad_block_enabled", "description": { "zh": "是否开启广告拦截（默认 false）", "en": "Enable ad blocker" }, "type": "boolean", "required": false },
                { "name": "user_agent", "description": { "zh": "可选自定义 User-Agent", "en": "Optional custom User-Agent" }, "type": "string", "required": false },
                { "name": "version_name", "description": { "zh": "版本号字符串，默认 1.0.0", "en": "Version name, default 1.0.0" }, "type": "string", "required": false },
                { "name": "version_code", "description": { "zh": "版本整数编码，默认 1", "en": "Version code, default 1" }, "type": "number", "required": false },
                {"name": "browser_toolbar_enabled", "description": {"zh": "是否显示浏览器工具栏，与全屏独立", "en": "Show browser toolbar independently of fullscreen"}, "type": "boolean", "required": false},
                {"name": "enable_javascript", "description": {"zh": "是否启用 JavaScript", "en": "Enable JavaScript"}, "type": "boolean", "required": false},
                {"name": "enable_local_storage", "description": {"zh": "是否启用本地存储", "en": "Enable local storage"}, "type": "boolean", "required": false},
                {"name": "ad_block_rules", "description": {"zh": "自定义广告规则数组", "en": "Custom ad rules"}, "type": "array", "required": false},
                {"name": "ad_block_subscriptions", "description": {"zh": "规则订阅 URL 数组", "en": "Rule subscription URLs"}, "type": "array", "required": false},
                {"name": "auto_version_bump", "description": {"zh": "是否显式采用设备已安装版本升级建议；AI 构建默认不自动改号", "en": "Explicit installed-version bump; AI builds default to exact versions"}, "type": "boolean", "required": false}
            ]
        },
        {
            "name": "create_html_project",
            "description": { "zh": "创建离线 HTML 应用项目：支持传入本地目录 source_dir（支持相对工作区路径）、单个 html_file，或直接传入内联 html_content / css_content / js_content。", "en": "Create an offline HTML app project from a local source_dir, html_file, or inline html_content/css_content/js_content." },
            "parameters": [
                { "name": "name", "description": { "zh": "应用名称", "en": "App display name" }, "type": "string", "required": true },
                { "name": "source_dir", "description": { "zh": "可选本地网页工程目录（支持绝对路径或 workspace/... 相对路径）", "en": "Optional local web project directory path" }, "type": "string", "required": false },
                { "name": "html_file", "description": { "zh": "可选单个本地 HTML 文件路径", "en": "Optional local HTML file path" }, "type": "string", "required": false },
                { "name": "html_content", "description": { "zh": "可选直接内联写入的 HTML 正文", "en": "Optional inline HTML source" }, "type": "string", "required": false },
                { "name": "css_content", "description": { "zh": "可选附带的 styles.css 内容", "en": "Optional inline styles.css content" }, "type": "string", "required": false },
                { "name": "js_content", "description": { "zh": "可选附带的 script.js 内容", "en": "Optional inline script.js content" }, "type": "string", "required": false },
                { "name": "entry_file", "description": { "zh": "入口文件名，默认 index.html", "en": "Entry HTML filename, default index.html" }, "type": "string", "required": false },
                { "name": "package_name", "description": { "zh": "可选 Android 包名", "en": "Optional Android package name" }, "type": "string", "required": false },
                { "name": "icon_path", "description": { "zh": "可选本地图标路径", "en": "Optional local icon file path" }, "type": "string", "required": false },
                { "name": "fullscreen", "description": { "zh": "是否全屏（默认 true）", "en": "Fullscreen mode" }, "type": "boolean", "required": false },
                { "name": "orientation", "description": { "zh": "屏幕方向：PORTRAIT / LANDSCAPE / AUTO", "en": "Screen orientation: PORTRAIT / LANDSCAPE / AUTO" }, "type": "string", "required": false },
                { "name": "landscape", "description": { "zh": "是否横屏（默认 false）", "en": "Landscape orientation" }, "type": "boolean", "required": false },
                { "name": "version_name", "description": { "zh": "版本号，默认 1.0.0", "en": "Version name" }, "type": "string", "required": false },
                { "name": "version_code", "description": { "zh": "版本码，默认 1", "en": "Version code" }, "type": "number", "required": false },
                {"name": "browser_toolbar_enabled", "description": {"zh": "是否显示浏览器工具栏，与全屏独立", "en": "Show browser toolbar independently of fullscreen"}, "type": "boolean", "required": false},
                {"name": "enable_javascript", "description": {"zh": "是否启用 JavaScript", "en": "Enable JavaScript"}, "type": "boolean", "required": false},
                {"name": "enable_local_storage", "description": {"zh": "是否启用本地存储", "en": "Enable local storage"}, "type": "boolean", "required": false},
                {"name": "user_agent", "description": {"zh": "自定义 User-Agent，空字符串恢复默认", "en": "Custom User-Agent; empty resets to default"}, "type": "string", "required": false},
                {"name": "ad_block_enabled", "description": {"zh": "启用基础广告规则，可另外提供规则或订阅", "en": "Enable basic ad rules with optional custom rules"}, "type": "boolean", "required": false},
                {"name": "ad_block_rules", "description": {"zh": "自定义广告规则数组", "en": "Custom ad rules"}, "type": "array", "required": false},
                {"name": "ad_block_subscriptions", "description": {"zh": "规则订阅 URL 数组", "en": "Rule subscription URLs"}, "type": "array", "required": false},
                {"name": "auto_version_bump", "description": {"zh": "是否显式采用设备已安装版本升级建议；AI 构建默认不自动改号", "en": "Explicit installed-version bump; AI builds default to exact versions"}, "type": "boolean", "required": false}
            ]
        },
        {
            "name": "create_multi_web_project",
            "description": { "zh": "创建聚合多站点的多网页应用项目（支持底部标签/卡片/抽屉等切换模式）。", "en": "Create a multi-site tabbed/card/drawer web app project." },
            "parameters": [
                { "name": "name", "description": { "zh": "应用名称", "en": "App display name" }, "type": "string", "required": true },
                { "name": "sites", "description": { "zh": "站点数组：[{name, url}, ...]", "en": "Array of site objects: [{name, url}, ...]" }, "type": "array", "required": true },
                { "name": "display_mode", "description": { "zh": "展示模式：TABS / CARDS / DRAWER（默认 TABS）", "en": "Display mode: TABS / CARDS / DRAWER" }, "type": "string", "required": false },
                { "name": "package_name", "description": { "zh": "可选 Android 包名", "en": "Optional package name" }, "type": "string", "required": false },
                { "name": "icon_path", "description": { "zh": "可选本地图标路径", "en": "Optional local icon path" }, "type": "string", "required": false },
                {"name": "browser_toolbar_enabled", "description": {"zh": "是否显示浏览器工具栏，与全屏独立", "en": "Show browser toolbar independently of fullscreen"}, "type": "boolean", "required": false},
                {"name": "enable_javascript", "description": {"zh": "是否启用 JavaScript", "en": "Enable JavaScript"}, "type": "boolean", "required": false},
                {"name": "enable_local_storage", "description": {"zh": "是否启用本地存储", "en": "Enable local storage"}, "type": "boolean", "required": false},
                {"name": "user_agent", "description": {"zh": "自定义 User-Agent，空字符串恢复默认", "en": "Custom User-Agent; empty resets to default"}, "type": "string", "required": false},
                {"name": "ad_block_enabled", "description": {"zh": "启用基础广告规则，可另外提供规则或订阅", "en": "Enable basic ad rules with optional custom rules"}, "type": "boolean", "required": false},
                {"name": "ad_block_rules", "description": {"zh": "自定义广告规则数组", "en": "Custom ad rules"}, "type": "array", "required": false},
                {"name": "ad_block_subscriptions", "description": {"zh": "规则订阅 URL 数组", "en": "Rule subscription URLs"}, "type": "array", "required": false},
                {"name": "auto_version_bump", "description": {"zh": "是否显式采用设备已安装版本升级建议；AI 构建默认不自动改号", "en": "Explicit installed-version bump; AI builds default to exact versions"}, "type": "boolean", "required": false}
            ]
        },
        {
            "name": "update_project",
            "description": { "zh": "更新已有项目的名称、网址、包名、图标、版本、方向、展示与导出参数，或刷新 HTML 源码内容。", "en": "Update an existing project's metadata, WebView/export settings, icon, or HTML source." },
            "parameters": [
                { "name": "project_id", "description": { "zh": "项目 ID", "en": "Project ID" }, "type": "number", "required": true },
                { "name": "name", "description": { "zh": "新应用名称", "en": "New app name" }, "type": "string", "required": false },
                { "name": "url", "description": { "zh": "新目标网址", "en": "New target URL" }, "type": "string", "required": false },
                { "name": "package_name", "description": { "zh": "新包名", "en": "New package name" }, "type": "string", "required": false },
                { "name": "icon_path", "description": { "zh": "新图标本地路径", "en": "New local icon path" }, "type": "string", "required": false },
                { "name": "version_name", "description": { "zh": "新版本号", "en": "New version name" }, "type": "string", "required": false },
                { "name": "version_code", "description": { "zh": "新版本码", "en": "New version code" }, "type": "number", "required": false },
                { "name": "fullscreen", "description": { "zh": "是否全屏", "en": "Fullscreen mode" }, "type": "boolean", "required": false },
                { "name": "desktop_mode", "description": { "zh": "是否桌面模式", "en": "Desktop mode" }, "type": "boolean", "required": false },
                { "name": "orientation", "description": { "zh": "屏幕方向：PORTRAIT / LANDSCAPE / AUTO", "en": "Screen orientation" }, "type": "string", "required": false },
                { "name": "landscape", "description": { "zh": "是否横屏", "en": "Landscape mode" }, "type": "boolean", "required": false },
                { "name": "ad_block_enabled", "description": { "zh": "是否开启广告拦截", "en": "Ad block enabled" }, "type": "boolean", "required": false },
                { "name": "android_tv_mode", "description": { "zh": "是否启用 Android TV 适配", "en": "Android TV mode" }, "type": "boolean", "required": false },
                { "name": "per_app_signing", "description": { "zh": "是否启用逐应用独立签名", "en": "Per-app signing" }, "type": "boolean", "required": false },
                { "name": "html_content", "description": { "zh": "HTML 项目刷新正文", "en": "Updated inline HTML content" }, "type": "string", "required": false },
                { "name": "source_dir", "description": { "zh": "HTML 项目刷新目录", "en": "Updated local HTML directory" }, "type": "string", "required": false },
                {"name": "browser_toolbar_enabled", "description": {"zh": "是否显示浏览器工具栏，与全屏独立", "en": "Show browser toolbar independently of fullscreen"}, "type": "boolean", "required": false},
                {"name": "enable_javascript", "description": {"zh": "是否启用 JavaScript", "en": "Enable JavaScript"}, "type": "boolean", "required": false},
                {"name": "enable_local_storage", "description": {"zh": "是否启用本地存储", "en": "Enable local storage"}, "type": "boolean", "required": false},
                {"name": "user_agent", "description": {"zh": "自定义 User-Agent，空字符串恢复默认", "en": "Custom User-Agent; empty resets to default"}, "type": "string", "required": false},
                {"name": "ad_block_rules", "description": {"zh": "自定义广告规则数组", "en": "Custom ad rules"}, "type": "array", "required": false},
                {"name": "ad_block_subscriptions", "description": {"zh": "规则订阅 URL 数组", "en": "Rule subscription URLs"}, "type": "array", "required": false},
                {"name": "auto_version_bump", "description": {"zh": "是否显式采用设备已安装版本升级建议；AI 构建默认不自动改号", "en": "Explicit installed-version bump; AI builds default to exact versions"}, "type": "boolean", "required": false},
                {"name": "sites", "description": {"zh": "多网页站点数组 [{name,url}]", "en": "Multi-web sites [{name,url}]"}, "type": "array", "required": false},
                {"name": "display_mode", "description": {"zh": "TABS / CARDS / DRAWER", "en": "TABS / CARDS / DRAWER"}, "type": "string", "required": false},
                {"name": "entry_file", "description": {"zh": "工程内入口相对路径", "en": "Relative entry file"}, "type": "string", "required": false},
                {"name": "css_content", "description": {"zh": "更新 styles.css，空字符串清空", "en": "Update styles.css; empty clears it"}, "type": "string", "required": false},
                {"name": "js_content", "description": {"zh": "更新 script.js，空字符串清空", "en": "Update script.js; empty clears it"}, "type": "string", "required": false},
                {"name": "category_id", "description": {"zh": "分类 ID，null 取消分类", "en": "Category ID; null clears category"}, "type": "number", "required": false}
            ]
        },
        {
            "name": "delete_project",
            "description": { "zh": "删除指定项目及其本地工程资源；默认保留内部历史 APK 与公开导出副本，可显式设置 delete_builds=true 同步清理内部历史 APK。", "en": "Delete a project and its local source assets. Internal build APKs and public exports are preserved unless delete_builds=true (internal builds only)." },
            "parameters": [
                { "name": "project_id", "description": { "zh": "项目 ID", "en": "Project ID" }, "type": "number", "required": true },
                { "name": "delete_builds", "description": { "zh": "是否同时删除该项目在内部目录的构建 APK 与记录（默认 false，不删除公开导出副本）", "en": "Also delete internal built APKs and records (default false; public exports are always preserved)" }, "type": "boolean", "required": false }
            ]
        },
        {
            "name": "preflight_build",
            "description": { "zh": "在构建 APK 前执行完整性预检与运行时检查，返回阻塞错误、警告及建议版本。", "en": "Run APK build preflight and runtime availability checks before building." },
            "parameters": [
                { "name": "project_id", "description": { "zh": "项目 ID", "en": "Project ID" }, "type": "number", "required": true }
            ]
        },
        {
            "name": "build_apk",
            "description": { "zh": "为指定项目构建独立已签名的 Android APK，默认自动原子导出到当前导出目录/WebApps/ 并返回文件路径、大小与 SHA-256。", "en": "Build a signed standalone Android APK for a project and optionally export it to configured export directory/WebApps/." },
            "parameters": [
                { "name": "project_id", "description": { "zh": "项目 ID", "en": "Project ID" }, "type": "number", "required": true },
                { "name": "version_name", "description": { "zh": "可选覆盖版本号", "en": "Optional version name override" }, "type": "string", "required": false },
                { "name": "version_code", "description": { "zh": "可选覆盖版本码", "en": "Optional version code override" }, "type": "number", "required": false },
                { "name": "package_name", "description": { "zh": "可选覆盖包名", "en": "Optional package name override" }, "type": "string", "required": false },
                { "name": "force_full_rebuild", "description": { "zh": "是否强制全量重建（默认 false）", "en": "Force full rebuild" }, "type": "boolean", "required": false },
                { "name": "export_to_public", "description": { "zh": "是否自动导出到公开下载目录（默认 true）", "en": "Export signed APK to public downloads (default true)" }, "type": "boolean", "required": false },
                {"name": "auto_version_bump", "description": {"zh": "显式采用安装版本建议，默认 false", "en": "Explicit install-aware version bump, default false"}, "type": "boolean", "required": false}
            ]
        },
        {
            "name": "build_windows_exe",
            "description": { "zh": "将已保存的 HTML/前端项目或本地网页目录导出为 Windows 独立桌面应用压缩包。", "en": "Export a saved HTML/frontend project or local web directory as a standalone Windows desktop app ZIP." },
            "parameters": [
                { "name": "project_id", "description": { "zh": "可选 HTML/前端项目 ID", "en": "Optional HTML/frontend project ID" }, "type": "number", "required": false },
                { "name": "source_dir", "description": { "zh": "可选本地网页目录（支持绝对路径或相对工作区路径）", "en": "Optional local web directory path" }, "type": "string", "required": false },
                { "name": "name", "description": { "zh": "可选应用名称", "en": "Optional app display name" }, "type": "string", "required": false },
                { "name": "icon_path", "description": { "zh": "可选本地图标路径", "en": "Optional local icon file path" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "list_builds",
            "description": { "zh": "查询指定项目或全部项目的 APK 构建历史记录与产物路径。", "en": "List APK build history for a project or across all projects." },
            "parameters": [
                { "name": "project_id", "description": { "zh": "可选项目 ID；留空返回全部最近构建", "en": "Optional project ID" }, "type": "number", "required": false },
                {"name": "limit", "description": {"zh": "每页条数，默认 20，最大 100", "en": "Page size, default 20, maximum 100"}, "type": "number", "required": false},
                {"name": "offset", "description": {"zh": "偏移量，默认 0", "en": "Offset, default 0"}, "type": "number", "required": false}
            ]
        },
        {
            "name": "export_build",
            "description": { "zh": "将已有内部构建 APK 原子发布到 Kiyori 公开导出目录。", "en": "Publish an existing built APK file into Kiyori's public export directory." },
            "parameters": [
                { "name": "apk_path", "description": { "zh": "已有 APK 文件绝对路径", "en": "Existing APK file absolute path" }, "type": "string", "required": true },
                { "name": "display_name", "description": { "zh": "可选导出文件前缀名", "en": "Optional exported file name prefix" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "manage_categories",
            "description": { "zh": "查询、创建或删除项目分类。", "en": "List, create, or delete project categories." },
            "parameters": [
                { "name": "operation", "description": { "zh": "list / create / delete", "en": "list / create / delete" }, "type": "string", "required": true },
                { "name": "name", "description": { "zh": "create 时的分类名", "en": "Category name for create" }, "type": "string", "required": false },
                { "name": "icon", "description": { "zh": "可选图标标识", "en": "Optional icon key" }, "type": "string", "required": false },
                { "name": "category_id", "description": { "zh": "delete 时的分类 ID", "en": "Category ID for delete" }, "type": "number", "required": false }
            ]
        },
        {
            "name": "open_workbench",
            "description": { "zh": "打开 Kiyori「应用工坊」界面，可选直达指定项目的构建页、编辑页或脚本扩展页（仅在用户需要手动操作界面时调用，后台打包无需打开界面）。", "en": "Open Kiyori App Studio UI, optionally jumping straight to a project's build/edit page or plugins page." },
            "parameters": [
                { "name": "project_id", "description": { "zh": "可选项目 ID", "en": "Optional project ID" }, "type": "number", "required": false },
                { "name": "page", "description": { "zh": "可选目标页：home / build / edit / aab / plugins", "en": "Optional target page: home / build / edit / aab / plugins" }, "type": "string", "required": false }
            ]
        },
        {"name": "cancel_build", "description": {"zh": "请求取消指定项目的构建，终态通过项目状态查询。", "en": "Request cancellation; inspect project status for terminal result."}, "parameters": [{"name": "project_id", "description": {"zh": "项目 ID", "en": "Project ID"}, "type": "number", "required": true}]},
        {"name": "cleanup_builds", "description": {"zh": "删除指定项目较早的内部 APK 与构建记录，默认保留最近 5 个；不删除公开导出副本。", "en": "Delete older internal APKs and records; keep latest 5 by default. Public exports are preserved."}, "parameters": [{"name": "project_id", "description": {"zh": "项目 ID", "en": "Project ID"}, "type": "number", "required": true}, {"name": "keep_count", "description": {"zh": "保留数量，默认 5；0 表示删除全部内部构建", "en": "Retain count, default 5; zero removes all internal builds"}, "type": "number", "required": false}]}
    ]
}
*/
Object.defineProperty(exports, "__esModule", { value: true });

function cleanOptions(params) {
    if (!params || typeof params !== "object" || Array.isArray(params)) return {};
    const copy = { ...params };
    for (const key in copy) {
        if (key.startsWith("__operit_")) delete copy[key];
    }
    return copy;
}

async function packagerCall(action, params) {
    return Tools.System.webPackager.request(action, cleanOptions(params));
}

exports.help = async () => ({
    schema_version: 1,
    workflow: [
        "1. 本工具全程通过后台服务运行，无需先调用 open_workbench 打开界面。",
        "2. 推荐一步打包：直接调用 pack_apk({ name, source_dir: 'workspace/my-app' }) 或传入 url / html_file / html_content / sites，自动创建或复用项目、预检、构建签名 APK 并原子导出到当前导出目录/WebApps/。",
        "3. 细粒度管理：list_projects / get_project / create_web_project / create_html_project / create_multi_web_project / update_project / delete_project / preflight_build / build_apk / cancel_build / list_builds / cleanup_builds / export_build / build_windows_exe。",
        "4. 安全与一致性：HTML 更新采用准备后切换，失败不损坏旧工程；可传入 operation_id 防断连重放；若遇到 RESULT_UNKNOWN 请先查 list_projects / list_builds 确认结果，不要盲目重放写操作。",
        "5. 排查连接状态与导出路径时可先调用 diagnose；仅当用户希望亲自在界面上安装或微调时调用 open_workbench。"
    ]
});

exports.diagnose = async () => packagerCall("diagnose", {});
exports.pack_apk = async (params) => packagerCall("pack_apk", params);
exports.list_projects = async (params) => packagerCall("list_projects", params);
exports.get_project = async (params) => packagerCall("get_project", params);
exports.create_web_project = async (params) => packagerCall("create_web_project", params);
exports.create_html_project = async (params) => packagerCall("create_html_project", params);
exports.create_multi_web_project = async (params) => packagerCall("create_multi_web_project", params);
exports.update_project = async (params) => packagerCall("update_project", params);
exports.delete_project = async (params) => packagerCall("delete_project", params);
exports.preflight_build = async (params) => packagerCall("preflight_build", params);
exports.build_apk = async (params) => packagerCall("build_apk", params);
exports.build_windows_exe = async (params) => packagerCall("build_windows_exe", params);
exports.list_builds = async (params) => packagerCall("list_builds", params);
exports.export_build = async (params) => packagerCall("export_build", params);
exports.manage_categories = async (params) => {
    const clean = cleanOptions(params);
    const op = String(clean.operation || "list").toLowerCase();
    delete clean.operation;
    if (op === "create") return packagerCall("create_category", clean);
    if (op === "delete") return packagerCall("delete_category", clean);
    return packagerCall("list_categories", clean);
};
exports.open_workbench = async (params) => packagerCall("open_workbench", params);
exports.main = exports.help;

exports.cancel_build = async (params) => packagerCall("cancel_build", params);
exports.cleanup_builds = async (params) => packagerCall("cleanup_builds", params);
