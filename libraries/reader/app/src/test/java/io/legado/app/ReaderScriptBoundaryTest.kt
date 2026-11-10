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
