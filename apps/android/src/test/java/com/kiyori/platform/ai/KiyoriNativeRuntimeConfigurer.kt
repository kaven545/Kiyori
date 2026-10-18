package com.kiyori.platform.ai

import org.robolectric.config.AndroidConfigurer
import org.robolectric.internal.bytecode.InstrumentationConfiguration
import org.robolectric.internal.bytecode.Interceptors
import org.robolectric.internal.bytecode.ShadowProviders

/**
 * JNI 库在 JVM 中属于加载它的 classloader。Robolectric 的每个 sandbox 必须委派同一个
 * 无 Android 依赖的薄桥，避免重复加载同一库或把 native 方法改写成 shadow。这里不模拟 JNI。
 */
class KiyoriNativeRuntimeConfigurer(shadowProviders: ShadowProviders) : AndroidConfigurer(shadowProviders) {
    override fun configure(builder: InstrumentationConfiguration.Builder, interceptors: Interceptors) {
        super.configure(builder, interceptors)
        builder.doNotAcquireClass(KiyoriResponsesCore::class.java.name)
        // Native SQLite 初始化通过 JDK FileSystemProvider SPI 读取字体归档，SSHD 的 SFTP
        // provider 也会被发现。它与反射加载的安全 registrar 必须共享父加载器，避免跨 sandbox
        // 同名接口 ClassCastException 遮蔽 SQLite 首次加载；不禁用或替换数据库实现。
        builder.doNotAcquirePackage("org.apache.sshd.")
    }
}
