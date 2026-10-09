package com.kiyori.runtime.tools.system

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import com.ai.assistance.operit.R
import com.kiyori.data.repository.UIHierarchyManager
import com.kiyori.platform.util.AppLogger
import java.io.File

/**
 * 用于管理内置无障碍服务提供者应用的安装和更新
 */
class AccessibilityProviderInstaller {
    companion object {
        private const val TAG = "AccessibilityProviderInstaller"
        private const val ACCESSIBILITY_PACKAGE_NAME = "com.ai.assistance.operit.provider"

        // 缓存版本信息
        private var cachedInstalledVersion: String? = null
        private var cachedBundledVersion: String? = null
        private var cachedUpdateNeeded: Boolean? = null
        private var lastCheckTime: Long = 0
        private const val CACHE_EXPIRE_TIME = 60 * 1000 // 缓存有效期1分钟

        /**
         * 获取内置无障碍服务APK版本信息
         */
        fun getBundledVersion(context: Context): String {
            if (cachedBundledVersion != null && !isCacheExpired()) {
                return cachedBundledVersion!!
            }

            try {
                val versionInfo = context.assets.open("accessibility_version.txt").use {
                    it.bufferedReader().readText().trim()
                }
                cachedBundledVersion = versionInfo
                return versionInfo
            } catch (e: Exception) {
                AppLogger.e(TAG, "获取内置无障碍服务版本失败", e)
                val unknown = context.getString(R.string.accessibility_provider_unknown)
                cachedBundledVersion = unknown
                return unknown
            }
        }

        /**
         * 获取已安装的无障碍服务版本
         */
        fun getInstalledVersion(context: Context): String? {
            if (cachedInstalledVersion != null && !isCacheExpired()) {
                return cachedInstalledVersion
            }

            try {
                val packageManager = context.packageManager
                val packageInfo: PackageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    packageManager.getPackageInfo(ACCESSIBILITY_PACKAGE_NAME, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    packageManager.getPackageInfo(ACCESSIBILITY_PACKAGE_NAME, 0)
                }
                val versionName = packageInfo.versionName
                cachedInstalledVersion = versionName
                return versionName
            } catch (e: PackageManager.NameNotFoundException) {
                cachedInstalledVersion = null
                return null
            } catch (e: Exception) {
                AppLogger.e(TAG, "获取已安装无障碍服务版本出错", e)
                cachedInstalledVersion = null
                return null
            }
        }

        /**
         * 检查已安装 APK 是否与当前内置构建一致。
         */
        fun isUpdateNeeded(context: Context): Boolean {
            if (cachedUpdateNeeded != null && !isCacheExpired()) {
                return cachedUpdateNeeded!!
            }

            val installedVersion = getInstalledVersion(context)
            if (installedVersion == null) {
                cachedUpdateNeeded = false
                updateCacheTimestamp()
                return false // Not installed, no need to update
            }

            val bundledVersion = getBundledVersion(context)
            val unknown = context.getString(R.string.accessibility_provider_unknown)
            if (bundledVersion == unknown) {
                cachedUpdateNeeded = false
                updateCacheTimestamp()
                return false // Cannot determine bundled version, do not suggest update
            }

            try {
                // 开发版本固定为 0.1.0/1；版本大小无法识别同版本不同构建或旧 1.7。
                // 系统安装保留 base APK，比较实际内容，不把展示版本当作能力兼容证明。
                val installedApk = File(context.packageManager.getApplicationInfo(
                    ACCESSIBILITY_PACKAGE_NAME, 0
                ).sourceDir)
                val bundledDigest = context.assets.open("accessibility.apk").use(BundledApkIdentity::sha256)
                val installedDigest = installedApk.inputStream().use(BundledApkIdentity::sha256)
                cachedUpdateNeeded = !bundledDigest.contentEquals(installedDigest)
                updateCacheTimestamp()
                return cachedUpdateNeeded!!
            } catch (e: Exception) {
                AppLogger.e(TAG, "比较无障碍支持 APK 内容时出错", e)
                cachedUpdateNeeded = false
                updateCacheTimestamp()
                return false
            }
        }

        /**
         * 触发内置无障碍服务的安装流程
         */
        fun launchInstall(context: Context) {
            UIHierarchyManager.launchProviderInstall(context)
            clearCache() // 清除缓存以在安装后刷新状态
        }

        private fun updateCacheTimestamp() {
            lastCheckTime = System.currentTimeMillis()
        }

        private fun isCacheExpired(): Boolean {
            return System.currentTimeMillis() - lastCheckTime > CACHE_EXPIRE_TIME
        }

        fun clearCache() {
            cachedInstalledVersion = null
            cachedBundledVersion = null
            cachedUpdateNeeded = null
            lastCheckTime = 0
            AppLogger.d(TAG, "无障碍服务版本缓存已清除")
        }
    }
} 
