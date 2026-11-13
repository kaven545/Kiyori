package io.legado.app

import android.app.Application
import com.script.rhino.RhinoScriptEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import io.legado.app.support.ReaderRobolectricTestRunner as RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class ReaderScriptBoundaryTest {
    @Test fun sharedSourceFlagsWorkAcrossHeaderAndLoginRules() {
        val source = io.legado.app.data.entities.BookSource(
            jsLib = """
                var System = Packages.java.lang.System;
                System.setProperty('reader-test.login', 'startup');
                function sourceHeader() { return JSON.stringify({'X-Test-State': String(System.getProperty('reader-test.login'))}); }
            """.trimIndent(),
            header = "@js:sourceHeader()",
            loginUrl = "@js:function login() { System.setProperty('reader-test.login', 'ready'); }",
        )
        assertEquals("startup", source.getHeaderMap("test-agent")["X-Test-State"])
        source.login()
        assertEquals("ready", source.getHeaderMap("test-agent")["X-Test-State"])
    }

    @Test fun loginBridgeCanUpdateTheFormButCannotExposeItsActivityReference() {
        var updated = false
        val callback = object : io.legado.app.ui.login.SourceLoginJsExtensions.Callback {
            override fun upUiData(data: Map<String, Any?>?) { updated = data?.get("setting") == "saved" }
            override fun reUiView(deltaUp: Boolean) = Unit
        }
        val source = io.legado.app.data.entities.BookSource(bookSourceName = "测试书源")
        val bridge = io.legado.app.ui.login.SourceLoginJsExtensions(null, source, callback = callback)
        assertEquals("测试书源", RhinoScriptEngine.eval("java.upLoginData({setting: 'saved'}); java.getTag()") {
            put("java", bridge)
        })
        org.junit.Assert.assertTrue(updated)
        assertThrows(Exception::class.java) {
            RhinoScriptEngine.eval("java.activityRef.get()") { put("java", bridge) }
        }
    }

    @Test fun sourceMemoryCodecsAndPlatformVersionDoNotExposeWholeUtilityClasses() {
        val bytes = java.io.ByteArrayOutputStream().also { output ->
            java.util.zip.GZIPOutputStream(output).use { it.write("正文".toByteArray()) }
        }.toByteArray()
        assertEquals("正文", RhinoScriptEngine.eval("""
            new java.lang.String(Packages.cn.hutool.core.util.ZipUtil.unGzip(compressed), 'UTF-8') + '';
        """.trimIndent()) { put("compressed", bytes) })
        assertEquals("35", RhinoScriptEngine.eval("Packages.android.os.Build.VERSION.SDK_INT + ''"))
        assertEquals("7", RhinoScriptEngine.eval("""
            var input = new java.io.DataInputStream(new java.io.ByteArrayInputStream([0, 0, 0, 7]));
            input.readInt() + '';
        """.trimIndent()))
        assertEquals("OK", RhinoScriptEngine.eval("java.lang.Thread.sleep(0); 'OK'"))
        assertEquals("caught", RhinoScriptEngine.eval("""
            try { Packages.cn.hutool.core.util.ZipUtil.unGzip([1, 2, 3]); 'unexpected'; }
            catch (e) { 'caught'; }
        """.trimIndent()))
        listOf(
            "Packages.cn.hutool.core.util.ZipUtil.unzip('/private.zip')",
            "Packages.android.os.Build.getSerial()",
            "java.lang.Thread.currentThread()",
            "new Packages.cn.hutool.core.util.ZipUtil()",
        ).forEach { script -> assertThrows(Exception::class.java) { RhinoScriptEngine.eval(script) } }
    }

    @Test fun sourceSystemPropertiesRemainSharedWithoutChangingHostProperties() {
        val key = "kiyori.reader.source-property-test"
        System.setProperty(key, "host")
        try {
            assertEquals("null", RhinoScriptEngine.eval("String(java.lang.System.setProperty('$key', 'source'))"))
            assertEquals("source", RhinoScriptEngine.eval("String(java.lang.System.getProperty('$key'))"))
            assertEquals("source", RhinoScriptEngine.eval("String(java.lang.System.setProperty('$key', 'changed'))"))
            assertEquals("changed", RhinoScriptEngine.eval("String(java.lang.System.clearProperty('$key'))"))
            assertEquals("default", RhinoScriptEngine.eval("String(java.lang.System.getProperty('$key', 'default'))"))
            assertEquals("host", System.getProperty(key))
            assertEquals("null", RhinoScriptEngine.eval("String(java.lang.System.getProperty('java.home'))"))
        } finally {
            System.clearProperty(key)
        }
    }

    @Test fun commonRuleLibrariesAndOriginalJsoupNameRemainUsable() {
        assertEquals("OK", RhinoScriptEngine.eval("new java.lang.String('ok').toUpperCase()"))
        assertEquals("正文", RhinoScriptEngine.eval(
            "Packages.org.jsoup.Jsoup.parse('<p>正文</p>').select('p').text()"))
        assertEquals("a+b", RhinoScriptEngine.eval("java.net.URLEncoder.encode('a b', 'UTF-8')"))
        assertEquals("1", RhinoScriptEngine.eval("new java.util.ArrayList().size() + 1 + ''"))
        assertEquals("32", RhinoScriptEngine.eval(
            "java.security.MessageDigest.getInstance('SHA-256').digest(new java.lang.String('abc').getBytes('UTF-8')).length + ''"))
    }

    @Test fun scriptsCannotOpenHostFilesOrResolveHostAndPlatformOwners() {
        listOf(
            "new java.net.URL('file:///data/data/com.kiyori/shared_prefs/private.xml').openStream()",
            "new java.util.zip.ZipFile('/data/data/com.kiyori/private.zip')",
            "Packages.io.legado.app.utils.FileUtils.readText('/data/data/com.kiyori/private')",
            "Packages.com.kiyori.app.KiyoriApplication.getInstance()",
            "Packages.org.koin.core.context.GlobalContext.get()",
            "java.lang.System.getenv('HOME')",
            "java.lang.Class.forName('com.kiyori.app.KiyoriApplication')",
            "Packages.android.app.ActivityThread.currentApplication()",
            "new Packages.sun.security.provider.SHA2.SHA256()",
            "java.security.MessageDigest.getInstance('SHA-256').getClass().forName('java.lang.Runtime')",
        ).forEach { script ->
            assertThrows("脚本不应获得宿主能力: $script", Exception::class.java) {
                RhinoScriptEngine.eval(script)
            }
        }
    }

    @Test fun cryptoProvidersExposeOnlyPublicCryptoApi() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            RhinoScriptEngine.eval("""
                var bytes = java.security.MessageDigest.getInstance('SHA-256')
                    .digest(new java.lang.String('abc').getBytes('UTF-8'));
                Array.prototype.map.call(bytes, function(b) {
                    return ('0' + (b & 255).toString(16)).slice(-2);
                }).join('');
            """.trimIndent()))
        assertEquals("16", RhinoScriptEngine.eval("""
            var generator = javax.crypto.KeyGenerator.getInstance('AES');
            generator.init(128);
            var secret = generator.generateKey();
            secret.getEncoded().length + '';
        """.trimIndent()))
    }
}
