import { resolveLinuxSshSetupI18n, type LinuxSshSetupI18n } from "../i18n";

const LINUX_SSH_PACKAGE_NAME = "linux_ssh";
const DEFAULT_TMUX_SESSION_NAME = "kiyori_ai";

const ENV_KEYS = {
    host: "LINUX_SSH_HOST",
    port: "LINUX_SSH_PORT",
    username: "LINUX_SSH_USERNAME",
    password: "LINUX_SSH_PASSWORD",
    privateKeyPath: "LINUX_SSH_PRIVATE_KEY_PATH",
    timeoutMs: "LINUX_SSH_TIMEOUT_MS"
};

type LinuxSshConnectionParams = {
    host: string;
    username: string;
    password: string;
    private_key_path: string;
    port?: number;
    timeout_ms?: number;
};

type TmuxTab = {
    key: string;
    label: string;
    windowName: string;
};

function resolveText(): LinuxSshSetupI18n {
    const rawLocale = getLang();
    const locale = (rawLocale ?? "").trim().toLowerCase();
    const preferredLocale = locale.startsWith("en") ? "en-US" : "zh-CN";
    return resolveLinuxSshSetupI18n(preferredLocale);
}

function asText(value: unknown): string {
    return String(value == null ? "" : value);
}

function useStateValue<T>(ctx: ComposeDslContext, key: string, initialValue: T): { value: T; set: (value: T) => void } {
    const pair = ctx.useState<T>(key, initialValue);
    return { value: pair[0], set: pair[1] };
}

function parseOptionalPositiveInt(raw: string): number | undefined {
    const value = Number(raw.trim());
    if (!/^\d+$/.test(raw.trim()) || !Number.isSafeInteger(value) || value <= 0) {
        return undefined;
    }
    return value;
}

function formatResult(result: unknown): string {
    if (typeof result === "string") {
        return result;
    }
    try {
        return JSON.stringify(result, null, 2);
    } catch {
        return asText(result);
    }
}

function toErrorText(error: unknown): string {
    if (error instanceof Error) {
        return error.message || resolveText().unknown;
    }
    return asText(error || resolveText().unknown);
}

function extractMarkedBlock(output: string, beginToken: string, endToken: string): string {
    const begin = output.indexOf(beginToken);
    if (begin < 0) {
        return "";
    }
    const from = begin + beginToken.length;
    const end = output.indexOf(endToken, from);
    if (end < 0) {
        return output.slice(from).trim();
    }
    return output.slice(from, end).trim();
}

function getToolOutputText(result: unknown): string {
    const record = parseToolRecord(result);
    const output = asText(record.output || "");
    const rawOutput = asText(record.rawOutput || "");
    const error = asText(record.error || "");

    const captureFromOutput = extractMarkedBlock(output, "__KIYORI_TMUX_CAPTURE_BEGIN__", "__KIYORI_TMUX_CAPTURE_END__");
    if (captureFromOutput) {
        return captureFromOutput;
    }
    const captureFromRaw = extractMarkedBlock(rawOutput, "__KIYORI_TMUX_CAPTURE_BEGIN__", "__KIYORI_TMUX_CAPTURE_END__");
    if (captureFromRaw) {
        return captureFromRaw;
    }

    if (output) {
        return output;
    }
    if (rawOutput) {
        return rawOutput;
    }
    if (error) {
        return error;
    }
    if (typeof result === "string") {
        return result;
    }
    return formatResult(result);
}

function parseToolRecord(result: unknown): Record<string, unknown> {
    if (result && typeof result === "object" && !Array.isArray(result)) {
        return result as Record<string, unknown>;
    }
    if (typeof result === "string") {
        const raw = result.trim();
        if (!raw) {
            return {};
        }
        try {
            const parsed = JSON.parse(raw);
            if (parsed && typeof parsed === "object" && !Array.isArray(parsed)) {
                return parsed as Record<string, unknown>;
            }
        } catch {
            return {};
        }
    }
    return {};
}

function parseTmuxTabsFromListResult(result: unknown): TmuxTab[] {
    const record = parseToolRecord(result);
    const windows = record.windows;
    if (!Array.isArray(windows)) {
        return [];
    }
    return windows
        .map((item) => item as Record<string, unknown>)
        .map((item) => {
            const name = asText(item.name || "").trim();
            if (!name) {
                return null;
            }
            const index = asText(item.index || "").trim();
            const label = asText(item.label || "").trim() || (index ? `#${index} ${name}` : name);
            const key = asText(item.key || "").trim() || (index ? `${index}:${name}` : name);
            return {
                key,
                label,
                windowName: name
            };
        })
        .filter((item): item is TmuxTab => item !== null);
}

