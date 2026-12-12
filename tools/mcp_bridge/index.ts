console.log('Bridge process started. Loading modules...');

/**
 * MCP TCP Bridge
 * 
 * Creates a bridge that connects STDIO-based MCP servers to TCP clients
 */

import * as net from 'net';
import { fork, type ChildProcess } from 'child_process';
import { randomUUID } from 'node:crypto';
import { isDeepStrictEqual } from 'node:util';
import * as path from 'path';
import * as os from 'os';

// Configuration
interface BridgeConfig {
    port: number;
    host: string;
    mcpCommand: string;
    mcpArgs: string[];
    registryPath?: string;
    env?: Record<string, string>;
}

// MCP service registration info
export interface McpServiceInfo {
    name: string;
    description: string;
    type: 'local' | 'remote';

    // For local services
    command?: string;
    args?: string[];
    cwd?: string;
    env?: Record<string, string>;

    // For remote services
    endpoint?: string;
    connectionType?: 'httpStream' | 'sse';

    // Authentication for remote services
    bearerToken?: string;
    headers?: Record<string, string>;

    created: number;
    lastUsed?: number;
}

// Command types
type McpCommandType = 'spawn' | 'shutdown' | 'listtools' | 'toolcall' | 'list' | 'register' | 'unregister' | 'reset' | 'unspawn' | 'cachetools' | 'logs';

// Command interface
interface McpCommand {
    command: McpCommandType;
    id: string;
    params?: any;
}

// Response interface
interface McpResponse {
    id: string;
    success: boolean;
    result?: any;
    error?: {
        code: number;
        message: string;
        data?: any;
    };
}

// Tracking pending requests
interface PendingRequest {
    id: string;
    socket: net.Socket;

    timestamp: number;
    timeoutMs?: number;
}

interface PendingToolRequest extends PendingRequest {
    helper: ChildProcess;
}

/**
 * MCP Bridge class
 */
class McpBridge {
    private config: BridgeConfig;
    private server: net.Server | null = null;

    // 统一的服务客户端映射 (本地和远程都使用 MCPClient)
    private serviceHelpers: Map<string, ChildProcess> = new Map();
    private mcpToolsMap: Map<string, any[]> = new Map();
    private serviceReadyMap: Map<string, boolean> = new Map();

    // 服务注册表 (纯内存)
    private serviceRegistry: Map<string, McpServiceInfo> = new Map();

    // 活跃连接
    private activeConnections: Set<net.Socket> = new Set();

    // 请求跟踪
    private pendingRequests: Map<string, PendingToolRequest> = new Map();
    // 同一注册共享启动，但每个请求独立持有连接、回包 ID 和期限。
    private pendingSpawnRequests: Map<string, Set<PendingRequest>> = new Map();

    // 请求超时(毫秒)
    private readonly REQUEST_TIMEOUT = 180000; // 180秒超时 (3分钟)
    private readonly SPAWN_TIMEOUT = 180000; // spawn命令180秒超时
    // 每个等待者会持有 socket 并接收一次启动日志，限制单服务的回包放大。
    private readonly MAX_SPAWN_WAITERS = 32;

    // 服务错误记录
    private mcpErrors: Map<string, string> = new Map();
    private serviceExitSignals: Map<string, NodeJS.Signals | null> = new Map();
    private socketBuffers: Map<net.Socket, string> = new Map();

    private fatalServices: Set<string> = new Set();

    private serviceLogs: Map<string, string[]> = new Map();
    private readonly MAX_LOG_LINES = 400;
    private readonly MAX_LOG_LINE_LENGTH = 4000;

    private buildSpawnLogData(serviceName: string): any {
        return {
            name: serviceName,
            active: this.isServiceActive(serviceName),
            ready: this.serviceReadyMap.get(serviceName) || false,
            lastError: this.mcpErrors.get(serviceName) || "",
            logs: this.getServiceLogText(serviceName)
        };
    }

    private finishPendingSpawn(serviceName: string, response: Omit<McpResponse, 'id'>): void {
        const requests = this.pendingSpawnRequests.get(serviceName);
        if (!requests) return;
        this.pendingSpawnRequests.delete(serviceName);
        for (const { socket, id } of requests) {
            if (socket.writable) socket.write(JSON.stringify({ id, ...response }) + '\n');
        }
    }

    private rejectPendingSpawn(serviceName: string, message: string, code: number = -32603): void {
        if (!this.pendingSpawnRequests.has(serviceName)) return;
        this.finishPendingSpawn(serviceName, {
            success: false,
            error: { code, message, data: this.buildSpawnLogData(serviceName) }
        });
    }

    private resolvePendingSpawnSuccess(serviceName: string, toolCount: number): void {
        if (!this.pendingSpawnRequests.has(serviceName)) return;
        this.finishPendingSpawn(serviceName, {
            success: true,
            result: {
                status: "started",
                name: serviceName,
                toolCount,
                ready: true,
                ...this.buildSpawnLogData(serviceName)
            }
        });
        console.log(`[${serviceName}] Spawn request completed successfully`);
    }

    private isFatalErrorText(text: string): boolean {
        if (!text) return false;
        return /environment variable .* is required/i.test(text)
            || /api[_-]?key.*required/i.test(text)
            || /missing required.*(api[_-]?key|token)/i.test(text);
    }

