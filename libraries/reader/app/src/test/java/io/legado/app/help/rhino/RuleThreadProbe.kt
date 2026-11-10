package io.legado.app.help.rhino

import android.os.Looper

/**
 * 只向规则返回线程编号的测试探针。生产规则不开放 Thread/反射能力；
 * 仍由真实规则执行过程调用此方法，不能用预先算好的布尔值代替工作线程断言。
 */
object RuleThreadProbe {
    @JvmStatic fun isMainThread(): Boolean = Thread.currentThread() === Looper.getMainLooper().thread
}
