package com.kiyori.runtime.extensions.plugins.anima

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import com.ai.assistance.operit.R
import com.kiyori.runtime.extensions.plugins.NativeCapabilityPlugin
import com.kiyori.runtime.extensions.plugins.NativeCapabilityToolboxEntry
import com.kiyori.runtime.tools.AIToolHandler
import kotlinx.coroutines.CoroutineScope

/** 目录声明不加载 native，不下载模型；仅由用户在工具页面显式启动生成。 */
object AnimaGenerationPlugin : NativeCapabilityPlugin {
    override val id = "builtin.anima.generation"
    override fun register() = Unit
    override fun toolboxEntries(context: Context): List<NativeCapabilityToolboxEntry> = listOf(
        NativeCapabilityToolboxEntry(
            entryId = "toolbox.anima_local_generation", routeId = "native.anima_local_generation",
            title = context.getString(R.string.anima_title), description = context.getString(R.string.anima_description),
            icon = Icons.Outlined.Image, category = "image", order = 30,
        ),
    )
    override fun registerTools(handler: AIToolHandler, context: Context) = Unit
    override fun onApplicationReady(context: Context, scope: CoroutineScope) = Unit
}