    /**
     * 检查 spawn 请求超时
     */
    private checkSpawnTimeouts(): void {
        const now = Date.now();

        for (const [serviceName, requests] of this.pendingSpawnRequests) {
            for (const request of requests) {
                const timeoutMs = request.timeoutMs ?? this.SPAWN_TIMEOUT;
                if (now - request.timestamp <= timeoutMs) continue;
                requests.delete(request);
                if (!request.socket.writable) continue;
                console.log(`Spawn request timeout for service: ${serviceName}`);
                const response: McpResponse = {
                    id: request.id, success: false,
                    error: {
                        code: -32603,
                        message: `Service '${serviceName}' failed to start within ${timeoutMs / 1000}s`,
                        data: this.buildSpawnLogData(serviceName)
                    }
                };
                request.socket.write(JSON.stringify(response) + '\n');
            }
            if (requests.size === 0) this.pendingSpawnRequests.delete(serviceName);
        }
    }

    /**
     * 检查并关闭闲置的服务
     */
    private checkIdleServices(): void {
        const now = Date.now();
        const busy = new Set<ChildProcess>();
        for (const request of this.pendingRequests.values()) busy.add(request.helper);
        for (const [serviceName, helper] of this.serviceHelpers) {
            // 在途请求只服从自身 deadline。一次扫描按实际 helper 判断，不能借用旧进程的活动。
            if (busy.has(helper) || this.pendingSpawnRequests.has(serviceName)) continue;
            const lastUsed = this.serviceRegistry.get(serviceName)?.lastUsed;
            if (lastUsed !== undefined && now - lastUsed > this.IDLE_TIMEOUT_MS) {
                console.log(`[${serviceName}] Service has been idle for over ${this.IDLE_TIMEOUT_MS / 1000}s. Unspawning...`);
                this.stopHelper(serviceName);
            }
        }
    }

    private appendServiceLog(serviceName: string, line: string): void {
        if (!serviceName) return;
        if (!line) return;

        const normalized = line.length > this.MAX_LOG_LINE_LENGTH
            ? line.slice(0, this.MAX_LOG_LINE_LENGTH)
            : line;

        const list = this.serviceLogs.get(serviceName) || [];
        list.push(normalized);
        while (list.length > this.MAX_LOG_LINES) {
            list.shift();
        }
        this.serviceLogs.set(serviceName, list);
    }

    private getServiceLogText(serviceName: string): string {
        const list = this.serviceLogs.get(serviceName) || [];
        return list.join('');
    }

    // 重启跟踪
    private readonly restartTimers = new Map<string, NodeJS.Timeout>();
    private restartAttempts: Map<string, number> = new Map();
    private readonly MAX_RESTART_ATTEMPTS = 5; // 最多重启5次
    private readonly RESTART_DELAY_MS = 5000; // 基础重启延迟5秒
    private readonly IDLE_TIMEOUT_MS = 5 * 60 * 1000; // 默认5分钟闲置超时

    constructor(config: Partial<BridgeConfig> = {}) {
        // 默认配置
        this.config = {
            port: 18752,
            host: '127.0.0.1',
            mcpCommand: 'node',
            mcpArgs: ['../your-mcp-server.js'],
            ...config
        };

        // 设置超时检查
        setInterval(() => this.checkRequestTimeouts(), 5000);
        setInterval(() => this.checkSpawnTimeouts(), 5000); // 检查 spawn 请求超时
        setInterval(() => this.checkIdleServices(), 60 * 1000); // 每分钟检查一次
    }

    /**
     * 注册新的MCP服务
     */
    private registerService(name: string, info: Partial<McpServiceInfo>): boolean {
        if (!name || !info.type) {
            return false;
        }

        if (info.type === 'local' && !info.command) {
            return false;
        }

        if (info.type === 'remote') {
            if (!info.endpoint) {
                return false;
            }
        }

        const serviceInfo: McpServiceInfo = {
            name,
            type: info.type,
            command: info.command,
            args: info.args || [],
            cwd: info.cwd,
            endpoint: info.endpoint,
            connectionType: info.connectionType || 'httpStream', // Default to httpStream
            bearerToken: info.bearerToken,
            headers: info.headers,
            description: info.description || `MCP Service: ${name}`,
            env: info.env || {},
            created: Date.now(),
            lastUsed: undefined
        };

        const current = this.serviceRegistry.get(name);
        if (current) {
            // 相同配置重复注册不打断在途调用，配置变化则撤销旧 helper、重连和缓存。
            if (isDeepStrictEqual(current, { ...serviceInfo, created: current.created, lastUsed: current.lastUsed })) {
                return true;
            }
            this.unregisterService(name);
        }
        this.serviceRegistry.set(name, serviceInfo);
        return true;
    }

    /**
     * 注销MCP服务
     */
    private unregisterService(name: string): boolean {
        if (!this.serviceRegistry.has(name)) {
            return false;
        }

        this.stopHelper(name);
        this.serviceRegistry.delete(name);
        this.serviceReadyMap.delete(name);
        this.mcpToolsMap.delete(name);
        this.mcpErrors.delete(name);
        this.serviceLogs.delete(name);
        this.fatalServices.delete(name);
        this.restartAttempts.delete(name);
        return true;
    }

    /**
     * 获取已注册MCP服务列表
     */
    private getServiceList(): McpServiceInfo[] {
        return Array.from(this.serviceRegistry.values());
    }

    /**
     * 检查服务是否激活 (运行中或已连接)
     */
    private isServiceActive(serviceName: string): boolean {
        // 统一检查：客户端是否存在
        return this.serviceHelpers.has(serviceName);
    }

    /**
     * 连接到远程MCP服务 (HTTP/SSE)
     */
    private async connectToRemoteService(serviceName: string): Promise<void> {
        if (this.isServiceActive(serviceName)) {
            console.log(`Service ${serviceName} is already connected`);
            return;
        }

        console.log(`Connecting to remote MCP service ${serviceName}`);
        this.spawnServiceHelper(serviceName);
    }

