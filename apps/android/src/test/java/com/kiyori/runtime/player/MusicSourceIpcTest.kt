package com.kiyori.runtime.player

import org.junit.Assert.*
import org.junit.Test

class MusicSourceIpcTest {
    @Test fun `small payload fits in a single inline chunk`() {
        val text = "console.log('hello 音乐');"
        val chunks = MusicSourceIpc.splitUtf8(text)
        assertEquals(1, chunks.size)
        assertEquals(text, chunks.single().toString(Charsets.UTF_8))
    }

    @Test fun `large ikun sized script splits cleanly and reassembles byte-exact`() {
        // 模拟 ~300 KiB 含多字节 UTF-8 字符的混淆脚本（覆盖跨分片边界的中文字符）
        val unit = "// ikun音源[赞助] 🎵 " + "a".repeat(97) + "\n"
        val script = unit.repeat(2600)
        val utf8Size = script.toByteArray(Charsets.UTF_8).size
        assertTrue("Expected > 280 KiB, got $utf8Size", utf8Size > 280 * 1024)
        assertTrue("Expected <= 512 KiB, got $utf8Size", utf8Size <= MusicSourceIpc.MAX_SCRIPT_BYTES)

        val chunks = MusicSourceIpc.splitUtf8(script, maxBytes = MusicSourceIpc.MAX_SCRIPT_BYTES)
        assertTrue(chunks.size >= 5)
        assertTrue(chunks.all { it.size <= MusicSourceIpc.CHUNK_BYTES })

        val assembler = MusicSourceIpcAssembler()
        for (index in chunks.indices) {
            val done = assembler.append(payloadId = 7, index = index, total = chunks.size, chunk = chunks[index])
            assertEquals(index == chunks.lastIndex, done)
        }
        assertEquals(script, assembler.consumeUtf8(7))
    }

    @Test fun `max 512 KiB script boundary succeeds and oversize fails`() {
        val exact = "x".repeat(MusicSourceIpc.MAX_SCRIPT_BYTES)
        val chunks = MusicSourceIpc.splitUtf8(exact, maxBytes = MusicSourceIpc.MAX_SCRIPT_BYTES)
        assertEquals(8, chunks.size)
        val assembler = MusicSourceIpcAssembler()
        chunks.forEachIndexed { index, chunk -> assembler.append(1, index, chunks.size, chunk) }
        assertEquals(exact, assembler.consumeUtf8(1))

        val tooBig = "x".repeat(MusicSourceIpc.MAX_SCRIPT_BYTES + 1)
        try {
            MusicSourceIpc.splitUtf8(tooBig, maxBytes = MusicSourceIpc.MAX_SCRIPT_BYTES)
            fail("Expected oversize script rejection")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun `assembler rejects out of order chunks and double consume`() {
        val chunks = MusicSourceIpc.splitUtf8("y".repeat(MusicSourceIpc.CHUNK_BYTES + 100))
        assertEquals(2, chunks.size)
        val assembler = MusicSourceIpcAssembler()
        assertFalse(assembler.append(2, 0, 2, chunks[0]))
        try {
            assembler.append(2, 0, 2, chunks[0])
            // Index 0 resets cleanly for the same payloadId; verify skipping index 1 fails on consume
            assembler.consumeUtf8(2)
            fail("Expected incomplete payload rejection")
        } catch (_: IllegalArgumentException) { }

        assertFalse(assembler.append(3, 0, 2, chunks[0]))
        try {
            assembler.append(4, 1, 2, chunks[1])
            fail("Expected mismatched payloadId rejection")
        } catch (_: IllegalArgumentException) { }

        assertTrue(assembler.append(3, 1, 2, chunks[1]))
        assertEquals("y".repeat(MusicSourceIpc.CHUNK_BYTES + 100), assembler.consumeUtf8(3))
        try {
            assembler.consumeUtf8(3)
            fail("Expected second consume rejection")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun `assembler enforces max total payload budget`() {
        val assembler = MusicSourceIpcAssembler(maxBytes = 1024, maxChunkBytes = 512)
        assertFalse(assembler.append(1, 0, 3, ByteArray(512)))
        assertFalse(assembler.append(1, 1, 3, ByteArray(512)))
        try {
            assembler.append(1, 2, 3, ByteArray(1))
            fail("Expected maxBytes rejection")
        } catch (_: IllegalArgumentException) { }
    }
}
