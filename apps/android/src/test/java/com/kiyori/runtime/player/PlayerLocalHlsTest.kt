package com.kiyori.runtime.player

import java.io.ByteArrayInputStream
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlayerLocalHlsTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun legacyUrisKeysAndMapsPreserveEscapingAndSignedNetworkUris() {
        val input = """
            #EXTM3U
            #EXT-X-TARGETDURATION:4
            #EXT-X-KEY:METHOD=AES-128,URI="file:/storage/key%20one.bin"
            #EXT-X-MAP:URI="file:/storage/init.mp4"
            #EXTINF:4,
            file:/storage/video%20one.ts
            #EXTINF:4,
            https://media.example/seg.ts?hash=a%2Bb%3D&expires=123
            #EXT-X-ENDLIST
        """.trimIndent()
        val normalized = normalizePlayerLocalHls(input)
        assertTrue(normalized.contains("URI=\"file:///storage/key%20one.bin\""))
        assertTrue(normalized.contains("URI=\"file:///storage/init.mp4\""))
        assertTrue(normalized.contains("\nfile:///storage/video%20one.ts\n"))
        assertTrue(normalized.contains("https://media.example/seg.ts?hash=a%2Bb%3D&expires=123"))
        assertEquals(normalized, normalizePlayerLocalHls(normalized))
    }

    @Test fun mergeUsesDecodedFilePathsAndOriginalBaseForRelativeResources() {
        val root = temporary.newFolder("离线 video #1")
        val segment = File(root, "seg % one.ts")
        val playlist = File(root, "video.m3u8")
        val content = "#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\n${segment.toURI()}\n#EXTINF:4,\nrelative.ts\n#EXT-X-ENDLIST"
        val normalized = normalizePlayerLocalHls(content, playlist.toURI().toString(), localFilePaths = true)
        assertEquals(
            listOf(segment.toURI().path, File(root, "relative.ts").toURI().path),
            normalized.lines().filter { it.isNotBlank() && !it.startsWith('#') },
        )
        assertFalse(normalized.contains("%20"))
    }

    @Test fun snapshotKeepsSourceAndNonHlsIsNotCoerced() {
        val source = temporary.newFile("source.m3u8")
        val original = "\uFEFF#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\nfile:/storage/a.ts\n#EXT-X-ENDLIST"
        source.writeText(original)
        val snapshot = source.inputStream().use { snapshotPlayerLocalHls(it, temporary.newFolder()) }
        assertNotNull(snapshot)
        assertTrue(snapshot!!.name.endsWith(".m3u8"))
        assertEquals("/storage/a.ts", snapshot.readLines().single { it.isNotBlank() && !it.startsWith('#') })
        assertEquals(original, source.readText())
        assertNull(snapshotPlayerLocalHls(ByteArrayInputStream("#EXTM3U\nvideo.mp4".toByteArray()), temporary.root))
        assertNull(snapshotPlayerLocalHls(ByteArrayInputStream("<html>error</html>".toByteArray()), temporary.root))
    }

    @Test fun oversizedPlaylistDoesNotLeaveSnapshot() {
        val folder = temporary.newFolder()
        assertThrows(IllegalArgumentException::class.java) {
            snapshotPlayerLocalHls(ByteArrayInputStream(ByteArray(PLAYER_LOCAL_HLS_MAX_BYTES + 1)), folder)
        }
        assertTrue(folder.listFiles()!!.isEmpty())
    }
}