    private cancelRestart(name: string): void {
        const timer = this.restartTimers.get(name);
        if (timer) clearTimeout(timer);
        this.restartTimers.delete(name);
    }

    // 先撤销 helper 身份，再通知等待者。旧进程的退出和迟到消息不能清空同名新服务。
    private detachHelper(name: string): ChildProcess | undefined {
        const helper = this.serviceHelpers.get(name);
        if (!helper) return;
        this.serviceHelpers.delete(name);
        this.serviceReadyMap.delete(name);
        this.serviceExitSignals.delete(name);
        for (const [key, request] of this.pendingRequests) {
            if (request.helper !== helper) continue;
            this.pendingRequests.delete(key);
            if (request.socket.writable) {
                const response: McpResponse = {
                    id: request.id, success: false,
                    error: {
                        code: -32603, message: 'MCP helper stopped; tool outcome unknown',
                        data: { bridgeState: 'HELPER_STOPPED' }
                    }
                };
                request.socket.write(JSON.stringify(response) + '\n');
            }
        }
        return helper;
    }

    private stopHelper(name: string): void {
        this.cancelRestart(name);
        const helper = this.detachHelper(name);
        this.rejectPendingSpawn(name, 'MCP service stopped during startup');
        helper?.kill();
    }

    private handleServiceClosure(serviceName: string, signal: NodeJS.Signals | null = null): void {
        console.log(`Service ${serviceName} connection closed or failed.`);
        this.detachHelper(serviceName);

        if (this.fatalServices.has(serviceName)) {
            console.error(`[${serviceName}] Fatal startup error detected. Will not attempt restart.`);
            return;
        }

        const serviceInfo = this.serviceRegistry.get(serviceName);
        if (!serviceInfo) {
            return; // Service unregistered, don't reconnect
        }

        const attempts = (this.restartAttempts.get(serviceName) || 0) + 1;
        this.restartAttempts.set(serviceName, attempts);

        if (attempts > this.MAX_RESTART_ATTEMPTS) {
            console.error(`Service ${serviceName} has failed too many times. Will not reconnect again.`);

            const errorMessage = this.mcpErrors.get(serviceName) || 'Service failed to start after multiple attempts';
            this.rejectPendingSpawn(serviceName, `Service '${serviceName}' failed to start: ${errorMessage}`);

            return;
        }

        let reconnectDelay: number;
        if (signal === 'SIGABRT') {
            reconnectDelay = 0; // 立刻重启
            console.log(`[${serviceName}] Abort (SIGABRT) detected. Restarting immediately (attempt ${attempts}/${this.MAX_RESTART_ATTEMPTS})...`);
        } else {
            reconnectDelay = this.RESTART_DELAY_MS * Math.pow(2, attempts - 1);
            console.log(`Attempting to reconnect to service ${serviceName} in ${reconnectDelay / 1000}s (attempt ${attempts})...`);
        }

        const timer = setTimeout(() => {
            if (this.restartTimers.get(serviceName) !== timer) return;
            this.restartTimers.delete(serviceName);
            if (this.serviceRegistry.get(serviceName) === serviceInfo && !this.isServiceActive(serviceName)) {
                this.spawnServiceHelper(serviceName);
            }
        }, reconnectDelay);
        this.restartTimers.set(serviceName, timer);
    }

    /**
     * 启动本地MCP服务 (使用官方 MCPClient 的 stdio 连接)
     */
    /**
     * 展开路径中的 ~ 符号为用户主目录
     */
    private expandPath(filePath: string): string {
        if (filePath.startsWith('~/') || filePath === '~') {
            return path.join(os.homedir(), filePath.slice(1));
        }
        return filePath;
    }

    private async startLocalService(
        serviceName: string,
        command: string,
        args: string[],
        env?: Record<string, string>,
        cwd?: string
    ): Promise<void> {
        if (!command) {
            console.log(`[${serviceName}] No command specified, skipping startup`);
            return;
        }

        if (this.isServiceActive(serviceName)) {
            console.log(`[${serviceName}] Service is already running`);
            return;
        }

        console.log(`[${serviceName}] Starting local service via helper...`);
        this.spawnServiceHelper(serviceName);
    }

