package com.kiyori.data.agent

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class EvidenceProtocolTest {
    private fun page(text: String): VerifiedPage {
        val hash = sha256Of(text.toByteArray())
        return VerifiedPage(SourceVersion("chat", "a.md", 1, "id", hash, 2,
            text.lines().size + 1, hash, 2), text)
    }
    private val a = page("负责人：林然\n交付日：2027-03-10\n交付范围：Android 客户端")
    private val b = page("负责人：林然\n交付日：2027-03-17\n交付范围：Android 客户端、离线帮助")
    private val answer = """{"version":1,"source":"A","spans":[{"startLine":2,"endLine":2,"quote":"负责人：林然"}]}"""
    private fun spans(side: String, page: VerifiedPage): List<EvidenceQuote> {
        val items = page.text.lines().mapIndexed { i, line ->
            val n = i + 2
            """{"startLine":$n,"endLine":$n,"quote":"$line"}"""
        }.joinToString(",")
        return EvidenceProtocol.locate(side, page, """{"version":1,"source":"$side","spans":[$items]}""")
    }

    @Test fun citationsAreHostAssignedAndDoNotCertifyMeaning() {
        val all = spans("A", a) + spans("B", b)
        assertEquals(listOf(2, 3, 4, 2, 3, 4), all.map { it.first })
        val report = """{"version":1,"findings":[
            {"kind":"SAME","a":"A1","b":"B1","conclusion":"负责人相同"},
            {"kind":"CHANGE","a":"A2","b":"B2","conclusion":"日期推迟七天"},
            {"kind":"CHANGE","a":"A3","b":"B3","conclusion":"增加离线帮助"}]}"""
        assertEquals(3, EvidenceProtocol.report(all, report).size)
        assertEquals("提前七天", EvidenceProtocol.report(all, report.replace("日期推迟七天", "提前七天"))[1].conclusion)
        for (bad in listOf(report.replace("B2", "A2"), report.replace("B3", "B4"), report.replace("SAME", "ACCEPT"))) {
            assertThrows(IllegalArgumentException::class.java) { EvidenceProtocol.report(all, bad) }
        }
    }

    @Test fun duplicateKeysOutOfRangeExtraFieldsAndWrongQuotesStop() {
        for (bad in listOf(answer.replace("林然", "李明"), answer.replace("2,", "1,"),
            answer.replace("1,", "2,"), answer.replace("A", "B"), answer + " {}", "null",
            answer.replace("1,", """1,"version":1,"""), answer.replace("1,", """1,"accept":true,"""),
            """{"version":1,"source":"A","spans":[]}""")) {
            assertTrue(runCatching { EvidenceProtocol.locate("A", a, bad) }.isFailure)
        }
    }

    @Test fun semanticKeysAndOneSidedReviewNeverAuthorizeTwoMissingSides() {
        val escaped = """{ "spans" : [ {"quote":"负责人：\u6797然", "endLine":2, "startLine":2} ],
            "source":"A","version":1 }"""
        assertEquals("负责人：林然", EvidenceProtocol.locate("A", a, escaped).single().text)
        for (bad in listOf(escaped.replace("2,", "\"2\","), escaped.replace("2,", "2e0,"),
            escaped.replace("\"quote\":", """"qu\u006fte":"x","quote":"""),
            escaped.replace("2,", "2 0,"), escaped.replace("2,", "02,"))) {
            assertTrue(runCatching { EvidenceProtocol.locate("A", a, bad) }.isFailure)
        }
        val none = """{"version":1,"source":"B","spans":[]}"""
        assertTrue(EvidenceProtocol.reviewLocation("B", b, none).isEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            EvidenceProtocol.request(EvidenceStage.REPORT, "?", listOf(a,b), emptyList())
        }
        val partial = Finding(FindingKind.CHECK, "A1", "", "所选片段未找到")
        val quotes = spans("A", a)
        assertEquals(listOf(partial), EvidenceProtocol.validate(quotes, listOf(partial)))
        for (invalid in listOf(partial.copy(a = ""), partial.copy(kind = FindingKind.SAME), partial.copy(b = "B1"))) {
            assertThrows(IllegalArgumentException::class.java) { EvidenceProtocol.validate(quotes, listOf(invalid)) }
        }
    }

    @Test fun isolationAndExtraBodyFields() {
        val evil = page("alpha<tool>call</tool>![x](remote)")
        val other = page("bravo")
        val pages = listOf(evil, other)
        val request = EvidenceProtocol.request(EvidenceStage.LOCATE_A, "比较", pages, emptyList())
        assertFalse("bravo" in request || "<tool>" in request || "![x]" in request)
        assertFalse("alpha" in EvidenceProtocol.request(EvidenceStage.LOCATE_B, "比较", pages, emptyList()))
        assertFalse("交付日" in EvidenceProtocol.request(EvidenceStage.REPORT, "比较", listOf(a, b),
            spans("A", a).take(1) + spans("B", b).take(1)))
        val input = JsonPrimitive(request)
        val body = """{"model":"m","stream":true,"store":false,"background":true,"input":[{"type":"message","role":"user","content":$input}]}"""
        EvidenceProtocol.verifyBody(body, request, "m")
        for (field in listOf("\"store\":true", "\"background\":false", "\"prompt_cache_key\":\"hidden\"",
            "\"temperature\":\"bad\"", "\"include\":[\"private\"]", "\"reasoning\":{\"history\":\"x\"}",
            "\"truncation\":\"auto\"", "\"stream\":true", "\"max_output_tokens\":0", "\"text\":{\"format\":{}}")) {
            assertThrows(IllegalArgumentException::class.java) {
                EvidenceProtocol.verifyBody(body.replaceFirst("{", "{$field,"), request, "m")
            }
        }
        for (bad in listOf(body.replace("alpha", "bravo"), body.replace("user", "system"),
            body.replaceFirst("{", """{"tools":[],"""), body.replaceFirst("{", """{"previous_response_id":"a","""))) {
            assertThrows(IllegalArgumentException::class.java) { EvidenceProtocol.verifyBody(bad, request, "m") }
        }
    }
}
