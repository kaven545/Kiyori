package com.kiyori.feature.documents

import org.junit.Assert.*
import org.junit.Test

class DocumentInkTest {
    private val fingerprint = "a".repeat(64)
    private fun stroke(page: Int = 0) = DocumentInkStroke(page, 0xFF2979FF.toInt(), .004f, false,
        listOf(DocumentInkPoint(.1f, .2f), DocumentInkPoint(.9f, .8f)))

    @Test fun `annotation round trip preserves paper normalized coordinates and snapshot binding`() {
        val state = DocumentInkState("identity", "key", fingerprint, listOf(stroke(), stroke(3).copy(highlighter = true)), true)
        val encoded = encodeDocumentInk(state)
        assertEquals(state.strokes, decodeDocumentInk(encoded, fingerprint))
        assertThrows(IllegalArgumentException::class.java) { decodeDocumentInk(encoded, "b".repeat(64)) }
        assertThrows(IllegalArgumentException::class.java) { decodeDocumentInk(encoded.replace("\"schema\":1", "\"schema\":2"), fingerprint) }
    }
    @Test fun `schema one accepts the last encodable page and rejects out of range pages`() {
        val last = stroke(8191)
        val state = DocumentInkState("identity", "key", fingerprint, listOf(last), true)
        assertEquals(state.strokes, decodeDocumentInk(encodeDocumentInk(state), fingerprint))
        assertThrows(IllegalArgumentException::class.java) { stroke(8192) }
        assertThrows(IllegalArgumentException::class.java) { stroke(-1) }
    }
    @Test fun `eraser hits segments between sampled points only on the same page`() {
        val stroke = stroke()
        assertTrue(documentInkHits(stroke, 0, DocumentInkPoint(.5f, .5f)))
        assertFalse(documentInkHits(stroke, 1, DocumentInkPoint(.5f, .5f)))
        assertFalse(documentInkHits(stroke, 0, DocumentInkPoint(.1f, .9f)))
        assertTrue(documentInkHits(stroke.copy(points = listOf(DocumentInkPoint(.5f, .5f))), 0, DocumentInkPoint(.51f, .5f)))
    }
    @Test fun `malformed coordinates and oversized history cannot be stored`() {
        assertThrows(IllegalArgumentException::class.java) { DocumentInkPoint(Float.NaN, .5f) }
        assertThrows(IllegalArgumentException::class.java) { DocumentInkPoint(-.1f, .5f) }
        assertThrows(IllegalArgumentException::class.java) { stroke().copy(width = Float.POSITIVE_INFINITY) }
        assertThrows(IllegalArgumentException::class.java) { stroke().copy(points = emptyList()) }
        assertThrows(IllegalArgumentException::class.java) {
            encodeDocumentInk(DocumentInkState("identity", "key", fingerprint, List(513) { stroke() }, true))
        }
    }
}
