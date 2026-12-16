package com.kiyori.runtime.extensions.plugins.subagent

import com.ai.assistance.operit.data.model.AITool

/**
 * 权限层与子智能体运行时之间的窄桥。
 *
 * 权限系统位于 feature 层，运行时插件不能反向导入它；由插件注册回调，权限系统只在
 * 工具需要 ASK 时查询。回调返回 null 表示继续使用原来的前台权限弹窗；返回决策则代表
 * 后台托管子智能体已经从谱系审批队列获得结果，不再占用前台 Overlay 互斥锁。
 */
object SubagentPermissionBridge {
    @Volatile
    var backgroundApprovalHandler:
        (suspend (tool: AITool, operationDescription: String) -> SubagentApprovalDecision?)? = null
}
