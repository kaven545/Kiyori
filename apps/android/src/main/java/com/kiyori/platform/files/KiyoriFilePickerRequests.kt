package com.kiyori.platform.files

import java.util.concurrent.atomic.AtomicInteger

/** Activity 保存/恢复的是回调身份计数，不是 URI 或授权；已发出的身份不复用。 */
class KiyoriFilePickerRequests {
    companion object {
        const val FIRST = 0x4B00
        const val LAST = 0x7FFF
    }
    private val next = AtomicInteger(FIRST)

    fun allocate(): Int {
        while (true) {
            val value = next.get()
            check(value <= LAST) { "File picker request identities exhausted" }
            if (next.compareAndSet(value, value + 1)) return value
        }
    }

    fun snapshot(): Int = next.get()

    fun restore(value: Int) {
        require(value in FIRST..LAST + 1) { "Invalid saved file picker identity" }
        next.getAndUpdate { current -> maxOf(current, value) }
    }
}
