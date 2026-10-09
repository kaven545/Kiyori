package com.kiyori.platform.browser

import org.junit.Assert.*
import org.junit.Test

class KiyoriBrowserNavigationPolicyTest {
    @Test fun networkAndExactBlankOnly() {
        listOf("https://example.org/中文?q=a%20b#x", "HTTP://localhost:8080/", "https://[::1]/", "about:blank")
            .forEach { assertTrue(it, KiyoriBrowserNavigationPolicy.accepts(it)) }
        listOf("", " https://example.org", "https://example.org/a b", "https://example.org/\n", "https://example.org\\x",
            "https://user:password@example.org", "https://example.org:0", "https://example.org:65536",
            "https:///missing", "https://example.org:abc/", "https://[invalid]/", "//example.org", "file:///sdcard/private", "content://provider/file",
            "javascript:alert(1)", "data:text/html,test", "about:blank#fragment", "https://example.org/%zz",
            "https://example.org/" + "a".repeat(8192))
            .forEach { assertFalse(it, KiyoriBrowserNavigationPolicy.accepts(it)) }
    }

    @Test fun pendingNavigationAlsoInvalidatesObservation() {
        assertTrue(KiyoriBrowserNavigationPolicy.sameDocument("token", 2, "token", 2))
        assertFalse(KiyoriBrowserNavigationPolicy.sameDocument("token", 2, "token", 3))
        assertFalse(KiyoriBrowserNavigationPolicy.sameDocument("token", 2, "new", 2))
        assertFalse(KiyoriBrowserNavigationPolicy.sameDocument("", 2, "", 2))
        assertFalse(KiyoriBrowserNavigationPolicy.sameDocument("token", -1, "token", -1))
    }
}
