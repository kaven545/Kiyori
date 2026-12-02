package com.kiyori.runtime.tools

import android.content.Context
import com.kiyori.data.preferences.CharacterCardToolAccessResolver
import com.kiyori.data.preferences.ResolvedCharacterCardToolAccess
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.feature.permissions.ToolPermissionSystem
import com.kiyori.runtime.extensions.toolpkg.PackageManager
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/** 使用真实 registry/handler，仅隔离 Android 权限存储和扩展注册表；结束后恢复 singleton。 */
internal class ToolRegistrationTestFixture : AutoCloseable {
    val context: Context = mock()
    val permissions: ToolPermissionSystem = mock()
    val resolver: CharacterCardToolAccessResolver = mock()
    val packageManager: PackageManager = mock()
    private val permissionInstance = ToolPermissionSystem::class.java.getDeclaredField("INSTANCE").apply { isAccessible = true }
    private val resolverInstance = CharacterCardToolAccessResolver::class.java.getDeclaredField("INSTANCE").apply { isAccessible = true }
    private val oldPermissionInstance = permissionInstance.get(null)
    private val oldResolverInstance = resolverInstance.get(null)
    private val userPreferencesInstance = UserPreferencesManager::class.java.getDeclaredField("INSTANCE").apply { isAccessible = true }
    private val oldUserPreferencesInstance = userPreferencesInstance.get(null)
    val handler: AIToolHandler

    init {
        whenever(context.applicationContext).thenReturn(context)
        permissionInstance.set(null, permissions)
        resolverInstance.set(null, resolver)
        val userPreferences: UserPreferencesManager = mock()
        whenever(userPreferences.getCurrentLanguage()).thenReturn("en")
        userPreferencesInstance.set(null, userPreferences)
        handler = AIToolHandler::class.java.getDeclaredConstructor(Context::class.java)
            .apply { isAccessible = true }.newInstance(context)
        AIToolHandler::class.java.getDeclaredField("packageManagerInstance").apply { isAccessible = true }
            .set(handler, packageManager)
    }

    suspend fun allowAccess() {
        whenever(permissions.checkToolPermission(any())).thenReturn(true)
        whenever(resolver.resolve(anyOrNullCard(), any(), anyOrNullVisibility())).thenReturn(
            ResolvedCharacterCardToolAccess(false, emptyMap(), emptySet(), emptySet(), emptySet(), true, true)
        )
    }

    // Nullable default arguments must also be matched when Mockito intercepts a suspend method.
    private fun anyOrNullCard(): String? = org.mockito.kotlin.anyOrNull()
    private fun anyOrNullVisibility(): Map<String, Boolean>? = org.mockito.kotlin.anyOrNull()

    override fun close() {
        handler.clearToolHooks()
        permissionInstance.set(null, oldPermissionInstance)
        resolverInstance.set(null, oldResolverInstance)
        userPreferencesInstance.set(null, oldUserPreferencesInstance)
    }
}
