package com.kiyori.feature.anime

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AnimeSyncplayProtocolTest {
    @Test fun localChangeIgnoresStalePositionUntilMatchingAcknowledgement() {
        val protocol = AnimeSyncplayProtocol { 100.0 }
        val sent = protocol.state(30.0,false,change = true,seek = true).getJSONObject("State")
        assertEquals(1,sent.getJSONObject("ignoringOnTheFly").getInt("client"))
        assertNull(protocol.receive(JSONObject("""{"State":{"playstate":{"position":1,"paused":true}}}""")))
        val target = protocol.receive(JSONObject("""{"State":{"ignoringOnTheFly":{"client":1},"playstate":{"position":30,"paused":false},"ping":{"clientLatencyCalculation":99.8,"serverRtt":0.1,"latencyCalculation":100}}}"""))!!
        assertEquals(30.05,target.position,0.0001); assertFalse(target.paused)
        val reply = protocol.state(30.05,false).getJSONObject("State")
        assertFalse(reply.has("ignoringOnTheFly")); assertEquals(100.0,reply.getJSONObject("ping").getDouble("latencyCalculation"),0.0)
    }
    @Test fun serverForcedChangeAcknowledgementIsSentOnce() {
        val protocol = AnimeSyncplayProtocol { 100.0 }
        protocol.state(10.0,false,change = true)
        val target = protocol.receive(JSONObject("""{"State":{"ignoringOnTheFly":{"server":4},"playstate":{"position":20,"paused":true,"doSeek":true}}}"""))!!
        assertTrue(target.seek); assertEquals(20.0,target.position,0.0)
        val reply = protocol.state(20.0,true).getJSONObject("State")
        assertEquals(4,reply.getJSONObject("ignoringOnTheFly").getInt("server"))
        assertFalse(protocol.state(20.0,true).getJSONObject("State").has("ignoringOnTheFly"))
    }
    @Test fun framingHandlesFragmentedUtf8AndRejectsTruncationAndOversizedLines() {
        val input = "{\"Chat\":\"中文\"}\r\n{\"List\":null}\r\n".byteInputStream()
        assertEquals("中文",JSONObject(readAnimeSyncplayLine(input)).getString("Chat"))
        assertTrue(JSONObject(readAnimeSyncplayLine(input)).has("List"))
        assertThrows(IllegalStateException::class.java) { readAnimeSyncplayLine("partial".byteInputStream()) }
        assertThrows(IllegalArgumentException::class.java) { readAnimeSyncplayLine(("x".repeat(65537)+"\n").byteInputStream()) }
    }
    @Test fun remoteEpisodeMustBelongToSameSubjectAndOneBasedEpisode() {
        assertEquals(4,animeSyncplayEpisode("12[5]",12))
        assertNull(animeSyncplayEpisode("13[5]",12)); assertNull(animeSyncplayEpisode("12[0]",12)); assertNull(animeSyncplayEpisode("prefix12[5]",12))
    }
    @Test fun helloAdvertisesImplementedFeaturesAndUsesRenamedServerIdentity() {
        val protocol = AnimeSyncplayProtocol()
        assertFalse(protocol.hello("Alice","room").getJSONObject("Hello").getJSONObject("features").getBoolean("sharedPlaylists"))
        protocol.joined(JSONObject("""{"Hello":{"username":"Alice_2","room":{"name":"room"}}}"""))
        assertEquals("Alice_2",protocol.username)
        assertThrows(IllegalArgumentException::class.java) { protocol.hello("","room") }
    }
}
