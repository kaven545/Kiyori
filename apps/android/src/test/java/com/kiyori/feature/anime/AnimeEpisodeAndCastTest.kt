package com.kiyori.feature.anime

import org.junit.Assert.*
import org.junit.Test

class AnimeEpisodeAndCastTest {
    @Test fun episodeCommentsKeepIdentityTimestampAndRepliesWithoutInventedPagination() {
        val items = parseAnimeEpisodeComments("""[{"id":10,"content":"主评论","createdAt":100,"user":{"nickname":"用户"},"replies":[{"id":11,"content":"回复","createdAt":200,"user":{"nickname":"回复者"}}]}]""")
        assertEquals(1,items.size); assertEquals(10L,items.single().id); assertEquals(100L,items.single().created)
        assertEquals("回复者",items.single().replies.single().user); assertEquals("回复",items.single().replies.single().content)
    }
    @Test fun castDescriptionResolvesAvTransportUnderOwningRendererAndRejectsXmlEntities() {
        val xml = """<root xmlns="urn:schemas-upnp-org:device-1-0"><device><friendlyName>电视</friendlyName><serviceList><service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><controlURL>/control</controlURL></service></serviceList></device></root>"""
        val device = parseAnimeCastDevice(xml,"http://192.168.1.2:8080/description.xml")!!
        assertEquals("电视",device.name); assertEquals("http://192.168.1.2:8080/control",device.control)
        assertNull(parseAnimeCastDevice(xml.replace("AVTransport","RenderingControl"),"http://192.168.1.2/desc"))
        assertThrows(Exception::class.java) { parseAnimeCastDevice("<!DOCTYPE root [<!ENTITY xxe SYSTEM 'file:///private'>]>"+xml,"http://192.168.1.2/desc") }
    }
    @Test fun castingEscapesSignedMediaAndNeverAcceptsPublicOrLoopbackControlEndpoint() {
        val soap = animeCastSoap("urn:schemas-upnp-org:service:AVTransport:1","SetAVTransportURI","https://media.test/v?a=1&b=2")
        assertTrue(soap.contains("a=1&amp;b=2")); assertTrue(soap.contains("<CurrentURIMetaData></CurrentURIMetaData>"))
        assertThrows(IllegalArgumentException::class.java) { animeCastSoap("bad","Play") }
        assertThrows(IllegalArgumentException::class.java) { validateAnimeCastUrl("http://127.0.0.1/control") }
        assertThrows(IllegalArgumentException::class.java) { validateAnimeCastUrl("http://8.8.8.8/control") }
        assertEquals("http://192.168.1.2/control",validateAnimeCastUrl("http://192.168.1.2/control"))
    }
}
