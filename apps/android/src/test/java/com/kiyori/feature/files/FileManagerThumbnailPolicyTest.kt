package com.kiyori.feature.files

import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.models.fileManagerThumbnailKey
import com.kiyori.feature.files.models.fileManagerVideoDecodeSize
import org.junit.Assert.*
import org.junit.Test

class FileManagerThumbnailPolicyTest {
    @Test fun `scaled decode covers square without distorting landscape portrait or rotated video`() {
        assertEquals(160 to 90, fileManagerVideoDecodeSize(1920, 1080, 0, 90))
        assertEquals(90 to 160, fileManagerVideoDecodeSize(1920, 1080, 90, 90))
        assertEquals(90 to 160, fileManagerVideoDecodeSize(1080, 1920, 0, 90))
        assertEquals(160 to 90, fileManagerVideoDecodeSize(1920, 1080, 180, 90))
        assertEquals(80 to 40, fileManagerVideoDecodeSize(80, 40, 0, 320))
    }

    @Test fun `extreme dimensions and requested size stay bounded`() {
        listOf(1 to Int.MAX_VALUE, Int.MAX_VALUE to 1, 7680 to 4320).forEach { (width, height) ->
            val result = fileManagerVideoDecodeSize(width, height, 0, 10000)
            assertTrue(result.first in 1..1024); assertTrue(result.second in 1..1024)
        }
        assertEquals(32 to 32, fileManagerVideoDecodeSize(0, 0, 0, 1))
        assertEquals(512 to 512, fileManagerVideoDecodeSize(-1, 10, 0, 10000))
    }

    @Test fun `cache identity separates files replacements sizes and content kinds`() {
        val file = FileItem("same.mp4", false, 20, 100)
        fun key(item: FileItem = file, path: String = "/A/same.mp4", pixels: Int = 90) = fileManagerThumbnailKey(item, path, pixels)
        assertEquals(key(), key())
        assertNotEquals(key(), key(path = "/B/same.mp4"))
        assertNotEquals(key(), key(file.copy(size = 21)))
        assertNotEquals(key(), key(file.copy(lastModified = 101)))
        assertNotEquals(key(), key(pixels = 320))
        assertNotEquals(key(), key(file.copy(displayName = "same.jpg")))
        assertEquals(key(pixels = 512), key(pixels = 1024))
    }
}