    /**
     * Spawns a helper process for a service
     */
    private spawnServiceHelper(serviceName: string): void {
        const serviceInfo = this.serviceRegistry.get(serviceName);
        if (!serviceInfo) {
            console.error(`[${serviceName}] Cannot spawn helper: service not registered.`);
            return;
        }

        this.cancelRestart(serviceName);
        if (this.isServiceActive(serviceName)) return;

        const helperPath = path.join(__dirname, 'spawn-helper.js');
        console.log(`[${serviceName}] Forking helper process: ${helperPath}`);

        const helper = fork(helperPath, [], {
            stdio: ['pipe', 'pipe', 'pipe', 'ipc'] // Enable IPC
        });

        this.serviceHelpers.set(serviceName, helper);
        serviceInfo.lastUsed = Date.now();
        this.serviceReadyMap.set(serviceName, false);
        this.mcpToolsMap.delete(serviceName);
        this.mcpErrors.delete(serviceName);
        this.serviceExitSignals.delete(serviceName); // Initialize the new map

        const isCurrent = () => this.serviceHelpers.get(serviceName) === helper;
        helper.stdout?.on('data', (data) => {
            if (!isCurrent()) return;
            const text = data.toString();
            this.appendServiceLog(serviceName, text);
            console.log(`[${serviceName}-helper]: ${text.trim()}`);
        });
        helper.stderr?.on('data', (data) => {
            if (!isCurrent()) return;
            const stderrStr = data.toString();
            this.appendServiceLog(serviceName, stderrStr);
            console.error(`[${serviceName}-helper-stderr]: ${stderrStr.trim()}`);
            if (this.isFatalErrorText(stderrStr)) {
                this.fatalServices.add(serviceName);
                this.mcpErrors.set(serviceName, stderrStr.trim());
                const message = `Service '${serviceName}' failed to start: ${this.mcpErrors.get(serviceName) || "Fatal error"}`;
                this.rejectPendingSpawn(serviceName, message);
            }
            if (/SIGABRT/i.test(stderrStr)) {
                console.log(`[${serviceName}] SIGABRT detected in stderr stream. Flagging for immediate restart.`);
                this.serviceExitSignals.set(serviceName, 'SIGABRT');
            }
        });

        helper.on('message', (message: any) => {
            if (!isCurrent()) return;
            this.handleHelperMessage(helper, serviceInfo, message);
        });

        helper.on('exit', (code, signal) => {
            if (!isCurrent()) return;
            console.log(`[${serviceName}] Helper process exited with code ${code}, signal ${signal}`);

            // 检查是否有我们从'closed'事件中存储的合成信号
            const exitSignal = this.serviceExitSignals.get(serviceName) || signal;
            this.handleServiceClosure(serviceName, exitSignal);
        });

        helper.on('error', (err) => {
            if (!isCurrent()) return;
            console.error('MCP helper process error:', err.name);
            this.handleServiceClosure(serviceName);
            helper.kill();
        });

        // Send initialization info
        helper.send({
            command: 'init',
            params: {
                serviceName,
                serviceInfo
            }
        });
    }

    /**
     * Handles messages from helper processes
     */
    private handleHelperMessage(helper: ChildProcess, serviceInfo: McpServiceInfo, message: any): void {
        const { event, id, params, result } = message;
        const serviceName = serviceInfo.name;
        if (event !== 'tool_result' && params?.serviceName !== serviceName) {
            console.error('MCP helper returned a different service identity');
            return;
        }

        switch (event) {
            case 'ready':
                serviceInfo.lastUsed = Date.now();
                console.log(`MCP service ${serviceName} is ready with ${params.tools.length} tools`);
                this.mcpToolsMap.set(serviceName, params.tools);
                this.serviceReadyMap.set(serviceName, true);
                this.restartAttempts.set(serviceName, 0); // Reset restart attempts on successful connection
                this.fatalServices.delete(serviceName);

                this.resolvePendingSpawnSuccess(serviceName, params.tools.length);
                break;

            case 'tool_result':
                const pendingRequest = this.pendingRequests.get(id);
                if (pendingRequest?.helper === helper) {
                    serviceInfo.lastUsed = Date.now();
                    const response: McpResponse = {
                        id: pendingRequest.id,
                        success: result.success,
                        result: result.result,
                        error: result.error
                    };
                    pendingRequest.socket.write(JSON.stringify(response) + '\n');
                    this.pendingRequests.delete(id);
                } else {
                    console.warn(`Received tool result for unknown request ID: ${id}`);
                }
                break;

            case 'closed':
                this.serviceReadyMap.set(serviceName, false);
                console.log(`Service ${params.serviceName} connection closed by helper.`);
                if (params.error) {
                    this.mcpErrors.set(params.serviceName, params.error);
                }
                if (params.error && this.isFatalErrorText(params.error)) {
                    this.fatalServices.add(params.serviceName);
                }
                if (params.signal) { // The synthetic signal from the helper
                    this.serviceExitSignals.set(params.serviceName, params.signal);
                }
                if (this.fatalServices.has(params.serviceName)) {
                    const errorMessage = this.mcpErrors.get(params.serviceName) || params.error || 'Fatal startup error';
                    this.rejectPendingSpawn(params.serviceName, `Service '${params.serviceName}' failed to start: ${errorMessage}`);
                }
                // The 'exit' event on the helper process will trigger handleServiceClosure
                break;

            case 'error':
                console.error(`Received error from ${params.serviceName} helper: ${params.error}`);
                this.mcpErrors.set(params.serviceName, params.error);
                break;
        }
    }

