package com.script.rhino

/**
 * 同 UID 内嵌不能把整个 APK classpath 当成书源 API。保留规则需要的字符串、
 * 集合、解析和加密类型，文件与网络通过阅读自己的 java/cookie/cache 桥访问。
 * 类名检查同时用于类解析和返回对象，避免先拿到对象再绕过 Packages 的检查。
 */
internal object ReaderScriptClassPolicy {
    private val classes = setOf(
        "java.lang.Object", "java.lang.String", "java.lang.StringBuilder", "java.lang.StringBuffer",
        "java.lang.CharSequence", "java.lang.Character", "java.lang.Boolean", "java.lang.Number",
        "java.lang.Byte", "java.lang.Short", "java.lang.Integer", "java.lang.Long", "java.lang.Float",
        "java.lang.Double", "java.lang.Math", "java.lang.StrictMath", "java.lang.System",
        "java.lang.Comparable", "java.lang.Iterable", "java.lang.Enum", "java.lang.Runnable",
        "java.lang.Throwable", "java.lang.Exception", "java.lang.RuntimeException",
        "java.lang.IllegalArgumentException", "java.lang.IllegalStateException", "java.lang.StackTraceElement",
        // Thread 与 Build/ZipUtil 由静态能力投影替换，不能获得原始 Java 类或实例。
        "java.lang.Thread", "android.os.Build", "android.os.Build\$VERSION", "cn.hutool.core.util.ZipUtil",
        "java.io.InputStream", "java.io.OutputStream", "java.io.Reader", "java.io.Writer",
        "java.io.ByteArrayInputStream", "java.io.ByteArrayOutputStream", "java.io.StringReader", "java.io.StringWriter",
        "java.io.DataInputStream", "java.io.DataOutputStream",
        "java.net.URI", "java.net.URLEncoder", "java.net.URLDecoder",
        "java.nio.ByteBuffer", "java.nio.HeapByteBuffer", "java.nio.Buffer", "java.nio.CharBuffer",
        "java.security.MessageDigest", "java.security.SecureRandom", "java.security.KeyFactory",
        "java.security.KeyPair", "java.security.KeyPairGenerator", "java.security.Signature", "java.security.Key",
        "android.util.Base64", "android.graphics.Color", "android.net.Uri",
        "cn.hutool.core.util.StrUtil", "cn.hutool.core.util.HexUtil", "cn.hutool.core.util.ReUtil",
        "cn.hutool.core.util.CharsetUtil", "cn.hutool.core.util.EscapeUtil",
        "cn.hutool.crypto.SecureUtil", "cn.hutool.crypto.CryptoException",
        "org.apache.commons.lang3.StringUtils", "org.apache.commons.lang3.ArrayUtils",
        "org.apache.commons.lang3.CharUtils", "org.apache.commons.lang3.BooleanUtils",
        "org.apache.commons.lang3.RegExUtils", "org.apache.commons.lang3.StringEscapeUtils",
        "org.apache.commons.text.StringEscapeUtils", "org.apache.commons.text.WordUtils",
        "io.legado.app.help.JsExtensions", "io.legado.app.help.JsEncodeUtils",
        "io.legado.app.ui.login.SourceLoginJsExtensions", "io.legado.app.ui.rss.read.RssJsExtensions",
        "io.legado.app.help.CacheManager", "io.legado.app.help.http.CookieStore",
        "io.legado.app.help.http.StrResponse", "io.legado.app.utils.JsURL",
    )
    private val packages = listOf(
        "java.math.", "java.text.", "java.time.", "java.nio.charset.",
        "java.security.spec.", "java.security.interfaces.", "javax.crypto.",
        "android.net.Uri$", "org.json.", "org.jsoup.", "io.legado.embedded.jsoup.",
        "io.legado.embedded.xpath.", "cn.wanghaomiao.xpath.",
        "cn.hutool.core.codec.", "cn.hutool.core.date.", "cn.hutool.crypto.digest.",
        "cn.hutool.crypto.symmetric.", "cn.hutool.crypto.asymmetric.",
        "com.google.gson.", "org.apache.commons.lang3.math.", "org.apache.commons.lang3.time.",
        "io.legado.app.data.entities.", "io.legado.app.model.analyzeRule.", "io.legado.app.help.rhino.",
        "okhttp3.", "okio.Buffer", "okio.ByteString", "okio.SegmentedByteString",
    )

    fun permits(name: String): Boolean {
        if (name.startsWith("[")) {
            val component = name.trimStart('[')
            return if (component.length == 1) component in setOf("B", "C", "D", "F", "I", "J", "S", "Z")
                else component.startsWith('L') && component.endsWith(';') &&
                    permits(component.substring(1, component.lastIndex))
        }
        if (name.startsWith("java.util.")) {
            // 这些 util 子包/类可以按字符串打开文件、创建类或读取进程外的偏好。
            return listOf("java.util.jar.", "java.util.logging.", "java.util.prefs.",
                "java.util.zip.ZipFile", "java.util.ServiceLoader", "java.util.ResourceBundle")
                .none(name::startsWith)
        }
        return name in classes || packages.any(name::startsWith)
    }
}
