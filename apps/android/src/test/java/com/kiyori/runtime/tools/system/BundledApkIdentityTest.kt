package com.kiyori.runtime.tools.system

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BundledApkIdentityTest {
    @Test
    fun sameBuildMatchesAcrossDifferentReadSizes() {
        val content = ByteArray(25000) { (it % 251).toByte() }
        val fragmented = object : ByteArrayInputStream(content) {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                super.read(buffer, offset, minOf(length, 3))
        }
        assertArrayEquals(
            BundledApkIdentity.sha256(content.inputStream()),
            BundledApkIdentity.sha256(fragmented),
        )
    }

    @Test
    fun sameVersionAndSizeStillDetectDifferentBuilds() {
        val first = "0.1.0+1 build A".byteInputStream()
        val second = "0.1.0+1 build B".byteInputStream()
        assertFalse(BundledApkIdentity.sha256(first).contentEquals(BundledApkIdentity.sha256(second)))
    }

    @Test
    fun sha256UsesTheStandardDigestAndRejectsTruncatedContent() {
        val digest = BundledApkIdentity.sha256("abc".byteInputStream())
        val expected = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad".chunked(2)
            .map { it.toInt(16).toByte() }.toByteArray()
        assertArrayEquals(expected, digest)
        assertTrue(digest.size == 32)
        assertFalse(digest.contentEquals(BundledApkIdentity.sha256("ab".byteInputStream())))
    }

    @Test(expected = IOException::class)
    fun unreadableApkDoesNotBecomeAnIdentity() {
        BundledApkIdentity.sha256(object : InputStream() {
            override fun read(): Int = throw IOException("unreadable fixture")
        })
    }
}
