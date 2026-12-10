"use strict";
/* METADATA
{
    "name": "web_packager",
    "api_version": "1.0.0",
    "display_name": {
        "zh": "网页打包工作台",
        "en": "Kiyori Web Packager"
    },
    "description": {
        "zh": "与 Kiyori 工具箱「网页打包」共用唯一项目库、独立签名器与 APK/Windows 构建引擎：查询与管理项目、创建网址/多网页/本地或内联 HTML 应用、修改配置、执行构建预检、打包已签名 Android APK 并自动导出到公开下载目录、导出 Windows 桌面应用，以及直达工作台界面。",
        "en": "Collaborate with Kiyori's built-in Web Packager workbench: list/inspect/create/update/delete web, multi-web, and HTML apps, run build preflight checks, compile signed standalone Android APKs and export them to public downloads, export Windows desktop apps, and open the workbench UI."
    },
    "enabledByDefault": true,
    "category": "Development",
    "tools": [
        {
            "name": "help",
            "description": { "zh": "阅读网页打包工作台操作说明与完整工作流。", "en": "Read workflow instructions and capabilities for Kiyori Web Packager." },
            "parameters": []
        },
        {
            "name": "list_projects",
            "description": { "zh": "列出网页打包工作台中的所有项目、分类及当前构建状态，支持按关键词、类型或分类筛选。", "en": "List saved packaging projects, categories, and active build phases with optional filtering." },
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
            "description": { "zh": "创建一个单网址打包项目（自动补全 https://，可配置包名、图标、全屏、桌面版、横屏、广告拦截与版本）。", "en": "Create a single-URL web app project with optional package name, icon, display, and version settings." },
            "parameters": [
                { "name": "name", "description": { "zh": "应用名称", "en": "App display name" }, "type": "string", "required": true },
                { "name": "url", "description": { "zh": "目标网址", "en": "Target URL" }, "type": "string", "required": true },
                { "name": "package_name", "description": { "zh": "可选 Android 包名（例如 com.example.myapp）", "en": "Optional Android package name" }, "type": "string", "required": false },
                { "name": "icon_path", "description": { "zh": "可选本地图标绝对路径", "en": "Optional local icon file path" }, "type": "string", "required": false },
                { "name": "category_id", "description": { "zh": "可选分类 ID", "en": "Optional category ID" }, "type": "number", "required": false },
                { "name": "fullscreen", "description": { "zh": "是否启用全屏模式（默认 true）", "en": "Enable fullscreen mode" }, "type": "boolean", "required": false },
                { "name": "hide_toolbar", "description": { "zh": "是否隐藏顶部浏览器工具栏（默认 true）", "en": "Hide browser toolbar" }, "type": "boolean", "required": false },
                { "name": "desktop_mode", "description": { "zh": "是否启用桌面版 UA（默认 false）", "en": "Enable desktop mode" }, "type": "boolean", "required": false },
                { "name": "landscape", "description": { "zh": "是否锁定横屏（默认 false）", "en": "Enable landscape orientation" }, "type": "boolean", "required": false },
                { "name": "ad_block_enabled", "description": { "zh": "是否开启广告拦截（默认 false）", "en": "Enable ad blocker" }, "type": "boolean", "required": false },
                { "name": "user_agent", "description": { "zh": "可选自定义 User-Agent", "en": "Optional custom User-Agent" }, "type": "string", "required": false },
                { "name": "version_name", "description": { "zh": "版本号字符串，默认 1.0.0", "en": "Version name, default 1.0.0" }, "type": "string", "required": false },
                { "name": "version_code", "description": { "zh": "版本整数编码，默认 1", "en": "Version code, default 1" }, "type": "number", "required": false }
            ]
        },
        {
            "name": "create_html_project",
            "description": { "zh": "创建离线 HTML 应用项目：支持传入本地目录 source_dir、单个 html_file，或直接传入内联 html_content / css_content / js_content 一步落盘成项目。", "en": "Create an offline HTML app project from a local source_dir, html_file, or inline html_content/css_content/js_content." },
            "parameters": [
                { "name": "name", "description": { "zh": "应用名称", "en": "App display name" }, "type": "string", "required": true },
                { "name": "source_dir", "description": { "zh": "可选本地网页工程目录绝对路径", "en": "Optional local web project directory path" }, "type": "string", "required": false },
                { "name": "html_file", "description": { "zh": "可选单个本地 HTML 文件绝对路径", "en": "Optional local HTML file path" }, "type": "string", "required": false },
                { "name": "html_content", "description": { "zh": "可选直接内联写入的 HTML 正文", "en": "Optional inline HTML source" }, "type": "string", "required": false },
                { "name": "css_content", "description": { "zh": "可选附带的 styles.css 内容", "en": "Optional inline styles.css content" }, "type": "string", "required": false },
                { "name": "js_content", "description": { "zh": "可选附带的 script.js 内容", "en": "Optional inline script.js content" }, "type": "string", "required": false },
                { "name": "entry_file", "description": { "zh": "入口文件名，默认 index.html", "en": "Entry HTML filename, default index.html" }, "type": "string", "required": false },
                { "name": "package_name", "description": { "zh": "可选 Android 包名", "en": "Optional Android package name" }, "type": "string", "required": false },
                { "name": "icon_path", "description": { "zh": "可选本地图标路径", "en": "Optional local icon file path" }, "type": "string", "required": false },
                { "name": "fullscreen", "description": { "zh": "是否全屏（默认 true）", "en": "Fullscreen mode" }, "type": "boolean", "required": false },
                { "name": "landscape", "description": { "zh": "是否横屏（默认 false）", "en": "Landscape orientation" }, "type": "boolean", "required": false },
                { "name": "version_name", "description": { "zh": "版本号，默认 1.0.0", "en": "Version name" }, "type": "string", "required": false },
                { "name": "version_code", "description": { "zh": "版本码，默认 1", "en": "Version code" }, "type": "number", "required": false }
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
                { "name": "icon_path", "description": { "zh": "可选本地图标路径", "en": "Optional local icon path" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "update_project",
            "description": { "zh": "更新已有项目的名称、网址、包名、图标、版本、展示与导出参数，或刷新 HTML 源码内容。", "en": "Update an existing project's metadata, WebView/export settings, icon, or HTML source." },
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
                { "name": "landscape", "description": { "zh": "是否横屏", "en": "Landscape mode" }, "type": "boolean", "required": false },
                { "name": "ad_block_enabled", "description": { "zh": "是否开启广告拦截", "en": "Ad block enabled" }, "type": "boolean", "required": false },
                { "name": "android_tv_mode", "description": { "zh": "是否启用 Android TV 适配", "en": "Android TV mode" }, "type": "boolean", "required": false },
                { "name": "per_app_signing", "description": { "zh": "是否启用逐应用独立签名", "en": "Per-app signing" }, "type": "boolean", "required": false },
                { "name": "html_content", "description": { "zh": "HTML 项目刷新正文", "en": "Updated inline HTML content" }, "type": "string", "required": false },
                { "name": "source_dir", "description": { "zh": "HTML 项目刷新目录", "en": "Updated local HTML directory" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "delete_project",
            "description": { "zh": "删除指定项目及其本地工程资源。", "en": "Delete a project and clean up its local assets." },
            "parameters": [
                { "name": "project_id", "description": { "zh": "项目 ID", "en": "Project ID" }, "type": "number", "required": true }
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
            "description": { "zh": "为指定项目构建独立已签名的 Android APK，默认自动原子导出到 Download/Kiyori/WebApps/ 并返回文件路径、大小与 SHA-256。", "en": "Build a signed standalone Android APK for a project and optionally export it to Download/Kiyori/WebApps/." },
            "parameters": [
                { "name": "project_id", "description": { "zh": "项目 ID", "en": "Project ID" }, "type": "number", "required": true },
                { "name": "version_name", "description": { "zh": "可选覆盖版本号", "en": "Optional version name override" }, "type": "string", "required": false },
                { "name": "version_code", "description": { "zh": "可选覆盖版本码", "en": "Optional version code override" }, "type": "number", "required": false },
                { "name": "package_name", "description": { "zh": "可选覆盖包名", "en": "Optional package name override" }, "type": "string", "required": false },
                { "name": "force_full_rebuild", "description": { "zh": "是否强制全量重建（默认 false）", "en": "Force full rebuild" }, "type": "boolean", "required": false },
                { "name": "export_to_public", "description": { "zh": "是否自动导出到公开下载目录（默认 true）", "en": "Export signed APK to public downloads (default true)" }, "type": "boolean", "required": false }
            ]
        },
        {
            "name": "build_windows_exe",
            "description": { "zh": "将已保存的 HTML/前端项目或本地网页目录导出为 Windows 独立桌面应用压缩包。", "en": "Export a saved HTML/frontend project or local web directory as a standalone Windows desktop app ZIP." },
            "parameters": [
                { "name": "project_id", "description": { "zh": "可选 HTML/前端项目 ID", "en": "Optional HTML/frontend project ID" }, "type": "number", "required": false },
                { "name": "source_dir", "description": { "zh": "可选本地网页目录绝对路径", "en": "Optional local web directory path" }, "type": "string", "required": false },
                { "name": "name", "description": { "zh": "可选应用名称", "en": "Optional app display name" }, "type": "string", "required": false },
                { "name": "icon_path", "description": { "zh": "可选本地图标路径", "en": "Optional local icon file path" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "list_builds",
            "description": { "zh": "查询指定项目或全部项目的 APK 构建历史记录与产物路径。", "en": "List APK build history for a project or across all projects." },
            "parameters": [
                { "name": "project_id", "description": { "zh": "可选项目 ID；留空返回全部最近构建", "en": "Optional project ID" }, "type": "number", "required": false }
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
            "description": { "zh": "打开 Kiyori「网页打包」工作台界面，可选直达指定项目的构建页或编辑页。", "en": "Open the Kiyori Web Packager workbench UI, optionally jumping straight to a project's build or edit page." },
            "parameters": [
                { "name": "project_id", "description": { "zh": "可选项目 ID", "en": "Optional project ID" }, "type": "number", "required": false },
                { "name": "page", "description": { "zh": "可选目标页：home / build / edit / aab", "en": "Optional target page: home / build / edit / aab" }, "type": "string", "required": false }
            ]
        }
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
        "1. 先调用 list_projects 或 get_project 查看已有网页打包项目、分类与构建历史。",
        "2. 创建新应用：网址用 create_web_project，离线单页/多文件 HTML 用 create_html_project（可直接传内联 html_content 或本地 source_dir/html_file），多站点聚合用 create_multi_web_project。",
        "3. 构建前建议先调用 preflight_build 检查包名、版本与运行时前提；确认无误后调用 build_apk 打包签名 APK（默认自动导出到 Download/Kiyori/WebApps/）。",
        "4. 如需桌面端产物，对 HTML/前端项目或本地网页目录调用 build_windows_exe；如需用户在界面中继续精细调整或点击安装，调用 open_workbench。"
    ]
});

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
