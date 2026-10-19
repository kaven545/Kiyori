package com.kiyori.runtime.api.voice

import com.kiyori.runtime.api.voice.VoiceServiceFactory.VoiceServiceType
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class TtsSynthesisContractTest {
    @Test fun segmentationPreservesAllCharactersAndDoesNotSplitSurrogatePairs() {
        val text = ("这是完整句子。\n\"引号\"与\\路径😀。" + "长".repeat(417)).repeat(12)
        val pieces = TtsAudioFiles.segments(text)
        assertEquals(text, pieces.joinToString(""))
        assertTrue(pieces.all { it.length <= 400 && !Character.isHighSurrogate(it.last()) && !Character.isLowSurrogate(it.first()) })
    }
    @Test fun emptyAndOversizeTextFailBeforeProviderIsCalled() {
        assertTrue(runCatching { TtsAudioFiles.segments(" \n") }.isFailure)
        assertTrue(runCatching { TtsAudioFiles.segments("字".repeat(50_001)) }.isFailure)
        assertEquals(50_000, TtsAudioFiles.segments("字".repeat(50_000)).sumOf { it.length })
    }
    @Test fun wavHeaderDescribesActualPcmBytesAndRejectsTruncatedSamples() {
        val output = ByteArrayOutputStream()
        TtsAudioFiles.writeHeader(output, 48000)
        val bytes = output.toByteArray()
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", bytes.copyOfRange(0, 4).toString(Charsets.US_ASCII))
        assertEquals(48036, buffer.getInt(4)); assertEquals(24000, buffer.getInt(24)); assertEquals(48000, buffer.getInt(40))
        assertTrue(runCatching { TtsAudioFiles.writeHeader(output, 3) }.isFailure)
    }
    @Test fun zhipuAndSiliconRequestsPreserveQuotesNewlinesBackslashesAndSelectedVoice() {
        val text = "\"真实\"\nC:\\音乐\\片段😀"
        for (type in listOf(VoiceServiceType.ZHIPU_TTS, VoiceServiceType.SILICONFLOW_TTS)) {
            val config = OfficialTtsPresets.config(type)
            val json = Json.parseToJsonElement(buildOfficialTtsBody(type, config, text, 1.2f).toString()).jsonObject
            assertEquals(text, json.getValue("input").jsonPrimitive.content)
            assertEquals(config.voiceId, json.getValue("voice").jsonPrimitive.content)
            assertFalse(json.containsKey("apiKey"))
        }
    }
    @Test fun xfyunKeepsOriginalTextAndUsesDocumentedRateEndpoints() {
        val config = OfficialTtsPresets.config(VoiceServiceType.XFYUN_TTS).copy(appId = "fixture")
        for ((rate, expected) in listOf(0.5f to 0, 1f to 50, 2f to 100)) {
            val json = buildXfyunTtsBody(config, "你好\n世界", rate, 1f)
            val parameter = json.getValue("parameter").jsonObject
            assertEquals(1, parameter.getValue("oral").jsonObject.getValue("remain").jsonPrimitive.int)
            assertEquals(expected, parameter.getValue("tts").jsonObject.getValue("speed").jsonPrimitive.int)
            val encoded = json.getValue("payload").jsonObject.getValue("text").jsonObject.getValue("text").jsonPrimitive.content
            assertEquals("你好\n世界", Base64.getDecoder().decode(encoded).toString(Charsets.UTF_8))
        }
    }
    @Test fun volcanoWaitsForTerminalAcknowledgementAndPreservesChunkOrder() {
        val stream = OfficialTtsAudioStream(true)
        stream.accept(Json.parseToJsonElement("""{"code":0,"data":"AQID"}""").jsonObject)
        assertTrue(runCatching { stream.finish() }.isFailure)
        stream.accept(Json.parseToJsonElement("""{"code":20000000,"data":"BAU="}""").jsonObject)
        assertArrayEquals(byteArrayOf(1,2,3,4,5), stream.finish())
    }
    @Test fun aliyunUsesAudioDataAndRequiresStopRatherThanNormalEof() {
        val stream = OfficialTtsAudioStream(false)
        stream.accept(Json.parseToJsonElement("""{"output":{"audio":{"data":"AQI="},"finish_reason":"null"}}""").jsonObject)
        assertTrue(runCatching { stream.finish() }.isFailure)
        stream.accept(Json.parseToJsonElement("""{"output":{"audio":{"data":"AwQ="},"finish_reason":"stop"}}""").jsonObject)
        assertArrayEquals(byteArrayOf(1,2,3,4), stream.finish())
    }
    @Test fun providerErrorEmptyCompletionAndOversizeAudioCannotBecomeSuccessfulFiles() {
        val rejected = OfficialTtsAudioStream(true)
        assertTrue(runCatching { rejected.accept(Json.parseToJsonElement("""{"code":40000000,"data":"AQI="}""").jsonObject) }.isFailure)
        val empty = OfficialTtsAudioStream(true)
        empty.accept(Json.parseToJsonElement("""{"code":20000000}""").jsonObject)
        assertTrue(runCatching { empty.finish() }.isFailure)
        val bounded = OfficialTtsAudioStream(false, 2)
        assertTrue(runCatching { bounded.accept(Json.parseToJsonElement("""{"output":{"audio":{"data":"AQID"}}}""").jsonObject) }.isFailure)
    }
    @Test fun malformedBase64AndErrorJsonAreRejected() {
        assertTrue(runCatching { OfficialTtsAudioStream(true).accept(Json.parseToJsonElement("""{"code":0,"data":"***"}""").jsonObject) }.isFailure)
        assertTrue(runCatching { OfficialTtsAudioStream(false).accept(Json.parseToJsonElement("""{"code":"InvalidApiKey"}""").jsonObject) }.isFailure)
    }
    @Test fun xiaoyingIsAWebVoiceAndNotAnOpenPlatformCredentialPreset() {
        val web = OfficialTtsPresets.config(VoiceServiceType.XFYUN_WEB_TTS)
        assertEquals("574645670", web.voiceId)
        assertNull(OfficialTtsPresets.validate(VoiceServiceType.XFYUN_WEB_TTS, web))
        assertNotNull(OfficialTtsPresets.validate(VoiceServiceType.XFYUN_TTS, OfficialTtsPresets.config(VoiceServiceType.XFYUN_TTS)))
        assertTrue(OfficialTtsPresets.config(VoiceServiceType.DOUBAO_WEB_TTS).apiKey.isEmpty())
    }
}
