# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# 保留 Shizuku 相关类
-keep class rikka.shizuku.** { *; }

# 保留 Shower 相关 Binder IPC 类型，确保与 shower-server.jar 的类名保持一致
-keep class com.ai.assistance.shower.ShowerBinderContainer { *; }
-keep class com.ai.assistance.shower.IShowerService { *; }
-keep class com.ai.assistance.shower.IShowerVideoSink { *; }

# 保留自定义的 UserService 类及 AIDL 接口
-keep class com.ai.assistance.operit.core.tools.system.shizuku.OperitShizukuShellUserService { *; }
-keep class com.ai.assistance.operit.core.tools.system.shizuku.IOperitShizukuShellService { *; }
-keep interface com.ai.assistance.operit.core.tools.system.shizuku.IOperitShizukuShellService { *; }
-keep class com.ai.assistance.operit.core.tools.system.shizuku.IOperitShizukuShellCallback { *; }
-keep interface com.ai.assistance.operit.core.tools.system.shizuku.IOperitShizukuShellCallback { *; }
-keep class com.lyneon.cytoidinfoquerier.service.FileService { *; }
-keep class com.lyneon.cytoidinfoquerier.IFileService { *; }
-keep interface com.lyneon.cytoidinfoquerier.IFileService { *; }

# 保留 ServiceConnection 和 Binder 相关方法
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}

# KiyoriQuickJsEngine.resolveMethod 按公开方法名及参数个数查找宿主接口。
-keep class com.kiyori.runtime.tools.javascript.JsEngine$JsToolCallInterface { *; }

# Rules to suppress R8 warnings about missing classes
# SVG Support
-dontwarn com.caverock.androidsvg.SVG
-dontwarn com.caverock.androidsvg.SVGParseException

# Java AWT classes (not available on Android)
-dontwarn java.awt.**
-dontwarn java.awt.color.**
-dontwarn java.awt.geom.**
-dontwarn java.awt.image.**

# Image processing libraries
-dontwarn javax.imageio.**
-dontwarn javax.xml.stream.**

# Saxon XML
-dontwarn net.sf.saxon.**

# Apache Batik
-dontwarn org.apache.batik.**

# OSGi Framework
-dontwarn org.osgi.framework.**

# XZ compression
-dontwarn org.tukaani.xz.**

# POI dependencies
-dontwarn org.apache.poi.xslf.draw.**
-dontwarn org.apache.poi.xslf.usermodel.**
-dontwarn org.apache.poi.util.**

# PDF Box dependencies
-dontwarn org.apache.pdfbox.**
-dontwarn org.apache.fontbox.**

# Apache commons compress
-dontwarn org.apache.commons.compress.archivers.sevenz.**

# 仅对已核对字节码中有能力探测的可选分支放行。依赖变化时重新检查调用点。
# PDFBox JPXFilter 先 Class.forName，缺失时抛 MissingImageReaderException。
-dontwarn com.gemalto.jp2.JP2Decoder
# CompressorStreamFactory 构造输入流前检查 ZstdUtils.isZstdCompressionAvailable。
-dontwarn com.github.luben.zstd.ZstdInputStream
# 阅读模块只内嵌表格扩展。StrikeHandler 探测不到删除线扩展时使用 Android Span。
-dontwarn io.legado.embedded.commonmark.ext.gfm.strikethrough.Strikethrough
# SSHD ExceptionUtils.peelException 在 OsUtils.isAndroid 分支跳过 JMX。
-dontwarn javax.management.MBeanException
-dontwarn javax.management.ReflectionException

# xmlbeans
-dontwarn org.apache.xmlbeans.**

# GIF handling
-dontwarn pl.droidsonroids.gif.**

# Reactor BlockHound integration with Netty
-dontwarn reactor.blockhound.integration.BlockHoundIntegration
-dontwarn io.netty.util.internal.Hidden$NettyBlockHoundIntegration
# The mpv JNI bridge is referenced from native code and must keep its binary names if a future
# build enables shrinking. Debug builds do not shrink, but the rule keeps the runtime contract explicit.
-keep class is.xyz.mpv.MPVLib { *; }
-keep class is.xyz.mpv.MPVLib$** { *; }
-keep class is.xyz.mpv.MPVNode { *; }
-keep class is.xyz.mpv.MPVNode$** { *; }

# 文件原子不覆盖 JNI 名称属于固定调用边界。
-keep class com.ai.assistance.operit.core.tools.defaultTool.standard.NativeNoReplaceCommit { *; }

# MaterialIconNameResolver 通过 Class.forName 按名称动态解析 Filled/Outlined 图标（服务 ToolPkg/插件导航契约）。
-keep class androidx.compose.material.icons.filled.** { *; }
-keep class androidx.compose.material.icons.outlined.** { *; }

# Rust / Sherpa / MNN / Office 原生 JNI 桥接入口保留二进制名称与回调签名。
-keep class com.k2fsa.sherpa.ncnn.** { *; }
-keep class com.kiyori.runtime.api.chat.llmprovider.**Native* { *; }
-keep class com.kiyori.runtime.search.**Native* { *; }
-keepclasseswithmembers class * {
    native <methods>;
}
