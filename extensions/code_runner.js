"use strict";
/* METADATA
{
  name: code_runner
  version: "1.0.0"
  api_version: "1.0.0"
  display_name: {
        "zh": "多语言代码运行器",
        "en": "Code Runner"
    }
  description: { "zh": "在本地运行 JavaScript、Python、Ruby、Go、Rust、C、C++ 代码片段或脚本文件，并对本地 Canvas/HTML 网页做确定性冒烟测试。", "en": "Execute JavaScript, Python, Ruby, Go, Rust, C, or C++ snippets and files locally, plus run deterministic smoke tests on local Canvas/HTML web apps." }
  enabledByDefault: true
  
  category: "Development"
  // Multiple tools in this package
  tools: [
    {
      name: webapp_smoke
      description: { zh: "对可信本地 Canvas HTML 运行有界、确定性的 Node 模拟：驱动 RAF/虚拟定时器、派发点击、观察 Canvas 文字、console 和动态文本赋值。用 checks 断言静态标题、交互和有效写入。检查 data.ok 和 assessment；ran_only 仅代表跑完。logFile 可作为 read_file 的 Linux 参数。不是浏览器、视觉或安全沙箱；不支持 module/网络/完整 DOM，遇到未支持能力明确失败。之后用 browser:screenshot 和 read_file(direct_image=true) 检查真实页面。", en: "Bounded deterministic Canvas HTML simulation for trusted local code: drives RAF/timers, clicks, Canvas text, console and text assignments. Use checks for static text, controls and writes. Inspect data.ok and assessment; ran_only means no assertions. Read Linux logs with read_file(logFile). Not a browser, visual test or security sandbox. Unsupported modules/network/DOM fail explicitly. Follow with browser:screenshot and read_file(direct_image=true)." }
      parameters: [
        {"name": "entry", "type": "string", "required": true, "description": {"zh": "Linux 绝对路径或本地共享挂载中的 HTML 路径", "en": "Absolute Linux or locally mounted HTML path"}},
        {"name": "frames", "type": "number", "required": false, "description": {"zh": "驱动帧数，1..12000，默认 6000", "en": "Frames to drive, 1..12000; default 6000"}},
        {"name": "clicks", "type": "array", "required": false, "description": {"zh": "点击序列 [{x,y,frame?,selector?}]；默认第 0 帧。selector 可单独使用（直接命中该节点）或与 x/y 并用；只给 x/y 时按 CSS 坐标命中页面元素并派发 pointer/click 事件", "en": "Events [{x,y,frame?,selector?}], default frame=0. selector may be used alone to target that element or together with x/y; x/y alone hit-tests the page element at those CSS coordinates and dispatches pointer/click events"}},
        {"name": "watch", "type": "array", "required": false, "description": {"zh": "只观察这些区分大小写的文本片段；缺失本身不算失败", "en": "Case-sensitive text fragments to observe; absence alone is not a failure"}},
        {"name": "expect", "type": "array", "required": false, "description": {"zh": "必需的动态文本片段（fillText/strokeText、console、文本赋值），不含初始 HTML；缺失使 ok=false", "en": "Required dynamic fragments (fillText/strokeText, console, text assignment). Excludes initial HTML. Missing observations make ok=false"}},
        {"name":"checks","type":"array","required":false,"description":{"zh":"最多 32 项帧末检查。每项必填 frame（从 0 开始）和 kind。text 用 selector、equals；attribute 另加 name；canvasOp 用 op=putImageData 和 minCount（累计有效写入）。","en":"Up to 32 end-of-frame checks. Each requires frame (zero-based) and kind. text: selector, equals. attribute: also name. canvasOp: op=putImageData, minCount (cumulative effective writes)."}},
        {"name": "canvasStub", "type": "string", "required": false, "description": {"zh": "full（默认）或 minimal；有限 API 集，未知方法明确失败", "en": "full (default) or minimal; finite API set, unknown methods fail"}},
        {"name": "width", "type": "number", "required": false, "description": {"zh": "CSS 视口宽度，默认 390", "en": "CSS viewport width, default 390"}},
        {"name": "height", "type": "number", "required": false, "description": {"zh": "CSS 视口高度，默认 844", "en": "CSS viewport height, default 844"}},
        {"name": "seed", "type": "number", "required": false, "description": {"zh": "确定性随机种子，默认 1", "en": "Deterministic random seed, default 1"}}
      ]
    },
    {
      name: run_javascript_es5
      description: { zh: "运行自定义 JavaScript (ES5) 脚本。会捕获 console.log 的输出以及最后表达式的结果；也支持显式 return。", en: "Run custom JavaScript (ES5). Captures console.log output and the final expression result; explicit return is also supported." }
      // This tool takes parameters
      parameters: [
        {
          name: script
          description: { zh: "要执行的 JavaScript 脚本内容", en: "JavaScript script content to execute." }
          type: string
          required: true
        }
      ]
    },
    {
      name: run_javascript_file
      description: { zh: "运行 Ubuntu 环境中的 JavaScript (ES5) 文件。会捕获 console.log 的输出以及最后表达式的结果；也支持显式 return。", en: "Run a JavaScript (ES5) file in the Ubuntu environment. Captures console.log output and the final expression result; explicit return is also supported." }
      parameters: [
        {
          name: file_path
          description: { zh: "JavaScript 文件路径", en: "Path to the JavaScript file." }
          type: string
          required: true
        }
      ]
    },
    {
      name: run_javascript_node
      description: { zh: "使用 Node.js 运行 JavaScript 脚本。返回 stdout/stderr 输出。", en: "Run JavaScript using Node.js. Returns stdout/stderr output." }
      parameters: [
        {
          name: script
          description: { zh: "要执行的 JavaScript 脚本内容", en: "JavaScript script content to execute." }
          type: string
          required: true
        },
        {
          name: node_flags
          description: { zh: "Node.js 解释器选项，默认为空。可自定义如 --trace-warnings、--no-warnings 等", en: "Node.js interpreter flags (default: empty). Examples: --trace-warnings, --no-warnings." }
          type: string
          required: false
        }
      ]
    },
    {
      name: run_javascript_node_file
      description: { zh: "使用 Node.js 运行 JavaScript 文件。返回 stdout/stderr 输出。", en: "Run a JavaScript file using Node.js. Returns stdout/stderr output." }
      parameters: [
        {
          name: file_path
          description: { zh: "JavaScript 文件路径", en: "Path to the JavaScript file." }
          type: string
          required: true
        },
        {
          name: node_flags
          description: { zh: "Node.js 解释器选项，默认为空。可自定义如 --trace-warnings、--no-warnings 等", en: "Node.js interpreter flags (default: empty). Examples: --trace-warnings, --no-warnings." }
          type: string
          required: false
        }
      ]
    },
    {
      name: install_node_packages
      description: { zh: "在持久 Node 工作目录($HOME/.code_runner/node)中安装 pnpm 包", en: "Install packages with pnpm in the persistent Node workspace ($HOME/.code_runner/node)." }
      parameters: [
        {
          name: packages
          description: { zh: "要安装的包名（用 | 分隔），例如 axios|lodash|@types/node", en: "Package names to install, separated by | (e.g. axios|lodash|@types/node)." }
          type: string
          required: true
        },
        {
          name: save_dev
          description: { zh: "是否作为开发依赖安装（pnpm add -D）", en: "Whether to install as dev dependency (pnpm add -D)." }
          type: boolean
          required: false
        }
      ]
    },
    {
      name: install_python_packages
      description: { zh: "在持久虚拟环境(~/.code_runner/py)中安装 Python 包（使用 pip）", en: "Install Python packages in the persistent virtual environment (~/.code_runner/py) using pip." }
      parameters: [
        {
          name: packages
          description: { zh: "要安装的包名（用 | 分隔），例如 numpy|pydantic==2.*", en: "Package names to install, separated by | (e.g. numpy|pydantic==2.*)." }
          type: string
          required: true
        },
        {
          name: upgrade
          description: { zh: "是否升级已安装的包，等价于 pip -U", en: "Whether to upgrade already installed packages (equivalent to pip -U)." }
          type: boolean
          required: false
        }
      ]
    },
    {
      name: run_python
      description: { zh: "以临时文件非交互运行 Python 源码，无需 Shell 转义；捕获输出，标准输入为 EOF。需要交互时使用 super_admin:terminal。", en: "Run Python source non-interactively from a temporary file, without shell escaping. Captures output; stdin is EOF. Use super_admin:terminal for interactive programs." }
      parameters: [
        {
          name: script
          description: { zh: "要执行的 Python 脚本内容", en: "Python script content to execute." }
          type: string
          required: true
        },
        {
          name: python_flags
          description: { zh: "以空格分隔的解释器选项，支持引号包裹值，如 -O -W 'ignore::UserWarning' -X utf8；不执行 Shell 展开，不接受 -i/-c/-m 或帮助/版本选项。输出默认无缓冲。", en: "Space-separated interpreter options with quoted values, e.g. -O -W 'ignore::UserWarning' -X utf8. No shell expansion, -i/-c/-m, help or version modes. Output is unbuffered by default." }
          type: string
          required: false
        },
        {
          name: script_args
          description: { zh: "传递给 Python 脚本的参数，使用 | 分隔，例如 arg1|arg with space|--name=alice", en: "Arguments passed to the Python script, separated by | (e.g. arg1|arg with space|--name=alice)." }
          type: string
          required: false
        },
        {
          name: cwd
          description: { zh: "可选的工作目录（Linux 绝对目录路径）；默认使用产物根下的 code-runner（通常为 /workspace/code-runner）", en: "Optional working directory (absolute Linux directory); defaults to code-runner under the artifact root (normally /workspace/code-runner)." }
          type: string
          required: false
        }
      ]
    },
    {
      name: run_python_file
      description: { zh: "非交互运行 Ubuntu 会话中的 Python 文件，保留相对路径语义；捕获输出，标准输入为 EOF。需要交互时使用 super_admin:terminal。", en: "Run a Python file in the Ubuntu session non-interactively, retaining relative paths. Captures output; stdin is EOF. Use super_admin:terminal for interactive programs." }
      parameters: [
        {
          name: file_path
          description: { zh: "Python 文件路径", en: "Path to the Python file." }
          type: string
          required: true
        },
        {
          name: python_flags
          description: { zh: "以空格分隔的解释器选项，支持引号包裹值，如 -O -W 'ignore::UserWarning' -X utf8；不执行 Shell 展开，不接受 -i/-c/-m 或帮助/版本选项。输出默认无缓冲。", en: "Space-separated interpreter options with quoted values, e.g. -O -W 'ignore::UserWarning' -X utf8. No shell expansion, -i/-c/-m, help or version modes. Output is unbuffered by default." }
          type: string
          required: false
        },
        {
          name: script_args
          description: { zh: "传递给 Python 文件的参数，使用 | 分隔，例如 arg1|arg with space|--name=alice", en: "Arguments passed to the Python file, separated by | (e.g. arg1|arg with space|--name=alice)." }
          type: string
          required: false
        }
      ]
    },
    {
      name: run_ruby
      description: { zh: "运行自定义 Ruby 脚本", en: "Run custom Ruby scripts." }
      parameters: [
        {
          name: script
          description: { zh: "要执行的 Ruby 脚本内容", en: "Ruby script content to execute." }
          type: string
          required: true
        },
        {
          name: ruby_flags
          description: { zh: "Ruby 解释器选项，默认为空。可自定义如 --jit（JIT 编译）等", en: "Ruby interpreter flags (default: empty). Example: --jit." }
          type: string
          required: false
        }
      ]
    },
    {
      name: run_ruby_file
      description: { zh: "运行 Ruby 文件", en: "Run a Ruby file." }
      parameters: [
        {
          name: file_path
          description: { zh: "Ruby 文件路径", en: "Path to the Ruby file." }
          type: string
          required: true
        },
        {
          name: ruby_flags
          description: { zh: "Ruby 解释器选项，默认为空。可自定义如 --jit（JIT 编译）等", en: "Ruby interpreter flags (default: empty). Example: --jit." }
          type: string
          required: false
        }
      ]
    },
    {
      name: run_go
      description: { zh: "运行自定义 Go 代码", en: "Run custom Go code." }
      parameters: [
        {
          name: script
          description: { zh: "要执行的 Go 代码内容", en: "Go source code to execute." }
          type: string
          required: true
        },
        {
          name: build_flags
          description: { zh: "Go 编译选项，默认为空。可自定义如 -ldflags='-s -w'（减小二进制体积）等", en: "Go build flags (default: empty). Example: -ldflags='-s -w' (reduce binary size)." }
          type: string
          required: false
        }
      ]
    },
    {
      name: run_go_file
      description: { zh: "运行 Go 文件", en: "Run a Go file." }
      parameters: [
        {
          name: file_path
          description: { zh: "Go 文件路径", en: "Path to the Go file." }
          type: string
          required: true
        },
        {
          name: build_flags
          description: { zh: "Go 编译选项，默认为空。可自定义如 -ldflags='-s -w'（减小二进制体积）等", en: "Go build flags (default: empty). Example: -ldflags='-s -w' (reduce binary size)." }
          type: string
          required: false
        }
      ]
    },
    {
      name: run_rust
      description: { zh: "运行自定义 Rust 代码", en: "Run custom Rust code." }
      parameters: [
        {
          name: script
          description: { zh: "要执行的 Rust 代码内容", en: "Rust source code to execute." }
          type: string
          required: true
        },
        {
          name: cargo_flags
          description: { zh: "Cargo 构建选项，默认为 --release。可自定义如 空字符串（调试模式）、--release --features xxx 等", en: "Cargo build flags (default: --release). Examples: empty string (debug), --release --features xxx." }
          type: string
          required: false
        }
      ]
    },
    {
      name: run_rust_file
      description: { zh: "运行 Rust 文件", en: "Run a Rust file." }
      parameters: [
        {
          name: file_path
          description: { zh: "Rust 文件路径", en: "Path to the Rust file." }
          type: string
          required: true
        },
        {
          name: cargo_flags
          description: { zh: "Cargo 构建选项，默认为 --release。可自定义如 空字符串（调试模式）、--release --features xxx 等", en: "Cargo build flags (default: --release). Examples: empty string (debug), --release --features xxx." }
          type: string
          required: false
        }
      ]
    },
    {
      name: run_c
      description: { zh: "运行自定义 C 代码", en: "Run custom C code." }
      parameters: [
        {
          name: script
          description: { zh: "要执行的 C 代码内容", en: "C source code to execute." }
          type: string
          required: true
        },
        {
          name: compile_flags
          description: { zh: "编译选项，默认为 -O3 -march=native -fopenmp。可自定义如 -O2、-O0 -g 等", en: "Compile flags (default: -O3 -march=native -fopenmp). Examples: -O2, -O0 -g." }
          type: string
          required: false
        }
      ]
    },
    {
      name: run_c_file
      description: { zh: "运行 C 文件", en: "Run a C file." }
      parameters: [
        {
          name: file_path
          description: { zh: "C 文件路径", en: "Path to the C file." }
          type: string
          required: true
        },
        {
          name: compile_flags
          description: { zh: "编译选项，默认为 -O3 -march=native -fopenmp。可自定义如 -O2、-O0 -g 等", en: "Compile flags (default: -O3 -march=native -fopenmp). Examples: -O2, -O0 -g." }
          type: string
          required: false
        }
      ]
    },
    {
      name: run_cpp
      description: { zh: "运行自定义 C++ 代码", en: "Run custom C++ code." }
      parameters: [
        {
          name: script
          description: { zh: "要执行的 C++ 代码内容", en: "C++ source code to execute." }
          type: string
          required: true
        },
        {
          name: compile_flags
          description: { zh: "编译选项，默认为 -O3 -march=native -fopenmp。可自定义如 -O2、-O0 -g 等", en: "Compile flags (default: -O3 -march=native -fopenmp). Examples: -O2, -O0 -g." }
          type: string
          required: false
        }
      ]
    },
    {
      name: run_cpp_file
      description: { zh: "运行 C++ 文件", en: "Run a C++ file." }
      parameters: [
        {
          name: file_path
          description: { zh: "C++ 文件路径", en: "Path to the C++ file." }
          type: string
          required: true
        },
        {
          name: compile_flags
          description: { zh: "编译选项，默认为 -O3 -march=native -fopenmp。可自定义如 -O2、-O0 -g 等", en: "Compile flags (default: -O3 -march=native -fopenmp). Examples: -O2, -O0 -g." }
          type: string
          required: false
        }
      ]
    },
    {
      name: get_environment_info
      description: { zh: "运行前一次检查编译器与解释器路径、终端、Ubuntu、Python 虚拟环境和 PATH。missing 表示不在执行路径中。", en: "Check compilers, interpreters, terminal, Ubuntu, Python venv and PATH in one call before running code. Missing tools are marked missing." }
      parameters: []
    }
  ]
}
*/
const codeRunner = (function () {
    const CARGO_MIRROR_ENV = 'export CARGO_REGISTRIES_CRATES_IO_REPLACE_WITH="ustc" && export CARGO_REGISTRIES_USTC_INDEX="https://mirrors.ustc.edu.cn/crates.io-index"';
    const RUST_TOOLCHAIN_ENV = 'export PATH="$HOME/.cargo/bin:$PATH"';
    const CODE_RUNNER_SESSION_NAME = "code_runner_session";
    const DEFAULT_COMMAND_TIMEOUT_MS = 120000;
    const NODE_WORKSPACE_DIR = "$HOME/.code_runner/node";
    let tempPathSequence = 0;
    const retainedSources = new Set();
    // SDK 对非零退出码抛出 Error，但 typed data 仍是一次真实执行的结果。
    // 只恢复结构完整的终端结果；权限、连接和协议错误继续抛出，不能伪装成进程失败。
    async function terminalOutcome(sessionId, command, timeoutMs) {
        try {
            return await Tools.System.terminal.exec(sessionId, command, timeoutMs);
        }
        catch (error) {
            if (!error || typeof error !== "object")
                throw error;
            const data = error.data;
            if (data && typeof data.output === "string" && Number.isInteger(data.exitCode) && data.sessionId === sessionId)
                return data;
            throw error;
        }
    }
    async function executeSourceCommand(command, phase, path, source, artifactRoot, workingDirectory, language, validateStdout) {
        const startedAt = Date.now();
        const capture = `/tmp/code_runner_${createTempToken("capture")}`;
        // 两个 tee 同时消费独立文件描述符，实时终端仍可见；不用顺序读取管道，
        // 也不把 PTY 混合流冒充 stderr。关闭写端并等 tee 完成后才读取文件。
        const wrapped = `mkdir -m 700 -- '${capture}' && (exec 3> >(tee '${capture}/stdout'); out_pid=$!; exec 4> >(tee '${capture}/stderr' >&2); err_pid=$!; ( ${command} ) </dev/null >&3 2>&4 3>&- 4>&-; run_status=$?; exec 3>&- 4>&-; wait "$out_pid" "$err_pid"; exit "$run_status")`;
        const result = workingDirectory !== undefined
            ? await executeTerminalCommand(buildSubshellCommand(workingDirectory, wrapped))
            : artifactRoot === undefined
                ? await executeTerminalCommand(wrapped)
                : await executeInArtifactDirectory(wrapped, artifactRoot);
        let stdout = null, stderr = null, diagnosticReadError;
        try {
            const [out, err] = await Promise.all([
                Tools.Files.read({ path: `${capture}/stdout`, environment: "linux" }),
                Tools.Files.read({ path: `${capture}/stderr`, environment: "linux" }),
            ]);
            stdout = out.content;
            stderr = err.content;
        }
        catch (error) {
            diagnosticReadError = "Cannot read captured streams; preserve PTY output and diagnostic paths. " + error.message;
        }
        const details = {
            output: result.output, stdout, stderr,
            exit_code: result.exitCode, exitCode: result.exitCode,
            phase, timed_out: result.timedOut === true, timedOut: result.timedOut === true,
            durationMs: Date.now() - startedAt, language: language ?? phase.split(" ")[0],
            environment: "linux",
            script_preview: { path, environment: "linux", lines: source === undefined ? undefined : source.replace(/\r\n|\r/g, "\n").split("\n").length - (source.endsWith("\n") ? 1 : 0), retained: result.exitCode !== 0 || result.timedOut === true || !!diagnosticReadError },
            stdout_path: `${capture}/stdout`, stderr_path: `${capture}/stderr`,
            streams_retained: true,
            diagnostic_read_error: diagnosticReadError,
        };
        if (result.exitCode !== 0 || result.timedOut || diagnosticReadError) {
            retainedSources.add(path);
            const error = new Error(`${phase} ${result.timedOut ? "执行超时" : diagnosticReadError && result.exitCode === 0 ? "执行成功但诊断读取失败" : "执行失败"}（exitCode=${result.exitCode}）\n${stderr || result.output}\n${diagnosticReadError ?? ""}`);
            Object.assign(error, { execution: details });
            throw error;
        }
        // Validate before deleting the capture. PTY output can mix diagnostics into a JSON response.
        if (validateStdout) {
            try {
                validateStdout(stdout ?? "");
            }
            catch (error) {
                retainedSources.add(path);
                details.script_preview.retained = true;
                throw Object.assign(new Error("Invalid smoke stdout; captured streams retained"), { execution: details });
            }
        }
        // 普通成功结果已完整内联，不积累两份永久临时日志；失败或超限输出才保留供分段读取。
        if ((stdout?.length ?? 0) + (stderr?.length ?? 0) <= 24000) {
            try {
                const cleanup = await executeTerminalCommand(`rm -f -- '${capture}/stdout' '${capture}/stderr' && rmdir -- '${capture}'`);
                details.streams_retained = cleanup.exitCode === 0 ? false : null;
                if (cleanup.exitCode !== 0)
                    details.diagnostic_cleanup_error = cleanup.output;
            }
            catch (error) {
                details.streams_retained = null;
                details.diagnostic_cleanup_error = error.message;
            }
        }
        details.durationMs = Date.now() - startedAt;
        return details;
    }
    function createTempToken(prefix) {
        tempPathSequence += 1;
        return `${prefix}_${Date.now()}_${tempPathSequence}_${Math.floor(Math.random() * 0x100000000).toString(16)}`;
    }
    // Keep one real PTY session so the software terminal can show code_runner commands and output.
    async function executeTerminalCommand(command, timeoutMs = DEFAULT_COMMAND_TIMEOUT_MS) {
        const session = await Tools.System.terminal.create(CODE_RUNNER_SESSION_NAME, "~");
        return await terminalOutcome(session.sessionId, command, timeoutMs);
    }
    function buildSubshellCommand(directory, command) {
        const directoryArgument = directory === "$HOME" || directory.startsWith("$HOME/")
            ? `"${directory.replace(/["\\`]/g, "\\$&")}"`
            : `'${escapeForShell(directory)}'`;
        // Temporary compilers must not leave the long-lived PTY inside a directory that cleanup removes.
        return `(cd ${directoryArgument} && ${command})`;
    }
    async function executeFromHome(command, timeoutMs = DEFAULT_COMMAND_TIMEOUT_MS) {
        return executeTerminalCommand(buildSubshellCommand("$HOME", command), timeoutMs);
    }
    async function absoluteSourcePath(path) {
        const result = await executeTerminalCommand(`readlink -f -- '${escapeForShell(path)}'`);
        const absolute = result.output.replace(/\r?\n$/, "");
        if (result.exitCode !== 0 || !absolute.startsWith("/"))
            throw new Error(`Cannot resolve absolute source path: ${path}\n${result.output}`);
        return absolute;
    }
    // 运行用户源码与安装依赖是不同职责：依赖仍留在 HOME，源码的相对输出进入产物区。
    function resolveArtifactRoot() {
        const root = getArtifactPath("linux");
        if (!root.startsWith("/") || /[\0\r\n\\]/.test(root) || root.split("/").includes("..")) {
            throw new Error("Invalid Linux artifact directory");
        }
        return root;
    }
    async function executeInArtifactDirectory(command, root, timeoutMs = DEFAULT_COMMAND_TIMEOUT_MS) {
        const directory = `${root.replace(/\/+$/, "")}/code-runner`;
        // 校验通过后再建会话，避免路径无效时留下一个没有用途的终端会话。
        const session = await Tools.System.terminal.create(CODE_RUNNER_SESSION_NAME, root);
        return terminalOutcome(session.sessionId, `mkdir -p -- '${escapeForShell(directory)}' && ${buildSubshellCommand(directory, command)}`, timeoutMs);
    }
    // Ensure a persistent Python venv under ~/.code_runner/py and return python/pip paths
    async function ensurePersistentVenv() {
        const venvDir = "~/.code_runner/py";
        const pythonBin = `${venvDir}/bin/python`;
        const pipBin = `${venvDir}/bin/pip`;
        const exists = await executeFromHome(`[ -x ${pythonBin} ] && ${pythonBin} -m pip --version`);
        if (exists.exitCode === 0) {
            return { pythonBin, pipBin };
        }
        const directoryState = await executeFromHome(`[ -e ${venvDir} ] && printf PRESENT || printf ABSENT`);
        if (directoryState.exitCode !== 0) {
            throw new Error(`检查持久 venv 目录失败：\n${directoryState.output}`);
        }
        if (directoryState.output.trim() === "PRESENT") {
            throw new Error(`持久 venv 不完整：${venvDir}。请修复或移除该目录后重试。`);
        }
        const setup = await executeFromHome(`python3 -m venv ${venvDir}`);
        if (setup.exitCode !== 0) {
            throw new Error(`创建持久 venv 失败：\n${setup.output}`);
        }
        const verify = await executeFromHome(`[ -x ${pythonBin} ] && ${pythonBin} -m pip --version`);
        if (verify.exitCode !== 0) {
            throw new Error(`持久 venv 创建后校验失败：\n${verify.output}`);
        }
        return { pythonBin, pipBin };
    }
    async function get_environment_info() {
        // 查询不能创建 venv，Python 缺失也不应阻断其余工具链的探测。
        const pythonBin = "~/.code_runner/py/bin/python";
        const probeCommand = [
            `printf 'session_name=${CODE_RUNNER_SESSION_NAME}\\n'`,
            "printf 'cwd='; pwd",
            `printf 'python_bin=${pythonBin}\\n'`,
            `if [ -x ${pythonBin} ]; then ${pythonBin} -c 'import json,sys; print("python_runtime=" + json.dumps({"executable":sys.executable,"prefix":sys.prefix,"base_prefix":sys.base_prefix,"virtualenv":sys.prefix != sys.base_prefix}, sort_keys=True))'; printf 'pip='; ${pythonBin} -m pip --version; else echo python_runtime=missing; fi`,
            `for tool in python3 node npm tsc java javac gcc g++ go ruby git; do printf '%s_bin=' "$tool"; command -v "$tool" || echo missing; done`,
            `(${RUST_TOOLCHAIN_ENV}; for tool in rustc cargo; do printf '%s_bin=' "$tool"; command -v "$tool" || echo missing; done)`,
            "if command -v node >/dev/null; then printf 'node_version='; node --version; fi",
            "if command -v npm >/dev/null; then printf 'npm_prefix='; npm prefix -g; fi",
            "printf 'path=%s\\n' \"$PATH\"",
            "printf 'ubuntu='; . /etc/os-release; printf '%s %s\\n' \"$ID\" \"$VERSION_ID\""
        ].join("; ");
        const result = await executeFromHome(probeCommand);
        if (result.exitCode !== 0) {
            throw new Error(`读取 code_runner 环境失败：\\n${result.output}`);
        }
        return {
            sessionId: result.sessionId,
            output: result.output.trim(),
            inlineWorkingDirectory: `${resolveArtifactRoot().replace(/\/+$/, "")}/code-runner`,
            hint: "Paths indicate discovery only. Use absolute project paths. Keep Git metadata on the Linux filesystem, as Android shared storage can reject object writes."
        };
    }
    // Install Python packages into the persistent venv using pip
    async function install_python_packages(params) {
        const raw = (params.packages || "").trim();
        const pkgs = raw
            .split("|")
            .map(s => s.trim())
            .filter(s => s.length > 0);
        if (!pkgs.length)
            throw new Error("请提供要安装的包列表（用 | 分隔）packages");
        const upgradeFlag = params.upgrade ? "-U" : "";
        const { pythonBin } = await ensurePersistentVenv();
        const packageArgs = pkgs.map(p => `'${escapeForShell(p)}'`).join(" ");
        const r2 = await executeFromHome(`${pythonBin} -m pip install ${upgradeFlag} ${packageArgs}`.trim());
        if (r2.exitCode !== 0) {
            throw new Error(`安装依赖失败：\n${r2.output}`);
        }
        return `Python environment: ${pythonBin}\nInstalled with pip:\n${r2.output}`.trim();
    }
    async function ensureNodeAvailable() {
        const nodeCheckResult = await executeFromHome("node --version");
        if (nodeCheckResult.exitCode !== 0) {
            throw new Error("Node.js 不可用，请确保已安装 Node.js");
        }
    }
    async function ensurePersistentNodeWorkspace() {
        await ensureNodeAvailable();
        const createDirResult = await executeFromHome(`mkdir -p ${NODE_WORKSPACE_DIR}`);
        if (createDirResult.exitCode !== 0) {
            throw new Error(`创建 Node 工作目录失败:\n${createDirResult.output}`);
        }
        const hasPackageJson = await executeFromHome(`[ -f ${NODE_WORKSPACE_DIR}/package.json ] && echo OK || echo NO`);
        if (hasPackageJson.exitCode !== 0) {
            throw new Error(`检查 Node 工作目录失败:\n${hasPackageJson.output}`);
        }
        if (!hasPackageJson.output.includes("OK")) {
            await writeTextFile(`${NODE_WORKSPACE_DIR}/package.json`, `{
  "name": "code-runner-node-workspace",
  "private": true
}`);
        }
        return { workspaceDir: NODE_WORKSPACE_DIR };
    }
    async function install_node_packages(params) {
        const raw = (params.packages || "").trim();
        const pkgs = raw
            .split("|")
            .map(s => s.trim())
            .filter(s => s.length > 0);
        if (!pkgs.length)
            throw new Error("请提供要安装的包列表（用 | 分隔）packages");
        const { workspaceDir } = await ensurePersistentNodeWorkspace();
        const saveFlag = params.save_dev ? "-D" : "--save";
        const packageArgs = pkgs.map(p => `'${escapeForShell(p)}'`).join(" ");
        const result = await executeTerminalCommand(buildSubshellCommand(workspaceDir, `pnpm add ${saveFlag} ${packageArgs}`));
        if (result.exitCode !== 0) {
            throw new Error(`安装 pnpm 依赖失败:\n${result.output}`);
        }
        return `Installed with pnpm in ${workspaceDir}:\n${result.output}`.trim();
    }
    // Helper function to safely escape strings for shell commands
    function escapeForShell(str) {
        return str.replace(/'/g, "'\\''");
    }
    async function writeTextFile(filePath, content) {
        // 大段源码经 PTY 的 ANSI-C 命令封装会膨胀，截断后可令 shell 永久等待 heredoc。
        // 复用当前 Linux 文件提供者写字节，PTY 只负责执行短命令与展示真实输出。
        const path = filePath.startsWith("$HOME/") ? `~/${filePath.slice(6)}` : filePath;
        const normalized = content.replace(/\r\n/g, "\n").replace(/\r/g, "\n");
        const result = await Tools.Files.write(path, normalized, false, "linux");
        if (!result.successful) {
            throw new Error(`写入临时文件失败：${path}\n${result.details}`);
        }
    }
    function buildPipeSeparatedShellArgs(raw) {
        if (!raw || raw.trim() === "") {
            return "";
        }
        return raw
            .split("|")
            .map(part => part.trim())
            .filter(part => part.length > 0)
            .map(part => `'${escapeForShell(part)}'`)
            .join(" ");
    }
    function buildPythonFlags(raw = "") {
        // 参数是 argv 数据，不是 Shell 程序。先解析引号，再逐项引用；否则 -c 或分号能
        // 绕过文件执行，-i 则在脚本完成后占用共享 PTY，Ctrl+C 也不会退出解释器。
        if (typeof raw !== "string" || raw.includes("\0")) {
            throw new Error("python_flags 必须是不含 NUL 的字符串");
        }
        const args = [];
        let word = "";
        let quote = "";
        let started = false;
        for (let i = 0; i < raw.length; i++) {
            const char = raw[i];
            if (char === "\\" && quote !== "'") {
                const next = raw[i + 1];
                if (next === undefined)
                    throw new Error("python_flags 末尾的反斜杠缺少字符");
                if (quote === '"' && !['"', "\\", "$", "`", "\n"].includes(next)) {
                    word += char;
                }
                else {
                    i += 1;
                    if (next !== "\n")
                        word += next;
                }
                started = true;
            }
            else if (quote) {
                if (char === quote)
                    quote = "";
                else
                    word += char;
            }
            else if (char === "'" || char === '"') {
                quote = char;
                started = true;
            }
            else if (/\s/.test(char)) {
                if (started)
                    args.push(word);
                word = "";
                started = false;
            }
            else {
                word += char;
                started = true;
            }
        }
        if (quote)
            throw new Error("python_flags 存在未闭合的引号");
        if (started)
            args.push(word);
        for (let i = 0; i < args.length; i++) {
            const arg = args[i];
            if (arg === "--check-hash-based-pycs") {
                if (!["default", "always", "never"].includes(args[++i] ?? "")) {
                    throw new Error("python_flags 的 --check-hash-based-pycs 需要 default、always 或 never");
                }
            }
            else if (/^-[bBdEIOPqRsSuvx]*[WX]/.test(arg)) {
                // -W/-X 消费同 token 的余下字符或下一个完整参数；值中的 -i 等文字不是选项。
                if (/^-[bBdEIOPqRsSuvx]*[WX]$/.test(arg) && ++i >= args.length) {
                    throw new Error("python_flags 的 -W/-X 缺少参数值");
                }
            }
            else if (!/^-[bBdEIOPqRsSuvx]+$/.test(arg)) {
                throw new Error("python_flags 只接受脚本解释器选项；不支持交互、-c/-m、帮助/版本、位置参数或 Shell 语法");
            }
        }
        return args.map(arg => `'${escapeForShell(arg)}'`).join(" ");
    }
    async function evaluateJavaScript(script) {
        const logs = [];
        const formatArgs = (args) => args.map(arg => {
            if (arg === null)
                return 'null';
            if (arg === undefined)
                return 'undefined';
            if (typeof arg === 'object') {
                try {
                    return JSON.stringify(arg, null, 2);
                }
                catch (e) {
                    return arg.toString();
                }
            }
            return arg.toString();
        }).join(' ');
        const consoleProxy = {
            log: (...args) => logs.push(formatArgs(args)),
            warn: (...args) => logs.push(`WARN: ${formatArgs(args)}`),
            error: (...args) => logs.push(`ERROR: ${formatArgs(args)}`),
        };
        try {
            let returnValue;
            try {
                // Direct eval follows the JavaScript completion-value rule, so a final expression is
                // observable instead of being discarded by an IIFE. The script is still isolated in a
                // Function scope and receives only the console proxy as an explicit host binding.
                const evaluateCompletion = new Function('console', `
          "use strict";
          return eval(${JSON.stringify(script)});
        `);
                returnValue = evaluateCompletion(consoleProxy);
            }
            catch (error) {
                // Top-level return is invalid in eval, but is part of the existing tool contract. Parsing
                // fails before execution, so retrying through an isolated Function body cannot duplicate
                // user side effects or console output.
                if (!(error instanceof SyntaxError) || !/\breturn\b/i.test(error.message)) {
                    throw error;
                }
                const executeFunctionBody = new Function('console', `
          "use strict";
          ${script}
        `);
                returnValue = executeFunctionBody(consoleProxy);
            }
            let output = logs.join('\n');
            if (returnValue !== undefined) {
                if (output)
                    output += '\n';
                let formattedReturnValue;
                if (returnValue === null)
                    formattedReturnValue = 'null';
                else if (typeof returnValue === 'object') {
                    try {
                        formattedReturnValue = JSON.stringify(returnValue, null, 2);
                    }
                    catch (e) {
                        formattedReturnValue = returnValue.toString();
                    }
                }
                else
                    formattedReturnValue = returnValue.toString();
                output += `Return value: ${formattedReturnValue}`;
            }
            return { output: output || "(No output from console.log or return value)", logs };
        }
        catch (e) {
            const detail = e && typeof e === "object" && "message" in e ? String(e.message) : String(e);
            const failure = new Error(detail);
            failure.logs = logs;
            failure.cause = e;
            failure.errorName = e && typeof e === "object" && "name" in e ? String(e.name) : "Error";
            throw failure;
        }
    }
    function formatJavaScriptFailure(error) {
        const logs = (error?.logs ?? []).join('\n');
        return `Script execution failed: ${error?.message ?? String(error)}${logs ? `\n\nLogs before error:\n${logs}` : ''}`;
    }
    // Helper function to execute JavaScript code and capture logs/completion value.
    async function executeJavaScript(script) {
        try {
            return (await evaluateJavaScript(script)).output;
        }
        catch (error) {
            console.error("JavaScript execution failed", error);
            throw new Error(formatJavaScriptFailure(error));
        }
    }
    async function executeJavaScriptStructured(script) {
        const startedAt = Date.now();
        try {
            const { output } = await evaluateJavaScript(script);
            return { output, data: output, stdout: output, stderr: "", exit_code: 0, exitCode: 0, timed_out: false, timedOut: false, phase: "javascript es5", environment: "quickjs", language: "javascript", durationMs: Date.now() - startedAt };
        }
        catch (error) {
            const message = formatJavaScriptFailure(error);
            const stdout = (error?.logs ?? []).join('\n');
            const errorName = error?.cause && typeof error.cause === "object" && "name" in error.cause ? String(error.cause.name) : "Error";
            const stderr = `${errorName}: ${error?.message ?? String(error)}`;
            const execution = { stdout, stderr, exit_code: 1, exitCode: 1, timed_out: false, timedOut: false, phase: "javascript es5", environment: "quickjs", language: "javascript", durationMs: Date.now() - startedAt };
            const failure = new Error(message);
            failure.execution = execution;
            throw failure;
        }
    }
    // Exit codes are authoritative; only detect launcher diagnostics that can be emitted with rc=0.
    function hasError(output) {
        return /(?:^|\n)(?:bash|sh|busybox): .*?(?:command not found|No such file or directory)(?:\n|$)/i.test(output);
    }
    async function main() {
        // Ensure /tmp exists
        const tmpResult = await executeFromHome("mkdir -p /tmp");
        if (tmpResult.exitCode !== 0) {
            throw new Error(`创建临时目录失败：\n${tmpResult.output}`);
        }
        const results = {
            javascript: await testJavaScript(),
            python: await testPython(),
            ruby: await testRuby(),
            go: await testGo(),
            rust: await testRust(),
            c: await testC(),
            cpp: await testCpp()
        };
        // Format results for display
        let summary = "代码执行器功能测试结果：\n";
        for (const [lang, result] of Object.entries(results)) {
            summary += `${lang}: ${result.success ? '✅ 成功' : '❌ 失败'} - ${result.message}\n`;
        }
        return summary;
    }
    // 测试JavaScript执行功能
    async function testJavaScript() {
        try {
            // 测试简单的JS代码
            const script = "console.log('JavaScript 运行正常'); const testVar = 42; return '测试值: ' + testVar;";
            const result = await executeJavaScript(script);
            const expectedOutput = `JavaScript 运行正常\nReturn value: "测试值: 42"`;
            if (result !== expectedOutput) {
                return { success: false, message: `JavaScript执行器测试失败: 期望 "${expectedOutput}", 实际 "${result}"` };
            }
            return { success: true, message: "JavaScript执行器测试成功" };
        }
        catch (error) {
            console.error("JavaScript executor self-test failed", error);
            return { success: false, message: `JavaScript执行器测试失败: ${error.message}` };
        }
    }
    // 测试Python执行功能  
    async function testPython() {
        try {
            // Validate the same persistent venv used by run_python and package installs.
            const { pythonBin } = await ensurePersistentVenv();
            const pythonCheckResult = await executeFromHome(`${pythonBin} --version`);
            if (pythonCheckResult.exitCode !== 0 || hasError(pythonCheckResult.output)) {
                return { success: false, message: "Python venv 不可用，请检查 ~/.code_runner/py" };
            }
            // 测试简单的Python代码
            const script = "print('Python运行正常')";
            const tempPyFile = `/tmp/code_runner_${createTempToken("python")}.py`;
            await writeTextFile(tempPyFile, script);
            const runResult = await executeFromHome(`${pythonBin} ${tempPyFile}`);
            await executeFromHome(`rm -f ${tempPyFile}`);
            if (runResult.exitCode !== 0 || hasError(runResult.output) || !runResult.output.includes("Python运行正常")) {
                return { success: false, message: `Python执行器测试失败: ${runResult.output}` };
            }
            return { success: true, message: "Python执行器测试成功" };
        }
        catch (error) {
            console.error("Python executor self-test failed", error);
            return { success: false, message: `Python执行器测试失败: ${error.message}` };
        }
    }
    // 测试Ruby执行功能
    async function testRuby() {
        try {
            // 检查Ruby是否可用
            const rubyCheckResult = await executeFromHome("ruby --version");
            if (rubyCheckResult.exitCode !== 0 || hasError(rubyCheckResult.output)) {
                return { success: false, message: "Ruby不可用，请确保已安装Ruby" };
            }
            // 测试简单的Ruby代码
            const script = "puts 'Ruby运行正常'";
            const tempRbFile = `/tmp/code_runner_${createTempToken("ruby")}.rb`;
            await writeTextFile(tempRbFile, script);
            const runResult = await executeFromHome(`ruby ${tempRbFile}`);
            await executeFromHome(`rm -f ${tempRbFile}`);
            if (runResult.exitCode !== 0 || hasError(runResult.output) || !runResult.output.includes("Ruby运行正常")) {
                return { success: false, message: `Ruby执行器测试失败: ${runResult.output}` };
            }
            return { success: true, message: "Ruby执行器测试成功" };
        }
        catch (error) {
            console.error("Ruby executor self-test failed", error);
            return { success: false, message: `Ruby执行器测试失败: ${error.message}` };
        }
    }
    // 测试Go执行功能
    async function testGo() {
        try {
            // 检查Go是否可用
            const goCheckResult = await executeFromHome("go version");
            if (goCheckResult.exitCode !== 0 || hasError(goCheckResult.output)) {
                return { success: false, message: "Go不可用，请确保已安装Go" };
            }
            // 测试简单的Go代码
            const script = `
package main
import "fmt"
func main() {
  fmt.Println("Go运行正常")
}`;
            const tempGoDir = `/tmp/code_runner_${createTempToken("go")}`;
            const tempGoFile = `${tempGoDir}/main.go`;
            const tempGoExec = `${tempGoDir}/main`;
            await executeFromHome(`mkdir -p ${tempGoDir}`);
            await writeTextFile(tempGoFile, script);
            const compileResult = await executeTerminalCommand(buildSubshellCommand(tempGoDir, "go build -o main main.go"));
            if (compileResult.exitCode !== 0 || hasError(compileResult.output)) {
                await executeFromHome(`rm -rf ${tempGoDir}`);
                return { success: false, message: `Go 编译失败: ${compileResult.output}` };
            }
            const runResult = await executeFromHome(tempGoExec);
            await executeFromHome(`rm -rf ${tempGoDir}`);
            if (runResult.exitCode !== 0 || hasError(runResult.output) || !runResult.output.includes("Go运行正常")) {
                return { success: false, message: `Go 执行失败: ${runResult.output}` };
            }
            return { success: true, message: "Go执行器测试成功" };
        }
        catch (error) {
            console.error("Go executor self-test failed", error);
            return { success: false, message: `Go执行器测试失败: ${error.message}` };
        }
    }
    // 检查并配置Rust环境
    async function ensureRustConfigured() {
        // 在有效目录中运行，避免 "Could not locate working directory" 错误
        let rustCheckResult = await executeTerminalCommand(buildSubshellCommand("/tmp", `${RUST_TOOLCHAIN_ENV} && rustc --version && cargo --version`));
        if (rustCheckResult.exitCode === 0 && !hasError(rustCheckResult.output)) {
            return { success: true, message: "Rust环境已配置" };
        }
        // 如果未配置默认工具链，则尝试设置
        if (rustCheckResult.output.includes("no default is configured")) {
            const setupResult = await executeFromHome(`${RUST_TOOLCHAIN_ENV} && export RUSTUP_DIST_SERVER="https://mirrors.ustc.edu.cn/rust-static" && export RUSTUP_UPDATE_ROOT="https://mirrors.ustc.edu.cn/rust-static/rustup" && rustup default stable`);
            if (setupResult.exitCode !== 0 || hasError(setupResult.output)) {
                return { success: false, message: `运行 'rustup default stable' 失败: ${setupResult.output}` };
            }
            // 再次检查
            rustCheckResult = await executeTerminalCommand(buildSubshellCommand("/tmp", `${RUST_TOOLCHAIN_ENV} && rustc --version && cargo --version`));
            if (rustCheckResult.exitCode === 0 && !hasError(rustCheckResult.output)) {
                return { success: true, message: "Rust环境已自动配置" };
            }
        }
        return { success: false, message: `Rust环境检查失败: ${rustCheckResult.output}` };
    }
    // 测试Rust执行功能
    async function testRust() {
        try {
            const rustConfig = await ensureRustConfigured();
            if (!rustConfig.success) {
                return { success: false, message: rustConfig.message };
            }
            // 测试简单的Rust代码
            const script = `
fn main() {
  println!("Rust运行正常");
}`;
            const tempRustDir = `/tmp/code_runner_${createTempToken("rust")}`;
            const tempRustSrcDir = `${tempRustDir}/src`;
            const tempRustFile = `${tempRustSrcDir}/main.rs`;
            const cargoToml = `
[package]
name = "test_rust"
version = "0.1.0"
edition = "2021"
[dependencies]
`;
            await executeFromHome(`mkdir -p ${tempRustSrcDir}`);
            await writeTextFile(`${tempRustDir}/Cargo.toml`, cargoToml);
            await writeTextFile(tempRustFile, script);
            // 在有效目录中运行 cargo
            const compileResult = await executeTerminalCommand(buildSubshellCommand(tempRustDir, `${RUST_TOOLCHAIN_ENV} && ${CARGO_MIRROR_ENV} && cargo build --release`));
            if (compileResult.exitCode !== 0 || hasError(compileResult.output)) {
                await executeFromHome(`rm -rf ${tempRustDir}`);
                return { success: false, message: `Rust 编译失败: ${compileResult.output}` };
            }
            const execPath = `${tempRustDir}/target/release/test_rust`;
            const runResult = await executeFromHome(execPath);
            await executeFromHome(`rm -rf ${tempRustDir}`);
            if (runResult.exitCode !== 0 || hasError(runResult.output) || !runResult.output.includes("Rust运行正常")) {
                return { success: false, message: `Rust 执行失败: ${runResult.output}` };
            }
            return { success: true, message: "Rust执行器测试成功" };
        }
        catch (error) {
            console.error("Rust executor self-test failed", error);
            return { success: false, message: `Rust执行器测试失败: ${error.message}` };
        }
    }
    // 测试C执行功能
    async function testC() {
        try {
            // 检查gcc是否可用
            const gccCheckResult = await executeFromHome("gcc --version");
            if (gccCheckResult.exitCode !== 0 || hasError(gccCheckResult.output)) {
                return { success: false, message: "GCC不可用，请确保已安装gcc" };
            }
            // 测试简单的C代码
            const script = `
#include <stdio.h>
int main() {
  printf("C运行正常\\n");
  return 0;
}`;
            const tempCFile = `/tmp/code_runner_${createTempToken("c")}.c`;
            const tempCExec = `/tmp/code_runner_${createTempToken("c_exec")}`;
            await writeTextFile(tempCFile, script);
            const compileResult = await executeFromHome(`gcc -O3 -march=native -fopenmp ${tempCFile} -o ${tempCExec}`);
            if (compileResult.exitCode !== 0 || hasError(compileResult.output)) {
                await executeFromHome(`rm -f ${tempCFile} ${tempCExec}`);
                return { success: false, message: `C 编译失败: ${compileResult.output}` };
            }
            const runResult = await executeFromHome(tempCExec);
            await executeFromHome(`rm -f ${tempCFile} ${tempCExec}`);
            if (runResult.exitCode !== 0 || hasError(runResult.output) || !runResult.output.includes("C运行正常")) {
                return { success: false, message: `C 执行失败: ${runResult.output}` };
            }
            return { success: true, message: "C执行器测试成功" };
        }
        catch (error) {
            console.error("C executor self-test failed", error);
            return { success: false, message: `C执行器测试失败: ${error.message}` };
        }
    }
    // 测试C++执行功能
    async function testCpp() {
        try {
            // 检查g++是否可用
            const gppCheckResult = await executeFromHome("g++ --version");
            if (gppCheckResult.exitCode !== 0 || hasError(gppCheckResult.output)) {
                return { success: false, message: "G++不可用，请确保已安装g++" };
            }
            // 测试简单的C++代码
            const script = `
#include <iostream>
int main() {
  std::cout << "C++运行正常" << std::endl;
  return 0;
}`;
            const tempCppFile = `/tmp/code_runner_${createTempToken("cpp")}.cpp`;
            const tempCppExec = `/tmp/code_runner_${createTempToken("cpp_exec")}`;
            await writeTextFile(tempCppFile, script);
            const compileResult = await executeFromHome(`g++ -O3 -march=native -fopenmp ${tempCppFile} -o ${tempCppExec}`);
            if (compileResult.exitCode !== 0 || hasError(compileResult.output)) {
                await executeFromHome(`rm -f ${tempCppFile} ${tempCppExec}`);
                return { success: false, message: `C++ 编译失败: ${compileResult.output}` };
            }
            const runResult = await executeFromHome(tempCppExec);
            await executeFromHome(`rm -f ${tempCppFile} ${tempCppExec}`);
            if (runResult.exitCode !== 0 || hasError(runResult.output) || !runResult.output.includes("C++运行正常")) {
                return { success: false, message: `C++ 执行失败: ${runResult.output}` };
            }
            return { success: true, message: "C++执行器测试成功" };
        }
        catch (error) {
            console.error("C++ executor self-test failed", error);
            return { success: false, message: `C++执行器测试失败: ${error.message}` };
        }
    }
    async function run_javascript_es5(params) {
        const script = params.script;
        if (!script || script.trim() === "") {
            throw new Error("请提供要执行的脚本内容");
        }
        return executeJavaScriptStructured(script);
    }
    async function run_javascript_file(params) {
        const filePath = params.file_path;
        if (!filePath || filePath.trim() === "") {
            throw new Error("请提供要执行的 JavaScript 文件路径");
        }
        // Keep JavaScript file execution in the same Ubuntu/proot filesystem as every other
        // *_file tool. Android Tools.Files.read() would make /sdcard visible only to this tool and
        // make ordinary files created in the Ubuntu session appear to be missing.
        const escapedPath = escapeForShell(filePath);
        const fileExistsResult = await executeTerminalCommand(`test -f '${escapedPath}'`);
        if (fileExistsResult.exitCode !== 0) {
            throw new Error(`JavaScript 文件不存在或路径错误: ${filePath}`);
        }
        const fileResult = await executeTerminalCommand(`cat '${escapedPath}'`);
        if (fileResult.exitCode !== 0) {
            throw new Error(`无法读取文件: ${filePath}\n${fileResult.output}`);
        }
        return executeJavaScriptStructured(fileResult.output);
    }
    async function run_javascript_node(params) {
        const script = params.script;
        if (!script || script.trim() === "") {
            throw new Error("请提供要执行的 JavaScript 脚本内容");
        }
        // 先锁定本次产物目标，再安装依赖、写暂存源码或编译。
        return runNodeAtRoot(script, params.node_flags || "", resolveArtifactRoot());
    }
    async function runNodeAtRoot(script, nodeFlags, artifactRoot, validateStdout) {
        const { workspaceDir } = await ensurePersistentNodeWorkspace();
        const tempFileName = `temp_script_node_${createTempToken("node")}.js`;
        const tempFilePath = `${workspaceDir}/${tempFileName}`;
        try {
            await writeTextFile(tempFilePath, script);
            return await executeSourceCommand(`NODE_PATH=${workspaceDir}/node_modules node ${nodeFlags} ${tempFilePath}`.trim(), "node run", tempFilePath, script, artifactRoot, undefined, "javascript", validateStdout);
        }
        finally {
            if (!retainedSources.delete(tempFilePath))
                await executeFromHome(`rm -f ${tempFilePath}`).catch(err => console.error(`删除临时文件失败: ${err.message}`));
        }
    }
    async function run_javascript_node_file(params) {
        const filePath = params.file_path;
        if (!filePath || filePath.trim() === "") {
            throw new Error("请提供要执行的 JavaScript 文件路径");
        }
        const { workspaceDir } = await ensurePersistentNodeWorkspace();
        const escapedPath = escapeForShell(filePath);
        const fileExistsResult = await executeTerminalCommand(`test -f '${escapedPath}'`);
        if (fileExistsResult.exitCode !== 0 || hasError(fileExistsResult.output)) {
            throw new Error(`JavaScript 文件不存在或路径错误: ${filePath}`);
        }
        const nodeFlags = params.node_flags || "";
        const sourcePath = await absoluteSourcePath(filePath);
        return await executeSourceCommand(`NODE_PATH=${workspaceDir}/node_modules node ${nodeFlags} '${escapedPath}'`.trim(), "node run", sourcePath, undefined, undefined, undefined, "javascript");
    }
    async function run_python(params) {
        const script = params.script;
        if (!script || script.trim() === "") {
            throw new Error("请提供要执行的 Python 脚本内容");
        }
        // 先锁定本次产物目标，再安装依赖、写暂存源码或编译。
        const artifactRoot = resolveArtifactRoot();
        const pythonFlags = buildPythonFlags(params.python_flags);
        if (script.includes("\0") || params.script_args?.includes("\0")) {
            throw new Error("Python 源码和 script_args 不能包含 NUL");
        }
        let workingDirectory;
        if (params.cwd !== undefined) {
            if (typeof params.cwd !== "string" || !params.cwd.trim() || /[\0\r\n]/.test(params.cwd)) {
                throw new Error("cwd 必须是非空的 Linux 绝对目录路径（不能包含 NUL 或换行）");
            }
            if (!params.cwd.startsWith("/")) {
                throw new Error(`cwd 必须是 Linux 绝对目录路径：${params.cwd}`);
            }
            const segments = params.cwd.split("/");
            if (segments.includes(".") || segments.includes("..")) {
                throw new Error(`cwd 不能包含 . 或 .. 路径段：${params.cwd}`);
            }
            workingDirectory = params.cwd.length > 1 ? params.cwd.replace(/\/+$/, "") : "/";
        }
        const scriptArgs = buildPipeSeparatedShellArgs(params.script_args);
        if (workingDirectory !== undefined) {
            const quotedCwd = escapeForShell(workingDirectory);
            const cwdCheck = await executeTerminalCommand(`test -d '${quotedCwd}' && test -r '${quotedCwd}' && test -x '${quotedCwd}'`);
            if (cwdCheck.exitCode !== 0 || hasError(cwdCheck.output)) {
                throw new Error(`cwd 不存在或不是可读目录：${workingDirectory}`);
            }
        }
        // Validate caller-controlled arguments before initializing the persistent interpreter.
        const { pythonBin } = await ensurePersistentVenv();
        const tempFilePath = `/tmp/code_runner_${createTempToken("python")}.py`;
        const escapedTempFilePath = escapeForShell(tempFilePath);
        try {
            await writeTextFile(tempFilePath, script);
            // 批处理不能继承共享 PTY 的输入，否则 input()/子进程会等待 AI 无法提供的按键。
            return await executeSourceCommand(`${pythonBin} -u ${pythonFlags} -- '${escapedTempFilePath}' ${scriptArgs}`, "python", tempFilePath, script, artifactRoot, workingDirectory, "python");
        }
        finally {
            if (!retainedSources.delete(tempFilePath))
                await executeFromHome(`rm -f ${tempFilePath}`).catch(err => console.error(`删除临时文件失败: ${err.message}`));
        }
    }
    async function run_python_file(params) {
        const filePath = params.file_path;
        if (!filePath || filePath.trim() === "") {
            throw new Error("请提供要执行的 Python 文件路径");
        }
        const pythonFlags = buildPythonFlags(params.python_flags);
        if (filePath.includes("\0") || params.script_args?.includes("\0")) {
            throw new Error("Python file_path 和 script_args 不能包含 NUL");
        }
        const scriptArgs = buildPipeSeparatedShellArgs(params.script_args);
        // 即使加 --，Python 仍将单独的 '-' 当作 stdin；显式相对路径保留文件含义。
        const escapedPath = escapeForShell(filePath.startsWith("-") ? `./${filePath}` : filePath);
        const fileExistsResult = await executeTerminalCommand(`test -f '${escapedPath}'`);
        if (fileExistsResult.exitCode !== 0 || hasError(fileExistsResult.output)) {
            throw new Error(`Python 文件不存在或路径错误: ${filePath}`);
        }
        // Use persistent venv interpreter
        const { pythonBin } = await ensurePersistentVenv();
        const sourcePath = await absoluteSourcePath(filePath);
        return executeSourceCommand(`${pythonBin} -u ${pythonFlags} -- '${escapedPath}' ${scriptArgs}`, "python", sourcePath);
    }
    async function run_ruby(params) {
        const script = params.script;
        if (!script || script.trim() === "") {
            throw new Error("请提供要执行的 Ruby 脚本内容");
        }
        // 先锁定本次产物目标，再安装依赖、写暂存源码或编译。
        const artifactRoot = resolveArtifactRoot();
        const rubyFlags = params.ruby_flags || "";
        const tempFilePath = `/tmp/code_runner_${createTempToken("ruby")}.rb`;
        try {
            await writeTextFile(tempFilePath, script);
            return await executeSourceCommand(`ruby ${rubyFlags} ${tempFilePath}`, "ruby run", tempFilePath, script, artifactRoot, undefined, "ruby");
        }
        finally {
            if (!retainedSources.delete(tempFilePath))
                await executeFromHome(`rm -f ${tempFilePath}`).catch(err => console.error(`删除临时文件失败: ${err.message}`));
        }
    }
    async function run_ruby_file(params) {
        const filePath = params.file_path;
        if (!filePath || filePath.trim() === "") {
            throw new Error("请提供要执行的 Ruby 文件路径");
        }
        const escapedPath = escapeForShell(filePath);
        const fileExistsResult = await executeTerminalCommand(`test -f '${escapedPath}'`);
        if (fileExistsResult.exitCode !== 0 || hasError(fileExistsResult.output)) {
            throw new Error(`Ruby 文件不存在或路径错误: ${filePath}`);
        }
        const rubyFlags = params.ruby_flags || "";
        const sourcePath = await absoluteSourcePath(filePath);
        return await executeSourceCommand(`ruby ${rubyFlags} '${escapedPath}'`, "ruby run", sourcePath, undefined, undefined, undefined, "ruby");
    }
    async function run_go(params) {
        const script = params.script;
        if (!script || script.trim() === "") {
            throw new Error("请提供要执行的 Go 代码内容");
        }
        // 先锁定本次产物目标，再安装依赖、写暂存源码或编译。
        const artifactRoot = resolveArtifactRoot();
        const buildFlags = params.build_flags || "";
        const tempDirPath = `/tmp/code_runner_${createTempToken("go")}`;
        const tempFilePath = `${tempDirPath}/main.go`;
        try {
            await executeFromHome(`mkdir -p ${tempDirPath}`);
            await writeTextFile(tempFilePath, script);
            await executeSourceCommand(buildSubshellCommand(tempDirPath, `go build ${buildFlags} -o main main.go`), "go compile", tempFilePath, script, undefined, undefined, "go");
            return await executeSourceCommand(`${tempDirPath}/main`, "go run", tempFilePath, script, artifactRoot, undefined, "go");
        }
        finally {
            if (!retainedSources.delete(tempFilePath))
                await executeFromHome(`rm -rf ${tempDirPath}`).catch(err => console.error(`删除临时目录失败: ${err.message}`));
        }
    }
    async function run_go_file(params) {
        const filePath = params.file_path;
        if (!filePath || filePath.trim() === "") {
            throw new Error("请提供要执行的 Go 文件路径");
        }
        const escapedPath = escapeForShell(filePath);
        const tempExecPath = `/tmp/code_runner_${createTempToken("go_exec")}`;
        const escapedTempExecPath = escapeForShell(tempExecPath);
        const fileExistsResult = await executeTerminalCommand(`test -f '${escapedPath}'`);
        if (fileExistsResult.exitCode !== 0 || hasError(fileExistsResult.output)) {
            throw new Error(`Go 文件不存在或路径错误: ${filePath}`);
        }
        const buildFlags = params.build_flags || "";
        const sourcePath = await absoluteSourcePath(filePath);
        try {
            await executeSourceCommand(`go build ${buildFlags} -o '${escapedTempExecPath}' '${escapedPath}'`, "go compile", sourcePath, undefined, undefined, undefined, "go");
            return await executeSourceCommand(`'${escapedTempExecPath}'`, "go run", sourcePath, undefined, undefined, undefined, "go");
        }
        finally {
            retainedSources.delete(sourcePath);
            await executeTerminalCommand(`rm -f '${escapedTempExecPath}'`).catch(err => console.error(`删除临时文件失败: ${err.message}`));
        }
    }
    async function run_rust(params) {
        const script = params.script;
        if (!script || script.trim() === "") {
            throw new Error("请提供要执行的 Rust 代码内容");
        }
        // 先锁定本次产物目标，再安装依赖、写暂存源码或编译。
        const artifactRoot = resolveArtifactRoot();
        const rustConfig = await ensureRustConfigured();
        if (!rustConfig.success) {
            throw new Error(rustConfig.message);
        }
        const cargoFlags = params.cargo_flags || "--release";
        const buildMode = cargoFlags.includes("--release") ? "release" : "debug";
        const tempDirPath = `/tmp/code_runner_${createTempToken("rust")}`;
        try {
            const cargoToml = `
[package]
name = "temp_rust_script"
version = "0.1.0"
edition = "2021"

[dependencies]
      `;
            await executeFromHome(`mkdir -p ${tempDirPath}/src`, 10000);
            await writeTextFile(`${tempDirPath}/Cargo.toml`, cargoToml);
            await writeTextFile(`${tempDirPath}/src/main.rs`, script);
            await executeSourceCommand(buildSubshellCommand(tempDirPath, `${RUST_TOOLCHAIN_ENV} && ${CARGO_MIRROR_ENV} && cargo build ${cargoFlags}`), "rust compile", `${tempDirPath}/src/main.rs`, script);
            const execPath = `${tempDirPath}/target/${buildMode}/temp_rust_script`;
            return await executeSourceCommand(execPath, "rust run", `${tempDirPath}/src/main.rs`, script, artifactRoot);
        }
        finally {
            if (!retainedSources.delete(`${tempDirPath}/src/main.rs`))
                await executeFromHome(`rm -rf ${tempDirPath}`).catch(err => console.error(`删除临时目录失败: ${err.message}`));
        }
    }
    async function run_rust_file(params) {
        const filePath = params.file_path;
        if (!filePath || filePath.trim() === "") {
            throw new Error("请提供要执行的 Rust 文件路径");
        }
        const escapedPath = escapeForShell(filePath);
        const fileExistsResult = await executeTerminalCommand(`test -f '${escapedPath}'`);
        if (fileExistsResult.exitCode !== 0 || hasError(fileExistsResult.output)) {
            throw new Error(`Rust 文件不存在或路径错误: ${filePath}`);
        }
        const rustConfig = await ensureRustConfigured();
        if (!rustConfig.success) {
            throw new Error(rustConfig.message);
        }
        const cargoFlags = params.cargo_flags || "--release";
        const buildMode = cargoFlags.includes("--release") ? "release" : "debug";
        const tempDirPath = `/tmp/code_runner_${createTempToken("rust")}`;
        try {
            const cargoToml = `
[package]
name = "temp_rust_script"
version = "0.1.0"
edition = "2021"

[dependencies]
      `;
            await executeFromHome(`mkdir -p ${tempDirPath}/src`, 10000);
            await writeTextFile(`${tempDirPath}/Cargo.toml`, cargoToml);
            const readResult = await executeTerminalCommand(`cp -- '${escapedPath}' '${tempDirPath}/src/main.rs'`);
            if (readResult.exitCode !== 0 || hasError(readResult.output)) {
                throw new Error(`无法读取文件: ${filePath}`);
            }
            // 文件复制留在同一 Linux provider；不能经有界 PTY cat 再写回，否则大源码被截断。
            await executeSourceCommand(buildSubshellCommand(tempDirPath, `${RUST_TOOLCHAIN_ENV} && ${CARGO_MIRROR_ENV} && cargo build ${cargoFlags}`), "rust compile", `${tempDirPath}/src/main.rs`, undefined);
            const execPath = `${tempDirPath}/target/${buildMode}/temp_rust_script`;
            return await executeSourceCommand(execPath, "rust run", `${tempDirPath}/src/main.rs`, undefined);
        }
        finally {
            if (!retainedSources.delete(`${tempDirPath}/src/main.rs`))
                await executeFromHome(`rm -rf ${tempDirPath}`).catch(err => console.error(`删除临时目录失败: ${err.message}`));
        }
    }
    async function run_c(params) {
        const script = params.script;
        if (!script || script.trim() === "") {
            throw new Error("请提供要执行的 C 代码内容");
        }
        // 先锁定本次产物目标，再安装依赖、写暂存源码或编译。
        const artifactRoot = resolveArtifactRoot();
        const compileFlags = params.compile_flags || "-O3 -march=native -fopenmp";
        const tempFilePath = `/tmp/code_runner_${createTempToken("c")}.c`;
        const tempExecPath = `/tmp/code_runner_${createTempToken("c_exec")}`;
        try {
            await writeTextFile(tempFilePath, script);
            await executeSourceCommand(buildSubshellCommand("$HOME", `gcc ${compileFlags} ${tempFilePath} -o ${tempExecPath}`), "c compile", tempFilePath, script);
            return await executeSourceCommand(tempExecPath, "c run", tempFilePath, script, artifactRoot);
        }
        finally {
            if (!retainedSources.delete(tempFilePath))
                await executeFromHome(`rm -f ${tempFilePath} ${tempExecPath}`).catch(err => console.error(`删除临时文件失败: ${err.message}`));
        }
    }
    async function run_c_file(params) {
        const filePath = params.file_path;
        if (!filePath || filePath.trim() === "") {
            throw new Error("请提供要执行的 C 文件路径");
        }
        const escapedPath = escapeForShell(filePath);
        const tempExecPath = `/tmp/code_runner_${createTempToken("c_exec")}`;
        const escapedTempExecPath = escapeForShell(tempExecPath);
        const fileExistsResult = await executeTerminalCommand(`test -f '${escapedPath}'`);
        if (fileExistsResult.exitCode !== 0 || hasError(fileExistsResult.output)) {
            throw new Error(`C 文件不存在或路径错误: ${filePath}`);
        }
        const sourcePath = await absoluteSourcePath(filePath);
        const compileFlags = params.compile_flags || "-O3 -march=native -fopenmp";
        try {
            await executeSourceCommand(`gcc ${compileFlags} '${escapedPath}' -o '${escapedTempExecPath}'`, "c compile", sourcePath, undefined);
            return await executeSourceCommand(`'${escapedTempExecPath}'`, "c run", sourcePath, undefined);
        }
        finally {
            await executeTerminalCommand(`rm -f '${escapedTempExecPath}'`).catch(err => console.error(`删除临时文件失败: ${err.message}`));
        }
    }
    async function run_cpp(params) {
        const script = params.script;
        if (!script || script.trim() === "") {
            throw new Error("请提供要执行的 C++ 代码内容");
        }
        // 先锁定本次产物目标，再安装依赖、写暂存源码或编译。
        const artifactRoot = resolveArtifactRoot();
        const compileFlags = params.compile_flags || "-O3 -march=native -fopenmp";
        const tempFilePath = `/tmp/code_runner_${createTempToken("cpp")}.cpp`;
        const tempExecPath = `/tmp/code_runner_${createTempToken("cpp_exec")}`;
        try {
            await writeTextFile(tempFilePath, script);
            await executeSourceCommand(buildSubshellCommand("$HOME", `g++ ${compileFlags} ${tempFilePath} -o ${tempExecPath}`), "cpp compile", tempFilePath, script);
            return await executeSourceCommand(tempExecPath, "cpp run", tempFilePath, script, artifactRoot);
        }
        finally {
            if (!retainedSources.delete(tempFilePath))
                await executeFromHome(`rm -f ${tempFilePath} ${tempExecPath}`).catch(err => console.error(`删除临时文件失败: ${err.message}`));
        }
    }
    async function run_cpp_file(params) {
        const filePath = params.file_path;
        if (!filePath || filePath.trim() === "") {
            throw new Error("请提供要执行的 C++ 文件路径");
        }
        const escapedPath = escapeForShell(filePath);
        const tempExecPath = `/tmp/code_runner_${createTempToken("cpp_exec")}`;
        const escapedTempExecPath = escapeForShell(tempExecPath);
        const fileExistsResult = await executeTerminalCommand(`test -f '${escapedPath}'`);
        if (fileExistsResult.exitCode !== 0 || hasError(fileExistsResult.output)) {
            throw new Error(`C++ 文件不存在或路径错误: ${filePath}`);
        }
        const sourcePath = await absoluteSourcePath(filePath);
        const compileFlags = params.compile_flags || "-O3 -march=native -fopenmp";
        try {
            await executeSourceCommand(`g++ ${compileFlags} '${escapedPath}' -o '${escapedTempExecPath}'`, "cpp compile", sourcePath, undefined);
            return await executeSourceCommand(`'${escapedTempExecPath}'`, "cpp run", sourcePath, undefined);
        }
        finally {
            await executeTerminalCommand(`rm -f '${escapedTempExecPath}'`).catch(err => console.error(`删除临时文件失败: ${err.message}`));
        }
    }
    function webappSmokeRuntime(options) {
        const fs = require("fs"), path = require("path"), vm = require("vm"), Buffer = require("buffer").Buffer;
        const frames = options.frames ?? 6000, width = options.width ?? 390, height = options.height ?? 844;
        const watches = [...new Set([...(options.watch ?? []), ...(options.expect ?? [])])], clicks = options.clicks ?? [];
        const observed = Object.fromEntries(watches.map(word => [word, { count: 0, firstFrame: null }]));
        const rendered = new Set(), logs = [], crashes = [];
        let frame = 0, now = 0, nextId = 0, framesRun = 0, random = (options.seed ?? 1) >>> 0 || 1;
        const raf = new Map(), timers = new Map();
        const record = (value) => {
            for (const word of watches)
                if (value.includes(word)) {
                    observed[word].count++;
                    if (observed[word].firstFrame === null)
                        observed[word].firstFrame = frame;
                }
        };
        const log = (...args) => {
            const value = args.map(value => typeof value === "string" ? value : JSON.stringify(value)).join(" ");
            record(value);
            if (logs.length < 2000)
                logs.push(`[${frame}] ${value.slice(0, 2000)}`);
        };
        const noop = () => { };
        class SmokeEvent {
            constructor(type, init = {}) {
                this.propagationStopped = false;
                this.immediatePropagationStopped = false;
                this.defaultPrevented = false;
                this.type = type;
                Object.assign(this, init);
            }
            preventDefault() { this.defaultPrevented = true; }
            stopPropagation() { this.propagationStopped = true; }
            stopImmediatePropagation() { this.propagationStopped = true; this.immediatePropagationStopped = true; }
        }
        const eventTarget = () => {
            const listeners = new Map();
            return {
                addEventListener(type, fn) { if (typeof fn !== "function" && !(fn && typeof fn.handleEvent === "function"))
                    return; if (!listeners.has(type))
                    listeners.set(type, new Set()); listeners.get(type).add(fn); },
                removeEventListener(type, fn) { listeners.get(type)?.delete(fn); },
                dispatchEvent(event) {
                    event.target ?? (event.target = this);
                    event.currentTarget = this;
                    const handler = this["on" + event.type];
                    if (typeof handler === "function" && handler.call(this, event) === false)
                        event.preventDefault();
                    for (const fn of [...(listeners.get(event.type) ?? [])]) {
                        if (typeof fn === "function")
                            fn.call(this, event);
                        else
                            fn.handleEvent(event);
                        if (event.immediatePropagationStopped)
                            break;
                    }
                    return !event.defaultPrevented;
                },
            };
        };
        const basic = "save restore scale rotate translate transform setTransform resetTransform clearRect fillRect strokeRect beginPath closePath moveTo lineTo bezierCurveTo quadraticCurveTo arc arcTo ellipse rect fill stroke clip drawImage setLineDash";
        const full = basic + " roundRect reset drawFocusIfNeeded scrollPathIntoView";
        const capabilities = new Map();
        let unsupportedCount = 0, bufferBytes = 0, overBudget = false;
        const canvasOps = { imageBuffers: 0, putImageData: 0 };
        // Keep coverage outside page control flow: a page may catch a failed drawing operation.
        function unsupported(api) {
            unsupportedCount++;
            const name = /^[A-Za-z0-9_]{1,80}$/.test(api) ? api : "unknown";
            const prior = capabilities.get(name);
            if (prior)
                prior.count++;
            else if (capabilities.size < 16)
                capabilities.set(name, { api: name, firstFrame: frame, count: 1 });
            throw new Error("Unsupported Canvas API: " + name);
        }
        class SmokeImageData {
            constructor(input, size, rows) {
                const allocate = typeof input === "number";
                if (!allocate && (!ArrayBuffer.isView(input) || Object.prototype.toString.call(input) !== "[object Uint8ClampedArray]")) {
                    throw new TypeError("Expected RGBA8 data");
                }
                const w = allocate ? input : size;
                const h = allocate ? size : rows ?? input.length / 4 / w;
                if (!Number.isSafeInteger(w) || !Number.isSafeInteger(h) || w <= 0 || h <= 0) {
                    throw new RangeError("ImageData dimensions must be positive integers");
                }
                if (w > 4194304 / h || (allocate && bufferBytes + w * h * 4 > 67108864)) {
                    overBudget = true;
                    throw new RangeError("Smoke ImageData budget exceeded");
                }
                if (!allocate && input.length !== w * h * 4)
                    throw new RangeError("ImageData length mismatch");
                if ((allocate && arguments.length !== 2) || arguments.length > 3)
                    unsupported("ImageDataSettings");
                this.width = w;
                this.height = h;
                this.data = allocate ? new Uint8ClampedArray(w * h * 4) : input;
                if (allocate)
                    bufferBytes += this.data.byteLength;
                canvasOps.imageBuffers++;
            }
        }
        const makeContext = canvas => {
            const state = { canvas, globalAlpha: 1, fillStyle: "#000", strokeStyle: "#000", font: "10px sans-serif", lineWidth: 1, globalCompositeOperation: "source-over", textAlign: "start", textBaseline: "alphabetic", lineCap: "butt", lineJoin: "miter", shadowBlur: 0, shadowColor: "rgba(0,0,0,0)", shadowOffsetX: 0, shadowOffsetY: 0, imageSmoothingEnabled: true };
            for (const method of (options.canvasStub === "minimal" ? basic : full).split(" "))
                state[method] = noop;
            if (options.canvasStub !== "minimal") {
                state.createImageData = function (first, height) {
                    if (first instanceof SmokeImageData && arguments.length === 1)
                        return new SmokeImageData(first.width, first.height);
                    if (typeof first !== "number" || typeof height !== "number" || arguments.length !== 2)
                        unsupported("createImageDataSettings");
                    return new SmokeImageData(first, height);
                };
                state.putImageData = (image, ...coords) => {
                    if (!(image instanceof SmokeImageData) || ![2, 6].includes(coords.length) || !coords.every(Number.isFinite)) {
                        throw new TypeError("Invalid putImageData arguments");
                    }
                    const [dx, dy, x = 0, y = 0, w = image.width, h = image.height] = coords.map(Math.trunc);
                    const left = Math.max(0, -dx, Math.min(x, x + w));
                    const top = Math.max(0, -dy, Math.min(y, y + h));
                    const right = Math.min(image.width, (canvas.width ?? 300) - dx, Math.max(x, x + w));
                    const bottom = Math.min(image.height, (canvas.height ?? 150) - dy, Math.max(y, y + h));
                    if (right > left && bottom > top)
                        canvasOps.putImageData++;
                };
            }
            state.fillText = state.strokeText = value => { const text = String(value); record(text); if (rendered.size < 200)
                rendered.add(text.slice(0, 200)); };
            state.measureText = value => ({ width: String(value).length * 6, actualBoundingBoxAscent: 8, actualBoundingBoxDescent: 2 });
            state.createLinearGradient = state.createRadialGradient = state.createConicGradient = () => ({ addColorStop: noop });
            state.getLineDash = () => [];
            // 像素/几何查询不能用假值证明正确，要求真实浏览器验证。
            return new Proxy(state, { get(target, key) { if (key in target || typeof key === "symbol")
                    return target[key]; return unsupported(String(key)); }, set(target, key, value) { target[key] = value; return true; } });
        };
        const camelCase = (name) => name.startsWith("--") ? name : name.replace(/-([a-z])/g, (_, char) => char.toUpperCase());
        const splitCssTokens = (value) => {
            const tokens = [];
            let current = "", depth = 0, quote = "";
            for (const char of String(value ?? "")) {
                if (quote) {
                    current += char;
                    if (char === quote)
                        quote = "";
                    continue;
                }
                if (char === '"' || char === "'") {
                    quote = char;
                    current += char;
                    continue;
                }
                if (char === "(")
                    depth++;
                else if (char === ")")
                    depth = Math.max(0, depth - 1);
                if (/\s/.test(char) && depth === 0) {
                    if (current) {
                        tokens.push(current);
                        current = "";
                    }
                    continue;
                }
                current += char;
            }
            if (current)
                tokens.push(current);
            return tokens;
        };
        const parseDeclarations = (text) => {
            const declarations = {};
            const chunks = [];
            let depth = 0, quote = "", start = 0;
            for (let i = 0; i < text.length; i++) {
                const char = text[i];
                if (quote) {
                    if (char === "\\")
                        i++;
                    else if (char === quote)
                        quote = "";
                    continue;
                }
                if (char === '"' || char === "'") {
                    quote = char;
                    continue;
                }
                if (char === "(")
                    depth++;
                else if (char === ")")
                    depth = Math.max(0, depth - 1);
                else if (char === ";" && depth === 0) {
                    chunks.push(text.slice(start, i));
                    start = i + 1;
                }
            }
            chunks.push(text.slice(start));
            for (const chunk of chunks) {
                const colon = chunk.indexOf(":");
                if (colon <= 0)
                    continue;
                const name = chunk.slice(0, colon).trim().toLowerCase();
                if (!name)
                    continue;
                const value = chunk.slice(colon + 1).trim().replace(/\s*!important\s*$/i, "");
                if (name.startsWith("--"))
                    declarations[name] = value;
                else
                    declarations[camelCase(name)] = value;
            }
            return declarations;
        };
        const splitSelectorList = (text) => {
            const result = [];
            let depth = 0, quote = "", start = 0;
            for (let i = 0; i < text.length; i++) {
                const char = text[i];
                if (quote) {
                    if (char === "\\")
                        i++;
                    else if (char === quote)
                        quote = "";
                    continue;
                }
                if (char === '"' || char === "'") {
                    quote = char;
                    continue;
                }
                if (char === "[" || char === "(")
                    depth++;
                else if (char === "]" || char === ")")
                    depth = Math.max(0, depth - 1);
                else if (char === "," && depth === 0) {
                    result.push(text.slice(start, i).trim());
                    start = i + 1;
                }
            }
            result.push(text.slice(start).trim());
            return result.filter(Boolean);
        };
        const parseCompoundSelector = (text) => {
            const part = { tag: null, id: null, classes: [], attrs: [], pseudos: [] };
            let i = 0;
            if (text[i] === "*")
                i++;
            else if (/[a-zA-Z]/.test(text[i] ?? "")) {
                const start = i;
                while (i < text.length && /[\w-]/.test(text[i]))
                    i++;
                part.tag = text.slice(start, i).toLowerCase();
            }
            while (i < text.length) {
                const char = text[i];
                if (char === "#" || char === ".") {
                    const start = ++i;
                    while (i < text.length && /[\w-]/.test(text[i]))
                        i++;
                    const name = text.slice(start, i);
                    if (!name)
                        return null;
                    if (char === "#") {
                        if (part.id !== null)
                            return null;
                        part.id = name;
                    }
                    else
                        part.classes.push(name);
                }
                else if (char === "[") {
                    const end = text.indexOf("]", i + 1);
                    if (end < 0)
                        return null;
                    const body = text.slice(i + 1, end).trim();
                    const match = /^([\w:-]+)\s*(?:([~^$*|]?=)\s*(?:"([^"]*)"|'([^']*)'|([^\s\]]+)))?$/.exec(body);
                    if (!match)
                        return null;
                    part.attrs.push({ name: match[1].toLowerCase(), op: match[2], value: match[3] ?? match[4] ?? match[5] });
                    i = end + 1;
                }
                else if (char === ":") {
                    i++;
                    if (text[i] === ":")
                        i++;
                    const match = /^([\w-]+)(?:\(([^()]*)\))?/.exec(text.slice(i));
                    if (!match)
                        return null;
                    part.pseudos.push(match[1].toLowerCase() + (match[2] !== undefined ? `(${match[2]})` : ""));
                    i += match[0].length;
                }
                else
                    return null;
            }
            return part;
        };
        const parseComplexSelector = (text) => {
            const cleaned = text.trim().replace(/\s*([>+~])\s*/g, " $1 ");
            if (!cleaned)
                return null;
            const parts = [];
            let combinator = null;
            for (const token of cleaned.split(/\s+/)) {
                if (token === ">" || token === "+" || token === "~") {
                    if (!parts.length)
                        return null;
                    combinator = token;
                    continue;
                }
                const compound = parseCompoundSelector(token);
                if (!compound)
                    return null;
                parts.push({ combinator: parts.length ? (combinator ?? " ") : null, compound });
                combinator = null;
            }
            return parts.length ? parts : null;
        };
        const matchesCompound = (el, compound) => {
            if (!el || !el.__tag)
                return false;
            if (compound.tag && compound.tag !== el.__tag)
                return false;
            if (compound.id !== null && el.id !== compound.id)
                return false;
            for (const name of compound.classes)
                if (!el.classList.contains(name))
                    return false;
            for (const attr of compound.attrs) {
                const actual = el.getAttribute(attr.name);
                if (actual === null)
                    return false;
                if (!attr.op)
                    continue;
                const expected = attr.value ?? "";
                if (attr.op === "=" && actual !== expected)
                    return false;
                if (attr.op === "~=" && !actual.split(/\s+/).includes(expected))
                    return false;
                if (attr.op === "^=" && !actual.startsWith(expected))
                    return false;
                if (attr.op === "$=" && !actual.endsWith(expected))
                    return false;
                if (attr.op === "*=" && !actual.includes(expected))
                    return false;
                if (attr.op === "|=" && actual !== expected && !actual.startsWith(expected + "-"))
                    return false;
            }
            for (const pseudo of compound.pseudos) {
                if (pseudo === "root") {
                    if (el.__tag !== "html" || el.parentElement)
                        return false;
                }
                else if (pseudo === "first-child") {
                    if (!el.parentElement || el.parentElement.children[0] !== el)
                        return false;
                }
                else if (pseudo === "last-child") {
                    const siblings = el.parentElement?.children ?? [];
                    if (siblings[siblings.length - 1] !== el)
                        return false;
                }
                else if (pseudo === "only-child") {
                    const siblings = el.parentElement?.children ?? [];
                    if (siblings.length !== 1 || siblings[0] !== el)
                        return false;
                }
                else if (pseudo === "empty") {
                    if (el.children.length || textOf(el).length)
                        return false;
                }
                else
                    return false;
            }
            return true;
        };
        const matchesComplex = (el, parts, index) => {
            if (!el || !el.__tag || !matchesCompound(el, parts[index].compound))
                return false;
            if (index === 0)
                return true;
            const combinator = parts[index].combinator;
            if (combinator === ">")
                return matchesComplex(el.parentElement, parts, index - 1);
            if (combinator === " ") {
                for (let parent = el.parentElement; parent && parent.__tag; parent = parent.parentElement)
                    if (matchesComplex(parent, parts, index - 1))
                        return true;
                return false;
            }
            const siblings = el.parentElement?.children ?? [];
            const position = siblings.indexOf(el);
            if (combinator === "+")
                return position > 0 && matchesComplex(siblings[position - 1], parts, index - 1);
            if (combinator === "~") {
                for (let i = position - 1; i >= 0; i--)
                    if (matchesComplex(siblings[i], parts, index - 1))
                        return true;
                return false;
            }
            return false;
        };
        const parseSelectorList = (selector) => {
            if (typeof selector !== "string" || !selector.trim())
                throw new Error(`Unsupported DOM selector: ${String(selector)}`);
            return splitSelectorList(selector).map(part => { const parsed = parseComplexSelector(part); if (!parsed)
                throw new Error(`Unsupported DOM selector: ${selector}`); return parsed; });
        };
        let dispatchBubbling = noop;
        let layoutRects = new Map();
        let styleCache = new Map();
        let layoutOrderList = [];
        let layoutIndex = new Map();
        function textOf(node) {
            return node.nodeType === 3 ? node.data : node.__nodes.map(textOf).join("");
        }
        function textNode(data) {
            return {
                nodeType: 3, data, __parent: null,
                get textContent() { return this.data; },
                get parentNode() { return this.__parent; },
                get parentElement() { return this.__parent; },
            };
        }
        function removeFromParent(parent, child) {
            const index = parent.__nodes.indexOf(child);
            if (index < 0)
                throw new Error("Not a child");
            parent.__nodes.splice(index, 1);
            if (child.__tag)
                parent.__children.splice(parent.__children.indexOf(child), 1);
            child.__parent = null;
            return child;
        }
        const makeElement = (tag, id = "", attributes = {}) => {
            const normalizedTag = String(tag).toLowerCase();
            let classNameValue = "", elementId = id;
            const attrs = new Map();
            const childList = [];
            const dataset = {};
            const style = {};
            const element = eventTarget();
            Object.defineProperties(style, {
                setProperty: { value(name, value) { const key = camelCase(String(name)); if (value === undefined || value === null || value === "")
                        delete style[key];
                    else
                        style[key] = String(value).replace(/\s*!important\s*$/i, ""); } },
                getPropertyValue: { value(name) { return style[camelCase(String(name))] ?? ""; } },
                removeProperty: { value(name) { const key = camelCase(String(name)); const old = style[key]; delete style[key]; return old ?? ""; } },
                cssText: {
                    get() { return Object.keys(style).filter(key => typeof style[key] !== "function").map(key => `${key.replace(/[A-Z]/g, letter => "-" + letter.toLowerCase())}: ${style[key]}`).join("; "); },
                    set(value) { for (const key of Object.keys(style))
                        delete style[key]; Object.assign(style, parseDeclarations(String(value))); },
                },
            });
            const setClassName = (value) => {
                classNameValue = String(value ?? "").trim();
                attrs.set("class", classNameValue);
            };
            const classList = {
                get length() { return classNameValue.split(/\s+/).filter(Boolean).length; },
                get value() { return classNameValue; },
                set value(value) { setClassName(value); },
                item(index) { return classNameValue.split(/\s+/).filter(Boolean)[index] ?? null; },
                contains(name) { return classNameValue.split(/\s+/).filter(Boolean).includes(String(name)); },
                add(...names) { const list = classNameValue.split(/\s+/).filter(Boolean); for (const name of names)
                    for (const token of String(name).split(/\s+/).filter(Boolean))
                        if (!list.includes(token))
                            list.push(token); setClassName(list.join(" ")); },
                remove(...names) { const removed = new Set(); for (const name of names)
                    for (const token of String(name).split(/\s+/).filter(Boolean))
                        removed.add(token); setClassName(classNameValue.split(/\s+/).filter(token => token && !removed.has(token)).join(" ")); },
                toggle(name, force) { const has = classList.contains(name); const next = force === undefined ? !has : Boolean(force); if (next)
                    classList.add(name);
                else
                    classList.remove(name); return next; },
                replace(oldName, newName) { const list = classNameValue.split(/\s+/).filter(Boolean); const index = list.indexOf(String(oldName)); if (index < 0)
                    return false; list[index] = String(newName); setClassName([...new Set(list)].join(" ")); return true; },
                forEach(callback, thisArg) { classNameValue.split(/\s+/).filter(Boolean).forEach((token, index) => callback.call(thisArg, token, index, classList)); },
                toString() { return classNameValue; },
                [Symbol.iterator]() { return classNameValue.split(/\s+/).filter(Boolean)[Symbol.iterator](); },
            };
            const syncAttribute = (rawName, rawValue) => {
                const name = String(rawName).toLowerCase();
                const value = String(rawValue ?? "");
                if (name === "id") {
                    elementId = value;
                    attrs.set("id", value);
                }
                else if (name === "class")
                    setClassName(value);
                else if (name === "style") {
                    for (const key of Object.keys(style))
                        if (typeof style[key] !== "function")
                            delete style[key];
                    Object.assign(style, parseDeclarations(value));
                    attrs.set("style", value);
                }
                else if (name.startsWith("data-")) {
                    const key = name.slice(5).replace(/-([a-z])/g, (_, char) => char.toUpperCase());
                    dataset[key] = value;
                    attrs.set(name, value);
                }
                else
                    attrs.set(name, value);
                if (name === "hidden")
                    element.hidden = true;
                if (name === "disabled")
                    element.disabled = true;
            };
            element.__tag = normalizedTag;
            element.__parent = null;
            element.__children = childList;
            const nodes = [];
            element.__nodes = nodes;
            element.nodeType = 1;
            Object.defineProperty(element, "tagName", { get: () => normalizedTag.toUpperCase(), enumerable: true });
            Object.defineProperty(element, "nodeName", { get: () => normalizedTag.toUpperCase(), enumerable: true });
            Object.defineProperty(element, "id", { get: () => elementId, set: value => syncAttribute("id", value), enumerable: true });
            Object.defineProperty(element, "className", { get: () => classNameValue, set: value => setClassName(value), enumerable: true });
            Object.defineProperty(element, "parentNode", { get: () => element.__parent, enumerable: true });
            Object.defineProperty(element, "parentElement", { get: () => element.__parent, enumerable: true });
            Object.defineProperty(element, "children", { get: () => childList, enumerable: true });
            Object.defineProperty(element, "childNodes", { get: () => nodes, enumerable: true });
            Object.defineProperty(element, "childElementCount", { get: () => childList.length, enumerable: true });
            Object.defineProperty(element, "firstChild", { get: () => nodes[0] ?? null, enumerable: true });
            Object.defineProperty(element, "lastChild", { get: () => nodes[nodes.length - 1] ?? null, enumerable: true });
            Object.defineProperty(element, "firstElementChild", { get: () => childList[0] ?? null, enumerable: true });
            Object.defineProperty(element, "lastElementChild", { get: () => childList[childList.length - 1] ?? null, enumerable: true });
            const clear = () => {
                for (const child of nodes)
                    child.__parent = null;
                nodes.length = childList.length = 0;
            };
            const assignText = (value) => {
                clear();
                appendOwnText(element, String(value ?? ""));
                record(textOf(element));
            };
            for (const prop of ["textContent", "innerText"])
                Object.defineProperty(element, prop, { get: () => textOf(element), set: assignText });
            Object.defineProperty(element, "innerHTML", {
                get: () => textOf(element),
                set: value => {
                    clear();
                    const source = String(value ?? "");
                    if (/<[a-zA-Z!]/.test(source))
                        parseHtmlInto(source, element);
                    else
                        assignText(decodeEntities(source));
                },
            });
            Object.assign(element, {
                style, dataset, classList, hidden: false, disabled: false,
                getAttribute(name) { const key = String(name).toLowerCase(); if (key === "id")
                    return elementId || null; if (key === "class")
                    return classNameValue || null; if (key === "style")
                    return style.cssText || null; return attrs.has(key) ? attrs.get(key) : null; },
                setAttribute(name, value) { syncAttribute(name, value); },
                hasAttribute(name) { return element.getAttribute(name) !== null; },
                removeAttribute(name) {
                    const key = String(name).toLowerCase();
                    attrs.delete(key);
                    if (key === "id") {
                        elementId = "";
                    }
                    else if (key === "class")
                        setClassName("");
                    else if (key === "style") {
                        for (const prop of Object.keys(style))
                            if (typeof style[prop] !== "function")
                                delete style[prop];
                    }
                    else if (key.startsWith("data-"))
                        delete dataset[key.slice(5).replace(/-([a-z])/g, (_, char) => char.toUpperCase())];
                    else if (key === "hidden")
                        element.hidden = false;
                    else if (key === "disabled")
                        element.disabled = false;
                },
                appendChild(child) { return element.insertBefore(child, null); },
                append(...items) {
                    for (const item of items)
                        element.appendChild(typeof item === "string" ? textNode(item) : item);
                },
                insertBefore(child, reference) {
                    if (reference != null && reference.__parent !== element)
                        throw new Error("Not a child");
                    if (child === reference)
                        return child;
                    if (child.contains?.(element))
                        throw new Error("Cyclic DOM");
                    if (child.__parent)
                        removeFromParent(child.__parent, child);
                    child.__parent = element;
                    if (reference == null) {
                        nodes.push(child);
                        if (child.__tag)
                            childList.push(child);
                    }
                    else {
                        const index = nodes.indexOf(reference);
                        if (child.__tag)
                            childList.splice(nodes.slice(0, index).filter(n => n.__tag).length, 0, child);
                        nodes.splice(index, 0, child);
                    }
                    return child;
                },
                removeChild(child) { return removeFromParent(element, child); },
                replaceChildren(...items) { clear(); element.append(...items); },
                remove() { if (element.__parent)
                    removeFromParent(element.__parent, element); },
                contains(other) { for (let node = other; node; node = node.__parent)
                    if (node === element)
                        return true; return false; },
                matches(selector) { return parseSelectorList(selector).some(parts => matchesComplex(element, parts, parts.length - 1)); },
                closest(selector) { const list = parseSelectorList(selector); for (let node = element; node && node.__tag; node = node.__parent)
                    if (list.some(parts => matchesComplex(node, parts, parts.length - 1)))
                        return node; return null; },
                querySelector(selector) { return queryAllElements(selector, element, true)[0] ?? null; },
                querySelectorAll(selector) { return queryAllElements(selector, element, true); },
                getBoundingClientRect() { const rect = layoutRectOf(element); return { x: rect.left, y: rect.top, left: rect.left, top: rect.top, right: rect.right, bottom: rect.bottom, width: rect.width, height: rect.height, toJSON() { return { x: rect.left, y: rect.top, left: rect.left, top: rect.top, right: rect.right, bottom: rect.bottom, width: rect.width, height: rect.height }; } }; },
                focus: noop, blur: noop, scrollIntoView: noop, animate: () => ({ finished: Promise.resolve(), cancel: noop }),
                click() {
                    const rect = layoutRectOf(element);
                    const init = { clientX: rect.left + rect.width / 2, clientY: rect.top + rect.height / 2, button: 0, buttons: 0, target: element };
                    dispatchBubbling(element, new SmokeEvent("pointerdown", { ...init, buttons: 1 }));
                    dispatchBubbling(element, new SmokeEvent("pointerup", init));
                    dispatchBubbling(element, new SmokeEvent("click", init));
                },
            });
            for (const [name, value] of Object.entries(attributes ?? {}))
                syncAttribute(name, value);
            const context = normalizedTag === "canvas" ? makeContext(element) : null;
            if (context)
                Object.defineProperty(element, "getContext", { value: (kind) => { if (kind !== "2d")
                        unsupported("context_" + kind); return context; } });
            for (const property of ["clientWidth", "clientHeight", "offsetWidth", "offsetHeight", "scrollWidth", "scrollHeight"]) {
                Object.defineProperty(element, property, { get: () => { const rect = layoutRectOf(element); return property.includes("Width") ? rect.width : rect.height; } });
            }
            return element;
        };
        const cssRules = [];
        function specificityOf(parts) {
            let ids = 0, classes = 0, tags = 0;
            for (const part of parts) {
                const compound = part.compound;
                if (compound.id !== null)
                    ids++;
                classes += compound.classes.length + compound.attrs.length + compound.pseudos.length;
                if (compound.tag)
                    tags++;
            }
            return [ids, classes, tags];
        }
        function mediaQueryMatches(query) {
            return query.split(",").some(part => {
                const lower = part.trim().toLowerCase();
                if (!lower || /\bprint\b/.test(lower))
                    return false;
                const conditions = [...lower.matchAll(/\((min|max)-(width|height)\s*:\s*([^)]+)\)/g)];
                if (!conditions.length)
                    return /^(?:(?:only\s+)?(?:all|screen))$/.test(lower);
                const unknown = lower.replace(/\((min|max)-(width|height)\s*:\s*[^)]+\)/g, "").replace(/\b(?:screen|all|only|and)\b/g, "").replace(/[\s,]/g, "");
                if (unknown)
                    return false;
                for (const condition of conditions) {
                    const kind = condition[1], dimension = condition[2], raw = condition[3].trim();
                    const basis = dimension === "width" ? width : height;
                    const value = parseLength(raw, basis);
                    if (value === undefined)
                        return false;
                    if (kind === "min" && basis < value)
                        return false;
                    if (kind === "max" && basis > value)
                        return false;
                }
                return true;
            });
        }
        function parseCssSheet(text) {
            const clean = text.replace(/\/\*[\s\S]*?\*\//g, "");
            let i = 0;
            while (i < clean.length) {
                while (i < clean.length && /[\s;}]/.test(clean[i]))
                    i++;
                if (i >= clean.length)
                    break;
                const start = i;
                let quote = "", depth = 0;
                while (i < clean.length) {
                    const char = clean[i];
                    if (quote) {
                        if (char === "\\")
                            i++;
                        else if (char === quote)
                            quote = "";
                        i++;
                        continue;
                    }
                    if (char === '"' || char === "'") {
                        quote = char;
                        i++;
                        continue;
                    }
                    if (char === "(")
                        depth++;
                    else if (char === ")")
                        depth = Math.max(0, depth - 1);
                    else if (depth === 0 && (char === "{" || char === ";"))
                        break;
                    i++;
                }
                if (i >= clean.length)
                    break;
                const prelude = clean.slice(start, i).trim();
                if (clean[i] === ";") {
                    i++;
                    continue;
                }
                i++;
                const bodyStart = i;
                let nested = 1;
                quote = "";
                while (i < clean.length && nested > 0) {
                    const char = clean[i];
                    if (quote) {
                        if (char === "\\")
                            i++;
                        else if (char === quote)
                            quote = "";
                        i++;
                        continue;
                    }
                    if (char === '"' || char === "'") {
                        quote = char;
                        i++;
                        continue;
                    }
                    if (char === "{")
                        nested++;
                    else if (char === "}") {
                        nested--;
                        if (nested === 0)
                            break;
                    }
                    i++;
                }
                const body = clean.slice(bodyStart, i);
                i++;
                if (!prelude)
                    continue;
                if (prelude.startsWith("@")) {
                    if (/^@media\b/i.test(prelude)) {
                        if (mediaQueryMatches(prelude.replace(/^@media\b/i, "")))
                            parseCssSheet(body);
                    }
                    else if (/^@(?:supports|layer)\b/i.test(prelude))
                        parseCssSheet(body);
                    continue;
                }
                const declarations = parseDeclarations(body);
                if (!Object.keys(declarations).length)
                    continue;
                for (const selector of splitSelectorList(prelude)) {
                    const parts = parseComplexSelector(selector);
                    if (!parts)
                        continue;
                    let dynamic = false;
                    for (const part of parts)
                        for (const pseudo of part.compound.pseudos)
                            if (!["root", "first-child", "last-child", "only-child", "empty"].includes(pseudo))
                                dynamic = true;
                    if (dynamic)
                        continue;
                    cssRules.push({ parts, declarations, specificity: specificityOf(parts), order: cssRules.length });
                }
            }
        }
        function decodeEntities(text) {
            return text.replace(/&(#x[0-9a-f]+|#\d+|amp|lt|gt|quot|apos|nbsp);/gi, (match, code) => {
                const lower = String(code).toLowerCase();
                if (lower === "amp")
                    return "&";
                if (lower === "lt")
                    return "<";
                if (lower === "gt")
                    return ">";
                if (lower === "quot")
                    return '"';
                if (lower === "apos")
                    return "'";
                if (lower === "nbsp")
                    return " ";
                const numeric = lower.startsWith("#x") ? parseInt(lower.slice(2), 16) : parseInt(lower.slice(1), 10);
                return Number.isFinite(numeric) ? String.fromCodePoint(numeric) : match;
            });
        }
        function parseAttributes(raw) {
            const result = {};
            const pattern = /([^\s"'>/=]+)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+)))?/g;
            let match;
            while ((match = pattern.exec(raw)))
                result[match[1].toLowerCase()] = decodeEntities(match[2] ?? match[3] ?? match[4] ?? "");
            return result;
        }
        const voidTags = new Set(["area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr"]);
        function parseHtmlInto(source, root, initial = false) {
            const stack = [root];
            let inHead = false, i = 0;
            while (i < source.length) {
                const lt = source.indexOf("<", i);
                if (lt < 0) {
                    appendOwnText(stack[stack.length - 1], decodeEntities(source.slice(i)));
                    break;
                }
                if (lt > i)
                    appendOwnText(stack[stack.length - 1], decodeEntities(source.slice(i, lt)));
                if (source.startsWith("<!--", lt)) {
                    const end = source.indexOf("-->", lt + 4);
                    i = end < 0 ? source.length : end + 3;
                    continue;
                }
                if (source[lt + 1] === "!" || source[lt + 1] === "?") {
                    const end = source.indexOf(">", lt);
                    i = end < 0 ? source.length : end + 1;
                    continue;
                }
                let j = lt + 1, quote = "";
                for (; j < source.length; j++) {
                    const char = source[j];
                    if (quote) {
                        if (char === quote)
                            quote = "";
                    }
                    else if (char === '"' || char === "'")
                        quote = char;
                    else if (char === ">")
                        break;
                }
                if (j >= source.length)
                    break;
                const raw = source.slice(lt + 1, j).trim();
                i = j + 1;
                if (!raw)
                    continue;
                if (raw.startsWith("/")) {
                    const tag = raw.slice(1).trim().toLowerCase().split(/\s+/)[0];
                    if (tag === "head") {
                        inHead = false;
                        continue;
                    }
                    if (tag === "html" || tag === "body")
                        continue;
                    for (let k = stack.length - 1; k >= 1; k--)
                        if (stack[k].__tag === tag) {
                            stack.length = k;
                            break;
                        }
                    continue;
                }
                const selfClosing = /\/\s*$/.test(raw);
                const bodyRaw = selfClosing ? raw.replace(/\/\s*$/, "") : raw;
                const match = /^([a-zA-Z][\w:-]*)([\s\S]*)$/.exec(bodyRaw);
                if (!match)
                    continue;
                const tag = match[1].toLowerCase();
                if (tag === "html") {
                    if (root === body)
                        for (const [name, value] of Object.entries(parseAttributes(match[2])))
                            documentElement.setAttribute(name, value);
                    continue;
                }
                if (tag === "head") {
                    inHead = true;
                    continue;
                }
                if (tag === "body") {
                    if (root === body) {
                        for (const [name, value] of Object.entries(parseAttributes(match[2])))
                            body.setAttribute(name, value);
                        stack.length = 1;
                    }
                    inHead = false;
                    continue;
                }
                if (["script", "style", "title", "textarea", "noscript", "template"].includes(tag)) {
                    const closing = new RegExp("</" + tag + "\\s*>", "ig");
                    closing.lastIndex = i;
                    const end = closing.exec(source);
                    if (!end)
                        throw new Error("Unclosed HTML block: " + tag);
                    if (initial && tag === "script")
                        collectScript(parseAttributes(match[2]), source.slice(i, end.index));
                    if (initial && tag === "style")
                        parseCssSheet(source.slice(i, end.index));
                    i = closing.lastIndex;
                    continue;
                }
                if (inHead) {
                    if (!voidTags.has(tag) && !selfClosing)
                        stack.push({ __tag: tag, __ignore: true });
                    continue;
                }
                const attributes = parseAttributes(match[2]);
                const element = makeElement(tag, attributes.id ?? "", attributes);
                stack[stack.length - 1].appendChild(element);
                if (!voidTags.has(tag) && !selfClosing)
                    stack.push(element);
            }
        }
        function appendOwnText(element, text) {
            if (!element || element.__ignore || !text)
                return;
            element.appendChild(textNode(text));
        }
        // Identify exactly the decoded sources executed by the simulator. Exclude ephemeral
        // paths so the same artifact can be checked in another working directory.
        const digest = (text) => {
            const hash = require("crypto").createHash("sha256");
            hash.update(text);
            return hash.digest("hex");
        };
        const dependencies = [];
        let scriptBytes = 0;
        const scripts = [];
        const entry = fs.realpathSync(options.entry), root = path.dirname(entry);
        const html = fs.readFileSync(entry, "utf8");
        if (Buffer.byteLength(html) > 2000000)
            throw new Error("HTML exceeds 2 MB smoke limit");
        function collectScript(attrs, inline) {
            const type = attrs.type?.trim().toLowerCase();
            if (type && !["text/javascript", "application/javascript"].includes(type)) {
                if (type === "module" || type === "importmap")
                    throw new Error("Unsupported script type: " + type);
                return;
            }
            const src = attrs.src;
            if (src !== undefined) {
                if (!src || /^(?:[a-z]+:|\/)/i.test(src))
                    throw new Error("Unsupported external script; use same-directory local classic scripts");
                const resolved = fs.realpathSync(path.resolve(root, src));
                if (!resolved.startsWith(root.endsWith(path.sep) ? root : root + path.sep))
                    throw new Error("Script escapes entry directory");
                const code = fs.readFileSync(resolved, "utf8");
                if (Buffer.byteLength(code) > 2000000)
                    throw new Error("Script exceeds 2 MB smoke limit");
                scriptBytes += Buffer.byteLength(code);
                if (scriptBytes > 8000000)
                    throw new Error("Local scripts exceed 8 MB aggregate smoke limit");
                dependencies.push(digest(code));
                scripts.push({ code, filename: resolved });
            }
            else
                scripts.push({ code: inline, filename: entry + ":inline-" + (scripts.length + 1) });
        }
        const documentElement = makeElement("html");
        const head = makeElement("head");
        const body = makeElement("body");
        documentElement.appendChild(head);
        documentElement.appendChild(body);
        parseHtmlInto(html, body, true);
        cssRules.sort((a, b) => a.specificity[0] - b.specificity[0] || a.specificity[1] - b.specificity[1] || a.specificity[2] - b.specificity[2] || a.order - b.order);
        function queryAllElements(selector, root = documentElement, descendantsOnly = false) {
            const partsList = parseSelectorList(selector);
            const found = [];
            const visit = (node) => {
                for (const child of node.children ?? []) {
                    if (!child || !child.__tag)
                        continue;
                    if (partsList.some(parts => matchesComplex(child, parts, parts.length - 1)))
                        found.push(child);
                    visit(child);
                }
            };
            if (!descendantsOnly && partsList.some(parts => matchesComplex(root, parts, parts.length - 1)))
                found.push(root);
            visit(root);
            return found;
        }
        function select(selector) {
            if (typeof selector !== "string" || !selector.trim())
                throw new Error(`Unsupported DOM selector: ${String(selector)}`);
            const trimmed = selector.trim();
            return queryAllElements(trimmed)[0] ?? null;
        }
        const document = Object.assign(eventTarget(), {
            body, documentElement, head, readyState: "complete", hidden: false,
            getElementById: (id) => {
                if (!id)
                    return null;
                // Traverse only connected nodes, in tree order, including after moves and ID changes.
                const stack = [documentElement];
                while (stack.length) {
                    const node = stack.pop();
                    if (node.id === id)
                        return node;
                    for (let i = node.children.length - 1; i >= 0; i--)
                        stack.push(node.children[i]);
                }
                return null;
            },
            createTextNode: (value) => textNode(String(value)),
            querySelector: (selector) => select(selector) ?? null,
            querySelectorAll: (selector) => queryAllElements(selector),
            getElementsByTagName: (tag) => queryAllElements(tag),
            getElementsByClassName: (name) => queryAllElements(String(name).split(/\s+/).filter(Boolean).map(token => "." + token).join("")),
            createElement: (tag) => {
                const normalized = String(tag).toLowerCase();
                if (!["canvas", "div", "span", "button", "p", "section", "main", "header", "footer", "nav", "ul", "ol", "li", "label", "input", "textarea", "select", "option", "a", "img", "h1", "h2", "h3", "h4", "h5", "h6", "strong", "em", "small", "table", "tr", "td", "th", "tbody", "form", "br", "hr", "dialog", "progress"].includes(normalized))
                    throw new Error(`Unsupported DOM element: ${tag}`);
                return makeElement(normalized);
            },
        });
        const viewportRect = makeRect(0, 0, width, height);
        const inlineTags = new Set(["span", "a", "label", "strong", "em", "small", "b", "i", "code"]);
        function makeRect(left, top, w, h) {
            const safeWidth = Number.isFinite(w) ? Math.max(0, w) : 0;
            const safeHeight = Number.isFinite(h) ? Math.max(0, h) : 0;
            return { left, top, width: safeWidth, height: safeHeight, right: left + safeWidth, bottom: top + safeHeight };
        }
        function resolveStyle(el) {
            if (!el)
                return {};
            if (styleCache.has(el))
                return styleCache.get(el);
            const style = {};
            const parentStyle = el.parentElement ? resolveStyle(el.parentElement) : null;
            if (parentStyle)
                for (const key of Object.keys(parentStyle))
                    if (key.startsWith("--"))
                        style[key] = parentStyle[key];
            const localVars = {};
            for (const rule of cssRules)
                if (matchesComplex(el, rule.parts, rule.parts.length - 1)) {
                    for (const [key, value] of Object.entries(rule.declarations)) {
                        if (key.startsWith("--"))
                            localVars[key] = String(value);
                        else
                            style[key] = value;
                    }
                }
            const inlineStyle = el.style ?? {};
            for (const key of Object.keys(inlineStyle)) {
                const value = inlineStyle[key];
                if (typeof value === "function")
                    continue;
                if (key.startsWith("--"))
                    localVars[key] = String(value);
                else
                    style[key] = String(value);
            }
            Object.assign(style, localVars);
            const vars = {};
            for (const key of Object.keys(style))
                if (key.startsWith("--"))
                    vars[key] = String(style[key]);
            const resolveVars = (value, depth = 0) => {
                if (depth > 8 || !value.includes("var("))
                    return value;
                const replaced = value.replace(/var\(\s*(--[\w-]+)\s*(?:,\s*([^()]*(?:\([^()]*\)[^()]*)*))?\)/g, (whole, name, fallback) => vars[name] !== undefined ? vars[name] : fallback !== undefined ? String(fallback).trim() : whole);
                return replaced === value ? value : resolveVars(replaced, depth + 1);
            };
            for (const key of Object.keys(style))
                if (!key.startsWith("--") && typeof style[key] === "string" && style[key].includes("var("))
                    style[key] = resolveVars(style[key]);
            styleCache.set(el, style);
            return style;
        }
        function boxSides(style, prefix) {
            const tokens = splitCssTokens(style[prefix]);
            const values = [tokens[0], tokens[0], tokens[0], tokens[0]];
            if (tokens.length === 2) {
                values[1] = tokens[1];
                values[3] = tokens[1];
            }
            else if (tokens.length === 3) {
                values[1] = tokens[1];
                values[2] = tokens[2];
                values[3] = tokens[1];
            }
            else if (tokens.length >= 4) {
                values[0] = tokens[0];
                values[1] = tokens[1];
                values[2] = tokens[2];
                values[3] = tokens[3];
            }
            const sides = { top: values[0], right: values[1], bottom: values[2], left: values[3] };
            for (const side of ["top", "right", "bottom", "left"]) {
                const key = `${prefix}${side[0].toUpperCase()}${side.slice(1)}`;
                if (style[key] !== undefined)
                    sides[side] = style[key];
            }
            return sides;
        }
        function parseLength(value, basis, horizontal = true) {
            if (value === undefined || value === null)
                return undefined;
            const text = String(value).trim();
            if (!text)
                return undefined;
            const lower = text.toLowerCase();
            if (["auto", "none", "normal", "initial", "inherit", "unset", "content"].includes(lower))
                return undefined;
            const match = /^([+-]?(?:\d+\.?\d*|\.\d+))(px|%|vw|vh|dvw|dvh|svw|svh|lvw|lvh|vmin|vmax|em|rem)?$/.exec(lower);
            if (match) {
                const number = parseFloat(match[1]);
                switch (match[2] ?? "px") {
                    case "px": return number;
                    case "%": return number === 0 ? 0 : basis === undefined || basis === null ? undefined : basis * number / 100;
                    case "vw":
                    case "dvw":
                    case "svw":
                    case "lvw": return width * number / 100;
                    case "vh":
                    case "dvh":
                    case "svh":
                    case "lvh": return height * number / 100;
                    case "vmin": return Math.min(width, height) * number / 100;
                    case "vmax": return Math.max(width, height) * number / 100;
                    case "em":
                    case "rem": return number * 16;
                }
            }
            const calc = /^calc\(([\s\S]*)\)$/.exec(text);
            if (calc)
                return evalCalc(calc[1], basis);
            return undefined;
        }
        function evalCalc(expression, basis) {
            const tokens = [];
            let i = 0;
            while (i < expression.length) {
                const char = expression[i];
                if (/\s/.test(char)) {
                    i++;
                    continue;
                }
                if (char === "(" || char === ")" || char === "*" || char === "/") {
                    tokens.push(char);
                    i++;
                    continue;
                }
                if (char === "+" || char === "-") {
                    const previous = tokens[tokens.length - 1];
                    const unary = tokens.length === 0 || previous === "(" || previous === "+" || previous === "-" || previous === "*" || previous === "/";
                    if (unary) {
                        const match = /^[+-](?:\d+\.?\d*|\.\d+)(?:[a-z%]+)?/i.exec(expression.slice(i));
                        if (match) {
                            tokens.push(match[0]);
                            i += match[0].length;
                            continue;
                        }
                    }
                    tokens.push(char);
                    i++;
                    continue;
                }
                const match = /^(?:\d+\.?\d*|\.\d+)(?:[a-z%]+)?/i.exec(expression.slice(i));
                if (!match)
                    return undefined;
                tokens.push(match[0]);
                i += match[0].length;
            }
            let position = 0;
            const parseAdd = () => {
                let current = parseMul();
                if (current === undefined)
                    return undefined;
                while (tokens[position] === "+" || tokens[position] === "-") {
                    const operator = tokens[position++];
                    const next = parseMul();
                    if (next === undefined)
                        return undefined;
                    current = operator === "+" ? current + next : current - next;
                }
                return current;
            };
            const parseMul = () => {
                let current = parsePrimary();
                if (current === undefined)
                    return undefined;
                while (tokens[position] === "*" || tokens[position] === "/") {
                    const operator = tokens[position++];
                    const next = parsePrimary();
                    if (next === undefined)
                        return undefined;
                    current = operator === "*" ? current * next : current / next;
                }
                return current;
            };
            const parsePrimary = () => {
                const token = tokens[position++];
                if (token === undefined)
                    return undefined;
                if (token === "(") {
                    const value = parseAdd();
                    if (tokens[position] !== ")")
                        return undefined;
                    position++;
                    return value;
                }
                if (typeof token !== "string" || ["+", "-", "*", "/", ")"].includes(token))
                    return undefined;
                return parseLength(token, basis);
            };
            const result = parseAdd();
            return position === tokens.length ? result : undefined;
        }
        function resolveMargins(style, basis) {
            const sides = boxSides(style, "margin");
            const result = { top: 0, right: 0, bottom: 0, left: 0, autoTop: false, autoRight: false, autoBottom: false, autoLeft: false };
            for (const side of ["top", "right", "bottom", "left"]) {
                const raw = sides[side];
                if (raw === "auto") {
                    result["auto" + side[0].toUpperCase() + side.slice(1)] = true;
                    continue;
                }
                const parsed = parseLength(raw, basis);
                if (parsed !== undefined)
                    result[side] = parsed;
            }
            return result;
        }
        function resolvePadding(style, basis) {
            const sides = boxSides(style, "padding");
            return { top: parseLength(sides.top, basis) ?? 0, right: parseLength(sides.right, basis) ?? 0, bottom: parseLength(sides.bottom, basis) ?? 0, left: parseLength(sides.left, basis) ?? 0 };
        }
        function applyTranslation(rect, transform) {
            if (!transform || typeof transform !== "string" || transform === "none")
                return;
            const pattern = /(translate(?:3d|x|y)?)\(([^)]*)\)/gi;
            let match;
            while ((match = pattern.exec(transform))) {
                const fn = match[1].toLowerCase();
                const args = splitCssTokens(match[2].replace(/,/g, " "));
                if (!args.length)
                    continue;
                let dx = 0, dy = 0;
                if (fn === "translatex")
                    dx = parseLength(args[0], rect.width) ?? 0;
                else if (fn === "translatey")
                    dy = parseLength(args[0], rect.height) ?? 0;
                else {
                    dx = parseLength(args[0], rect.width) ?? 0;
                    if (args.length > 1)
                        dy = parseLength(args[1], rect.height) ?? 0;
                }
                rect.left += dx;
                rect.right += dx;
                rect.top += dy;
                rect.bottom += dy;
            }
        }
        function ensureLayout() {
            layoutRects = new Map();
            styleCache = new Map();
            layoutOrderList = [];
            layoutIndex = new Map();
            layoutElement(document.documentElement, { viewportRect, positionedCb: viewportRect, x: 0, y: 0, availWidth: width, availHeight: height });
        }
        function layoutRectOf(el) {
            ensureLayout();
            return layoutRects.get(el) ?? makeRect(0, 0, 0, 0);
        }
        function shiftLayoutTree(el, dy) {
            const rect = layoutRects.get(el);
            if (!rect)
                return;
            rect.top += dy;
            rect.bottom += dy;
            for (const child of el.children ?? [])
                if (child && child.__tag && layoutRects.has(child))
                    shiftLayoutTree(child, dy);
        }
        function hitTest(x, y) {
            ensureLayout();
            const candidates = [];
            for (const el of layoutOrderList) {
                if (!el || el === document.documentElement || el === document.body)
                    continue;
                if (["script", "style", "head", "meta", "link", "title"].includes(el.__tag))
                    continue;
                const rect = layoutRects.get(el);
                if (!rect || rect.width <= 0 || rect.height <= 0)
                    continue;
                const style = resolveStyle(el);
                if (String(style.visibility ?? "").toLowerCase() === "hidden" || String(style.pointerEvents ?? "").toLowerCase() === "none")
                    continue;
                if (x < rect.left || x >= rect.right || y < rect.top || y >= rect.bottom)
                    continue;
                const position = String(style.position ?? "static").toLowerCase();
                const rawZ = style.zIndex !== undefined ? parseFloat(style.zIndex) : NaN;
                const z = Number.isFinite(rawZ) ? rawZ : (position !== "static" ? 1 : 0);
                const order = layoutIndex.get(el) ?? 0;
                candidates.push({ el, z, order });
            }
            const isAncestor = (ancestor, node) => { for (let parent = node?.parentElement; parent; parent = parent.parentElement)
                if (parent === ancestor)
                    return true; return false; };
            let best = null, bestZ = -Infinity, bestOrder = -1;
            for (const candidate of candidates) {
                if (candidates.some(other => other !== candidate && isAncestor(candidate.el, other.el)))
                    continue;
                if (candidate.z > bestZ || (candidate.z === bestZ && candidate.order > bestOrder)) {
                    best = candidate.el;
                    bestZ = candidate.z;
                    bestOrder = candidate.order;
                }
            }
            return best;
        }
        function readInset(style, side, container) {
            const raw = style[side] !== undefined ? style[side] : boxSides(style, "inset")[side];
            if (raw === undefined || raw === null || raw === "auto")
                return undefined;
            const horizontal = side === "left" || side === "right";
            return parseLength(raw, horizontal ? container.width : container.height, horizontal);
        }
        function layoutElement(el, input) {
            if (!el || !el.__tag)
                return null;
            const tag = el.__tag;
            if (["script", "style", "head", "meta", "link", "title", "base", "noscript", "template"].includes(tag))
                return null;
            const style = resolveStyle(el);
            const display = String(style.display ?? "").toLowerCase();
            if (display === "none") {
                const hiddenRect = makeRect(input.x ?? 0, input.y ?? 0, 0, 0);
                layoutRects.set(el, hiddenRect);
                return hiddenRect;
            }
            const viewport = input.viewportRect;
            const position = String(style.position ?? "static").toLowerCase();
            const isAbs = position === "absolute" || position === "fixed";
            const isRel = position === "relative" || position === "sticky";
            const availW = input.availWidth;
            const availH = input.availHeight;
            const container = position === "fixed" ? viewport : position === "absolute" ? (input.positionedCb ?? viewport) : null;
            const margins = resolveMargins(style, isAbs ? container.width : (availW ?? viewport.width));
            const leftOffset = isAbs ? readInset(style, "left", container) : undefined;
            const rightOffset = isAbs ? readInset(style, "right", container) : undefined;
            const topOffset = isAbs ? readInset(style, "top", container) : undefined;
            const bottomOffset = isAbs ? readInset(style, "bottom", container) : undefined;
            const paddings = resolvePadding(style, availW ?? viewport.width);
            const fontSize = parseLength(style.fontSize, 16) ?? 14;
            let width;
            if (input.forcedWidth !== undefined)
                width = Math.max(0, input.forcedWidth);
            else {
                const parsedWidth = style.width !== undefined && style.width !== "auto" ? parseLength(style.width, isAbs ? container.width : availW) : undefined;
                if (parsedWidth !== undefined)
                    width = parsedWidth;
                else if (isAbs && leftOffset !== undefined && rightOffset !== undefined)
                    width = Math.max(0, container.width - leftOffset - rightOffset - (margins.autoLeft ? 0 : margins.left) - (margins.autoRight ? 0 : margins.right));
                else if (tag === "button") {
                    const padX = (paddings.left || paddings.right) ? paddings.left + paddings.right : 24;
                    width = textOf(el).trim().length * fontSize + padX;
                }
                else if (tag === "canvas") {
                    const attrWidth = Number(el.getAttribute("width"));
                    width = Number.isFinite(attrWidth) && attrWidth > 0 ? attrWidth : (availW ?? viewport.width);
                }
                else if (inlineTags.has(tag))
                    width = textOf(el).trim().length * fontSize + paddings.left + paddings.right;
                else if (tag === "html")
                    width = availW ?? viewport.width;
                else if (tag === "body")
                    width = Math.max(0, (availW ?? viewport.width) - margins.left - margins.right);
                else if (isAbs)
                    width = Math.max(0, (availW ?? container.width) - margins.left - margins.right);
                else
                    width = Math.max(0, (availW ?? container.width) - margins.left - margins.right);
            }
            if (style.minWidth !== undefined) {
                const min = parseLength(style.minWidth, availW ?? viewport.width);
                if (min !== undefined)
                    width = Math.max(width ?? 0, min);
            }
            if (style.maxWidth !== undefined && style.maxWidth !== "none") {
                const max = parseLength(style.maxWidth, availW ?? viewport.width);
                if (max !== undefined && width !== undefined)
                    width = Math.min(width, max);
            }
            let height;
            if (input.forcedHeight !== undefined)
                height = Math.max(0, input.forcedHeight);
            else {
                const parsedHeight = style.height !== undefined && style.height !== "auto" ? parseLength(style.height, isAbs ? container.height : availH, false) : undefined;
                if (parsedHeight !== undefined)
                    height = parsedHeight;
                else if (isAbs && topOffset !== undefined && bottomOffset !== undefined)
                    height = Math.max(0, container.height - topOffset - bottomOffset - (margins.autoTop ? 0 : margins.top) - (margins.autoBottom ? 0 : margins.bottom));
                else if (tag === "canvas") {
                    const attrHeight = Number(el.getAttribute("height"));
                    height = Number.isFinite(attrHeight) && attrHeight > 0 ? attrHeight : (availH ?? viewport.height);
                }
                else if (tag === "html")
                    height = viewport.height;
                else if (tag === "body")
                    height = availH ?? viewport.height;
                else if (tag === "button" || inlineTags.has(tag))
                    height = fontSize * 1.4 + ((paddings.top || paddings.bottom) ? paddings.top + paddings.bottom : 8);
                else
                    height = undefined;
            }
            if (style.minHeight !== undefined) {
                const min = parseLength(style.minHeight, availH ?? container?.height ?? viewport.height, false);
                if (min !== undefined)
                    height = Math.max(height ?? 0, min);
            }
            if (style.maxHeight !== undefined && style.maxHeight !== "none") {
                const max = parseLength(style.maxHeight, availH ?? container?.height ?? viewport.height, false);
                if (max !== undefined && height !== undefined)
                    height = Math.min(height, max);
            }
            let x, y;
            const flowX = input.x ?? 0, flowY = input.y ?? 0;
            if (isAbs) {
                if (leftOffset !== undefined)
                    x = container.left + leftOffset + (margins.autoLeft ? 0 : margins.left);
                else if (rightOffset !== undefined)
                    x = container.right - rightOffset - (width ?? 0) - (margins.autoRight ? 0 : margins.right);
                else
                    x = flowX;
                if (leftOffset !== undefined && rightOffset !== undefined) {
                    const fixedLeft = margins.autoLeft ? 0 : margins.left, fixedRight = margins.autoRight ? 0 : margins.right;
                    const free = container.width - leftOffset - rightOffset - (width ?? 0) - fixedLeft - fixedRight;
                    if (margins.autoLeft || margins.autoRight) {
                        if (free > 0) {
                            if (margins.autoLeft && margins.autoRight)
                                x = container.left + leftOffset + fixedLeft + free / 2;
                            else if (margins.autoLeft)
                                x = container.left + leftOffset + fixedLeft + free;
                            else
                                x = container.left + leftOffset + fixedLeft;
                        }
                        else
                            x = container.left + leftOffset + fixedLeft;
                    }
                    else if (width !== undefined)
                        x = container.left + leftOffset + fixedLeft;
                }
                if (topOffset !== undefined)
                    y = container.top + topOffset + (margins.autoTop ? 0 : margins.top);
                else if (bottomOffset !== undefined)
                    y = container.bottom - bottomOffset - (height ?? 0) - (margins.autoBottom ? 0 : margins.bottom);
                else
                    y = flowY;
                if (topOffset !== undefined && bottomOffset !== undefined && height !== undefined) {
                    const fixedTop = margins.autoTop ? 0 : margins.top, fixedBottom = margins.autoBottom ? 0 : margins.bottom;
                    const free = container.height - topOffset - bottomOffset - height - fixedTop - fixedBottom;
                    if (margins.autoTop || margins.autoBottom) {
                        if (free > 0) {
                            if (margins.autoTop && margins.autoBottom)
                                y = container.top + topOffset + fixedTop + free / 2;
                            else if (margins.autoTop)
                                y = container.top + topOffset + fixedTop + free;
                            else
                                y = container.top + topOffset + fixedTop;
                        }
                        else
                            y = container.top + topOffset + fixedTop;
                    }
                }
            }
            else if (input.place) {
                x = input.place.x;
                y = input.place.y;
            }
            else {
                if (margins.autoLeft && margins.autoRight && width !== undefined && availW !== undefined)
                    x = flowX + Math.max(0, (availW - width) / 2);
                else
                    x = flowX + margins.left;
                y = flowY + margins.top;
                if (isRel) {
                    const positionValue = (key, basisValue) => {
                        const raw = style[key];
                        if (raw === undefined || raw === "auto")
                            return undefined;
                        return parseLength(raw, basisValue);
                    };
                    const relLeft = positionValue("left", availW ?? viewport.width);
                    const relRight = positionValue("right", availW ?? viewport.width);
                    const relTop = positionValue("top", availH ?? viewport.height);
                    const relBottom = positionValue("bottom", availH ?? viewport.height);
                    if (relLeft !== undefined)
                        x += relLeft;
                    else if (relRight !== undefined)
                        x -= relRight;
                    if (relTop !== undefined)
                        y += relTop;
                    else if (relBottom !== undefined)
                        y -= relBottom;
                }
            }
            const rect = makeRect(x, y, width ?? 0, height ?? 0);
            applyTranslation(rect, style.transform);
            const definiteHeight = height !== undefined;
            layoutRects.set(el, rect);
            if (!layoutIndex.has(el)) {
                layoutIndex.set(el, layoutOrderList.length);
                layoutOrderList.push(el);
            }
            const isCanvas = tag === "canvas";
            const padding = resolvePadding(style, rect.width);
            const contentLeft = rect.left + padding.left;
            const contentTop = rect.top + padding.top;
            const contentWidth = Math.max(0, rect.width - padding.left - padding.right);
            const contentHeight = definiteHeight ? Math.max(0, rect.height - padding.top - padding.bottom) : undefined;
            const ownPositionedCb = position !== "static" ? rect : input.positionedCb;
            const flowChildren = [], positionedChildren = [];
            if (!isCanvas && Array.isArray(el.children)) {
                for (const child of el.children) {
                    if (!child || !child.__tag)
                        continue;
                    if (["script", "style", "head", "meta", "link", "title"].includes(child.__tag))
                        continue;
                    const childStyle = resolveStyle(child);
                    const childDisplay = String(childStyle.display ?? "").toLowerCase();
                    if (childDisplay === "none") {
                        layoutRects.set(child, makeRect(0, 0, 0, 0));
                        continue;
                    }
                    const childPosition = String(childStyle.position ?? "static").toLowerCase();
                    if (childPosition === "absolute" || childPosition === "fixed")
                        positionedChildren.push(child);
                    else
                        flowChildren.push(child);
                }
            }
            let contentBottom = contentTop;
            if (!isCanvas && flowChildren.length) {
                const isFlex = ["flex", "inline-flex", "grid", "inline-grid"].includes(display);
                if (isFlex)
                    contentBottom = layoutFlexChildren(style, flowChildren, contentLeft, contentTop, contentWidth, contentHeight, ownPositionedCb, viewport);
                else {
                    let cursor = contentTop;
                    for (const child of flowChildren) {
                        const childMargins = resolveMargins(resolveStyle(child), contentWidth);
                        const childRect = layoutElement(child, { viewportRect: viewport, positionedCb: ownPositionedCb, x: contentLeft, y: cursor, availWidth: contentWidth, availHeight: contentHeight });
                        if (childRect)
                            cursor = childRect.bottom + childMargins.bottom;
                    }
                    contentBottom = cursor;
                }
            }
            if (!definiteHeight && !isCanvas) {
                const automatic = Math.max(0, contentBottom - contentTop + padding.top + padding.bottom);
                const textHeight = textOf(el).trim() ? fontSize * 1.4 + padding.top + padding.bottom : padding.top + padding.bottom;
                rect.height = Math.max(automatic, textHeight);
                rect.bottom = rect.top + rect.height;
            }
            for (const child of positionedChildren) {
                layoutElement(child, { viewportRect: viewport, positionedCb: ownPositionedCb, x: contentLeft, y: contentTop, availWidth: contentWidth, availHeight: Math.max(0, rect.height - padding.top - padding.bottom) });
            }
            if (isAbs && topOffset === undefined && bottomOffset !== undefined && height === undefined) {
                // bottom 定位且高度为 auto：布局完子节点才能得到真实高度，随后把整棵子树贴到底边。
                shiftLayoutTree(el, -rect.height);
            }
            return rect;
        }
        function layoutFlexChildren(parentStyle, children, contentLeft, contentTop, contentWidth, contentHeight, positionedCb, viewport) {
            const direction = String(parentStyle.flexDirection ?? "row").toLowerCase();
            const isColumn = !direction.startsWith("row");
            const reverse = direction.endsWith("-reverse");
            const ordered = reverse ? [...children].reverse() : [...children];
            const gapTokens = splitCssTokens(parentStyle.gap);
            let mainGap = 0;
            if (isColumn)
                mainGap = parseLength(parentStyle.rowGap ?? gapTokens[0], contentHeight ?? contentWidth) ?? 0;
            else
                mainGap = parseLength(parentStyle.columnGap ?? gapTokens[1] ?? gapTokens[0], contentWidth) ?? 0;
            const alignItems = String(parentStyle.alignItems ?? "stretch").toLowerCase();
            const justify = String(parentStyle.justifyContent ?? "flex-start").toLowerCase();
            const mainSize = isColumn ? contentHeight : contentWidth;
            const items = [];
            for (const child of ordered) {
                const childStyle = resolveStyle(child);
                const margins = resolveMargins(childStyle, contentWidth);
                let grow = 0, shrink = 1, basis = childStyle.flexBasis;
                const flexRaw = String(childStyle.flex ?? "").trim().toLowerCase();
                if (flexRaw) {
                    if (flexRaw === "none") {
                        grow = 0;
                        shrink = 0;
                        basis = "auto";
                    }
                    else if (flexRaw === "auto") {
                        grow = 1;
                        shrink = 1;
                        basis = "auto";
                    }
                    else if (flexRaw !== "initial") {
                        const parts = flexRaw.split(/\s+/);
                        const growValue = parseFloat(parts[0]);
                        if (Number.isFinite(growValue))
                            grow = growValue;
                        shrink = 1;
                        basis = "0%";
                        if (parts.length >= 2) {
                            if (/^[+-]?(?:\d+\.?\d*|\.\d+)$/.test(parts[1])) {
                                shrink = parseFloat(parts[1]);
                                basis = parts[2] ?? "0%";
                            }
                            else
                                basis = parts[1];
                        }
                    }
                }
                if (childStyle.flexGrow !== undefined) {
                    const value = parseFloat(childStyle.flexGrow);
                    if (Number.isFinite(value))
                        grow = value;
                }
                if (childStyle.flexShrink !== undefined) {
                    const value = parseFloat(childStyle.flexShrink);
                    if (Number.isFinite(value))
                        shrink = value;
                }
                if (childStyle.flexBasis !== undefined)
                    basis = childStyle.flexBasis;
                const natural = layoutElement(child, { viewportRect: viewport, positionedCb, x: contentLeft, y: contentTop, availWidth: contentWidth, availHeight: contentHeight }) ?? makeRect(contentLeft, contentTop, 0, 0);
                let baseMain = isColumn ? natural.height : natural.width;
                if (basis !== undefined && basis !== "auto" && basis !== "content") {
                    const parsedBasis = parseLength(basis, mainSize ?? (isColumn ? viewport.height : contentWidth), !isColumn);
                    if (parsedBasis !== undefined)
                        baseMain = parsedBasis;
                }
                items.push({
                    child, childStyle, margins, grow, shrink, baseMain, finalMain: baseMain,
                    autoMainStart: isColumn ? margins.autoTop : margins.autoLeft,
                    autoMainEnd: isColumn ? margins.autoBottom : margins.autoRight,
                    marginStart: isColumn ? margins.top : margins.left,
                    marginEnd: isColumn ? margins.bottom : margins.right,
                    naturalWidth: natural.width, naturalHeight: natural.height,
                    autoStartShare: 0, autoEndShare: 0,
                });
            }
            let remainingFree = 0;
            if (mainSize !== undefined) {
                const total = items.reduce((sum, item) => sum + item.baseMain + item.marginStart + item.marginEnd, 0) + mainGap * Math.max(0, items.length - 1);
                remainingFree = mainSize - total;
            }
            const initialFree = remainingFree;
            if (remainingFree > 0) {
                const slots = items.reduce((sum, item) => sum + (item.autoMainStart ? 1 : 0) + (item.autoMainEnd ? 1 : 0), 0);
                if (slots > 0) {
                    const share = remainingFree / slots;
                    for (const item of items) {
                        if (item.autoMainStart) {
                            item.autoStartShare = share;
                            remainingFree -= share;
                        }
                        if (item.autoMainEnd) {
                            item.autoEndShare = share;
                            remainingFree -= share;
                        }
                    }
                }
            }
            if (remainingFree > 0) {
                const totalGrow = items.reduce((sum, item) => sum + item.grow, 0);
                if (totalGrow > 0)
                    for (const item of items)
                        item.finalMain += remainingFree * item.grow / totalGrow;
            }
            else if (remainingFree < 0) {
                const totalShrink = items.reduce((sum, item) => sum + item.shrink * item.baseMain, 0);
                if (totalShrink > 0) {
                    const deficit = -remainingFree;
                    for (const item of items)
                        item.finalMain = Math.max(0, item.baseMain - deficit * item.shrink * item.baseMain / totalShrink);
                }
            }
            let justifyOffset = 0, justifyGap = 0;
            if (mainSize !== undefined && initialFree > 0) {
                const leftover = mainSize - items.reduce((sum, item) => sum + item.finalMain + item.marginStart + item.marginEnd + item.autoStartShare + item.autoEndShare, 0) - mainGap * Math.max(0, items.length - 1);
                if (leftover > 0) {
                    if (justify === "center")
                        justifyOffset = leftover / 2;
                    else if (justify === "flex-end" || justify === "end" || justify === "right")
                        justifyOffset = leftover;
                    else if (justify === "space-between" && items.length > 1)
                        justifyGap = leftover / (items.length - 1);
                    else if (justify === "space-around" && items.length > 0) {
                        justifyGap = leftover / items.length;
                        justifyOffset = justifyGap / 2;
                    }
                    else if (justify === "space-evenly" && items.length > 0) {
                        justifyGap = leftover / (items.length + 1);
                        justifyOffset = justifyGap;
                    }
                }
            }
            let cursor = (isColumn ? contentTop : contentLeft) + justifyOffset;
            let maxBottom = contentTop;
            for (const item of items) {
                const child = item.child, childStyle = item.childStyle, margins = item.margins;
                const alignSelf = String(childStyle.alignSelf ?? "").toLowerCase();
                const align = alignSelf && alignSelf !== "auto" ? alignSelf : alignItems;
                const mainStart = cursor + item.marginStart + item.autoStartShare;
                const mainEnd = mainStart + item.finalMain + item.marginEnd + item.autoEndShare;
                cursor = mainEnd + mainGap + justifyGap;
                if (isColumn) {
                    maxBottom = Math.max(maxBottom, mainEnd);
                    const explicitWidth = childStyle.width !== undefined && childStyle.width !== "auto" ? parseLength(childStyle.width, contentWidth) : undefined;
                    const stretch = align === "stretch";
                    let childWidth;
                    if (explicitWidth !== undefined)
                        childWidth = explicitWidth;
                    else if (stretch)
                        childWidth = Math.max(0, contentWidth - margins.left - margins.right);
                    else if (child.__tag === "canvas")
                        childWidth = Math.max(0, contentWidth - margins.left - margins.right);
                    else
                        childWidth = item.naturalWidth;
                    let childLeft;
                    if (margins.autoLeft && margins.autoRight)
                        childLeft = contentLeft + (contentWidth - childWidth) / 2;
                    else if (margins.autoLeft)
                        childLeft = contentLeft + contentWidth - margins.right - childWidth;
                    else if (margins.autoRight)
                        childLeft = contentLeft + margins.left;
                    else if (align === "center")
                        childLeft = contentLeft + margins.left + (contentWidth - margins.left - margins.right - childWidth) / 2;
                    else if (align === "flex-end" || align === "end" || align === "right")
                        childLeft = contentLeft + contentWidth - margins.right - childWidth;
                    else
                        childLeft = contentLeft + margins.left;
                    layoutElement(child, { viewportRect: viewport, positionedCb, place: { x: childLeft, y: mainStart }, forcedWidth: childWidth, forcedHeight: Math.max(0, item.finalMain), availWidth: contentWidth, availHeight: contentHeight });
                }
                else {
                    const explicitHeight = childStyle.height !== undefined && childStyle.height !== "auto" ? parseLength(childStyle.height, contentHeight, false) : undefined;
                    const stretch = align === "stretch";
                    let childHeight;
                    if (explicitHeight !== undefined)
                        childHeight = explicitHeight;
                    else if (stretch && contentHeight !== undefined)
                        childHeight = Math.max(0, contentHeight - margins.top - margins.bottom);
                    else
                        childHeight = item.naturalHeight;
                    let childTop;
                    if (margins.autoTop && margins.autoBottom && contentHeight !== undefined)
                        childTop = contentTop + (contentHeight - childHeight) / 2;
                    else if (margins.autoTop && contentHeight !== undefined)
                        childTop = contentTop + contentHeight - margins.bottom - childHeight;
                    else if (align === "center" && contentHeight !== undefined)
                        childTop = contentTop + margins.top + (contentHeight - margins.top - margins.bottom - childHeight) / 2;
                    else if ((align === "flex-end" || align === "end" || align === "bottom") && contentHeight !== undefined)
                        childTop = contentTop + contentHeight - margins.bottom - childHeight;
                    else
                        childTop = contentTop + margins.top;
                    maxBottom = Math.max(maxBottom, childTop + childHeight + margins.bottom);
                    layoutElement(child, { viewportRect: viewport, positionedCb, place: { x: mainStart, y: childTop }, forcedWidth: Math.max(0, item.finalMain), forcedHeight: childHeight, availWidth: contentWidth, availHeight: contentHeight });
                }
            }
            return maxBottom;
        }
        const storage = new Map();
        const math = Object.create(Math);
        math.random = () => { random ^= random << 13; random ^= random >>> 17; random ^= random << 5; return (random >>> 0) / 4294967296; };
        const timer = (fn, delay, repeat) => { if (typeof fn !== "function")
            throw new Error("String timers are unsupported"); const id = ++nextId; timers.set(id, { fn, at: now + Math.max(0, Number(delay) || 0), delay: Math.max(1, Number(delay) || 0), repeat }); return id; };
        // A fixed timestamp during a frame makes cooperative renderers spin until the VM timeout.
        // Advance only the high-resolution clock by deterministic quanta, never into the next frame.
        let sample = 0;
        const targets = [];
        const sandbox = Object.assign(eventTarget(), {
            ...(options.canvasStub === "minimal" ? {} : { ImageData: SmokeImageData }),
            document, console: { log, info: log, warn: log, error: log, debug: log }, Math: math,
            innerWidth: width, innerHeight: height, devicePixelRatio: 1,
            navigator: { userAgent: "Kiyori Canvas smoke simulation", maxTouchPoints: 1 },
            PointerEvent: SmokeEvent, MouseEvent: SmokeEvent, Event: SmokeEvent,
            getComputedStyle: element => {
                const style = resolveStyle(element);
                return { ...style, getPropertyValue: (name) => style[camelCase(name)] ?? "" };
            },
            performance: { now: () => now + Math.min(sample++ * 0.25, 16.5) }, Date: class extends Date {
                constructor(...args) { super(args.length ? args[0] : now); }
                static now() { return now; }
            },
            localStorage: { getItem: key => storage.get(key) ?? null, setItem: (key, value) => storage.set(key, String(value)), removeItem: key => storage.delete(key), clear: () => storage.clear() },
            requestAnimationFrame: fn => { const id = ++nextId; raf.set(id, fn); return id; },
            cancelAnimationFrame: id => raf.delete(id),
            setTimeout: (fn, delay = 0) => timer(fn, delay, false), clearTimeout: id => timers.delete(id),
            setInterval: (fn, delay = 0) => timer(fn, delay, true), clearInterval: id => timers.delete(id),
            __step: () => {
                for (const click of clicks.filter(click => (click.frame ?? 0) === frame)) {
                    if (!click.selector && (click.x < 0 || click.y < 0 || click.x >= width || click.y >= height)) {
                        targets.push("outside");
                        continue;
                    }
                    const target = click.selector ? select(click.selector) : hitTest(click.x, click.y) ?? document.body;
                    if (!target)
                        throw new Error("Click target not found");
                    targets.push(target === document.body ? "background" : target.__tag);
                    // A coordinate hit already has both coordinates. Do not lay out the whole DOM twice.
                    const rect = click.x === undefined || click.y === undefined ? layoutRectOf(target) : null;
                    const clientX = click.x ?? rect.left + rect.width / 2;
                    const clientY = click.y ?? rect.top + rect.height / 2;
                    for (const type of ["pointerdown", "pointerup", "click"]) {
                        const event = new SmokeEvent(type, { clientX, clientY, pointerId: 1, button: 0, buttons: type === "pointerdown" ? 1 : 0, target });
                        dispatchBubbling(target, event);
                    }
                }
                let tasks = 0;
                for (const [id, item] of timers)
                    if (item.at <= now) {
                        if (++tasks > 1000) {
                            overBudget = true;
                            throw new Error("Timer task limit exceeded");
                        }
                        if (item.repeat)
                            item.at = now + item.delay;
                        else
                            timers.delete(id);
                        item.fn();
                    }
                const callbacks = [...raf.keys()];
                if (callbacks.length > 1000) {
                    overBudget = true;
                    throw new Error("RAF callback limit exceeded");
                }
                for (const id of callbacks) {
                    const fn = raf.get(id);
                    if (!fn)
                        continue;
                    raf.delete(id);
                    fn(now);
                }
            },
        });
        Object.assign(sandbox, { window: sandbox, self: sandbox });
        document.defaultView = sandbox;
        dispatchBubbling = (target, event) => {
            target.dispatchEvent(event);
            for (let node = target.parentElement; node && !event.propagationStopped; node = node.parentElement)
                node.dispatchEvent(event);
            if (!event.propagationStopped && target !== document)
                document.dispatchEvent(event);
            if (!event.propagationStopped && target !== sandbox)
                sandbox.dispatchEvent(event);
        };
        const context = vm.createContext(sandbox, { microtaskMode: "afterEvaluate" });
        const checks = (options.checks ?? []).map(check => ({ check, status: "not_run", actual: null }));
        const entrySha256 = digest(html);
        const evidence = {
            version: 1, environment: "linux", entrySha256, dependencyCount: dependencies.length,
            sourceSha256: dependencies.length ? digest(JSON.stringify([entrySha256, ...dependencies])) : entrySha256,
            planSha256: digest(JSON.stringify({ version: 1, frames, width, height, seed: random,
                canvasStub: options.canvasStub ?? "full", clicks, watch: options.watch ?? [],
                expect: options.expect ?? [], checks: options.checks ?? [] })),
            widthCss: width, heightCss: height, visualVerification: "pending",
        };
        let timedOut = false;
        const started = Date.now();
        try {
            if (!scripts.length)
                throw new Error("No executable classic scripts found");
            for (const script of scripts)
                vm.runInContext(script.code, context, { filename: script.filename, timeout: 1000 });
            vm.runInContext("document.dispatchEvent({type:'DOMContentLoaded'}); window.dispatchEvent({type:'load'});", context, { timeout: 100 });
            for (frame = 0; frame < frames; frame++) {
                if (Date.now() - started > 15000) {
                    timedOut = true;
                    throw new Error("Smoke wall-clock limit exceeded (15s)");
                }
                now = frame * 1000 / 60;
                if (frame > 0)
                    sample = 0;
                vm.runInContext("__step()", context, { timeout: 100 });
                for (const item of checks) {
                    const check = item.check;
                    if (check.frame !== frame)
                        continue;
                    if (check.kind === "canvasOp") {
                        item.actual = canvasOps[check.op];
                        item.status = item.actual >= check.minCount ? "passed" : "failed";
                    }
                    else {
                        const nodes = queryAllElements(check.selector);
                        const actual = nodes.length !== 1 ? null : check.kind === "text" ? textOf(nodes[0]) : nodes[0].getAttribute(check.name);
                        item.actual = actual?.slice(0, 200) ?? null;
                        item.status = actual === check.equals ? "passed" : "failed";
                    }
                }
                framesRun++;
            }
        }
        catch (error) {
            timedOut = timedOut || error?.code === "ERR_SCRIPT_EXECUTION_TIMEOUT";
            crashes.push(String(error?.stack ?? error).slice(0, 4000));
        }
        const expected = [...new Set(options.expect ?? [])];
        const missing = expected.filter(word => observed[word].count === 0);
        const requiredCount = expected.length + checks.length;
        const missingCount = missing.length + checks.filter(item => item.status !== "passed").length;
        const outcome = overBudget ? "budget_exceeded" : unsupportedCount ? "incomplete" :
            crashes.length || framesRun !== frames ? (timedOut ? "timeout" : "runtime_error") :
                missingCount ? "assertion_failed" : requiredCount ? "checked" : "ran_only";
        const assessment = { version: 1, outcome, framesRequested: frames, requiredCount, missingCount, unsupportedCount };
        const result = { ok: outcome === "checked" || outcome === "ran_only",
            mode: "canvas-simulation", framesRun, assessment, evidence,
            logFile: { path: options.logPath, environment: "linux" }, logPath: options.logPath,
            canvasOps, unsupported: [...capabilities.values()], targets, checks, observed, missing, crashes,
            renderedText: [...rendered],
            limitations: "Trusted local classic JS only; virtual performance.now (+0.25 ms/read, capped per frame), simulated DOM/Canvas/timers with minimal static CSS layout/hit-testing (not a full layout engine), no pixels/network/audio/modules. Not a browser or security sandbox; verify screenshot and real interaction separately." };
        fs.mkdirSync(path.dirname(options.logPath), { recursive: true });
        fs.writeFileSync(options.logPath, JSON.stringify({ ...result, dependencies, logs }, null, 2), "utf8");
        // Bound both the Linux capture (bytes) and the Android inline projection (UTF-16).
        const serialized = JSON.stringify(result);
        if (serialized.length <= 22000 && Buffer.byteLength(serialized) <= 30000)
            console.log(serialized);
        else
            console.log(JSON.stringify({
                ok: result.ok, mode: result.mode, framesRun, assessment, evidence, logFile: result.logFile, logPath: result.logPath,
                canvasOps, detailsTruncated: true, observed: {}, missing: missing.slice(0, 3), crashes: crashes.map(c => c.slice(0, 500)),
                renderedText: [], omitted: { observed: watches.length, renderedText: rendered.size, checks: checks.length,
                    missing: Math.max(0, missing.length - 3) }, limitations: result.limitations,
            }));
    }
    async function webapp_smoke(params) {
        const frames = params.frames ?? 6000;
        if (typeof params.entry !== "string" || !params.entry.startsWith("/") || /[\0\r\n]/.test(params.entry))
            throw new Error("entry must be an absolute Linux HTML path");
        if (!Number.isInteger(frames) || frames < 1 || frames > 12000)
            throw new Error("frames must be 1..12000");
        for (const size of [params.width ?? 390, params.height ?? 844])
            if (!Number.isInteger(size) || size < 1 || size > 4096)
                throw new Error("viewport must be 1..4096");
        if (params.canvasStub !== undefined && !["full", "minimal"].includes(params.canvasStub))
            throw new Error("canvasStub must be full or minimal");
        if (params.seed !== undefined && !Number.isInteger(params.seed))
            throw new Error("seed must be an integer");
        for (const words of [params.watch, params.expect])
            if (words !== undefined && (!Array.isArray(words) || words.length > 40 || words.some(word => typeof word !== "string" || !word || word.length > 200)))
                throw new Error("watch/expect must contain at most 40 nonempty strings (200 characters each)");
        if (params.clicks !== undefined) {
            const clickHint = "each click requires a nonempty selector or finite CSS x and y coordinates (or both)";
            if (!Array.isArray(params.clicks) || params.clicks.length > 100)
                throw new Error(`Invalid clicks: at most 100 scheduled clicks within frame range; ${clickHint}`);
            for (const click of params.clicks) {
                if (!click || typeof click !== "object" || Array.isArray(click))
                    throw new Error(`Invalid click: ${clickHint}`);
                const hasX = click.x !== undefined, hasY = click.y !== undefined;
                if (hasX !== hasY)
                    throw new Error(`Invalid click coordinates: CSS x and y must be provided together (missing ${hasX ? "y" : "x"}); alternatively provide selector alone`);
                if (hasX && (typeof click.x !== "number" || typeof click.y !== "number" || !Number.isFinite(click.x) || !Number.isFinite(click.y)))
                    throw new Error("Invalid click coordinates: CSS x and y must be finite numbers; alternatively provide selector alone");
                const hasSelector = click.selector !== undefined;
                if (hasSelector && (typeof click.selector !== "string" || !click.selector.trim() || click.selector.length > 200))
                    throw new Error("Invalid click selector: use a nonempty selector up to 200 characters, or x/y coordinates alone");
                if (!hasSelector && !(hasX && hasY))
                    throw new Error(`Invalid clicks: ${clickHint}`);
                if (!Number.isInteger(click.frame ?? 0) || (click.frame ?? 0) < 0 || (click.frame ?? 0) >= frames)
                    throw new Error("Invalid click frame: frame must be an integer within range for selector and x/y clicks");
            }
        }
        if (params.checks !== undefined) {
            if (!Array.isArray(params.checks) || params.checks.length > 32)
                throw new Error("At most 32 checks");
            for (const check of params.checks) {
                if (!check || !Number.isInteger(check.frame) || check.frame < 0 || check.frame >= frames)
                    throw new Error("Invalid check frame");
                if (check.kind === "canvasOp") {
                    if (check.op !== "putImageData" || !Number.isSafeInteger(check.minCount) || check.minCount < 1)
                        throw new Error("Invalid canvasOp check");
                }
                else if ((check.kind !== "text" && check.kind !== "attribute") ||
                    typeof check.selector !== "string" || !check.selector.trim() || check.selector.length > 200 ||
                    typeof check.equals !== "string" || check.equals.length > 200 ||
                    (check.kind === "attribute" && (typeof check.name !== "string" || !check.name.trim() || check.name.length > 200))) {
                    throw new Error("Invalid text/attribute check");
                }
            }
        }
        const root = resolveArtifactRoot();
        const logPath = root.replace(/\/+$/, "") + "/code-runner/smoke-" + createTempToken("webapp") + ".json";
        const script = "(" + webappSmokeRuntime.toString() + ")(" + JSON.stringify({ ...params, frames, logPath }) + ");";
        let result;
        const execution = await runNodeAtRoot(script, "", root, stdout => {
            const parsed = JSON.parse(stdout);
            if (typeof parsed?.ok !== "boolean" || !Number.isInteger(parsed.framesRun) || parsed.framesRun < 0 || parsed.framesRun > frames) {
                throw new Error("Invalid smoke result");
            }
            result = parsed;
        });
        if (!result)
            throw new Error("Missing smoke assessment");
        if (execution.stderr)
            result.stderrPreview = execution.stderr.slice(0, 500);
        return result;
    }
    function wrap(func) {
        return async (params) => {
            try {
                const result = await func(params);
                if (result && typeof result === "object" && "exit_code" in result) {
                    const { output, data, ...execution } = result;
                    // data 保留旧调用者的成功文本；独立 stdout/stderr 已足够，不再重复附送混合 output。
                    complete({ success: true, data: data !== undefined ? data : String(output ?? "").trim(), ...execution });
                    return;
                }
                complete({
                    success: true,
                    data: result,
                });
            }
            catch (error) {
                console.error("code_runner tool failed", error);
                complete({
                    success: false,
                    message: error.message,
                    data: error.execution,
                    error_stack: error.stack,
                    ...(error.execution || {}),
                });
            }
        };
    }
    return {
        main,
        webapp_smoke,
        run_javascript_es5,
        run_javascript_file,
        run_javascript_node,
        run_javascript_node_file,
        get_environment_info,
        install_node_packages,
        install_python_packages,
        run_python,
        run_python_file,
        run_ruby,
        run_ruby_file,
        run_go,
        run_go_file,
        run_rust,
        run_rust_file,
        run_c,
        run_c_file,
        run_cpp,
        run_cpp_file,
        wrap
    };
})();
// 逐个导出
exports.main = codeRunner.wrap(codeRunner.main);
exports.run_javascript_es5 = codeRunner.wrap(codeRunner.run_javascript_es5);
exports.run_javascript_file = codeRunner.wrap(codeRunner.run_javascript_file);
exports.run_javascript_node = codeRunner.wrap(codeRunner.run_javascript_node);
exports.run_javascript_node_file = codeRunner.wrap(codeRunner.run_javascript_node_file);
exports.get_environment_info = codeRunner.wrap(codeRunner.get_environment_info);
exports.install_node_packages = codeRunner.wrap(codeRunner.install_node_packages);
exports.install_python_packages = codeRunner.wrap(codeRunner.install_python_packages);
exports.run_python = codeRunner.wrap(codeRunner.run_python);
exports.webapp_smoke = codeRunner.wrap(codeRunner.webapp_smoke);
exports.run_python_file = codeRunner.wrap(codeRunner.run_python_file);
exports.run_ruby = codeRunner.wrap(codeRunner.run_ruby);
exports.run_ruby_file = codeRunner.wrap(codeRunner.run_ruby_file);
exports.run_go = codeRunner.wrap(codeRunner.run_go);
exports.run_go_file = codeRunner.wrap(codeRunner.run_go_file);
exports.run_rust = codeRunner.wrap(codeRunner.run_rust);
exports.run_rust_file = codeRunner.wrap(codeRunner.run_rust_file);
exports.run_c = codeRunner.wrap(codeRunner.run_c);
exports.run_c_file = codeRunner.wrap(codeRunner.run_c_file);
exports.run_cpp = codeRunner.wrap(codeRunner.run_cpp);
exports.run_cpp_file = codeRunner.wrap(codeRunner.run_cpp_file);
