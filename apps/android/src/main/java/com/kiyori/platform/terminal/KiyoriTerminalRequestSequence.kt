package com.kiyori.platform.terminal

import com.kiyori.platform.protocol.KiyoriRequestSequence

/** 一次绑定内请求身份单调前进，已完成请求也不能重放真实命令。不是终端业务修订。 */
class KiyoriTerminalRequestSequence {
    private val sequence = KiyoriRequestSequence()
    fun accept(requestId: String): Boolean = sequence.accept(requestId)
}
