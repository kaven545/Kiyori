package com.kiyori.feature.files

import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileManagerOpenKind
import com.kiyori.feature.files.models.MUSIC_FILE_EXTENSIONS
import com.kiyori.feature.files.models.VIDEO_FILE_EXTENSIONS
import com.kiyori.feature.files.models.fileOpenDefault
import com.kiyori.feature.files.models.fileOpenFormat
import com.kiyori.feature.files.models.resolveFileOpenKind
import org.junit.Assert.*
import org.junit.Test

class FileOpenRoutingTest {
    @Test fun `explicit format choice precedes legacy external video preference`() {
        assertEquals(FileManagerOpenKind.SYSTEM, resolveFileOpenKind("movie.mp4", null, emptyMap(), useSystemVideo = true))
        assertEquals(FileManagerOpenKind.MEDIA, resolveFileOpenKind("movie.mp4", null, mapOf("ext:mp4" to "MEDIA"), useSystemVideo = true))
        assertEquals(FileManagerOpenKind.MUSIC, resolveFileOpenKind("song.mp3", null, emptyMap(), useSystemVideo = true))
    }
    @Test fun `every known audio format uses music and video uses video`() {
        MUSIC_FILE_EXTENSIONS.forEach { assertEquals(it, FileManagerOpenKind.MUSIC, fileOpenDefault("track.${it.uppercase()}")) }
        VIDEO_FILE_EXTENSIONS.forEach { assertEquals(it, FileManagerOpenKind.MEDIA, fileOpenDefault("video.$it")) }
    }
    @Test fun `opaque provider identities use MIME and audio MP4 is music`() {
        assertEquals(FileManagerOpenKind.MUSIC, fileOpenDefault("1234", "audio/mp4"))
        assertEquals(FileManagerOpenKind.MEDIA, fileOpenDefault("1234", "video/mp2t"))
        assertEquals(FileManagerOpenKind.DOCUMENT, fileOpenDefault("1234", "application/pdf"))
        assertEquals(FileManagerOpenKind.IMAGE, fileOpenDefault("1234", "image/heic"))
    }
    @Test fun `generic MIME cannot override useful extension`() {
        assertEquals(FileManagerOpenKind.MUSIC, fileOpenDefault("music.flac", "application/octet-stream"))
        assertEquals(FileManagerOpenKind.MEDIA, fileOpenDefault("video.mkv", "*/*"))
    }
    @Test fun `format preference overrides recommendation and can ask every time`() {
        assertEquals(FileManagerOpenKind.MEDIA, resolveFileOpenKind("song.mp3", "audio/mpeg", mapOf("ext:mp3" to "MEDIA")))
        assertEquals(FileManagerOpenKind.CHOOSE, resolveFileOpenKind("song.mp3", null, mapOf("ext:mp3" to "CHOOSE")))
        assertEquals(FileManagerOpenKind.MUSIC, resolveFileOpenKind("song.mp3", null, mapOf("ext:mp3" to "REMOVED_KIND")))
    }
    @Test fun `unknown formats ask without opening AI attachments or video`() {
        listOf("archive.zip", "package.apk", "binary.bin", "noextension").forEach { assertEquals(FileManagerOpenKind.CHOOSE, fileOpenDefault(it)) }
    }
    @Test fun `format identity is normalized and generic unnamed files cannot be memorized`() {
        assertEquals("ext:mp3", fileOpenFormat("/dir/A.MP3"))
        assertEquals("mime:audio/mpeg", fileOpenFormat("123", "Audio/Mpeg; charset=utf-8"))
        assertNull(fileOpenFormat("123", "application/octet-stream"))
    }
    @Test fun `HTML source override and TypeScript are preserved`() {
        assertEquals(FileManagerOpenKind.BROWSER, fileOpenDefault("index.html"))
        assertEquals(FileManagerOpenKind.TEXT, fileOpenDefault("index.html", "text/plain"))
        assertEquals(FileManagerOpenKind.TEXT, fileOpenDefault("source.ts"))
        assertEquals(FileManagerOpenKind.TEXT, fileOpenDefault("song.lrc"))
    }
}