    /**
     * 处理客户端MCP命令
     */
    private handleMcpCommand(command: McpCommand, socket: net.Socket): void {
        const { id, command: cmdType, params } = command;
        let response: McpResponse;

        try {
            switch (cmdType) {
                case 'logs':
                    const logsServiceName = params?.name;

                    if (!logsServiceName) {
                        response = {
                            id,
                            success: false,
                            error: {
                                code: -32602,
                                message: "Missing required parameter: name"
                            }
                        };
                        socket.write(JSON.stringify(response) + '\n');
                        break;
                    }

                    response = {
                        id,
                        success: true,
                        result: {
                            name: logsServiceName,
                            active: this.isServiceActive(logsServiceName),
                            ready: this.serviceReadyMap.get(logsServiceName) || false,
                            lastError: this.mcpErrors.get(logsServiceName) || "",
                            logs: this.getServiceLogText(logsServiceName)
                        }
                    };
                    socket.write(JSON.stringify(response) + '\n');
                    break;

                case 'listtools':
                    // 查询特定服务的可用工具列表
                    const serviceToList = params?.name;

                    if (serviceToList) {
                        const hasCachedTools = this.mcpToolsMap.has(serviceToList);
                        const cachedTools = this.mcpToolsMap.get(serviceToList) || [];
                        if (hasCachedTools) {
                            // If tools are in the cache, it means the service has been spawned at least once.
                            response = {
                                id,
                                success: true,
                                result: {
                                    active: this.isServiceActive(serviceToList),
                                    tools: cachedTools
                                }
                            };
                        } else {
                            // If not in the cache, it has never been successfully spawned.
                            response = {
                                id,
                                success: false,
                                error: {
                                    code: -32603,
                                    message: `Service '${serviceToList}' has not been activated, tool list is unavailable.`
                                }
                            };
                        }
                    } else {
                        // 未指定服务，列出所有曾经启动过的服务的工具
                        const allTools: Record<string, any> = {};

                        for (const [name, tools] of this.mcpToolsMap.entries()) {
                            allTools[name] = {
                                active: this.isServiceActive(name),
                                tools: tools
                            };
                        }

                        response = {
                            id,
                            success: true,
                            result: {
                                serviceTools: allTools
                            }
                        };
                    }
                    socket.write(JSON.stringify(response) + '\n');
                    break;

                case 'list':
                    // 列出已注册的MCP服务并附带运行状态，或查询单个服务
                    const queryServiceName = params?.name;

                    if (queryServiceName) {
                        // 查询单个服务
                        if (this.serviceRegistry.has(queryServiceName)) {
                            const serviceInfo = this.serviceRegistry.get(queryServiceName);
                            const isActive = this.isServiceActive(queryServiceName);
                            const isReady = this.serviceReadyMap.get(queryServiceName) || false;
                            const tools = this.mcpToolsMap.get(queryServiceName) || [];

                            response = {
                                id,
                                success: true,
                                result: {
                                    name: queryServiceName,
                                    type: serviceInfo?.type,
                                    description: serviceInfo?.description,
                                    active: isActive,
                                    ready: isReady,
                                    toolCount: tools.length,
                                    tools: tools,
                                    timestamp: Date.now()
                                }
                            };

                            // 更新最后使用时间
                            if (serviceInfo) {
                                serviceInfo.lastUsed = Date.now();
                            }
                        } else {
                            response = {
                                id,
                                success: false,
                                error: {
                                    code: -32601,
                                    message: `Service '${queryServiceName}' not registered`
                                }
                            };
                        }
                    } else {
                        // 列出所有服务
                        const services = this.getServiceList().map(service => {
                            const tools = this.mcpToolsMap.get(service.name) || [];
                            return {
                                // 只投影服务目录。原始注册还包含凭据、环境变量及可能带令牌的 URL/命令。
                                name: service.name,
                                type: service.type,
                                description: service.description,
                                created: service.created,
                                lastUsed: service.lastUsed,
                                connectionType: service.connectionType,
                                active: this.isServiceActive(service.name),
                                ready: this.serviceReadyMap.get(service.name) || false,
                                toolCount: tools.length,
                                tools: tools
                            };
                        });

                        response = {
                            id,
                            success: true,
                            result: {
                                services,
                                timestamp: Date.now()
                            }
                        };
                    }
                    socket.write(JSON.stringify(response) + '\n');
                    break;

                case 'spawn':
                    // 启动新的MCP服务，不关闭其他服务
                    if (!params) {
                        response = {
                            id,

                            success: false,
                            error: {
                                code: -32602,
                                message: "Missing parameters"
                            }
                        };
                        socket.write(JSON.stringify(response) + '\n');
                        break;
                    }

                    const spawnServiceName = params.name;
                    let serviceCommand = params.command;
                    let serviceArgs = params.args || [];
                    let serviceEnv = params.env;
                    let serviceCwd = params.cwd;
                    const timeoutMs = typeof params.timeoutMs === 'number' ? params.timeoutMs : undefined;

                    if (this.fatalServices.has(spawnServiceName)) {
                        response = {
                            id,
                            success: false,
                            error: {
                                code: -32603,
                                message: this.mcpErrors.get(spawnServiceName) || `Service '${spawnServiceName}' failed with fatal error`,
                                data: {
                                    name: spawnServiceName,
                                    active: this.isServiceActive(spawnServiceName),
                                    ready: this.serviceReadyMap.get(spawnServiceName) || false,
                                    lastError: this.mcpErrors.get(spawnServiceName) || "",
                                    logs: this.getServiceLogText(spawnServiceName)
                                }
                            }
                        };
                        socket.write(JSON.stringify(response) + '\n');
                        break;
                    }

                    if ((this.serviceReadyMap.get(spawnServiceName) || false) && this.isServiceActive(spawnServiceName)) {
                        const active = this.serviceRegistry.get(spawnServiceName);
                        if (active) active.lastUsed = Date.now();
                        response = {
                            id,
                            success: true,
                            result: {
                                status: "ready",
                                name: spawnServiceName,
                                active: true,
                                ready: true,
                                toolCount: (this.mcpToolsMap.get(spawnServiceName) || []).length,
                                lastError: this.mcpErrors.get(spawnServiceName) || "",
                                logs: this.getServiceLogText(spawnServiceName)
                            }
                        };
                        socket.write(JSON.stringify(response) + '\n');
                        break;
                    }

                    const waiter = { id, socket, timestamp: Date.now(), timeoutMs };
                    const starting = this.pendingSpawnRequests.get(spawnServiceName);
                    if (starting) {
                        if (starting.size >= this.MAX_SPAWN_WAITERS) {
                            response = {
                                id, success: false,
                                error: { code: -32603, message: 'Too many pending spawn requests for this service' }
                            };
                            socket.write(JSON.stringify(response) + '\n');
                        } else {
                            starting.add(waiter);
                        }
                        break;
                    }

                    // 优先从注册表查找服务信息
                    const serviceInfo = this.serviceRegistry.get(spawnServiceName);

                    // 如果未提供命令，但服务已注册，则使用注册表信息
                    if (serviceInfo) {
                        if (serviceInfo.type === 'local') {
                            this.startLocalService(
                                spawnServiceName,
                                serviceInfo.command!,
                                serviceInfo.args!,
                                serviceInfo.env,
                                serviceInfo.cwd
                            );
                        } else if (serviceInfo.type === 'remote') {
                            this.connectToRemoteService(spawnServiceName);
                        }
                    } else if (serviceCommand) {

                        // 如果服务未注册，但提供了command，则假定为本地服务并自动注册
                        this.registerService(spawnServiceName, {
                            type: 'local',
                            command: serviceCommand,
                            args: serviceArgs,
                            cwd: serviceCwd,
                            description: `Auto-registered service ${spawnServiceName}`,
                            env: serviceEnv,
                        });
                        console.log(`Auto-registered new service: ${spawnServiceName}`);
                        this.startLocalService(spawnServiceName, serviceCommand, serviceArgs, serviceEnv, serviceCwd);
                    } else {
                        // 如果服务未注册且没有提供command，则无法启动
                        response = {
                            id,
                            success: false,
                            error: {
                                code: -32602,
                                message: `Service '${spawnServiceName}' is not registered and no command provided.`
                            }
                        };
                        socket.write(JSON.stringify(response) + '\n');
                        break;
                    }

                    this.pendingSpawnRequests.set(spawnServiceName, new Set([waiter]));
                    break;

                case 'shutdown':
                    // 关闭特定的MCP服务
                    const serviceToShutdown = params?.name;

                    if (!serviceToShutdown) {
                        // 未指定服务，返回错误
                        response = {
                            id,
                            success: false,
                            error: {
                                code: -32602,
                                message: "Missing required parameter: name"
                            }
                        };
                    } else if (!this.serviceRegistry.has(serviceToShutdown)) {
                        response = {
                            id,
                            success: false,
                            error: {
                                code: -32602,
                                message: `Service '${serviceToShutdown}' not registered`
                            }
                        };
                    } else {
                        this.unregisterService(serviceToShutdown);
                        response = {
                            id,
                            success: true,
                            result: {
                                status: "shutdown",
                                name: serviceToShutdown
                            }
                        };
                    }
                    socket.write(JSON.stringify(response) + '\n');
                    break;

                case 'unspawn':
                    // 只关闭服务进程，但不从注册表注销
                    const serviceToUnspawn = params?.name;

                    if (!serviceToUnspawn) {
                        response = { id, success: false, error: { code: -32602, message: "Missing required parameter: name" } };
                    } else {
                        const active = this.isServiceActive(serviceToUnspawn);
                        this.stopHelper(serviceToUnspawn);
                        response = { id, success: true, result: { status: active ? "unspawned" : "already_unspawned", name: serviceToUnspawn } };
                    }
                    socket.write(JSON.stringify(response) + '\n');
                    break;

                case 'register':
                    // 注册新的MCP服务
                    if (!params || !params.name || !params.type) {
                        response = {
                            id,
                            success: false,
                            error: {
                                code: -32602,
                                message: "Missing required parameters: name, type"
                            }
                        };
                        socket.write(JSON.stringify(response) + '\n');
                        break;
                    }

                    if (params.type === 'local' && !params.command) {
                        response = {
                            id,
                            success: false,
                            error: { code: -32602, message: "Missing parameter 'command' for local service" }
                        };
                        socket.write(JSON.stringify(response) + '\n');
                        break;
                    }

                    if (params.type === 'remote' && !params.endpoint) {
                        response = {
                            id,
                            success: false,
                            error: { code: -32602, message: "Missing 'endpoint' for remote service" }
                        };
                        socket.write(JSON.stringify(response) + '\n');
                        break;
                    }

                    const registered = this.registerService(params.name, {
                        type: params.type,
                        command: params.command,
                        args: params.args || [],
                        cwd: params.cwd,
                        description: params.description,
                        env: params.env,
                        endpoint: params.endpoint,
                        connectionType: params.connectionType,
                        bearerToken: params.bearerToken,
                        headers: params.headers,
                    });

                    response = {
                        id,
                        success: registered,
                        result: registered ? {
                            status: 'registered',
                            name: params.name
                        } : undefined,
                        error: !registered ? {
                            code: -32602,
                            message: "Failed to register service"
                        } : undefined
                    };
                    socket.write(JSON.stringify(response) + '\n');
                    break;

                case 'unregister':
                    // 注销MCP服务
                    if (!params || !params.name) {
                        response = {
                            id,
                            success: false,
                            error: {
                                code: -32602,
                                message: "Missing required parameter: name"
                            }
                        };
                        socket.write(JSON.stringify(response) + '\n');
                        break;
                    }

                    const serviceNameToUnregister = params.name;

                    if (!this.serviceRegistry.has(serviceNameToUnregister)) {
                        response = { id, success: false, error: { code: -32602, message: `Service '${serviceNameToUnregister}' not registered` } };
                        socket.write(JSON.stringify(response) + '\n');
                        break;
                    }

                    const unregistered = this.unregisterService(serviceNameToUnregister);

                    response = {
                        id,
                        success: unregistered,
                        result: unregistered ? {
                            status: 'unregistered',
                            name: serviceNameToUnregister
                        } : undefined,
                        error: !unregistered ? {
                            code: -32602,
                            message: `Service '${serviceNameToUnregister}' does not exist`
                        } : undefined
                    };
                    socket.write(JSON.stringify(response) + '\n');
                    break;

                case 'toolcall':
                    // 调用工具
                    this.handleToolCall(command, socket);
                    break;

                case 'cachetools':
                    // 缓存工具列表到bridge，用于已有缓存的插件
                    if (!params || !params.name || !params.tools) {
                        response = {
                            id,
                            success: false,
                            error: {
                                code: -32602,
                                message: "Missing required parameters: name, tools"
                            }
                        };
                        socket.write(JSON.stringify(response) + '\n');
                        break;
                    }

                    const cacheServiceName = params.name;
                    const tools = params.tools;

                    // 验证服务是否已注册
                    if (!this.serviceRegistry.has(cacheServiceName)) {
                        response = {
                            id,
                            success: false,
                            error: {
                                code: -32602,
                                message: `Service '${cacheServiceName}' is not registered. Please register it first.`
                            }
                        };
                        socket.write(JSON.stringify(response) + '\n');
                        break;
                    }

                    // 缓存工具列表
                    this.mcpToolsMap.set(cacheServiceName, tools);
                    console.log(`[${cacheServiceName}] Cached ${tools.length} tools from client cache`);

                    response = {
                        id,
                        success: true,
                        result: {
                            status: 'cached',
                            name: cacheServiceName,
                            toolCount: tools.length
                        }
                    };
                    socket.write(JSON.stringify(response) + '\n');
                    break;

                case 'reset':
                    // 重置所有服务：关闭所有客户端，清空注册表
                    console.log('Resetting bridge: closing all services and clearing registry...');

                    // 每项注销同步撤销重启、回执和缓存，不能直接清空仍有等待者的 Map。
                    for (const name of this.serviceRegistry.keys()) {
                        this.unregisterService(name);
                    }

                    console.log('Bridge reset complete: all services closed, registry cleared');

                    response = {
                        id,
                        success: true,
                        result: {
                            status: 'reset',
                            message: 'All services closed and registry cleared'
                        }
                    };
                    socket.write(JSON.stringify(response) + '\n');
                    break;

                default:
                    // 未知命令
                    response = {
                        id,
                        success: false,
                        error: {
                            code: -32601,
                            message: `Unknown command: ${cmdType}`
                        }
                    };
                    socket.write(JSON.stringify(response) + '\n');
            }
        } catch (error) {
            // 通用错误处理
            const errorResponse: McpResponse = {
                id,
                success: false,
                error: {
                    code: -32603,
                    message: `Internal server error: ${error instanceof Error ? error.message : String(error)}`
                }
            };
            socket.write(JSON.stringify(errorResponse) + '\n');
        }
    }

