package com.kiyori.feature.anime

import org.json.JSONObject
import com.kiyori.runtime.player.*

internal data class AnimeBackupSelection(val collections: Boolean = true,val history: Boolean = true,val rules: Boolean = true,val searches: Boolean = true,val shields: Boolean = false) {
    fun json() = JSONObject().put("collections",collections).put("history",history).put("rules",rules).put("searches",searches).put("shields",shields)
    companion object {
        fun parse(j: JSONObject) = AnimeBackupSelection(j.optBoolean("collections",true),j.optBoolean("history",true),j.optBoolean("rules",true),j.optBoolean("searches",true),j.optBoolean("shields"))
    }
}
internal fun selectAnimeBackup(state: AnimeLibraryState,selection: AnimeBackupSelection): AnimeLibraryState = state.copy(
    library = if(selection.collections) state.library else emptyList(),deletedCollections = if(selection.collections) state.deletedCollections else emptyMap(),
    history = if(selection.history) state.history else emptyList(),deletedHistory = if(selection.history) state.deletedHistory else emptyMap(),
    rules = if(selection.rules) state.rules else emptyList(),disabled = if(selection.rules) state.disabled else emptySet(),
    ruleUpdated = if(selection.rules) state.ruleUpdated else emptyMap(),deletedRules = if(selection.rules) state.deletedRules else emptyMap(),
    searches = if(selection.searches) state.searches else emptyMap(),deletedSearches = if(selection.searches) state.deletedSearches else emptyMap(),
    aliases = if(selection.collections || selection.history) state.aliases else emptyMap(),
)
internal suspend fun createAnimeBackup(repo: AnimeRepository,selection: AnimeBackupSelection,player: PlayerSettingsStore): String {
    val document = JSONObject(AnimeRepository.encode(selectAnimeBackup(AnimeRepository.decode(repo.backup()),selection)))
    if(selection.shields) document.put("danmakuShields",JSONObject(encodePlayerShieldEntries(player.danmakuShieldEntries())))
    return document.toString(2)
}
internal suspend fun restoreAnimeBackup(repo: AnimeRepository,raw: String,selection: AnimeBackupSelection,player: PlayerSettingsStore) {
    val state = AnimeRepository.decode(raw)
    val shields = if(selection.shields) JSONObject(raw).optJSONObject("danmakuShields")?.let { decodePlayerShieldEntries(it.toString()) } else null
    shields?.let { playerDanmakuShieldRules(projectPlayerShieldWords(mergePlayerShieldEntries(player.danmakuShieldEntries(),it))) }
    repo.restore(AnimeRepository.encode(selectAnimeBackup(state,selection)))
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) { shields?.let(player::mergeDanmakuShieldEntries) }
}
