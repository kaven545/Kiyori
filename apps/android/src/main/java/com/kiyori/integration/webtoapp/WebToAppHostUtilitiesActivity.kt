package com.kiyori.integration.webtoapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.kiyori.app.theme.KiyoriTheme
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.feature.about.screens.KiyoriOpenSourceLicensesPage
import com.kiyori.integration.ai.onboarding.KiyoriPermissionsSettingsPage

/**
 * 供「网页打包」复用 Kiyori 集中式权限管理与开源协议页面的非导出主进程窗口。
 */
class WebToAppHostUtilitiesActivity : ComponentActivity() {
    companion object {
        const val EXTRA_PAGE = "kiyori.webtoapp.utility_page"
        const val PAGE_PERMISSIONS = "permissions"
        const val PAGE_LICENSES = "licenses"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val page = intent?.getStringExtra(EXTRA_PAGE) ?: PAGE_PERMISSIONS
        setContent {
            KiyoriTheme {
                KiyoriSettingsTheme {
                    when (page) {
                        PAGE_LICENSES -> KiyoriOpenSourceLicensesPage(onBack = ::finish)
                        else -> KiyoriPermissionsSettingsPage(onBack = ::finish)
                    }
                }
            }
        }
    }
}
