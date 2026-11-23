package com.kiyori.runtime.api.chat.llmprovider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaLinkParserImageOpsTest {

    @Test fun previewIdsPreserveOrderAndDeduplicateNestedToolResultReferences() {
        val input = """<tool_result name="read_file"><content>before <link id='i1' type='image'/> middle <link type="image" id="i2">图片</link> <link type="image" id="i1"/></content></tool_result>"""
        assertEquals(listOf("i1", "i2"), MediaLinkParser.extractImageLinkIds(input))
    }

    @Test fun incompleteStreamingLinksDoNotProducePreviewIds() {
        for (input in listOf("<link type=\"image\" id=\"i1", "<link type=\"image\" id=\"i1\">图片")) {
            assertTrue(MediaLinkParser.extractImageLinkIds(input).isEmpty())
        }
    }

    @Test fun imagePreviewDoesNotConsumeOtherMediaOrFailedRegistration() {
        val input = """<link type="video" id="v1"/><link type="image" id="error"/><link TYPE="IMAGE" ID="i1"/>"""
        assertEquals(listOf("i1"), MediaLinkParser.extractImageLinkIds(input))
    }

    @Test fun selfClosingImageDoesNotRemoveFollowingMediaOrProse() {
        val input = """A<link type="image" id="i1"/>B<link type="audio" id="a1">audio</link>C"""
        assertEquals("""AB<link type="audio" id="a1">audio</link>C""", MediaLinkParser.removeImageLinks(input))
        assertEquals(listOf("image:i1", "audio:a1"), MediaLinkParser.extractAttachmentTags(input).map { "${it.type}:${it.id}" })
    }

    @Test fun unquotedSelfClosingImageIdDoesNotIncludeClosingSlash() {
        assertEquals(listOf("i1"), MediaLinkParser.extractImageLinkIds("<link type=image id=i1/>"))
    }

    @Test fun replaceImageLinks_keepsNonLinkTextOrder() {
        val input = "A<link type=\"image\" id=\"i1\">I</link>B"
        assertEquals("A[i1]B", MediaLinkParser.replaceImageLinks(input) { id -> "[$id]" })
    }

    @Test fun removeImageLinks_withNoImageReturnsOriginalText() {
        assertEquals("plain", MediaLinkParser.removeImageLinks("plain"))
    }

    @Test fun hasImageLinks_ignoresAudioLinks() {
        assertFalse(MediaLinkParser.hasImageLinks("<link type=\"audio\" id=\"a1\">A</link>"))
    }

    @Test fun extractImageLinkIds_returnsOrderedIds() {
        assertEquals(
            listOf("i1", "i2"),
            MediaLinkParser.extractImageLinkIds("<link type=\"image\" id=\"i1\">I</link><link type=\"image\" id=\"i2\">I</link>")
        )
    }
}
