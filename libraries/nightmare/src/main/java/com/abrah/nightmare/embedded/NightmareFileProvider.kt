package com.abrah.nightmare.embedded

/** 使用独立组件名，避免清单合并按类名覆盖宿主的 FileProvider。 */
class NightmareFileProvider : androidx.core.content.FileProvider() {
    override fun attachInfo(context: android.content.Context, info: android.content.pm.ProviderInfo) {
        // Provider 和 getUriForFile 的调用方必须看到同一 cacheDir，避免双重 nightmare/。
        super.attachInfo(NightmareContext.wrap(context), info)
    }
}