    /**
     * 处理工具调用请求
     */
    private async handleToolCall(command: McpCommand, socket: net.Socket): Promise<void> {
        const { id, params } = command;
        const { method, params: methodParams, name: requestedServiceName } = params || {};

        // 旧客户端可省略唯一注册的服务名。闲置、重启或连接顺序不能替调用方选择服务。
        const serviceName = requestedServiceName === undefined && this.serviceRegistry.size === 1
            ? this.serviceRegistry.keys().next().value
            : requestedServiceName;
        if (typeof serviceName !== 'string' || serviceName.trim().length === 0) {
            const response: McpResponse = {
                id,
                success: false,
                error: {
                    code: -32602,
                    message: 'A non-blank service name is required unless exactly one service is registered'
                }
            };
            socket.write(JSON.stringify(response) + '\n');
            return;
        }

        // 连接建立与工具发现是不同阶段。禁止在当前 helper 确认 ready 之前派发或排队重试。
        const helper = this.serviceHelpers.get(serviceName);
        if (!helper || !helper.connected || !this.serviceReadyMap.get(serviceName)) {
            const response: McpResponse = {
                id,
                success: false,
                error: {
                    code: -32603, message: `Service '${serviceName}' is not ${helper ? 'ready' : 'active'}`,
                    data: { bridgeState: helper ? 'NOT_READY' : 'INACTIVE' }
                }
            };
            socket.write(JSON.stringify(response) + '\n');
            return;
        }

        const serviceInfo = this.serviceRegistry.get(serviceName);
        if (serviceInfo) serviceInfo.lastUsed = Date.now();

        // 客户端 id 仅在原连接中有意义。独立 IPC id 防止并发连接覆盖、超时后的迟到回执串线。
        const requestId = randomUUID();
        try {
            this.pendingRequests.set(requestId, { id, socket, helper, timestamp: Date.now() });
            helper.send({
                command: 'toolcall',
                id: requestId,
                params: {
                    name: method,
                    args: methodParams || {}
                }
            });

        } catch (error) {
            console.error(`Error handling tool call for ${serviceName}: ${error instanceof Error ? error.message : String(error)}`);

            // 发送错误响应
            const response: McpResponse = {
                id,
                success: false,
                error: {
                    code: -32603,
                    message: `Internal error: ${error instanceof Error ? error.message : String(error)}`
                }
            };
            socket.write(JSON.stringify(response) + '\n');

            // 清理
            this.pendingRequests.delete(requestId);
        }
    }

