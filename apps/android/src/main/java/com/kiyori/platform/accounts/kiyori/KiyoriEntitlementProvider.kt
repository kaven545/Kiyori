package com.kiyori.platform.accounts.kiyori

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** The secondary image process receives a decision only. It never reads account storage or tokens. */
class KiyoriEntitlementProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        check(Binder.getCallingUid() == Process.myUid())
        val host = checkNotNull(context)
        val allowed = method == "require_entitlement" && arg == MODEL_TOOL_ENTITLEMENT && runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(1_500) {
                KiyoriAccountRepository.getInstance(host).requireEntitlement(MODEL_TOOL_ENTITLEMENT)
            } == true
        }
        return Bundle().apply { putBoolean("allowed", allowed) }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
}
