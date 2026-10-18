package com.kiyori.feature.anime

import android.content.Context
import com.kiyori.platform.logging.KiyoriLogger
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import com.kiyori.runtime.player.PlayerSettingsStore
import java.util.concurrent.atomic.AtomicBoolean

/** 用户保存明确自动同步选项后生效；单飞且不自动重试，不监听自己的远端合并造成循环。 */
internal class AnimeAutomaticSync private constructor(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val pending = Channel<Unit>(Channel.CONFLATED)
    private val accountPending = AtomicBoolean(false)
    private val mutable = MutableStateFlow<String?>(null)
    val error = mutable.asStateFlow()
    init {
        val repo = AnimeRepository.getInstance(context)
        scope.launch { repo.collectionChanges.collect { accountPending.set(true); pending.send(Unit) } }
        scope.launch { repo.backupChanges.collect { pending.send(Unit) } }
        val player = PlayerSettingsStore.getInstance(context)
        scope.launch { player.state.map { it.danmaku.blockedWords }.distinctUntilChanged().collect { pending.send(Unit) } }
        scope.launch {
            var lastDav = 0L
            for(event in pending) {
                delay(1000)
                try {
                    val config = AnimeSyncCredentials(context).read()
                    val failures = mutableListOf<String>()
                    if(accountPending.getAndSet(false) && config.optBoolean("automaticBangumi")) try {
                        AnimeBangumiAccount.getInstance(context).withSession { session ->
                            val latest = AnimeSyncCredentials(context).read()
                            if(latest.optBoolean("automaticBangumi")) syncAnimeBangumi(repo,AnimeNetwork(),session,AnimeSyncPriority.valueOf(latest.optString("priority","TIME")))
                        }
                    } catch(e: CancellationException) { throw e } catch(e: Exception) { failures += "Bangumi：${e.message}" }
                    if(config.optBoolean("automaticDav")) try {
                        val remaining = 30_000-(android.os.SystemClock.elapsedRealtime()-lastDav)
                        if(remaining > 0) delay(remaining)
                        // 延迟期间用户可能关闭自动同步或更换凭据，必须重新读取后再执行。
                        val latest = AnimeSyncCredentials(context).read()
                        if(latest.optBoolean("automaticDav")) {
                            AnimeWebDav().sync(repo,latest.getString("url"),latest.optString("user"),latest.optString("password"),
                                latest.optJSONObject("selection")?.let(AnimeBackupSelection::parse) ?: AnimeBackupSelection(),player)
                            lastDav = android.os.SystemClock.elapsedRealtime()
                        }
                    } catch(e: CancellationException) { throw e } catch(e: Exception) { failures += "WebDAV：${e.message}"; lastDav = android.os.SystemClock.elapsedRealtime() }
                    check(failures.isEmpty()) { failures.joinToString("\n") }
                    mutable.value = null
                } catch(e: CancellationException) { throw e }
                catch(e: Exception) {
                    mutable.value = "自动同步失败：${e.message ?: "请检查账号和网络"}；可到追番同步或多设备同步手动重试"
                    KiyoriLogger.e("AnimeAutomaticSync","自动同步失败",e)
                }
            }
        }
    }
    fun trigger() { accountPending.set(true); pending.trySend(Unit) }
    companion object {
        @Volatile private var instance: AnimeAutomaticSync? = null
        fun getInstance(context: Context): AnimeAutomaticSync = instance ?: synchronized(this) { instance ?: AnimeAutomaticSync(context.applicationContext).also { instance = it } }
    }
}