    /**
     * 检查请求超时
     */
    private checkRequestTimeouts(): void {
        const now = Date.now();

        for (const [requestId, request] of this.pendingRequests.entries()) {
            if (now - request.timestamp > this.REQUEST_TIMEOUT) {
                console.log(`Request timeout: ${requestId}`);

                // 发送超时响应
                const response: McpResponse = {
                    id: request.id,
                    success: false,
                    error: {
                        code: -32603,
                        message: "Request timeout"
                    }
                };

                request.socket.write(JSON.stringify(response) + '\n');

                // 清理
                this.pendingRequests.delete(requestId);
            }
        }
    }

    private hasPendingCommand(socket: net.Socket): boolean {
        for (const request of this.pendingRequests.values()) {
            if (request.socket === socket) return true;
        }
        for (const requests of this.pendingSpawnRequests.values()) {
            for (const request of requests) {
                if (request.socket === socket) return true;
            }
        }
        return false;
    }

    /**
     * 启动TCP服务器
     */
    public start(): void {
        try {
            console.log('Attempting to start TCP server...');
            // 创建TCP服务器 - 默认不启动任何MCP进程
            this.server = net.createServer((socket: net.Socket) => {
                console.log(`New client connection: ${socket.remoteAddress}:${socket.remotePort}`);
                this.activeConnections.add(socket);
                this.socketBuffers.set(socket, '');

                // 无收发不等于没有工作。请求由各自的 deadline 收口，回包写入后重新计时。
                socket.setTimeout(120000);
                socket.on('timeout', () => {
                    if (this.hasPendingCommand(socket)) return;
                    console.log(`Socket timeout: ${socket.remoteAddress}:${socket.remotePort}`);
                    socket.end();
                    this.activeConnections.delete(socket);
                });

                // 处理来自客户端的数据
                // TCP 分片可以落在 UTF-8 字符内部，交由每条连接的解码器保留未完成字节。
                socket.setEncoding('utf8');
                socket.on('data', data => {
                    let buffer = (this.socketBuffers.get(socket) || '') + data;
                    let newlineIndex;

                    while ((newlineIndex = buffer.indexOf('\n')) !== -1) {
                        const message = buffer.substring(0, newlineIndex).trim();
                        buffer = buffer.substring(newlineIndex + 1);

                        if (!message) {
                            continue;
                        }

                        try {
                            // 解析命令
                            const command = JSON.parse(message) as McpCommand;

                            // 确保命令有ID
                            if (!command.id) {
                                command.id = randomUUID();
                            }

                            // 处理命令
                            if (command.command) {
                                this.handleMcpCommand(command, socket);
                            } else {
                                // 非桥接命令，无默认服务转发
                                socket.write(JSON.stringify({
                                    jsonrpc: '2.0',
                                    id: this.extractId(message),
                                    error: {
                                        code: -32600,
                                        message: 'Invalid request: no service specified'
                                    }
                                }) + '\n');
                            }
                        } catch (e) {
                            // JSON.parse 的错误消息可能回显输入片段。
                            console.error('Invalid MCP client frame', e instanceof Error ? e.name : 'InvalidFrame');

                            // 发送错误响应
                            socket.write(JSON.stringify({
                                jsonrpc: '2.0',
                                id: null,
                                error: {
                                    code: -32700,
                                    message: 'Invalid JSON'
                                }
                            }) + '\n');
                        }
                    }
                    this.socketBuffers.set(socket, buffer);
                });

                // 处理客户端断开连接
                socket.on('close', () => {
                    console.log(`Client disconnected: ${socket.remoteAddress}:${socket.remotePort}`);
                    this.activeConnections.delete(socket);
                    this.socketBuffers.delete(socket);

                    // 清理此连接的待处理请求
                    for (const [requestId, request] of this.pendingRequests.entries()) {
                        if (request.socket === socket) {
                            this.pendingRequests.delete(requestId);
                        }
                    }

                    // 清理此连接的待处理 spawn 请求
                    for (const [serviceName, requests] of this.pendingSpawnRequests) {
                        for (const request of requests) {
                            if (request.socket === socket) requests.delete(request);
                        }
                        if (requests.size === 0) this.pendingSpawnRequests.delete(serviceName);
                    }
                });

                // 处理客户端错误
                socket.on('error', (err: Error) => {
                    console.error(`Client error: ${err.message}`);
                    this.activeConnections.delete(socket);
                    this.socketBuffers.delete(socket);
                });
            });

            // 启动TCP服务器
            this.server.listen(this.config.port, this.config.host, () => {
                console.log(`TCP bridge server running on ${this.config.host}:${this.config.port}`);
            });

            // 处理服务器错误
            this.server.on('error', (err: Error) => {
                console.error(`Server error: ${err.message}`);
            });

            // 处理进程信号
            process.on('SIGINT', () => this.shutdown());
            process.on('SIGTERM', () => this.shutdown());
        } catch (error) {
            console.error('FATAL ERROR during server startup:', error);
            process.exit(1);
        }
    }

