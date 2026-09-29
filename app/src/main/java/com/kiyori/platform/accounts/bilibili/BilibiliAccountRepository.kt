package com.kiyori.platform.accounts.bilibili

import android.content.Context
import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 产品账号唯一所有者；UI 只订阅不含凭据的投影，未来原生工具复用此 owner。 */
class BilibiliAccountRepository internal constructor(
    private val storage: BilibiliAccountStorage,
    private val api: BilibiliLoginApi,
) {
    private val mutex = Mutex()
    private var loaded = false
    private var record: BilibiliAccountRecord? = null
    private val mutableAccount = MutableStateFlow<BilibiliAccount?>(null)
    val account = mutableAccount.asStateFlow()

    suspend fun load() = withContext(Dispatchers.IO) { mutex.withLock { loadLocked() } }

    internal suspend fun login(raw: String) = login(BilibiliCookiePolicy.parse(raw))

    internal suspend fun login(credential: BilibiliCredential) = withContext(Dispatchers.IO) {
        mutex.withLock {
            loadLocked()
            val verified = api.verify(credential)
            currentCoroutineContext().ensureActive()
            saveLocked(BilibiliAccountRecord(verified, credential))
        }
    }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        mutex.withLock {
            loadLocked()
            val current = record ?: throw BilibiliAccountException("请先登录哔哩哔哩")
            try {
                val verified = api.verify(current.credential)
                if (verified.uid != current.account.uid) throw BilibiliAccountException("账号身份发生变化，请重新登录")
                currentCoroutineContext().ensureActive()
                saveLocked(BilibiliAccountRecord(verified, current.credential))
            } catch (error: BilibiliLoggedOutException) {
                currentCoroutineContext().ensureActive()
                saveLocked(BilibiliAccountRecord(current.account.copy(valid = false), current.credential))
                throw error
            }
        }
    }

    suspend fun logout() = withContext(Dispatchers.IO) {
        mutex.withLock {
            currentCoroutineContext().ensureActive()
            withContext(NonCancellable) {
                try { storage.clear() } catch (_: Exception) { throw BilibiliAccountException("移除账号失败，请重试") }
                record = null
                loaded = true
                mutableAccount.value = null
            }
        }
    }

    internal suspend fun importBrowser() {
        // 普通模式使用默认 CookieManager；不创建 WebView，不访问无痕 Profile 或外部浏览器。
        val raw = withContext(Dispatchers.Main.immediate) {
            CookieManager.getInstance().getCookie("https://www.bilibili.com/").orEmpty()
        }
        if (raw.isBlank()) throw BilibiliAccountException("未找到浏览器登录信息，请先在 Kiyori 普通浏览模式登录哔哩哔哩")
        login(raw)
    }

    internal suspend fun generateQr() = api.generateQr()
    internal suspend fun pollQr(key: String) = api.pollQr(key)

    /** 仅宿主内部消费；不写入脚本环境变量、日志、工具返回或公共下载参数。 */
    internal suspend fun requireCredential(): BilibiliCredential = withContext(Dispatchers.IO) {
        mutex.withLock {
            loadLocked()
            val current = record ?: throw BilibiliLoggedOutException()
            if (!current.account.valid) throw BilibiliLoggedOutException()
            current.credential
        }
    }

    /** 未登录时允许公开浏览；已有失效账号不能静默降为游客权限。 */
    internal suspend fun credentialForNativeRequest(): BilibiliCredential? = withContext(Dispatchers.IO) {
        mutex.withLock {
            loadLocked()
            val current = record ?: return@withLock null
            if (!current.account.valid) throw BilibiliLoggedOutException()
            current.credential
        }
    }

    private fun loadLocked() {
        if (loaded) return
        try { record = storage.read() } catch (_: Exception) {
            throw BilibiliAccountException("无法读取本机加密账号，请移除本地账号后重新登录")
        }
        loaded = true
        mutableAccount.value = record?.account
    }

    private suspend fun saveLocked(updated: BilibiliAccountRecord) = withContext(NonCancellable) {
        // 文件提交与状态发布构成同一次操作；取消不能留下“磁盘已更新、UI 仍旧”的分叉。
        try { storage.write(updated) } catch (_: Exception) { throw BilibiliAccountException("账号保存失败，原有账号保持不变") }
        record = updated
        mutableAccount.value = updated.account
    }

    companion object {
        @Volatile private var instance: BilibiliAccountRepository? = null
        fun getInstance(context: Context): BilibiliAccountRepository = instance ?: synchronized(this) {
            instance ?: BilibiliAccountRepository(BilibiliAccountStore(context.applicationContext), BilibiliAccountApi())
                .also { instance = it }
        }
    }
}
