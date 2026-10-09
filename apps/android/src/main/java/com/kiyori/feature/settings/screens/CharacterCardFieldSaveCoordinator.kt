package com.kiyori.feature.settings.screens

import com.ai.assistance.operit.data.model.CharacterCard
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 单页字段写入串行读取真实 owner；不能把首次加载的整张卡片反复覆盖回存储。 */
internal class CharacterCardFieldSaveCoordinator(
    private val load: suspend (String) -> CharacterCard,
    private val save: suspend (CharacterCard) -> Unit,
) {
    private val mutex = Mutex()

    suspend fun update(id: String, transform: (CharacterCard) -> CharacterCard): CharacterCard =
        mutex.withLock {
            val updated = transform(load(id))
            save(updated)
            updated
        }
}