function getNextTaskWindowName(tabs: TmuxTab[]): string {
    const existingNames = new Set(tabs.map((tab) => tab.windowName));
    let seq = 1;
    while (existingNames.has(`task-${seq}`)) {
        seq += 1;
    }
    return `task-${seq}`;
}

async function resolveToolName(ctx: ComposeDslContext, packageName: string, toolName: string): Promise<string> {
    if (ctx.resolveToolName) {
        const resolved = await ctx.resolveToolName({ packageName, toolName, preferImported: true });
        const value = asText(resolved).trim();
        if (value) {
            return value;
        }
    }
    return `${packageName}:${toolName}`;
}

function resolveRuntimePackageName(ctx: ComposeDslContext, fallback: string): string {
    const currentPackageName = asText(ctx.getCurrentPackageName ? ctx.getCurrentPackageName() : "").trim();
    const currentToolPkgId = asText(ctx.getCurrentToolPkgId ? ctx.getCurrentToolPkgId() : "").trim();
    if (!currentPackageName) {
        return fallback;
    }
    if (currentToolPkgId && currentPackageName === currentToolPkgId) {
        return fallback;
    }
    return currentPackageName;
}

async function ensureImportedAndUsed(ctx: ComposeDslContext, packageName: string): Promise<void> {
    const imported = ctx.isPackageImported ? !!(await ctx.isPackageImported(packageName)) : false;
    if (!imported && ctx.importPackage) {
        const result = await ctx.importPackage(packageName);
        const message = asText(result).toLowerCase();
        if (message.includes("error") || message.includes("failed") || message.includes("not found")) {
            throw new Error(asText(result) || resolveText().importPackageFailed);
        }
    }

    if (ctx.usePackage) {
        const useResult = await ctx.usePackage(packageName);
        const useText = asText(useResult);
        if (useText && useText.toLowerCase().includes("error")) {
            throw new Error(useText);
        }
    }
}

