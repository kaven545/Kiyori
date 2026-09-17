package com.ai.assistance.operit.util

/** Compose key() 会计算 hashCode；大快照按身份标识，避免在组合阶段遍历整个集合。 */
internal class ReferentialKey(private val value: Any) {
    override fun equals(other: Any?): Boolean = other is ReferentialKey && value === other.value
    override fun hashCode(): Int = System.identityHashCode(value)
}
