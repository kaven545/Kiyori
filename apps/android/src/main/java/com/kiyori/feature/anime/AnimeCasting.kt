package com.kiyori.feature.anime

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiManager
import com.kiyori.runtime.player.PlayerSession
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Proxy
import java.net.URI
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

internal data class AnimeCastDevice(val name: String,val control: String,val service: String)

internal fun validateAnimeCastUrl(raw: String): String {
    val uri = URI(raw)
    require(uri.scheme in listOf("http","https") && uri.userInfo == null && uri.host != null) { "投屏设备地址无效" }
    val addresses = InetAddress.getAllByName(uri.host)
    require(addresses.isNotEmpty() && addresses.all { (it.isSiteLocalAddress || it.isLinkLocalAddress) && !it.isLoopbackAddress && !it.isMulticastAddress }) { "投屏仅连接局域网设备" }
    return uri.toASCIIString()
}
internal fun parseAnimeCastDevice(xml: String,location: String): AnimeCastDevice? {
    val factory = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true; setFeature("http://apache.org/xml/features/disallow-doctype-decl",true)
        setFeature("http://xml.org/sax/features/external-general-entities",false); setFeature("http://xml.org/sax/features/external-parameter-entities",false)
        isXIncludeAware = false; isExpandEntityReferences = false
    }
    val root = factory.newDocumentBuilder().parse(xml.byteInputStream()).documentElement
    fun Element.child(name: String) = (0 until childNodes.length).map { childNodes.item(it) }.filterIsInstance<Element>().firstOrNull { it.localName == name || it.nodeName == name }?.textContent?.trim().orEmpty()
    val services = root.getElementsByTagNameNS("*","service")
    for(index in 0 until services.length) {
        val service = services.item(index) as Element
        val type = service.child("serviceType")
        if(!type.matches(Regex("^urn:schemas-upnp-org:service:AVTransport:\\d+$"))) continue
        val base = root.child("URLBase").ifBlank { location }
        val control = URI(base).resolve(service.child("controlURL")).toString()
        val device = service.parentNode?.parentNode as? Element
        return AnimeCastDevice(device?.child("friendlyName").orEmpty().ifBlank { "DLNA 播放设备" },control,type)
    }
    return null
}
internal fun animeCastSoap(service: String,action: String,url: String = ""): String {
    require(action in listOf("SetAVTransportURI","Play","Pause","Stop"))
    require(service.matches(Regex("^urn:schemas-upnp-org:service:AVTransport:\\d+$")))
    fun escape(value: String) = value.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&apos;")
    val values = when(action) {
        "SetAVTransportURI" -> "<CurrentURI>${escape(url)}</CurrentURI><CurrentURIMetaData></CurrentURIMetaData>"
        "Play" -> "<Speed>1</Speed>"
        else -> ""
    }
    return "<?xml version=\"1.0\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><u:$action xmlns:u=\"$service\"><InstanceID>0</InstanceID>$values</u:$action></s:Body></s:Envelope>"
}

/** SSDP/SOAP 为局域网协议；不使用应用互联网代理，不导出 Cookie 或 Authorization 到设备。 */
internal class AnimeCast(private val context: Context) {
    private val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).callTimeout(10,TimeUnit.SECONDS).build()
    suspend fun discover(): Pair<List<AnimeCastDevice>,List<String>> = coroutineScope {
        val socket = DatagramSocket()
        val lock = (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).createMulticastLock("Kiyori-Anime-DLNA").apply { setReferenceCounted(false) }
        val closer = launch(start = CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { socket.close() } }
        try {
            withContext(Dispatchers.IO) {
                lock.acquire(); socket.soTimeout = 500
                val message = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n".toByteArray(Charsets.US_ASCII)
                socket.send(DatagramPacket(message,message.size,InetAddress.getByName("239.255.255.250"),1900))
                val locations = linkedSetOf<String>()
                val deadline = System.nanoTime()+5_000_000_000L
                while(System.nanoTime() < deadline && locations.size < 64) {
                    ensureActive()
                    val packet = DatagramPacket(ByteArray(16*1024),16*1024)
                    try { socket.receive(packet) } catch(_: java.net.SocketTimeoutException) { continue }
                    if(!packet.address.isSiteLocalAddress && !packet.address.isLinkLocalAddress) continue
                    String(packet.data,0,packet.length,Charsets.ISO_8859_1).lineSequence().firstOrNull { it.startsWith("location:",true) }
                        ?.substringAfter(':')?.trim()?.let(locations::add)
                }
                val devices = mutableListOf<AnimeCastDevice>(); val failures = mutableListOf<String>()
                for(location in locations) try {
                    ensureActive()
                    val request = Request.Builder().url(validateAnimeCastUrl(location)).build()
                    execute(request) { response ->
                        check(response.isSuccessful) { "设备描述 HTTP ${response.code}" }
                        val body = requireNotNull(response.body); require(!body.source().request(512*1024L+1)) { "设备描述过大" }
                        parseAnimeCastDevice(body.string(),location)?.let { device -> validateAnimeCastUrl(device.control); devices += device }
                    }
                } catch(e: CancellationException) { throw e } catch(e: Exception) { failures += "设备描述：${e.message}" }
                devices.distinctBy { it.control } to failures
            }
        } finally { closer.cancel(); socket.close(); if(lock.isHeld) lock.release() }
    }
    private suspend fun <T> execute(request: Request,read: (okhttp3.Response) -> T): T = coroutineScope {
        val call = client.newCall(request)
        val closer = launch(start = CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { call.cancel() } }
        try { call.execute().use(read) } finally { closer.cancel() }
    }
    suspend fun action(device: AnimeCastDevice,action: String,media: String = "") = withContext(Dispatchers.IO) {
        if(action == "SetAVTransportURI") animeUrl(media)
        val request = Request.Builder().url(validateAnimeCastUrl(device.control)).header("SOAPACTION","\"${device.service}#$action\"")
            .post(animeCastSoap(device.service,action,media).toRequestBody("text/xml; charset=utf-8".toMediaType())).build()
        val call = client.newCall(request)
        coroutineScope {
            val closer = launch(start = CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { call.cancel() } }
            try { call.execute().use { check(it.isSuccessful) { "投屏控制失败（HTTP ${it.code}）" } } }
            finally { closer.cancel() }
        }
    }
}
internal fun openAnimeExternalPlayer(context: Context,session: PlayerSession) {
    val request = requireNotNull(session.state.value.request) { "没有正在播放的媒体" }
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(request.uri),request.downloadMimeType ?: "video/*")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .putExtra("title",request.title).putExtra("position",(session.state.value.positionSeconds*1000).toInt())
    if(request.headers.isNotEmpty()) intent.putExtra("headers",request.headers.flatMap { listOf(it.key,it.value) }.toTypedArray())
    val targets = context.packageManager.queryIntentActivities(intent,0).filter { it.activityInfo.packageName != context.packageName }
        .map { Intent(intent).setClassName(it.activityInfo.packageName,it.activityInfo.name) }
    require(targets.isNotEmpty()) { "没有可用的外部播放器" }
    val chooser = Intent.createChooser(targets.first(),"选择外部播放器").putExtra(Intent.EXTRA_INITIAL_INTENTS,targets.drop(1).toTypedArray())
    context.startActivity(chooser); session.setPaused(true)
}
