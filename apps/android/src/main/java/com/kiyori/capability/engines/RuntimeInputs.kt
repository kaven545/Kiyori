package com.kiyori.capability.engines

/** 由宿主持有。调用方可以装饰工具执行器，但必须把原运行的结算能力交给会话。 */
fun interface RunSettlement {
    suspend fun settleRun(runId: RunId)
}