export default function Screen(ctx: ComposeDslContext): ComposeNode {
    const text = resolveText();
    const hostState = useStateValue(ctx, "host", ctx.getEnv(ENV_KEYS.host) || "");
    const portState = useStateValue(ctx, "port", ctx.getEnv(ENV_KEYS.port) || "22");
    const usernameState = useStateValue(ctx, "username", ctx.getEnv(ENV_KEYS.username) || "");
    const passwordState = useStateValue(ctx, "password", ctx.getEnv(ENV_KEYS.password) || "");
    const privateKeyPathState = useStateValue(ctx, "privateKeyPath", ctx.getEnv(ENV_KEYS.privateKeyPath) || "");
    const timeoutMsState = useStateValue(ctx, "timeoutMs", ctx.getEnv(ENV_KEYS.timeoutMs) || "20000");

    const tmuxCommandState = useStateValue(ctx, "tmuxCommand", "");
    const tmuxTabsState = useStateValue<TmuxTab[]>(ctx, "tmuxTabs", []);
    const selectedTmuxTabState = useStateValue(ctx, "selectedTmuxTab", "");
    const tmuxPreviewState = useStateValue(ctx, "tmuxPreview", text.tmuxPreviewTapHint);
    const tmuxLinesState = useStateValue(ctx, "tmuxLines", "300");
    const reachable = useStateValue(ctx, "lastReachable", false);
    const more = useStateValue(ctx, "more", false);
    const advanced = useStateValue(ctx, "advanced", false);
    const selected = selectedTmuxTabState.value.trim();
    const busyState = useStateValue(ctx, "busy", false);
    const actionLock = ctx.useRef("actionLock", false);
    const failedState = useStateValue(ctx, "failed", false);
    const deleteConfirmation = useStateValue(ctx, "deleteConfirmation", "");
    const statusState = useStateValue(ctx, "status", text.statusIdle);
    const outputState = useStateValue(ctx, "output", "");
    const hasInitializedState = useStateValue(ctx, "hasInitialized", false);

    const getConnectionParams = (): LinuxSshConnectionParams => {
        const params: LinuxSshConnectionParams = {
            host: hostState.value.trim(),
            username: usernameState.value.trim(),
            password: passwordState.value,
            private_key_path: privateKeyPathState.value.trim()
        };

        const parsedPort = parseOptionalPositiveInt(portState.value);
        const parsedTimeout = parseOptionalPositiveInt(timeoutMsState.value);
        if (!params.host || !params.username) throw new Error(text.errorHostUsernameRequired);
        if (!/^\d+$/.test(portState.value.trim()) || parsedPort === undefined || parsedPort > 65535) throw new Error(text.invalidPort);
        if (!/^\d+$/.test(timeoutMsState.value.trim()) || parsedTimeout === undefined || parsedTimeout < 1000 || parsedTimeout > 600000) throw new Error(text.invalidTimeout);
        if (!params.password && !params.private_key_path) throw new Error(text.authRequired);
        if (parsedPort !== undefined) {
            params.port = parsedPort;
        }
        if (parsedTimeout !== undefined) {
            params.timeout_ms = parsedTimeout;
        }
        return params;
    };

    const configValues = (): Record<string, string> => ({
        [ENV_KEYS.host]: hostState.value.trim(), [ENV_KEYS.port]: portState.value.trim(),
        [ENV_KEYS.username]: usernameState.value.trim(), [ENV_KEYS.password]: passwordState.value,
        [ENV_KEYS.privateKeyPath]: privateKeyPathState.value.trim(), [ENV_KEYS.timeoutMs]: timeoutMsState.value.trim()
    });
    const savedValue = (key: string) =>
        ctx.getEnv(key) || (key === ENV_KEYS.port ? "22" : key === ENV_KEYS.timeoutMs ? "20000" : "");
    const targetChanged = () => Object.entries(configValues()).some(([key, value]) => savedValue(key) !== value);
    const discardChanges = () => {
        if (actionLock.current) return;
        hostState.set(savedValue(ENV_KEYS.host));
        portState.set(savedValue(ENV_KEYS.port));
        usernameState.set(savedValue(ENV_KEYS.username));
        passwordState.set(savedValue(ENV_KEYS.password));
        privateKeyPathState.set(savedValue(ENV_KEYS.privateKeyPath));
        timeoutMsState.set(savedValue(ENV_KEYS.timeoutMs));
        statusState.set(text.statusLoadedCurrentConfig);
        failedState.set(false);
        outputState.set("");
    };
    const requireSavedTarget = (): void => {
        getConnectionParams();
        if (targetChanged()) throw new Error(text.saveBeforeAction);
    };
    const dirty = targetChanged();
    const canControl = !busyState.value && !dirty && !!selected && tmuxTabsState.value.some(tab => tab.windowName === selected);

    const callLinuxTool = async (toolName: string, params: Record<string, unknown>): Promise<unknown> => {
        const packageName = resolveRuntimePackageName(ctx, LINUX_SSH_PACKAGE_NAME);
        await ensureImportedAndUsed(ctx, packageName);
        const resolved = await resolveToolName(ctx, packageName, toolName);
        // 一次操作只提交一次。未知异常不能被当作工具不存在并换名重发。
        const request = { ...params };
        if (toolName !== "linux_ssh_configure") {
            for (const key of ["host", "port", "username", "password", "private_key_path"]) delete request[key];
        }
        reachable.set(false);
        const result = await ctx.callTool(resolved, request);
        const record = parseToolRecord(result);
        if (record.success !== true) throw new Error(asText(record.error) || getToolOutputText(result) || text.toolCallFailedPrefix + toolName);
        reachable.set(toolName !== "linux_ssh_configure");
        return result;
    };

    const runAction = async (title: string, action: () => Promise<unknown>): Promise<void> => {
        if (actionLock.current) {
            return;
        }
        actionLock.current = true;
        failedState.set(false);
        deleteConfirmation.set("");
        more.set(false);
        busyState.set(true);
        statusState.set(`${title}...`);
        try {
            // Terminal output already belongs to the selected window. Never echo the raw tool envelope below it.
            await action();
            outputState.set("");
            statusState.set(`${title}${text.actionCompletedSuffix}`);
        } catch (error) {
            failedState.set(true);
            console.error("Linux SSH action failed");
            const reason = toErrorText(error);
            const sent = title === text.actionRunTmuxCommand && reason === text.outputUnavailable;
            statusState.set(sent ? text.outputUnavailable : `${title}${text.actionFailedSuffix}`);
            outputState.set(sent ? "" : reason);
        } finally {
            actionLock.current = false;
            busyState.set(false);
        }
    };

    const saveConfigAction = async (): Promise<void> => {
        await runAction(text.actionSaveConfig, async () => {
            const params = getConnectionParams();
            if (!params.host || !params.username) {
                throw new Error(text.errorHostUsernameRequired);
            }
            const result = await callLinuxTool("linux_ssh_configure", params);
            tmuxTabsState.set([]);
            selectedTmuxTabState.set("");
            tmuxCommandState.set("");
            tmuxPreviewState.set(text.tmuxPreviewTapHint);
            return result;
        });
    };

    const captureLineCount = (): number => {
        const lines = parseOptionalPositiveInt(tmuxLinesState.value);
        if (lines === undefined || lines > 5000) throw new Error(text.invalidCaptureLines);
        return lines;
    };
    const captureTmuxWindow = async (windowName: string): Promise<unknown> => {
        return await callLinuxTool("linux_ssh_tmux_capture", {
            ...getConnectionParams(),
            window_name: windowName,
            max_lines: captureLineCount()
        });
    };

    const refreshTmuxTabsAction = async (): Promise<void> => {
        await runAction(text.actionSyncTmuxSession, async () => {
            captureLineCount();
            requireSavedTarget();
            const listResult = await callLinuxTool("linux_ssh_tmux_list_windows", getConnectionParams());

            const tabs = parseTmuxTabsFromListResult(listResult);
            tmuxTabsState.set(tabs);


            const current = selectedTmuxTabState.value;
            const nextSelected = tabs.some((tab) => tab.windowName === current)
                ? current
                : "";
            selectedTmuxTabState.set(nextSelected);
            if (!nextSelected && tabs.length > 0) {
                tmuxPreviewState.set(text.errorSelectTmuxTabFirst);
                return;
            }
            if (!nextSelected) {
                tmuxPreviewState.set(text.tmuxPreviewTapHint);
                return { listResult, tabs };
            }

            const captureResult = await captureTmuxWindow(nextSelected);
            const previewText = getToolOutputText(captureResult).trim();
            tmuxPreviewState.set(previewText || text.tmuxWindowNoOutput);
            return { listResult, captureResult, tabs };
        });
    };

    const createTmuxTabAction = async (): Promise<void> => {
        await runAction(text.actionCreateTmuxTab, async () => {
            captureLineCount();
            requireSavedTarget();
            const listResult = await callLinuxTool("linux_ssh_tmux_list_windows", getConnectionParams());
            const tabs = parseTmuxTabsFromListResult(listResult);
            const windowName = getNextTaskWindowName(tabs);

            const createResult = await callLinuxTool("linux_ssh_tmux_input", {
                ...getConnectionParams(),
                window_name: windowName,
                control: "enter"
            });

            selectedTmuxTabState.set(windowName);
            tmuxPreviewState.set(text.tmuxWindowNoOutput);
            const listAfterCreateResult = await callLinuxTool("linux_ssh_tmux_list_windows", getConnectionParams());
            tmuxTabsState.set(parseTmuxTabsFromListResult(listAfterCreateResult));

            const captureResult = await captureTmuxWindow(windowName);
            const previewText = getToolOutputText(captureResult).trim();
            tmuxPreviewState.set(previewText || text.tmuxWindowNoOutput);
            return { listResult, createResult, listAfterCreateResult, captureResult };
        });
    };

    const deleteTmuxTabAction = async (): Promise<void> => {
        if (actionLock.current) return;
        const target = selectedTmuxTabState.value;
        if (target && deleteConfirmation.value !== target) {
            deleteConfirmation.set(target);
            outputState.set(text.confirmDelete + " " + target);
            return;
        }
        deleteConfirmation.set("");
        await runAction(text.actionDeleteCurrentTab, async () => {
            captureLineCount();
            const windowName = selectedTmuxTabState.value.trim();
            if (!canControl || !windowName) {
                throw new Error(text.errorDeleteTabRequired);
            }

            requireSavedTarget();
            const removeResult = await callLinuxTool("linux_ssh_tmux_close", {
                ...getConnectionParams(),
                window_name: windowName
            });

            selectedTmuxTabState.set("");
            tmuxTabsState.set([]);
            tmuxPreviewState.set(text.tmuxPreviewTapHint);
            const listAfterDeleteResult = await callLinuxTool("linux_ssh_tmux_list_windows", getConnectionParams());
            const tabs = parseTmuxTabsFromListResult(listAfterDeleteResult);
            tmuxTabsState.set(tabs);
            tmuxCommandState.set("");
            tmuxPreviewState.set(tabs.length ? text.errorSelectTmuxTabFirst : text.tmuxPreviewTapHint);
            return { removeResult, listAfterDeleteResult, tabs };
        });
    };

    const selectTmuxTabAction = async (windowName: string): Promise<void> => {
        if (!windowName) {
            return;
        }
        await runAction(text.actionLoadTmuxWindow, async () => {
            captureLineCount();
            requireSavedTarget();
            selectedTmuxTabState.set(windowName);
            tmuxPreviewState.set(text.tmuxWindowNoOutput);
            const captureResult = await captureTmuxWindow(windowName);
            const previewText = getToolOutputText(captureResult).trim();
            tmuxPreviewState.set(previewText || text.tmuxWindowNoOutput);
            return captureResult;
        });
    };

    const refreshSelectedTmuxWindowAction = async (): Promise<void> => {
        const windowName = selectedTmuxTabState.value.trim();
        if (!windowName) {
            await runAction(text.actionRefreshTmuxPreview, async () => {
                throw new Error(text.errorSelectTmuxTabFirst);
            });
            return;
        }
        await runAction(text.actionRefreshTmuxPreview, async () => {
            requireSavedTarget();
            const captureResult = await captureTmuxWindow(windowName);
            const previewText = getToolOutputText(captureResult).trim();
            tmuxPreviewState.set(previewText || text.tmuxWindowNoOutput);
            return captureResult;
        });
    };

    const runTmuxCommandAction = async (): Promise<void> => {
        await runAction(text.actionRunTmuxCommand, async () => {
            // 先校验预览参数，再执行真实命令；不能在命令完成后才因非法行数报告失败。
            captureLineCount();
            const windowName = selected;
            if (!canControl) throw new Error(text.errorSelectTmuxTabFirst);
            const command = tmuxCommandState.value.trim();

            if (!command) {
                throw new Error(text.errorEnterCommandFirst);
            }

            requireSavedTarget();

            const runResult = await callLinuxTool("linux_ssh_tmux_input", {
                ...getConnectionParams(),
                window_name: windowName,
                input: command,
                control: "enter"
            });

            // An acknowledged send is final even if the subsequent read fails.
            tmuxCommandState.set("");
            tmuxPreviewState.set(text.outputUnavailable);
            try {
                const captureResult = await captureTmuxWindow(windowName);
                const previewText = getToolOutputText(captureResult).trim();
                tmuxPreviewState.set(previewText || text.tmuxWindowNoOutput);
                return { runResult, captureResult };
            } catch {
                console.error("SSH output capture failed after acknowledged input");
                throw new Error(text.outputUnavailable);
            }
        });
    };

    const sendTmuxControlAction = async (control: "ctrl_c" | "ctrl_d"): Promise<void> => {
        const windowName = selectedTmuxTabState.value.trim();
        if (!canControl || !windowName) {
            await runAction(control.toUpperCase(), async () => {
                throw new Error(text.errorSelectTmuxTabFirst);
            });
            return;
        }
        await runAction(control === "ctrl_c" ? "Ctrl+C" : "Ctrl+D", async () => {
            captureLineCount();
            requireSavedTarget();
            const runResult = await callLinuxTool("linux_ssh_tmux_input", {
                ...getConnectionParams(),
                window_name: windowName,
                control
            });
            const captureResult = await captureTmuxWindow(windowName);
            const previewText = getToolOutputText(captureResult).trim();
            tmuxPreviewState.set(previewText || text.tmuxWindowNoOutput);
            return { runResult, captureResult };
        });
    };

    const configExpandedState = useStateValue(ctx, "configExpanded", !hostState.value || !usernameState.value);
    const tmuxPanelExpandedState = useStateValue(ctx, "tmuxPanelExpanded", true);
    const configuredSummary = hostState.value.trim() && usernameState.value.trim()
        ? `${usernameState.value.trim()}@${hostState.value.trim()}:${portState.value.trim() || "22"}`
        : text.unconfigured;
    const targetStatus = dirty ? text.unsaved : busyState.value ? text.checking
        : reachable.value ? text.lastReachable : text.unchecked;

    return ctx.UI.LazyColumn(
        {
            onLoad: async () => {
                if (!hasInitializedState.value) {
                    hasInitializedState.set(true);
                    statusState.set(text.statusLoadedCurrentConfig);
                    // 打开页面只加载配置，不连接服务器、不安装软件或改写环境变量。
                }
            },
            fillMaxSize: true,
            padding: { horizontal: 12, vertical: 8 },
            spacing: 10
        },
        [
            ...(() => {
                // 连接配置卡片（紧凑单层输入，避免多层 Surface 嵌套占位）
                const configCard = ctx.UI.Card({
                    fillMaxWidth: true,
                    shape: { cornerRadius: 12 },
                    containerColor: "surface",
                    border: { width: 0.7, color: "outlineVariant", alpha: 0.5 },
                    elevation: 0
                }, [
                    ctx.UI.Column({ padding: { horizontal: 14, vertical: 10 }, spacing: configExpandedState.value ? 10 : 0 }, [
                        ctx.UI.Row({
                            fillMaxWidth: true,
                            horizontalArrangement: "spaceBetween",
                            verticalAlignment: "center",
                            onClick: () => {
                                if (!actionLock.current && (!configExpandedState.value || !dirty)) {
                                    configExpandedState.set(!configExpandedState.value);
                                }
                            }
                        }, [
                            ctx.UI.Row({ verticalAlignment: "center", weight: 1, spacing: 8 }, [
                                ctx.UI.Icon({ name: "settings", tint: "primary", size: 20 }),
                                ctx.UI.Text({
                                    text: text.connectionConfigTitle,
                                    style: "titleSmall",
                                    fontWeight: "bold",
                                    color: "onSurface"
                                }),
                                ctx.UI.Text({ text: targetStatus, weight: 1, style: "labelSmall", color: "onSurfaceVariant" })
                            ]),
                            ctx.UI.Icon({
                                name: configExpandedState.value ? "expandLess" : "expandMore",
                                tint: "onSurfaceVariant"
                            })
                        ]),

                        ctx.UI.Text({ text: configuredSummary, style: "bodyMedium", color: "onSurface" }),
                        configExpandedState.value ? ctx.UI.Column({ spacing: 8 }, [
                            ctx.UI.Row({ spacing: 8 }, [
                                ctx.UI.Column({ weight: 2, spacing: 4 }, [
                                    ctx.UI.Text({ text: text.fieldHostLabel, style: "labelSmall", color: "onSurfaceVariant" }),
                                    ctx.UI.TextField({
                                        enabled: !busyState.value,
                                        value: hostState.value,
                                        onValueChange: hostState.set,
                                        singleLine: true,
                                        placeholder: text.fieldHostPlaceholder
                                    })
                                ]),
                                ctx.UI.Column({ weight: 1, spacing: 4 }, [
                                    ctx.UI.Text({ text: text.fieldPortLabel, style: "labelSmall", color: "onSurfaceVariant" }),
                                    ctx.UI.TextField({
                                        enabled: !busyState.value,
                                        value: portState.value,
                                        onValueChange: portState.set,
                                        singleLine: true,
                                        placeholder: "22"
                                    })
                                ])
                            ]),

                            ctx.UI.Row({ spacing: 8 }, [
                                ctx.UI.Column({ weight: 1, spacing: 4 }, [
                                    ctx.UI.Text({ text: text.fieldUsernameLabel, style: "labelSmall", color: "onSurfaceVariant" }),
                                    ctx.UI.TextField({
                                        enabled: !busyState.value,
                                        value: usernameState.value,
                                        onValueChange: usernameState.set,
                                        singleLine: true,
                                        placeholder: "root"
                                    })
                                ]),
                                ctx.UI.Column({ weight: 1, spacing: 4 }, [
                                    ctx.UI.Text({ text: text.fieldTimeoutLabel, style: "labelSmall", color: "onSurfaceVariant" }),
                                    ctx.UI.TextField({
                                        enabled: !busyState.value,
                                        value: timeoutMsState.value,
                                        onValueChange: timeoutMsState.set,
                                        singleLine: true,
                                        placeholder: "20000"
                                    })
                                ])
                            ]),

                            ctx.UI.Column({ spacing: 4 }, [
                                ctx.UI.Text({ text: text.fieldPasswordLabel, style: "labelSmall", color: "onSurfaceVariant" }),
                                ctx.UI.TextField({
                                    enabled: !busyState.value,
                                    value: passwordState.value,
                                    onValueChange: passwordState.set,
                                    singleLine: true,
                                    isPassword: true,
                                    placeholder: text.fieldPasswordDesc
                                })
                            ]),

                            ctx.UI.Column({ spacing: 4 }, [
                                ctx.UI.Text({ text: text.fieldPrivateKeyLabel, style: "labelSmall", color: "onSurfaceVariant" }),
                                ctx.UI.TextField({
                                    enabled: !busyState.value,
                                    value: privateKeyPathState.value,
                                    onValueChange: privateKeyPathState.set,
                                    singleLine: true,
                                    placeholder: "/path/to/id_rsa"
                                })
                            ]),

                            ctx.UI.Button({ text: text.advanced, onClick: () => advanced.set(!advanced.value) }),
                            advanced.value ? ctx.UI.Column({ spacing: 4 }, [
                                ctx.UI.Text({ text: text.tmuxPreviewLinesLabel, style: "labelMedium" }),
                                ctx.UI.TextField({ value: tmuxLinesState.value, onValueChange: tmuxLinesState.set,
                                    enabled: !busyState.value, singleLine: true, placeholder: "300" })
                            ]) : ctx.UI.Spacer({ height: 0 }),
                            ctx.UI.Row({ fillMaxWidth: true, spacing: 8 }, [
                                ctx.UI.Button({
                                    text: text.saveConfigButton,
                                    enabled: !busyState.value,
                                    onClick: saveConfigAction,
                                    weight: 1,
                                    shape: { cornerRadius: 8 }
                                }),
                                ctx.UI.Button({
                                    text: text.testConnection,
                                    enabled: !busyState.value,
                                    weight: 1,
                                    shape: { cornerRadius: 8 },
                                    onClick: async () => runAction(text.testConnection, async () => {
                                        requireSavedTarget();
                                        return await callLinuxTool("linux_ssh_test_connection", {});
                                    })
                                })
                            ]),
                            ctx.UI.Button({
                                text: text.installTmux,
                                enabled: !busyState.value,
                                fillMaxWidth: true,
                                shape: { cornerRadius: 8 },
                                onClick: async () => runAction(text.installTmux, async () => {
                                    requireSavedTarget();
                                    return await callLinuxTool("linux_ssh_ensure_tmux", {});
                                })
                            })
                        ]) : ctx.UI.Spacer({ height: 0 })
                    ])
                ]);

                const tmuxPreviewLinesRaw = (tmuxPreviewState.value || text.tmuxPreviewTapHint).replace(/\r/g, "").split("\n");
                const tmuxPreviewLines = tmuxPreviewLinesRaw.length > 0 ? tmuxPreviewLinesRaw : [text.tmuxPreviewTapHint];
                const tmuxPreviewHeight = selected ? Math.min(420, Math.max(240, tmuxPreviewLines.length * 18 + 16)) : 68;

                // 远程 tmux 终端卡片
                const tmuxCard = ctx.UI.Card({
                    fillMaxWidth: true,
                    shape: { cornerRadius: 12 },
                    containerColor: "surface",
                    border: { width: 0.7, color: "outlineVariant", alpha: 0.5 },
                    elevation: 0
                }, [
                    ctx.UI.Column({ padding: { horizontal: 14, vertical: 10 }, spacing: tmuxPanelExpandedState.value ? 10 : 0 }, [
                        ctx.UI.Row({
                            fillMaxWidth: true,
                            horizontalArrangement: "spaceBetween",
                            verticalAlignment: "center",
                            onClick: () => tmuxPanelExpandedState.set(!tmuxPanelExpandedState.value)
                        }, [
                            ctx.UI.Row({ verticalAlignment: "center", weight: 1, spacing: 8 }, [
                                ctx.UI.Icon({ name: "terminal", tint: "primary", size: 20 }),
                                ctx.UI.Text({
                                    text: text.tmuxConfigTitle,
                                    style: "titleSmall",
                                    fontWeight: "bold"
                                }),
                                ctx.UI.Text({
                                    text: tmuxTabsState.value.length > 0 ? `${text.tmuxSessionTabsTitle} · ${tmuxTabsState.value.length}` : "",
                                    style: "labelSmall",
                                    color: "onSurfaceVariant"
                                })
                            ]),
                            ctx.UI.Icon({
                                name: tmuxPanelExpandedState.value ? "expandLess" : "expandMore",
                                tint: "onSurfaceVariant"
                            })
                        ]),

                        tmuxPanelExpandedState.value ? ctx.UI.Column({ spacing: 8 }, [
                            ctx.UI.Row({ fillMaxWidth: true, spacing: 6 }, [
                                ctx.UI.Button({ text: text.syncWindows, weight: 1, enabled: !busyState.value, onClick: refreshTmuxTabsAction }),
                                ctx.UI.Button({ text: text.newWindow, weight: 1, enabled: !busyState.value, onClick: createTmuxTabAction })
                            ]),
                            ctx.UI.Row({ fillMaxWidth: true, verticalAlignment: "center" }, [
                                tmuxTabsState.value.length > 0
                                    ? ctx.UI.LazyRow(
                                        { spacing: 6, weight: 1 },
                                        tmuxTabsState.value.map((tab) =>
                                            ctx.UI.Surface({
                                                shape: { cornerRadius: 8 },
                                                containerColor: tab.windowName === selectedTmuxTabState.value ? "primary" : "surfaceVariant",
                                                alpha: tab.windowName === selectedTmuxTabState.value ? 1 : 0.75
                                            }, [
                                                ctx.UI.Row({
                                                    onClick: () => selectTmuxTabAction(tab.windowName),
                                                    padding: { horizontal: 10, vertical: 6 },
                                                    verticalAlignment: "center"
                                                }, [
                                                    ctx.UI.Text({
                                                        text: tab.label,
                                                        style: "labelMedium",
                                                        color: tab.windowName === selectedTmuxTabState.value ? "onPrimary" : "onSurface"
                                                    })
                                                ])
                                            ])
                                        )
                                    )
                                    : ctx.UI.Text({
                                        text: text.tmuxNoWindowsCreateCommand,
                                        style: "bodySmall",
                                        color: "onSurfaceVariant",
                                        weight: 1
                                    }),
                                selected ? ctx.UI.Button({ text: text.more, enabled: !busyState.value, onClick: () => {
                                    more.set(!more.value);
                                    deleteConfirmation.set("");
                                } }) : ctx.UI.Spacer({ width: 0 })
                            ]),
                            more.value && selected ? ctx.UI.Button({
                                text: deleteConfirmation.value === selected ? text.confirmDelete + " " + selected : text.actionDeleteCurrentTab,
                                enabled: canControl, onClick: deleteTmuxTabAction
                            }) : ctx.UI.Spacer({ height: 0 }),

                            ctx.UI.Surface({
                                fillMaxWidth: true,
                                shape: { cornerRadius: 10 },
                                containerColor: "#0B0F14"
                            }, [
                                ctx.UI.Column({ spacing: 0 }, [
                                    ctx.UI.Row({
                                        fillMaxWidth: true,
                                        horizontalArrangement: "spaceBetween",
                                        verticalAlignment: "center",
                                        padding: { horizontal: 10, vertical: 6 }
                                    }, [
                                        ctx.UI.Text({
                                            text: selectedTmuxTabState.value
                                                ? `${DEFAULT_TMUX_SESSION_NAME} / ${selectedTmuxTabState.value}`
                                                : text.noSelection,
                                            style: "labelSmall",
                                            color: "#9EE6FF",
                                            maxLines: 1,
                                            weight: 1
                                        }),
                                        canControl ? ctx.UI.Row({ spacing: 12, verticalAlignment: "center" }, [
                                            ctx.UI.Row({ padding: { horizontal: 6, vertical: 16 }, onClick: () => sendTmuxControlAction("ctrl_c") },
                                                [ctx.UI.Text({ text: "Ctrl+C", style: "labelMedium", color: "#FCA5A5" })]),
                                            ctx.UI.Row({ padding: { horizontal: 6, vertical: 16 }, onClick: refreshSelectedTmuxWindowAction },
                                                [ctx.UI.Text({ text: text.refreshOutput, style: "labelMedium", color: "#9EE6FF" })])
                                        ]) : ctx.UI.Spacer({ width: 0 })
                                    ]),
                                    ctx.UI.Surface({
                                        fillMaxWidth: true,
                                        containerColor: "#05070A"
                                    }, [
                                        ctx.UI.LazyColumn(
                                            {
                                                fillMaxWidth: true,
                                                height: tmuxPreviewHeight,
                                                autoScrollToEnd: true,
                                                spacing: 2,
                                                padding: { horizontal: 10, vertical: 8 }
                                            },
                                            tmuxPreviewLines.map((line, index) =>
                                                ctx.UI.Text({
                                                    key: `tmux-preview-line-${index}`,
                                                    text: line || " ",
                                                    style: "bodySmall",
                                                    color: "#C6F6D5"
                                                })
                                            )
                                        )
                                    ])
                                ])
                            ]),

                            ctx.UI.Row({ spacing: 8, verticalAlignment: "center" }, [
                                ctx.UI.Column({ weight: 1, spacing: 4 }, [
                                    ctx.UI.TextField({
                                        enabled: !busyState.value,
                                        value: tmuxCommandState.value,
                                        onValueChange: tmuxCommandState.set,
                                        placeholder: text.tmuxCommandPlaceholder,
                                        minLines: 1
                                    })
                                ]),
                            ]),

                            ctx.UI.Button({
                                text: text.tmuxSendCurrentTabButton,
                                enabled: canControl && !!tmuxCommandState.value.trim(),
                                onClick: runTmuxCommandAction,
                                fillMaxWidth: true,
                                shape: { cornerRadius: 8 }
                            })
                        ]) : ctx.UI.Spacer({ height: 0 })
                    ])
                ]);
                return configExpandedState.value ? [configCard,
                    dirty
                        ? ctx.UI.Button({ text: text.discardChanges, enabled: !busyState.value, onClick: discardChanges })
                        : ctx.UI.Button({ text: text.terminal, enabled: !busyState.value, onClick: () => configExpandedState.set(false) })
                ] : [configCard, tmuxCard];
            })(),

            // 紧凑状态卡片
            ctx.UI.Card({
                fillMaxWidth: true,
                shape: { cornerRadius: 12 },
                containerColor: failedState.value ? "errorContainer" : "surfaceVariant",
                elevation: 0
            }, [
                ctx.UI.Column(
                    {
                        padding: { horizontal: 12, vertical: 10 },
                        spacing: busyState.value || !!outputState.value ? 6 : 0
                    },
                    (() => {
                        const children: ComposeNode[] = [
                            ctx.UI.Row({ verticalAlignment: "center", spacing: 8 }, [
                                ctx.UI.Icon({
                                    name: busyState.value ? "sync" : failedState.value ? "error" : "info",
                                    tint: failedState.value ? "onErrorContainer" : "primary",
                                    size: 18
                                }),
                                ctx.UI.Text({
                                    text: statusState.value,
                                    style: "labelLarge",
                                    fontWeight: "semiBold",
                                    color: failedState.value ? "onErrorContainer" : "onSurface"
                                })
                            ])
                        ];

                        if (actionLock.current) {
                            children.push(ctx.UI.LinearProgressIndicator({ fillMaxWidth: true }));
                        }

                        if (outputState.value) {
                            children.push(
                                ctx.UI.Surface({
                                    fillMaxWidth: true,
                                    shape: { cornerRadius: 8 },
                                    containerColor: "surface",
                                    alpha: 1
                                }, [
                                    ctx.UI.Column({ padding: 10 }, [
                                        ctx.UI.Text({
                                            text: outputState.value,
                                            style: "bodySmall",
                                            color: failedState.value ? "error" : "onSurface"
                                        })
                                    ])
                                ])
                            );
                        }

                        return children;
                    })()
                )
            ])
        ]
    );
}
