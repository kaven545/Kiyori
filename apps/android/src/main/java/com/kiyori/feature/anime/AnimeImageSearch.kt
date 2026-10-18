package com.kiyori.feature.anime

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kiyori.runtime.player.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

@Composable internal fun AnimeImageSearch(network: AnimeNetwork,run: AnimeRun,onKeyword: (String) -> Unit) {
    val context = LocalContext.current
    var imageUrl by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var searched by remember { mutableStateOf(false) }
    fun parse(raw: String) {
        val json = JSONObject(raw)
        require(json.optString("error").isBlank()) { json.optString("error") }
        results = json.optJSONArray("result").animeObjects()
        searched = true
    }
    val chooseImage = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri != null) run("识别图片中的番剧") {
            results = emptyList(); searched = false
            val bytes = withContext(Dispatchers.IO) { requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                val output = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192)
                while(true) { currentCoroutineContext().ensureActive(); val count = input.read(buffer); if(count < 0) break; require(output.size()+count <= 10*1024*1024) { "图片超过 10 MB" }; output.write(buffer,0,count) }
                require(output.size() > 0) { "图片为空，请重新选择" }
                output.toByteArray()
            } }
            val mime = context.contentResolver.getType(uri)?.takeIf { it.startsWith("image/") } ?: "image/jpeg"
            parse(network.execute(Request.Builder().url("https://api.trace.moe/search?anilistInfo=2")
                .post(bytes.toRequestBody(mime.toMediaType())).build()))
        }
    }
    LazyColumn(Modifier.fillMaxSize(),contentPadding = PaddingValues(16.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { AnimePanel("动画截图","提交的图片会发送至 trace.moe 识别服务，结果可预览片段或继续搜索。") {
            Button({ chooseImage.launch(arrayOf("image/*")) },Modifier.fillMaxWidth()) { Text("选择截图并识别") }
        } }
        item { AnimePanel("图片网址") {
            AnimeSearchBox(imageUrl,{ imageUrl = it },"图片 HTTP(S) 地址",keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri,autoCorrectEnabled = false))
            OutlinedButton({ run("按图片网址识别") {
            results = emptyList(); searched = false
            val url = "https://api.trace.moe/search".toHttpUrl().newBuilder().addQueryParameter("anilistInfo","2")
                .addQueryParameter("url",animeUrl(imageUrl)).build()
            parse(network.get(url.toString()))
        } },Modifier.fillMaxWidth(),enabled = imageUrl.isNotBlank()) { Text("识别图片网址") }
        } }
        if(results.isNotEmpty()) item { Text("识别结果 · ${results.size} 条",style = MaterialTheme.typography.titleSmall) }
        if(searched && results.isEmpty()) item { AnimePanel("未找到匹配番剧","请尝试无遮挡的动画原始截图，避免黑边、拼图和大面积字幕。") {} }
        items(results.indices.toList(),key = { it }) { index ->
            val result = results[index]
            val anilist = result.optJSONObject("anilist")
            val title = anilist?.optJSONObject("title")?.let { it.optString("native").ifBlank { it.optString("romaji") } }
                .orEmpty().ifBlank { result.optString("filename") }
            Surface(shape = MaterialTheme.shapes.medium,color = MaterialTheme.colorScheme.surfaceContainerLow) { Column(Modifier.padding(12.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AsyncImage(result.optString("image"),title,Modifier.fillMaxWidth().aspectRatio(16f/9f))
                Text(title,style = MaterialTheme.typography.titleMedium)
                Text("相似度 ${(result.optDouble("similarity",0.0)*100).toInt()}% · 第 ${result.opt("episode")} 集 · ${result.optDouble("from",0.0).toInt()} 秒")
                FlowRow(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton({ onKeyword(title) }) { Text("搜索此番剧") }
                    if(result.optString("video").isNotBlank()) TextButton({ run("打开识别片段") {
                        val request = PlayerMediaRequest("anime-preview-${System.nanoTime()}",animeUrl(result.getString("video")),title,
                            source = PlayerMediaSource.ANIME,persistPlaybackHistory = false,originalSourceType = "trace.moe")
                        PlayerSession.getInstance(context).openQueue(listOf(request),0,PlayerPresentation.FULLSCREEN_PLAYER)
                        PlayerSession.getInstance(context).requestFullscreenActivityLaunchWhenReady()
                    } }) { Text("预览片段") }
                }
            } }
        }
    }
}
