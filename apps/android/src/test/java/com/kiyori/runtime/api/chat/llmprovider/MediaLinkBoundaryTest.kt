package com.kiyori.runtime.api.chat.llmprovider

import org.junit.Assert.*
import org.junit.Test

class MediaLinkBoundaryTest {
    @Test fun onlyExactOpeningAttributesIdentifyAttachments() {
        val examples = listOf(
            "<link type='image/png' id='x'/>",
            "<link data-type='image' id='x'/>",
            "<link type='image' data-id='x'/>",
            "<link type='audio' id='one' id='two'/>",
            "<link data='type=image id=fake'/>",
            "<link-preview type='image' id='x'/>",
        )
        examples.forEach {
            assertEquals(it, emptyList<MediaLinkTag>(), MediaLinkParser.extractAttachmentTags(it))
            assertEquals(it, MediaLinkParser.removeAttachmentLinks(it))
        }
    }

    @Test fun unclosedLinkCannotConsumeLaterLinkOrItsSurroundingProse() {
        val before = "left<link type=image id=old>unfinished. "
        val source = before + "<link type=video id=new>clip</link> right"
        assertEquals(listOf(MediaLinkTag("video", "new")), MediaLinkParser.extractAttachmentTags(source))
        assertEquals(before + " right", MediaLinkParser.removeAttachmentLinks(source))
        assertFalse(MediaLinkParser.hasImageLinks(source))
    }

    @Test fun markupRoundTripsEntitiesApostrophesAndMixedQuotesExactlyOnce() {
        val tag = MediaLinkTag("file", "abc&123", "O'Brien 的 \"示例\" &amp; <a>.pdf")
        val encoded = MediaLinkParser.attachmentMarkup(tag)
        assertEquals(listOf(tag), MediaLinkParser.extractAttachmentTags(encoded))
        assertEquals(encoded, MediaLinkParser.attachmentMarkup(MediaLinkParser.extractAttachmentTags(encoded).single()))
        assertEquals("a > b.pdf", MediaLinkParser.extractMediaLinkTags(
            """<link filename="a > b.pdf" type='file' id='pdf'/>"""
        ).single().fileName)
    }

    @Test fun unquotedNamesStopAtAttributeBoundariesAndDoNotIncludeSlash() {
        val source = "<link type=file filename=a.pdf id=a/><link type=file id=b filename=b.pdf/>"
        assertEquals(listOf("a.pdf", "b.pdf"), MediaLinkParser.extractAttachmentTags(source).map { it.fileName })
        assertTrue(MediaLinkParser.extractAttachmentTags("<link type=file id=x>filename='bogus'</link>").isEmpty())
    }

    @Test fun repeatedPartialTagsDoNotHideAFinalCompleteImage() {
        val partial = "<link id=s type=audio>".repeat(1500)
        val source = partial + "<LINK type=IMAGE id=last />"
        assertEquals(listOf("last"), MediaLinkParser.extractImageLinkIds(source))
        assertEquals(partial, MediaLinkParser.removeAttachmentLinks(source))
    }

    @Test fun legacyEscapedQuotesAndErrorSentinelRemainCompatible() {
        val source = """<link type=\"file\" id=\"1\" filename=\"a report.pdf\"/><link type='video' id='error'/>"""
        assertEquals(listOf(MediaLinkTag("file", "1", "a report.pdf")), MediaLinkParser.extractAttachmentTags(source))
        assertEquals("file:1", MediaLinkParser.replaceMediaLinks(source) { type, id -> "$type:$id" })
    }
}
