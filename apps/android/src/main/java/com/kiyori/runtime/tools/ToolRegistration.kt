package com.kiyori.runtime.tools

import android.content.Context

/** 保留统一注册入口；领域注册共享上下文，不复制工具执行或权限状态。 */
fun registerAllTools(handler: AIToolHandler, context: Context) {
    with(ToolRegistrationContext(handler, context)) {
        registerFileSystemTools()
        registerBrowserAndWebTools()
        registerMediaAndToolboxTools()
        registerSettingsAndAiTools()
        registerSystemAndUiTools()
        registerProxyTools()
    }
}