    /**
     * 关闭桥接器
     */
    public shutdown(): void {
        console.log('Shutting down bridge...');

        // 关闭所有客户端连接
        for (const socket of this.activeConnections) {
            socket.end();
        }

        // 关闭服务器
        if (this.server) {
            this.server.close();
        }

        // 终止所有MCP进程
        for (const [name, helper] of this.serviceHelpers.entries()) {
            console.log(`Closing MCP helper: ${name}`);
            helper.kill();
        }
        this.serviceHelpers.clear();

        console.log('Bridge shut down');
        process.exit(0);
    }

    /**
     * 从JSON-RPC请求中提取ID
     */
    private extractId(request: string): string | null {
        try {
            const json = JSON.parse(request);
            return json.id || null;
        } catch (e) {
            return null;
        }
    }
}

// If running this script directly, create and start bridge
if (require.main === module) {
    try {
        console.log('Bridge script is main module. Initializing...');
        // Parse config from command line args
        const args = process.argv.slice(2);
        const port = parseInt(args[0]) || 18752;
        const mcpCommand = args[1] || 'node';
        const mcpArgs = args.slice(2);

        const bridge = new McpBridge({
            port,
            mcpCommand,
            mcpArgs: mcpArgs.length > 0 ? mcpArgs : undefined
        });

        bridge.start();
        console.log('Bridge initialization complete.');
    } catch (e) {
        console.error("FATAL ERROR in main execution block:", e);
        process.exit(1);
    }
}

// Export bridge class for use by other modules
export default McpBridge;
