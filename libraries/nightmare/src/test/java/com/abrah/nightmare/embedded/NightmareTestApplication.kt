package com.abrah.nightmare.embedded

/** JVM 测试也使用真实的隔离根，原版测试通过 ApplicationProvider 取得一致上下文。 */
class NightmareTestApplication : android.app.Application() {
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(NightmareContext.wrap(base))
    }
}
