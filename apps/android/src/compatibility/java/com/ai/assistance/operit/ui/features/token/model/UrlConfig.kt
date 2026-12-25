package com.ai.assistance.operit.ui.features.token.model

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Key
import androidx.compose.ui.graphics.vector.ImageVector
import com.ai.assistance.operit.R
import com.kiyori.platform.android.ApplicationContextAccess
import kotlinx.serialization.Serializable

@Serializable
data class TabConfig(
    val title: String,
    val url: String
)

@Serializable
data class UrlConfig(
    val name: String = "DeepSeek",
    val signInUrl: String = "https://platform.deepseek.com/sign_in",
    val tabs: List<TabConfig> = listOf(
        TabConfig(ApplicationContextAccess.current.getString(R.string.url_config_api_key), "https://platform.deepseek.com/api_keys"),
        TabConfig(ApplicationContextAccess.current.getString(R.string.url_config_usage), "https://platform.deepseek.com/usage"),
        TabConfig(ApplicationContextAccess.current.getString(R.string.url_config_top_up), "https://platform.deepseek.com/top_up"),
        TabConfig(ApplicationContextAccess.current.getString(R.string.url_config_profile), "https://platform.deepseek.com/profile")
    )
)

// 导航目标数据类
data class NavDestination(
    val title: String, 
    val url: String, 
    val icon: ImageVector
)

// 获取导航目标的图标（支持空心↔实心主题色切换）
fun getIconForIndex(index: Int, selected: Boolean = false): ImageVector = when (index) {
    0 -> if (selected) Icons.Rounded.Key else Icons.Outlined.Key
    1 -> if (selected) Icons.Rounded.Dashboard else Icons.Outlined.Dashboard
    2 -> if (selected) Icons.Rounded.CreditCard else Icons.Outlined.CreditCard
    3 -> if (selected) Icons.Rounded.AccountCircle else Icons.Outlined.AccountCircle
    else -> if (selected) Icons.Rounded.Key else Icons.Outlined.Key
}
