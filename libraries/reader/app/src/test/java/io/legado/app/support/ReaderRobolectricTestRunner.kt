package io.legado.app.support

import io.legado.app.embedded.ReaderContext
import io.legado.app.embedded.ReaderContextOwner
import io.legado.app.embedded.appCtx
import java.lang.reflect.Method
import org.robolectric.DefaultTestLifecycle
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.TestLifecycle
import splitties.init.injectAsAppCtx

/**
 * 上游用普通 Application 避开真实网络/DI 初始化；内嵌后仍需先安装阅读 Context。
 * 只在测试沙箱替换缓存，不给生产 Context 增加回退，也不启动宿主或阅读后台任务。
 */
class ReaderRobolectricTestRunner(testClass: Class<*>) : RobolectricTestRunner(testClass) {
    override fun getTestLifecycleClass(): Class<out TestLifecycle> = ReaderTestLifecycle::class.java
}

class ReaderTestLifecycle : DefaultTestLifecycle() {
    override fun beforeTest(method: Method) {
        super.beforeTest(method)
        // Robolectric 可复用同一 SDK 沙箱；每个用例必须绑定本次的 Application，
        // 防止静态 Context 指向已经销毁的测试目录。与既有 Room fixture 相同，仅操作测试缓存。
        ReaderContextOwner::class.java.getDeclaredField("installed").apply {
            isAccessible = true
            set(null, ReaderContext(RuntimeEnvironment.getApplication()))
        }
        appCtx.injectAsAppCtx()
    }
}
