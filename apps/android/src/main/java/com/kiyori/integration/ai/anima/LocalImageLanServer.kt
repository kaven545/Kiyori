package com.kiyori.integration.ai.anima

import android.content.Context
import com.kiyori.data.anima.AnimaResultStore
import com.kiyori.data.imagegeneration.*
import fi.iki.elonen.NanoHTTPD
import java.net.InetAddress
import java.security.MessageDigest
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

/** 前台工作台会话的可选LAN入口。任务仍由唯一协调器执行，不把原生推理端口暴露到网络。 */
internal class LocalImageLanServer(private val context: Context, private val coordinator: AnimaGenerationCoordinator,
    private val results: AnimaResultStore,
    val token: String = java.util.UUID.randomUUID().toString().replace("-", ""), port: Int = 8081,
    host: String = "0.0.0.0") : NanoHTTPD(host, port) {
    private val ownedRequests = linkedSetOf<String>()
    @Volatile private var accepting = true
    init { setAsyncRunner(BoundedClients()) }

    override fun stop() { accepting = false; super.stop() }

    override fun serve(session: IHTTPSession): Response {
        if (!accepting) return json(Response.Status.SERVICE_UNAVAILABLE, "closed")
        return try {
            val peer = InetAddress.getByName(session.remoteIpAddress)
            if (!peer.isSiteLocalAddress && !peer.isLoopbackAddress) return json(Response.Status.FORBIDDEN, "local_network_only")
            val origin = session.headers["origin"]
            if (origin != null && origin != "http://${session.headers["host"]}") return json(Response.Status.FORBIDDEN, "origin")
            if (session.method == Method.GET && session.uri == "/")
                return secure(newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", PAGE))
            val secret = session.headers["authorization"]?.removePrefix("Bearer ").orEmpty()
            if (!MessageDigest.isEqual(secret.toByteArray(Charsets.UTF_8), token.toByteArray(Charsets.UTF_8)))
                return json(Response.Status.UNAUTHORIZED, "token_required")
            when {
                session.method == Method.GET && session.uri == "/models" -> {
                    val array = JSONArray()
                    LocalImageLibrary.store(context).list().filter { it.unsupportedReason() == null }.forEach { model ->
                        array.put(JSONObject().put("id", model.id).put("name", model.name).put("format", model.format.name)
                            .put("steps", model.defaultSteps).put("cfg", model.defaultCfg.toDouble())
                            .put("width", if (model.globalAnima) model.nativeWidth else if (model.format.backend.startsWith("sd15")) 512 else 1024)
                            .put("height", if (model.globalAnima) model.nativeHeight else if (model.format.backend.startsWith("sd15")) 512 else 1024))
                    }
                    json(Response.Status.OK, JSONObject().put("models", array))
                }
                session.method == Method.GET && session.uri == "/status" -> onMain {
                    val state = coordinator.state.value
                    val owned = state.requestId in ownedRequests
                    json(Response.Status.OK, JSONObject().put("running", state.running).put("phase", state.phase)
                        .put("completed", state.completed).put("total", state.total).put("error", state.errorCode)
                        .put("result", if (owned) state.resultId else null))
                }
                session.method == Method.POST && session.uri == "/cancel" -> onMain {
                    coordinator.cancel(); json(Response.Status.OK, "cancelling")
                }
                session.method == Method.POST && session.uri == "/generate" -> {
                    val length = session.headers["content-length"]?.toIntOrNull()
                    require(length != null && length in 2..65536) { "body_size" }
                    val buffer = ByteArray(length); var offset = 0
                    while (offset < length) {
                        val count = session.inputStream.read(buffer, offset, length - offset)
                        require(count > 0) { "body_incomplete" }; offset += count
                    }
                    val input = JSONObject(String(buffer, Charsets.UTF_8))
                    val model = LocalImageLibrary.store(context).read(input.getString("model_id"))
                    require(model.unsupportedReason() == null) { "model_unavailable" }
                    val request = LocalImageWorkspaceStore(context).performance().apply(LocalImageRequest(model.id, model.format,
                        input.getString("prompt"), input.optString("negative_prompt", ""),
                        input.optLong("seed", kotlin.random.Random.nextLong(0x1_0000_0000L)),
                        input.optInt("steps", model.defaultSteps), input.optDouble("cfg", model.defaultCfg.toDouble()).toFloat(),
                        input.optInt("width", if (model.globalAnima) model.nativeWidth else if (model.format.backend.startsWith("sd15")) 512 else 1024),
                        input.optInt("height", if (model.globalAnima) model.nativeHeight else if (model.format.backend.startsWith("sd15")) 512 else 1024),
                        scheduler = model.defaultScheduler, animaNativeGlobal = model.globalAnima, animaFlexible = model.flexibleAnima))
                    model.validateRequest(request)
                    onMain {
                        if (!accepting || coordinator.state.value.running) json(Response.Status.CONFLICT, "busy")
                        else {
                            coordinator.startLocalImage(request)
                            val state = coordinator.state.value
                            if (!state.running || state.requestId == null) json(Response.Status.CONFLICT, "start_failed")
                            else {
                                ownedRequests.add(state.requestId)
                                while (ownedRequests.size > 8) ownedRequests.remove(ownedRequests.first())
                                json(Response.Status.ACCEPTED, JSONObject().put("seed", request.seed).put("request", state.requestId))
                            }
                        }
                    }
                }
                session.method == Method.GET && session.uri.startsWith("/result/") -> {
                    val id = session.uri.removePrefix("/result/")
                    val allowed = onMain { coordinator.state.value.let { it.requestId in ownedRequests && it.resultId == id } }
                    require(allowed) { "result_unavailable" }
                    val result = results.get(id).image
                    secure(newFixedLengthResponse(Response.Status.OK, "image/png", result.inputStream(), result.length()))
                }
                else -> json(Response.Status.NOT_FOUND, "route")
            }
        } catch (_: Exception) { json(Response.Status.BAD_REQUEST, "request_invalid") }
    }

    private fun <T> onMain(action: () -> T): T = runBlocking {
        withTimeout(5000) { withContext(Dispatchers.Main) { check(accepting); action() } }
    }
    private fun json(status: Response.Status, code: String) = json(status, JSONObject().put("status", code))
    private fun json(status: Response.Status, value: JSONObject) = secure(newFixedLengthResponse(status, "application/json", value.toString()))
    private fun secure(response: Response): Response = response.apply {
        addHeader("Cache-Control", "no-store"); addHeader("X-Content-Type-Options", "nosniff")
        addHeader("Content-Security-Policy", "default-src 'self'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src 'self' blob:; frame-ancestors 'none'")
    }

    private class BoundedClients : AsyncRunner {
        private val clients = java.util.concurrent.ConcurrentHashMap.newKeySet<ClientHandler>()
        private val executor = java.util.concurrent.ThreadPoolExecutor(2, 4, 30, java.util.concurrent.TimeUnit.SECONDS,
            java.util.concurrent.ArrayBlockingQueue<Runnable>(8), java.util.concurrent.ThreadFactory { work ->
                Thread(work, "image-lan-client").apply { isDaemon = true }
            })
        override fun exec(client: ClientHandler) {
            clients.add(client)
            try { executor.execute(client) }
            catch (_: java.util.concurrent.RejectedExecutionException) { clients.remove(client); client.close() }
        }
        override fun closed(client: ClientHandler) { clients.remove(client) }
        override fun closeAll() {
            clients.toList().forEach { it.close() }; clients.clear(); executor.shutdownNow()
        }
    }

    companion object {
        private val PAGE = """<!doctype html><html lang="zh-CN"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Kiyori 本地生图</title><style>body{font:16px system-ui;max-width:720px;margin:32px auto;padding:0 20px;background:#15151b;color:#eee}input,select,textarea,button{box-sizing:border-box;font:inherit;border-radius:12px;padding:12px;margin:6px 0;width:100%;border:1px solid #686573;background:#25242e;color:inherit}button{background:#cbc1ff;color:#282044;cursor:pointer}textarea{min-height:100px}img{max-width:100%;border-radius:16px}label{display:block}#size{display:flex;gap:8px}</style>
<h1>Kiyori 本地生图</h1><p>手机保持在生图工作台前台。关闭局域网访问或离开应用会断开连接。</p>
<label>会话密钥<input id="key" type="password" autocomplete="off"></label><button id="connect">连接手机</button>
<label>模型<select id="model"></select></label><label>画面描述<textarea id="prompt"></textarea></label>
<label>负面描述<textarea id="negative"></textarea></label><div id="size"><label>宽<input id="width" type="number" value="1024"></label><label>高<input id="height" type="number" value="1024"></label><label>步数<input id="steps" type="number" value="4"></label></div>
<button id="generate">开始生成</button><button id="cancel">取消生成</button><p id="status" role="status">未连接</p><img id="image" alt="生成结果"><script>
const el=id=>document.getElementById(id);let models=[],poll=null,url=null;
async function api(path,body){const r=await fetch(path,{method:body?'POST':'GET',headers:{Authorization:'Bearer '+el('key').value,'Content-Type':'application/json'},body:body?JSON.stringify(body):undefined});if(!r.ok)throw Error('请求失败 '+r.status);return path.startsWith('/result/')?r.blob():r.json()}
function defaults(){const m=models.find(m=>m.id===el('model').value);if(m){el('width').value=m.width;el('height').value=m.height;el('steps').value=m.steps}}
el('model').onchange=defaults;el('connect').onclick=async()=>{try{models=(await api('/models')).models;el('model').replaceChildren(...models.map(m=>new Option(m.name,m.id)));defaults();el('status').textContent='已连接';if(poll)clearInterval(poll);poll=setInterval(async()=>{try{const s=await api('/status');el('status').textContent=s.error||s.phase+' '+s.completed+'/'+s.total;if(s.result&&el('image').dataset.id!==s.result){const blob=await api('/result/'+s.result);if(url)URL.revokeObjectURL(url);url=URL.createObjectURL(blob);el('image').src=url;el('image').dataset.id=s.result}}catch(e){el('status').textContent='连接中断，请返回手机工作台后重新连接';clearInterval(poll)}},2000)}catch(e){el('status').textContent=e.message}};
el('generate').onclick=async()=>{try{const m=models.find(m=>m.id===el('model').value);if(!m)throw Error('请先连接并选择模型');await api('/generate',{model_id:m.id,prompt:el('prompt').value,negative_prompt:el('negative').value,width:+el('width').value,height:+el('height').value,steps:+el('steps').value,cfg:m.cfg})}catch(e){el('status').textContent=e.message}};el('cancel').onclick=()=>api('/cancel',{}).catch(e=>el('status').textContent=e.message);
</script></html>"""
    }
}
