<div align="center">
  <img src="apps/android/src/main/assets/logo.svg" width="128" height="128" alt="Kiyori logo">
  <h1>Kiyori</h1>
  <p><strong>A shared Android workspace for people and AI</strong></p>
  <p>People and AI working in the same environment to understand information, use tools, and complete tasks.</p>
  <p>AI Chat · Terminal · Browser · Player · Files · Extensible Workflows</p>
  <p>
    <a href="#getting-started">Get started</a> ·
    <a href="#core-capabilities">Capabilities</a> ·
    <a href="docs/user-guide/project_overview.md">Project tour (中文)</a> ·
    <a href="#building-from-source">Build from source</a> ·
    <a href="docs/README.md">Documentation</a> ·
    <a href="https://github.com/Kiyori-CN/Kiyori/issues">Issues</a> ·
    <a href="README.md">简体中文</a>
  </p>
  <p>
    <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84" alt="Android 8.0 or later">
    <img src="https://img.shields.io/badge/ABI-arm64--v8a-1E88E5" alt="ARM64 architecture">
    <img src="https://img.shields.io/badge/status-in_development-D97706" alt="In development, no stable release">
    <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0--or--later-555555" alt="GPL v3 or later"></a>
  </p>
</div>

## On-device screenshots

Android screenshots provided by the author on 2026-10-17, with only the top system status bar removed. They show the captured interface; the exact APK/source baseline was not supplied. They do not establish feature parity across platforms or acceptance of the current build. Click an image to view the full-size copy.

<p align="center">
  <a href="docs/assets/screenshots/android-2026-10-17/home.png"><img src="docs/assets/screenshots/android-2026-10-17/home.png" width="30%" alt="Home"></a>
  <a href="docs/assets/screenshots/android-2026-10-17/ai-chat.png"><img src="docs/assets/screenshots/android-2026-10-17/ai-chat.png" width="30%" alt="AI chat"></a>
  <a href="docs/assets/screenshots/android-2026-10-17/browser.png"><img src="docs/assets/screenshots/android-2026-10-17/browser.png" width="30%" alt="Browser"></a>
</p>

<p align="center">
  <a href="docs/assets/screenshots/android-2026-10-17/toolbox.png"><img src="docs/assets/screenshots/android-2026-10-17/toolbox.png" width="30%" alt="Toolbox"></a>
  <a href="docs/assets/screenshots/android-2026-10-17/files-dual-pane.png"><img src="docs/assets/screenshots/android-2026-10-17/files-dual-pane.png" width="30%" alt="Dual-pane files"></a>
  <a href="docs/assets/screenshots/android-2026-10-17/extensions.png"><img src="docs/assets/screenshots/android-2026-10-17/extensions.png" width="30%" alt="AI extensions"></a>
</p>

Home · AI chat · Browser / Toolbox · Dual-pane files · AI extensions. The browser displays the third-party GoTab page; the AI answer is model output rather than a capability guarantee. [All nine screenshots and entry guide (中文)](docs/user-guide/interface_gallery.md).


> This repository is the sole **Kiyori main project**, focused on Android with Kotlin / Jetpack Compose and the existing Rust/JNI core. Flutter and other product-platform integrations have been retired; see the [architecture decision](docs/doc-src/decisions/0009_android_focus_and_flutter_retirement.md). Identify the origin, signature and data of an existing `com.kiyori` installation before installing; see the [installation contract](docs/doc-src/dev-core/android_installation.md).

**Kiyori connects AI chat, browsing, a terminal, files, documents, and media in a workspace where people can observe and control real tasks.** The product focuses on Android, including native experiences on phones, tablets, foldables, and different window sizes.

We want you to be able to set a goal on your phone, investigate and plan with AI, work with real web pages, commands, and files, and inspect both the process and the result. Think of the intended interaction as "Codex on a phone": collaboration organized around tasks, connecting discussion, action, and artifacts, with the experience designed for Android touch input, permissions, storage, and application lifecycles.

**AGI is a long-term research direction.** Kiyori builds on Operit and other open-source foundations. Android has the working AI, browser, terminal, file, and media environment; future development focuses on Android capabilities, stability, and usability. The [project tour (中文)](docs/user-guide/project_overview.md) explains representative tasks, upstream boundaries, and verification limits.

