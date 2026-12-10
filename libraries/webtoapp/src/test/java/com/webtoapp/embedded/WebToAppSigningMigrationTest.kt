package com.webtoapp.embedded

import com.webtoapp.core.apkbuilder.JarSigner
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class WebToAppSigningMigrationTest {
    @Test fun preservesTheExistingExportCertificate() {
        val host = RuntimeEnvironment.getApplication()
        val old = JarSigner(host)
        val legacy = File(host.applicationInfo.dataDir, "files/pkcs12.keystore")
        legacy.parentFile!!.mkdirs()
        assertTrue(old.exportPkcs12(legacy, "android"))
        val migrated = WebToAppRuntime.createSigner(WebToAppContext(host))
        assertArrayEquals(old.getCertificateSignatureHash(), migrated.getCertificateSignatureHash())
        assertTrue(legacy.isFile)
        assertArrayEquals(migrated.getCertificateSignatureHash(), WebToAppRuntime.createSigner(WebToAppContext(host)).getCertificateSignatureHash())
    }
    @Test(expected = IllegalStateException::class)
    fun invalidExistingKeyCannotSilentlyChangeTheSigningIdentity() {
        val host = RuntimeEnvironment.getApplication()
        val legacy = File(host.applicationInfo.dataDir, "files/pkcs12.keystore")
        legacy.parentFile!!.mkdirs()
        legacy.writeText("invalid existing key")
        WebToAppRuntime.createSigner(WebToAppContext(host))
    }
}
