import * as path from 'path';
import * as os from 'os';
import type { McpServiceInfo } from './index';
import { Client } from '@modelcontextprotocol/sdk/client/index.js';
import { SSEClientTransport } from '@modelcontextprotocol/sdk/client/sse.js';
import { StreamableHTTPClientTransport } from '@modelcontextprotocol/sdk/client/streamableHttp.js';
import { StdioClientTransport } from '@modelcontextprotocol/sdk/client/stdio.js';
import { CallToolResultSchema, type CallToolRequest, type Tool } from '@modelcontextprotocol/sdk/types.js';


// 直接持有官方 Client 与 transport，避免包装库的第二套 SDK 和私有字段接线。
let client: Client | null = null;
let serviceName: string;
let serviceInfo: McpServiceInfo;

/**
 * 展开路径中的 ~ 符号为用户主目录
 */
function expandPath(filePath: string): string {
    if (!filePath) return filePath;
    if (filePath.startsWith('$HOME/')) return path.join(os.homedir(), filePath.slice(6));
    if (filePath.startsWith('~/') || filePath === '~') {
        return path.join(os.homedir(), filePath.slice(1));
    }
    return filePath;
}

const handlers = {
    async init(params: { serviceName: string, serviceInfo: McpServiceInfo }) {
        serviceName = params.serviceName;
        serviceInfo = params.serviceInfo;

        client = new Client({
            name: `helper-for-${serviceName}`,
            version: '1.0.0',
        });

        try {
            if (serviceInfo.type === 'local') {
                let workingDir = serviceInfo.cwd || path.join(os.homedir(), 'mcp_plugins', serviceName);
                workingDir = expandPath(workingDir);

                let actualCommand = expandPath(serviceInfo.command!);
                let actualArgs = serviceInfo.args || [];
                if (actualCommand === 'npx') {
                    actualCommand = 'pnpm';
                    const filteredArgs = actualArgs.filter((arg: string) => arg !== '-y' && arg !== '--yes');
                    actualArgs = ['dlx', ...filteredArgs];
                }

                const inheritedEnv: Record<string, string> = {};
                for (const [key, value] of Object.entries(process.env)) {
                    if (value !== undefined) inheritedEnv[key] = value;
                }
                const mergedEnv = {
                    ...inheritedEnv,
                    ...serviceInfo.env,
                    ...(serviceInfo.env?.npm_config_cache ? {} : { npm_config_cache: path.join(os.homedir(), '.cache', 'kiyori-mcp', 'npm') }),
                    ...(serviceInfo.env?.npm_config_prefer_offline ? {} : { npm_config_prefer_offline: 'true' }),
                    ...(serviceInfo.env?.UV_LINK_MODE ? {} : { UV_LINK_MODE: 'copy' }),
                    ...(os.platform() === 'linux' ? { NODE_OPTIONS: '--openssl-legacy-provider' } : {}),
                };

                await client.connect(new StdioClientTransport({
                    command: actualCommand,
                    args: actualArgs,
                    cwd: workingDir,
                    env: mergedEnv,
                }));

            } else if (serviceInfo.type === 'remote') {
                // Build headers for authentication
                const headers: Record<string, string> = {};

                // Add bearer token if provided
                if (serviceInfo.bearerToken) {
                    headers['Authorization'] = `Bearer ${serviceInfo.bearerToken}`;
                }

                // Merge custom headers if provided
                if (serviceInfo.headers) {
                    Object.assign(headers, serviceInfo.headers);
                }

                const endpoint = new URL(serviceInfo.endpoint!);
                const requestInit = { headers };
                const transport = serviceInfo.connectionType === 'sse'
                    ? new SSEClientTransport(endpoint, { requestInit })
                    : new StreamableHTTPClientTransport(endpoint, { requestInit });
                await client.connect(transport);
            }

            console.log(`[${serviceName}] Helper connected successfully.`);

            // Fetch tools and notify parent
            const tools: Tool[] = [];
            const cursors = new Set<string>();
            let cursor: string | undefined;
            do {
                const page = await client.listTools(cursor === undefined ? undefined : { cursor });
                tools.push(...page.tools);
                cursor = page.nextCursor;
                // 错误服务端不能让重复游标永久占用 helper。
                if (cursor !== undefined && cursors.has(cursor)) throw new Error('Repeated tools pagination cursor');
                if (cursor !== undefined) cursors.add(cursor);
            } while (cursor !== undefined);
            process.send!({
                event: 'ready',
                params: { serviceName, tools }
            });

        } catch (error) {
            const errorMessage = error instanceof Error ? error.message : String(error);
            console.error(`[${serviceName}] Helper connection failed: ${errorMessage}`);
            process.send!({
                event: 'closed',
                params: { serviceName, error: errorMessage }
            });
            // Exit after sending error to allow parent to restart
            process.exit(1);
        }
    },

    async toolcall(params: { id: string, name: string, args: CallToolRequest['params']['arguments'] }) {
        if (!client) {
            process.send!({
                event: 'tool_result',
                id: params.id,
                result: { success: false, error: { message: 'Client not initialized' } }
            });
            return;
        }
        try {
            const result = await client.callTool({
                name: params.name,
                arguments: params.args || {},
            });

            const parsed = CallToolResultSchema.parse(result);
            const toolCallResult = { content: parsed.content };
            const firstContent = parsed.content[0];
            const toolCallError = parsed.isError ? {
                code: -32000,
                message: firstContent?.type === 'text' ? firstContent.text : "Remote tool error"
            } : undefined;

            process.send!({
                event: 'tool_result',
                id: params.id,
                result: {
                    success: !toolCallError,
                    result: toolCallResult,
                    error: toolCallError
                }
            });

        } catch (error) {
            const errorMessage = error instanceof Error ? error.message : String(error);
            process.send!({
                event: 'tool_result',
                id: params.id,
                result: {
                    success: false,
                    error: { message: `Tool call failed: ${errorMessage}` }
                }
            });
        }
    },

    async shutdown() {
        if (client) {
            await client.close();
        }
        process.exit(0);
    }
};

process.on('message', async (message: { command: string, id?: string, params: any }) => {
    const handler = handlers[message.command as keyof typeof handlers];
    if (handler) {
        if (message.command === 'toolcall') {
            await handler({ id: message.id!, ...message.params });
        } else {
            await (handler as (p: any) => Promise<void>)(message.params);
        }
    } else {
        console.error(`[${serviceName}] Helper received unknown command: ${message.command}`);
    }
});

// Handle process exit
process.on('disconnect', () => {
    console.log(`[${serviceName}] Parent process disconnected. Shutting down helper.`);
    handlers.shutdown();
});

// Prevent crashing the helper process on unhandled exceptions
process.on('uncaughtException', (err) => {
    console.error(`[${serviceName}] Uncaught exception in helper: ${err.stack}`);
    process.send!({
        event: 'closed',
        params: { serviceName, error: `Uncaught exception: ${err.message}` }
    });
    process.exit(1);
});

process.on('unhandledRejection', (reason, promise) => {
    console.error(`[${serviceName}] Unhandled rejection in helper:`, reason);
    process.send!({
        event: 'closed',
        params: { serviceName, error: `Unhandled rejection: ${reason}` }
    });
    process.exit(1);
});

console.log('Spawn helper process started.'); 