> [!IMPORTANT]
> **There is no stable release yet.** The [internal pre-release](https://github.com/Kiyori-CN/Kiyori/releases/tag/v0.1.0-internal) has historical records of Android ARM64 Debug native and hybrid APKs for `com.kiyori / 0.1.0 / 1`; this change does not update remote assets. Current source builds native only. Follow the release instructions and verify the native package for a first evaluation; historical hybrid packages correspond to earlier transitional source. Check the matching checksum and corresponding-source notes. Building from source is also supported. Kiyori applications and companion APKs keep development version `0.1.0 / 1`; use SHA-256 to distinguish builds. Verify the package, signature and digest before installation. The main app cannot normally downgrade from `versionCode 45` to `1`, and current source includes the accessibility service without a companion installation. Disable the old service, enable the Kiyori service in system settings, and select built-in accessibility mode in Permissions. Historical Desktop updates may require reinstallation; see the [installation restrictions](docs/doc-src/dev-core/android_installation.md). Uninstalling deletes the corresponding app's private data, so first make a recoverable backup. Implementation, automated checks, physical-device behavior, and release readiness are evaluated separately. See the [development plans](docs/TODO/README.md) for each workstream.

## Contents

- [On-device screenshots](#on-device-screenshots)
- [Project vision](#project-vision)
- [How people and AI collaborate](#how-people-and-ai-collaborate)
- [Capability overview](#capability-overview)
- [Core capabilities](#core-capabilities)
- [Current status](#current-status)
- [Getting started](#getting-started)
- [Configuring models and extensions](#configuring-models-and-extensions)
- [Building from source](#building-from-source)
- [Architecture and repository guide](#architecture-and-repository-guide)
- [Data, privacy, and permissions](#data-privacy-and-permissions)
- [Frequently asked questions](#frequently-asked-questions)
- [Documentation and contributing](#documentation-and-contributing)
- [Upstream, acknowledgments, and license](#upstream-acknowledgments-and-license)

## Project vision

Phones already support much of our reading, communication, creation, and file handling. Kiyori aims to connect that work into collaborative tasks: people establish goals, exercise judgment, and make important decisions; AI contributes understanding, reasoning, and execution; the application supplies a real environment that both can observe and use.

Development follows five directions:

1. **Move from conversation to tasks.** Connect model responses to web interaction, code execution, file processing, and media tools so that work can produce actual artifacts.
2. **Share the working environment.** Use shared browser sessions, visible terminals, explicit working directories, and common tool entry points to maintain context and let people inspect and continue the work.
3. **Keep execution observable and under control.** Make tool calls, output, errors, and final states inspectable, with authorization appropriate to the operation's risk.
4. **Keep models and capabilities open.** Support cloud models, self-hosted services, on-device inference, scripts, ToolPkg, Skill, MCP, and workflows so that different tasks can use suitable capabilities.
5. **Design for real Android use.** Account for touch interaction, system permissions, application lifecycles, network conditions, file access, and resource consumption.

The complete Android application currently uses the native product shell, shared browser, and existing AI runtime.
Kotlin / Jetpack Compose remains the long-term native interface and Android application layer.
The existing Rust protocol and algorithm core remains behind JNI, with each state owner retained.
See the [Android architecture decision](docs/doc-src/decisions/0009_android_focus_and_flutter_retirement.md).

## How people and AI collaborate

A typical collaboration has five stages:

1. **Define the goal.** Describe the problem, completion criteria, and permitted scope. Supply context through chat, characters and prompts, attachments, and a workspace.
2. **Understand the situation.** Open pages, select files, and add background. Use page snapshots, file reading, search, and memory retrieval to establish the task's evidence.
3. **Work together.** Review important actions and handle authorization. AI uses browser tools, visible terminals, the code runner, extensions, or workflows; you can participate manually as needed.
4. **Inspect the result.** Check page changes, command output, and generated files in the browser, terminal, file manager, and player. Review execution records in Conversation Details.
5. **Iterate.** Refine requirements and adjust tools. Keep useful context and artifacts in chat history, workspaces, memory, downloads, or exported files.

**Shared state is the most direct foundation for collaboration today.** Manual browsing and AI browser tools use one Browser Runtime and real WebView sessions. Terminal execution through the code runner uses a visible PTY session. The file manager and AI file tools reuse existing file capabilities. Media discovered in the browser can be handed to the shared player or download manager.

### Tasks to start with

These examples illustrate how to organize a task. Configure the relevant models, tools, and permissions first. Results depend on the model, website restrictions, file formats, and device environment.

**Research** · Browser, search, AI chat, file tools

> Compare the technical approaches on these pages, keep the sources, and save the findings in the selected working directory.

**Mobile development** · Workspace, file tools, terminal, code runner

> Read this project, explain its entry point, edit the specified file, and run the project's existing checks in the terminal.

**File organization** · File manager, AI tools, operation authorization

> Propose a plan for organizing these files, rename them after confirmation, and produce a change list.

**Media processing** · File manager, FFmpeg tools, player

> Inspect this video's metadata, process it with the configured media tools, and open the output for review.

**Repeated work** · Workflows, scripts, ToolPkg, conversations and logs

> Turn these verified processing steps into a workflow and retain its execution results.

Android storage and the Ubuntu filesystem have different paths and permissions. Moving files between environments requires an actually supported copy or mount path.

## Capability overview

- **[AI chat](#ai-conversations-models-and-memory):** Multiple providers and protocols, streaming, thinking mode, character cards, attachments, speech, and tool calls. Start in AI Home or AI assistant settings.
- **[Browser](#browser-and-web-collaboration):** Windows, bookmarks, history, search, session restoration, site settings, ad blocking, and page tools. Open Browser or the Minus-One page.
- **[Terminal and code](#terminal-code-execution-and-remote-development):** Ubuntu/PRoot, visible sessions, multiple languages, and SSH. Use Toolbox, the code runner, and relevant extensions.
- **[Files and workspaces](#file-management-and-project-workspaces):** Directories, tabs and panes, search, authorized file tools, workspace binding, and project rules. Open Files or a conversation workspace.
- **[Media and downloads](#player-downloads-and-media-processing):** Discovery, downloads, mpv, subtitles, queues, Anime4K, floating playback, and FFmpeg tools. Browser, Downloads, and the player connect these entry points.
- **[Music, documents, and Bilibili](#music-documents-and-bilibili):** Music search and lyrics, text/code editing and ebook reading, video/anime/film browsing, plus built-in image editing/generation, multi-track video editing, and a local question bank. Open them in Toolbox; they reuse the existing player, accounts and downloads.
- **[Memory and automation](#extensions-tools-and-workflows):** Memory spaces, documents and graphs, retrieval, visual workflows, and background scheduling. Open Memory or Workflows in the AI menu.
- **[Extensions](#extensions-tools-and-workflows):** JavaScript/TypeScript, ToolPkg, Skill, MCP, marketplaces, environment variables, and tool authorization. Manage them through Extensions and Toolbox.
- **[Device and connections](#android-capabilities-and-cross-device-connections):** Central permissions, Android automation, Shizuku/Root, app proxy, HTTP, and remote extensions. Use Settings and the relevant enabled tools.

## Core capabilities

### AI conversations, models, and memory

AI is the entry point for discussing and coordinating a task. Configure models, characters, and tools for different uses, attach relevant content or bind a workspace, and inspect execution as it happens.

- **Model choice:** Connect providers such as OpenAI, Anthropic, Google, DeepSeek, and Qwen, as well as compatible services and custom endpoints. The provider and protocol configuration jointly determine supported combinations.
- **Interaction and presentation:** Streaming output, thinking mode, Markdown, code, and mathematical notation. Attachment understanding and speech depend on the selected model and service configuration.
- **Characters and context:** Character cards, user preferences, prompts, history management, context compaction, and workspace rules supply ongoing task context.
- **Memory management:** Memory spaces, document import, search, and relationship graphs organize reusable information. Retrieval quality depends on the content and configuration.
- **Execution records:** Conversation Details exposes locally recorded requests, tools, errors, revisions, and final states, with diagnostic export.
- In a standard single-character chat, open **Conversation Details → Tasks** to [run a plan step by step](docs/user-guide/getting_started.md#分步执行对话任务). You review each step by default. Opt into bounded automation to check specified equations against native Responses tool receipts. Check existing results before resuming interrupted work.
- **Usage statistics:** Inspect context usage, request speed, tokens, caching and data coverage, distinguishing local estimates from provider reports. See the [conversation statistics guide](docs/user-guide/getting_started.md#查看对话数据统计) for definitions and steps.
- **Failure and recovery:** Request failures and unknown submission states remain visible. Protocols that support continuation follow their specific execution contracts; unconditional resumption is not promised for every service.

Reasoning quality, tool selection, and execution success depend on the actual model and environment. Kiyori provides the runtime and collaboration environment; model judgments still require review.

### Browser and web collaboration

The browser is both an everyday browsing interface and a real environment that AI can operate.

- **Everyday browsing:** Multiple windows, bookmarks, history, search engines, custom or blank home pages, and configurable ordinary-session restoration.
- **Page experience:** Per-site settings, text zoom, forced zoom, desktop/mobile access settings, context actions for links and media, and fullscreen image viewing.
- **Content management:** Ad subscriptions, custom URL and element rules, an ad-marking workbench, userscripts, and the Browser Plugin Center, including AI-assisted development of compatible `.kbx` page extensions.
- **Page tools:** Navigation, snapshots, screenshots, clicks, typing, form filling, option selection, file upload, window operations, and inspection of source, console messages, and network resources.
- **Session continuity:** Human interaction and AI tools share WebSession state and operate on the same actual page.
- **Website identity:** Ordinary/incognito Profile boundaries, website password management, and a built-in plugin for manually reading the current page's cookies.

Browser tools implement a defined API subset, not the full desktop Playwright API. Ad rules and userscripts also have specific compatibility boundaries. Chrome extensions are not a general installable plugin format here.

See the [browser contract](docs/doc-src/contracts/browser.md) and [browser extension platform](docs/doc-src/architecture/browser_plugin_platform.md).

### Terminal, code execution, and remote development

Kiyori integrates an Ubuntu terminal through [KiyoriTerminalCore](https://github.com/Kiyori-CN/KiyoriTerminalCore), providing a foundation for command execution and mobile development.

- **Real terminal sessions:** Ubuntu/PRoot, session management, visible commands and output, execution state, and exit codes.
- **Multiple languages:** The code runner provides source-string and file entry points for JavaScript, Python, Ruby, Go, Rust, C, and C++. JavaScript has separate ES5 and Node.js paths.
- **Environment preparation:** Prepare runtimes and compilers through the relevant tool screens, then check the actual environment before execution. Python and Node packages use their own persistent environments.
- **Collaboration:** AI terminal execution can appear in a visible session so that you can inspect commands, output, and the working directory, then continue working on the project.
- **Remote access:** Connect configured targets through SSH, remote Kiyori, Windows companion tools, and other extensions.

An identity inside Ubuntu is not Android system Root. `super_admin:terminal` operates in Ubuntu/PRoot; `super_admin:shell` targets Android Shell/Root and requires actual device authorization.

See [platform, storage, and terminal contracts](docs/doc-src/contracts/platform_storage.md) and the [code-runner workstream](docs/TODO/code_runner_terminal_toolchain/index.md).

### File management and project workspaces

The file manager provides two-pane browsing, search, selection, copying, moving, a recycle bin, ZIP operations,
bookmarks, and local previews. Each pane retains its own directory and selection; returning from Settings or
minimizing within the app preserves the current session. Display preferences and history are managed in the
corresponding settings. Available operations differ between Android storage, Ubuntu, SAF, and network
directories, so confirm the actual capabilities before relying on them.

Binding an AI conversation to a directory lets its file tools use that workspace. Project rules retain the
`AGENT.md` / `AGENTS.md` and `.operit/config.json` contracts. Configure the default output directory under
**Settings → AI assistant → AI artifact save location**. Changing the default does not move existing files,
rebind workspaces, or change terminal sessions.

See the [files and workspaces guide](docs/user-guide/files_and_workspaces.md) for operations, search limits,
conflict handling, and paths across environments.

### Player, downloads, and media processing

Media capabilities span discovery, saving, playback, and tool-based processing.

- **Resource discovery:** The browser catalogs video, audio, images, scripts, and other page resources, deriving media candidates from actual page and request evidence.
- **Download management:** An internal engine and an Android system-download entry point, task state, filtering, sorting, concurrency configuration, and batch actions. Removing a record and deleting its file are different operations.
- **New downloads:** Create tasks from links and choose naming, destination and download engine. System tasks are managed in Android's download manager.
- **mpv player:** Local and network media, queues, subtitles, playback speed, gestures, rotation, floating/fullscreen presentation, and Anime4K shader settings.
- **Cache policies:** Data Saver, Smart Balanced, Smooth Priority, and Full Cache. Full Cache applies only to eligible media and is a session cache.
- **Media tools:** Use the FFmpeg extension for supported metadata, transcoding, and processing operations, then inspect the result with the player or file manager.

**Playback caching is not offline downloading.** Playback and processing also depend on source access, encoding, device decoding capabilities, and configuration. Resource discovery does not guarantee access to every site's content. Respect source-site rules and content rights when using media tools.

See the [network and media guide](docs/user-guide/network_and_media.md) and [media/download contracts](docs/doc-src/contracts/media_downloads.md).

### Music, documents, and Bilibili

Toolbox includes these integrated entry points. Their guides describe specific capabilities and device-verification boundaries:

- **[Music player](docs/user-guide/music_player.md)**: Search, local library, lists, queues, lyrics and downloads; the AI music assistant uses the same workspace. Online playback requires an imported and enabled compatible source; the source determines service availability and quality.
- **[Document workbench](docs/user-guide/document_workbench.md)**: Text/code editing, TXT/EPUB reading, PDF and Office viewing, drafts and AI revisions. Viewing and editing vary by format; advanced office processing requires its runtime.
- **[Bilibili](docs/user-guide/bilibili_library.md)**: Recommendations, trending, anime, films, personal content, comments, media and subtitle downloads. It shares the settings account, player and download manager; membership, region and DRM restrictions come from the platform.
- **[Standalone anime](docs/user-guide/kazumi_anime.md)**: Index, schedule, collections, rule-source search and episodes, viewing history and downloads. It reuses the shared browser, player and download manager. Source availability, challenges and media access depend on the site; backup and sync require separate configuration.
- **Creation, reading, and study workbenches**: Toolbox also integrates **[Legado MD3 Reading](docs/doc-src/contracts/legado_md3_reading.md)**, **[Unified Image Editor](docs/doc-src/contracts/image_processing.md)**, **[Local Image Generation](docs/doc-src/architecture/nightmare_mobile.md)**, **[Multi-Track Media Studio](docs/doc-src/contracts/toolbox_workbench.md#剪辑)**, and a **[Universal & Medical Question Bank](docs/doc-src/contracts/toolbox_workbench.md)** (linked specifications are in Chinese), sharing the document workspace, player, and AI assistant.

### Extensions, tools, and workflows

Extensions allow capabilities to be combined for a task without putting every feature directly into the Android application.

The **office document suite** creates and edits Word, Excel, PowerPoint, and PDF files. The AI can read paginated
preview images directly, revise formulas, images, and charts in a paper by anchor, or append native elements to an
existing deck and adjust styles, grouping, and basic animation transitions. See the
[office suite guide](docs/user-guide/extensions.md#办公文档套件) for how to enable it, its environment requirements,
and its acceptance boundaries.

| Type | Purpose and documentation |
| --- | --- |
| **Scripts** | Provide tools through JavaScript and host APIs; TypeScript can be used for development. See [script development](docs/SCRIPT_DEV_GUIDE.md). |
| **ToolPkg** | Organize tools, resources, configuration, and supported host UI extensions in structured packages. See [ToolPkg format](docs/TOOLPKG_FORMAT_GUIDE.md). |
| **Skill** | Import and manage reusable skill instructions and resources. See the [extension guide](docs/user-guide/extensions.md). |
| **MCP** | Connect configured MCP services and use their tools. See the [extension runtime contract](docs/doc-src/contracts/extensions_workspace.md). |
| **Workflows** | Organize triggers and processing steps as nodes, with manual execution and existing scheduling entry points. See the [workflow implementation](apps/android/src/main/java/com/kiyori/runtime/workflows). |

Bundled tools cover search, academic retrieval, code, files, media, system operations, and remote connections. See the [production package list](tools/example_packages/packages_whitelist.txt) and [extension examples](extensions/README.md). Bundled does not mean enabled by default or that every external service has already been configured.

OpenAI Search, Brave Search, and academic tools use their own configuration. The Bilibili toolkit provides read-only retrieval, content export, and media processing, sharing the Bilibili account in Settings by default. See the [extension guide](docs/user-guide/extensions.md) for configuration, category filtering and save-conflict handling.

Workflow scheduling uses Android background execution mechanisms. Battery optimization, background restrictions, and device state affect execution; it should not be relied on for precise real-time timing.

### Android capabilities and cross-device connections

- Use central permission management to inspect access needed for files, notifications, the microphone, overlays, accessibility, and other functions.
- Access device capabilities through enabled automation and system tools. Shizuku, Root, and virtual-display capabilities have separate environment requirements.
- Configure application-level routing and optional system VPN for Kiyori's AI, browsing, downloads, player, and tool requests, with Rule, Global, and Direct modes.
- Manage account security, hardware-key device bindings, active sessions, and activation-code module entitlements via **[Kiyori Account & Device Licensing](docs/user-guide/kiyori_account.md)** (Settings → My Account or the web account portal); see the [account & entitlement contract](docs/doc-src/contracts/kiyori_account.md) (in Chinese).
- Connect other interfaces or devices through WebChat, external HTTP chat, and remote extensions, managing access tokens and network reachability through their respective settings.

These entry points require explicit configuration and permissions. The app-level proxy affects only Kiyori's own traffic by default; system VPN requires explicit Android VPN consent before enabling, as detailed in the [network proxy contract](docs/doc-src/contracts/network_proxy.md) (in Chinese).

## Current status

Use this overview to choose how to try the project. The [development plans](docs/TODO/README.md) retain detailed implementation and acceptance evidence.

| Scope | Current position |
| --- | --- |
| **Implemented foundations** | AI chat and tools, shared browser, terminal, file manager, video and music, document workbench, Bilibili, downloads, memory, extensions, workflows |
| **User preparation required** | Model services and keys, on-device models, terminal toolchains, extension variables, remote services, permissions |
| **Continuing development** | Task collaboration across modules, file operations and recovery across environments, and format/service compatibility and device experience in integrated domains |
| **Android focus** | Native Kotlin/Compose and existing Rust/JNI remain maintained; Flutter and other product platforms are retired. See the [workstream](docs/TODO/android_focus/index.md) for implementation and verification |
| **Separate acceptance** | Physical touch interaction, OEM behavior, long-running use, network services, model compatibility, performance |
| **Not provided yet** | A public production release channel or a completion guarantee across all devices and services |

The toolbox brings together the document workbench, built-in utilities, and tools registered by enabled extensions. Each tool still requires its own configuration. Collaboration examples and ambitions in this README do not substitute for end-to-end acceptance. Workstreams marked `verification_pending` still require their specified device or external-environment checks.

## Getting started

### 1. Check the device and installation path

| Item | Requirement or description |
| --- | --- |
| Android | Android 8.0 / API 26 or later |
| CPU architecture | The APK currently includes only `arm64-v8a` |
| Application ID | `com.kiyori` |
| Version | See the download notes, [build configuration](apps/android/build.gradle.kts), and actual APK. |
| Storage | Reserve space for the APK, terminal environment, models, workspaces, and downloads; requirements vary with usage |
| Acquisition | Choose the native Debug APK for a first evaluation; current source builds native only, while historical hybrid packages correspond to the retired route. Download from the [internal pre-release](https://github.com/Kiyori-CN/Kiyori/releases/tag/v0.1.0-internal), or build from source below; verify the version, signature and backup before installation |

The current APK does not target devices or emulators that support only 32-bit ARM or x86/x86_64. Kiyori and Operit have different application IDs and can be installed as independent apps. Data migration requires explicit import.

### 2. Complete first-run setup

1. Install the development APK and read the introduction, User Agreement, and Privacy Policy.
2. Select permissions as needed. You can enter without granting them and return to **Settings → More Features → Permissions Management** later.
3. Open Browser from the bottom navigation. Choose a custom URL or blank page under **Settings → Browser → Home Page** when needed.
4. Open AI Home, configure the provider, protocol, model, endpoint, and API key, then send a short message to verify the setup.
5. Select a working directory for file or project tasks. Before code execution, prepare the terminal environment and required toolchains.
6. Configure and enable the packages you need in Extensions, then try one task with a clearly bounded scope.

The introduction can be reviewed again from Settings without resetting existing data or first-run completion. See the [first-use guide](docs/user-guide/getting_started.md#首次进入).

Browsing does not require a model subscription or configuration; AI Home can also be opened without a key. Cloud models, speech, search, and remote tools may have separate charges under their providers' terms.

### 3. Learn the navigation

```text
Software Home area
├── Left: Minus-One page, bookmarks, history, and downloads
├── Center: Software Home
└── Right: AI Home, conversations, models, and tools

Bottom navigation
├── Software Home
├── Browser
├── Toolbox
├── Files
└── Settings

AI page menu
├── Extensions / Toolbox / Workflows
├── Conversations and memory
└── AI assistant settings and related entry points
```

The third bottom tab and the AI menu open the same toolbox. Tool preferences are under Settings → Toolbox. See the [toolbox guide](docs/user-guide/toolbox.md).

AI Home and AI top-level pages show the menu; deeper pages follow their Back chain. Settings opened from Browser or AI retains that source and returns to the original page or AI route when closed. See the [first-use guide](docs/user-guide/getting_started.md).

## Configuring models and extensions

### Choose where the model runs

| Mode | Use case and preparation |
| --- | --- |
| **Cloud provider** | Hosted models for conversations and tool tasks. Prepare an account, API key, model name, endpoint, and the correct protocol. |
| **Compatible API** | An existing gateway or custom endpoint. Confirm the service's actual protocol, authentication, and model capabilities. |
| **Self-hosted** | Ollama, LM Studio, or another local service. Prepare a phone-reachable address, model, and required authentication. |
| **On-device** | Compatible models through MNN or llama.cpp. Prepare model files in the matching format and sufficient device resources. |

**Provider and protocol are separate choices.** The project supports OpenAI Chat Completions, OpenAI Responses, Anthropic Messages, and native paths for Google and on-device engines. Not every provider supports every protocol. A compatible endpoint does not automatically support all extensions of the corresponding official service.

On a phone, `localhost` and `127.0.0.1` refer to the phone itself. To reach a model service on a computer, use an address reachable from the phone and check the server's listening interface, authentication, and network settings.

On-device inference does not make the whole application offline. Browsing, web search, marketplaces, remote tools, and some speech capabilities have their own network requirements.

### Configure tools and services separately

- **Main model:** Save the provider, protocol, address, and authentication in model settings. Set tool and thinking options according to the actual model's capabilities.
- **Speech:** Recognition and synthesis use their own service profiles. A working chat model does not prove that speech is configured.
- **Search:** Standalone tools such as OpenAI Search read their own package configuration rather than inheriting the chat model's endpoint and key.
- **Extensions:** Review declared environment variables, permissions, and startup requirements before enabling scripts, ToolPkg, or MCP.
- **Windows PC:** Export the desktop agent and import a connection profile from the Windows toolkit's "Connect Windows" page, so the AI can read, write, edit, copy, or move desktop files and run tasks. LAN and FRP are both supported; see the [PC Agent guide](extensions/windows_control/resources/pc_agent/kiyori-pc-agent/README.md).
- **Network:** Manage application routing under **Settings → More Features → Network Proxy**. Direct bypasses the embedded proxy; a system VPN can still affect traffic.

After configuration, run a small query or operation and inspect the actual output. Diagnose authentication, rate-limit, protocol, and network problems from their reported errors. Repeated submissions may incur additional charges or execute state-changing actions again.

See the [extension guide](docs/user-guide/extensions.md), [network guide](docs/user-guide/network_and_media.md), and [AI request contract](docs/doc-src/contracts/ai_execution.md).

## Building from source

The [build guide](docs/doc-src/dev-core/BUILDING.md) is the authoritative setup and toolchain reference.
Prepare JDK 27, the pinned Android SDK/NDK and CMake, Rust, Node.js, and the repository Python `.venv`.

```bash
git clone https://github.com/Kiyori-CN/Kiyori.git
cd Kiyori
git switch main
git submodule sync -- libraries/terminal
git submodule update --init --recursive libraries/terminal
```

`libraries/terminal` is the only current submodule. The old private nightly-release tooling has been retired and is not needed for Debug builds.
Follow the guide to prepare local configuration, npm dependencies, WebChat, examples, and the large Android
inputs. The `libs.zip`, `models.zip`, `subpack.zip`, and `jniLibs.zip` inputs are not all stored in Git.

Build from the repository root after setup:

```powershell
.\gradlew.bat :app:assembleDebug --no-daemon --console=plain
```

Use `./gradlew` on Linux/macOS. The output is `build/android/app/outputs/apk/debug/app-debug.apk`.
Verify package identity, ABI, signature, and packaging before installing; see
[APK verification](docs/doc-src/dev-core/BUILDING.md#9-独立核验-apk).
Back up data before resolving a signing conflict. A Debug build does not establish device or release acceptance.

Development checks are described in the [contribution guide](docs/doc-src/dev-core/CONTRIBUTING.md)
and [repository quality validation](docs/doc-src/dev-core/QUALITY_VALIDATION.md).

## Architecture and repository guide

Kiyori focuses on native Android with Kotlin, Jetpack Compose, and existing native engines.
Rust serves existing search, AI protocol, and algorithm capabilities through JNI; network, database,
and permission state stays with its existing owners. WebChat uses React, TypeScript, and Vite.
See the [Android architecture decision](docs/doc-src/decisions/0009_android_focus_and_flutter_retirement.md).

### Key design choices

- **Navigation through the product shell:** Home, Browser, AI, Files, and Settings are organized within one shell while retaining their own state and return destinations.
- **Shared real runtimes:** People and AI tools reuse the same browser. Player, downloads, permissions, and storage each have an explicit state owner.
- **Tools call existing capabilities:** AI, extensions, and interfaces collaborate through existing capabilities and adapters instead of duplicating page, download, or file state.
- **Native task isolation:** Player and FFmpeg tools use separate non-exported processes. Terminal integration uses submodule services and AIDL.
- **Explicit compatibility:** Protocols, persistence formats, AIDL/JNI names, and upstream ecosystem identifiers with active consumers are retained.

### Main directories

| Directory | Responsibility |
| --- | --- |
| `apps/android/` | Product shell, AI, browser, files, and media integration |
| `crates/` | Android Rust core, search, and JNI adapters |
| `libraries/terminal/` | KiyoriTerminalCore pinned by a Git submodule commit |
| `libraries/llama/`, `libraries/mnn/`, `libraries/quickjs/` | On-device inference and scripting |
| `libraries/dragonbones/`, `libraries/mmd/`, `libraries/fbx/`, `libraries/shower/` | Animation, model, and virtual-display modules |
| `apps/web-chat/`, `extensions/` | WebChat, scripts, ToolPkg, and companion tools |
| `buildSrc/`, `tools/`, `ci/`, `config/` | Build tasks, host tools, validation, and architecture controls |
| `docs/` | User guides, technical contracts, plans, and historical evidence |

Root settings declares the Android modules; `buildSrc` is not part of the APK.
See [project context](CONTEXT.md), [repository architecture](docs/doc-src/architecture/repository_architecture.md),
and [layout conventions](docs/doc-src/dev-core/REPOSITORY_LAYOUT.md) for ownership and compatibility boundaries.

## Data, privacy, and permissions

### Where data goes

| Data or capability | Processing boundary |
| --- | --- |
| Cloud-model requests | Sent to the configured provider or endpoint, following selected routing and service terms |
| On-device inference | Uses the configured local engine and model; network tools are evaluated separately |
| Browsing, search, marketplaces, speech | Connect to their respective sites or services; integration does not make them local operations |
| Remote tools and HTTP interfaces | Use explicitly enabled targets, access tokens, and network configuration |
| New public files | Use product directories such as `Download/Kiyori` and `Pictures/Kiyori` |
| Browser restoration | Saves ordinary-window URLs, titles, and necessary navigation information according to enabled settings; no incognito restoration records |
| Website passwords | Device-bound encrypted private storage for ordinary Profiles; no saving or filling passwords in incognito |
| Conversation audit and diagnostics | Audit payloads use encrypted app-private storage; exports must be reviewed according to their format and content |

Kiyori does not provide an LLM inference relay and does not connect to Operit's update, patch, or remote-announcement services. Configured services, marketplaces, and extensions still have their own data policies and charges.

### Authorization and execution

Android system permissions, permission to invoke a tool, and the risk of a specific action are different control layers. Grant permissions as needed and establish targets and scope before batch file operations, privileged device access, account changes, or external actions.

Current tool permissions support Allow, Ask each time, and Forbid, with per-tool overrides. Risk tiers and
confirmation for individual actions are a further design goal; a separate confirmation is not yet guaranteed
for every high-impact operation inside an allowed tool. Configure permissions according to the tool's capabilities
and actual prompts. See the distinction between implementation and design in the [tool authorization contract](docs/doc-src/contracts/extensions_workspace.md#应用内-ai-动作授权).

### Backups, migration, and diagnostics

- **Migrating from Operit:** Export a backup from the old app, then explicitly import it into Kiyori. Keep the original backup until conversations, characters, settings, and workspaces have been checked.
- **Public directories:** Kiyori does not automatically scan, merge, or delete `Download/Operit`. Select migration inputs explicitly.
- **Private information:** API keys, Authorization values, cookies, passwords, tokens, private keys, and signing material should never be included in public issues or the repository.
- **Diagnostic export:** AI diagnostic Markdown is plaintext UTF-8. Credential redaction can still leave private conversations, tool output, and business information. Share complete `.kiyori-audit` exports only with trusted, explicitly authorized recipients as well.

See [privacy, data, and migration](docs/user-guide/privacy_and_data.md). The full User Agreement and Privacy Policy are available under **Settings → More Features** in the app.

## Frequently asked questions

| Question | Answer |
| --- | --- |
| Has Kiyori achieved AGI or fully autonomous phone operation? | AGI is a research direction. Execution depends on implemented tools, models, permissions, and device conditions. |
| Is there an official APK? | The [internal asset](https://github.com/Kiyori-CN/Kiyori/releases/tag/v0.1.0-internal) retains release notes for historical native/hybrid Debug builds; current source builds native only, not a stable release; building from source is also supported. Verify the package, signature and SHA-256 before installation; check the backup and downgrade restrictions for an existing `45` installation. |
| Are an API key, Root, or Shizuku required? | Ordinary browsing needs none of them. Configure model authentication, local models, and privileges only for the features you use. |
| Can I work offline or connect to a desktop model? | Configure local inference and remote services separately. `localhost` on the phone refers to the phone; online tools still need a network. |
| Are Chrome extensions and all Playwright APIs supported? | Kiyori provides its own extension format, userscripts, and an implemented subset of browser APIs. |
| Why does installation fail or not replace Operit? | Check Android version, ARM64 support, space, and signing. Kiyori has a separate application ID; migrate through an explicit backup import. |
| Why is a feature pending after a successful build? | Automated checks cannot prove touch interactions, decoding, system permissions, or external services work on a device. |
| What should a bug report include? | Version or commit, device, minimal steps, expected and actual behavior, and redacted diagnostics. See [reporting requirements](docs/doc-src/dev-core/CONTRIBUTING.md#提交-issue). |

## Documentation and contributing

### Find the right guide

| Goal | Reading |
| --- | --- |
| First steps after installation | [User guides](docs/user-guide/README.md) · [First use](docs/user-guide/getting_started.md) |
| Extensions, search, and remote tools | [Extension guide](docs/user-guide/extensions.md) |
| Network, caching, and device privileges | [Network and media](docs/user-guide/network_and_media.md) |
| Music, documents, and Bilibili | [Music](docs/user-guide/music_player.md) · [Documents](docs/user-guide/document_workbench.md) · [Bilibili](docs/user-guide/bilibili_library.md) |
| Standalone anime, rule sources, and sync | [Anime guide](docs/user-guide/kazumi_anime.md) |
| Privacy, exports, and importing old data | [Data and migration](docs/user-guide/privacy_and_data.md) |
| Build an APK from source | [Build guide](docs/doc-src/dev-core/BUILDING.md) |
| Understand the project and runtime | [Project context](CONTEXT.md) · [Repository architecture](docs/doc-src/architecture/repository_architecture.md) · [Domain contracts](docs/doc-src/contracts/README.md) |
| Develop scripts or ToolPkg | [Script guide](docs/SCRIPT_DEV_GUIDE.md) · [ToolPkg format](docs/TOOLPKG_FORMAT_GUIDE.md) · [Examples](extensions/README.md) |
| Follow plans and pending acceptance | [Development task index](docs/TODO/README.md) |
| Locate all documentation and tools | [Documentation center](docs/README.md) · [Catalog](docs/CATALOG.md) · [Tool index](tools/README.md) |

Chinese is the primary documentation language. This English README provides the corresponding overview and usage/build entry points; most linked detailed guides are maintained in Chinese. See the [Chinese README](README.md) for the primary product entry.

### Documentation maintenance conventions

This README keeps only the stable entry points for users and new contributors. Terminology, state owners, and
invariants are authoritative in [`CONTEXT.md`](CONTEXT.md); maintenance process, verification, and delivery rules
are authoritative in [`AGENTS.md`](AGENTS.md); detailed architecture, protocols, and phase evidence live in
[`docs/doc-src/`](docs/doc-src), [`docs/user-guide/`](docs/user-guide), and [`docs/TODO/`](docs/TODO).

Read the [documentation guide](docs/doc-src/documentation_guide.md) before changing documentation. In particular,
do not record one-off troubleshooting notes, transient build numbers, or unaccepted features as current facts in
this README. When user-visible behavior changes, update the authoritative document first, then keep a short
summary and link here.

### Contribute

Contributions can include code, documentation, translations, tool packages, reproducible issues, and device-verification results. Current areas of interest include collaboration across modules, mobile interaction, execution reliability, performance, and model/extension compatibility.

1. Check [Issues](https://github.com/Kiyori-CN/Kiyori/issues) and relevant workstreams. Explain the problem, scenario, and expected result.
2. Read the [contribution guide](docs/doc-src/dev-core/CONTRIBUTING.md) and organize changes around existing modules and interfaces.
3. Provide verification appropriate to the change, identifying any device or external-service checks not performed.
4. Target Pull Requests at `main`, preserving attribution, licenses, and compatibility contracts.

## Upstream, acknowledgments, and license

Kiyori evolves from [Operit](https://github.com/AAswordman/Operit). Its authors and contributors established the AI, tool, and Android integration foundations; applicable author information, source attribution, and license notices are retained. Terminal integration uses the independent [KiyoriTerminalCore](https://github.com/Kiyori-CN/KiyoriTerminalCore) submodule.

The project also uses or integrates open-source components including mpv, FFmpeg, Anime4K, llama.cpp, MNN, QuickJS, and Mihomo. The standalone anime feature refers to Kazumi and ships KazumiRules with its source and license notices. See [NOTICE](NOTICE), [third-party legal materials](docs/legal/third_party), and the in-app open-source inventory for origins, fixed-artifact information, and component licenses.

This repository is provided under **[GNU General Public License v3.0 or later](LICENSE)**. Individual component licenses, notices, and corresponding-source obligations still apply when modifying or redistributing the software. Kiyori independently maintains its product name, icons, repository, and distribution channels.
