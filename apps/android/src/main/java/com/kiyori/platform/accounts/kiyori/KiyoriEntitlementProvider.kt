package com.kiyori.platform.accounts.kiyori

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import com.kiyori.capability.entitlement.KiyoriEntitlementCatalog
import com.kiyori.capability.entitlement.KiyoriModuleId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 跨进程模块准入仲裁（非导出、同 UID 校验）。
 *
 * 子进程（例如 `:nightmare` 及未来独立扩展进程）仅获取本次针对目标模块 ID 的准入结果与状态摘要，
 * 绝不读取底层账号存储、会话令牌或硬件私钥。
 */
class KiyoriEntitlementProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        check(Binder.getCallingUid() == Process.myUid())
        val host = checkNotNull(context)
        val moduleKey = arg?.trim().orEmpty()
        val repository = KiyoriAccountRepository.getInstance(host)
        val allowed =
            method == "require_entitlement" &&
                KiyoriModuleId.isValidKey(moduleKey) &&
                (!KiyoriEntitlementCatalog.isEnforcedLocally(moduleKey) ||
                    runBlocking(Dispatchers.IO) {
                        withTimeoutOrNull(1_500) {
                            repository.requireEntitlement(moduleKey)
                        } == true
                    })
        return Bundle().apply {
            putBoolean("allowed", allowed)
            putString("module", moduleKey)
            putString("state", repository.view.value.state)
        }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
}
