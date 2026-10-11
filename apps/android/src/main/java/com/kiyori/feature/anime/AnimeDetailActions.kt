package com.kiyori.feature.anime

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.kiyori.ui.components.KiyoriTopBarIconButton
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable internal fun AnimeDetailActions(subject: AnimeSubject,run: AnimeRun,notice: (String) -> Unit) {
    val context = LocalContext.current
    var cover by remember(subject.id) { mutableStateOf<ByteArray?>(null) }
    var expanded by remember(subject.id) { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        val bytes = cover
        if(uri != null && bytes != null) run("保存番剧封面") {
            withContext(Dispatchers.IO) { requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).use { it.write(bytes) } }
            cover = null; notice("封面已保存")
        } else cover = null
    }
    Box {
        KiyoriTopBarIconButton({ expanded = true }) { Icon(Icons.Outlined.MoreVert,"番剧详情操作") }
        DropdownMenu(expanded,{ expanded = false }) {
        DropdownMenuItem(text = { Text("复制标题") },onClick = {
            expanded = false
            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("番剧标题",subject.name))
            notice("标题已复制")
        })
        DropdownMenuItem(text = { Text("外部打开") },onClick = { run("打开 Bangumi 条目") {
            expanded = false
            context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://bangumi.tv/subject/${subject.id}")))
        } })
        DropdownMenuItem(text = { Text("保存封面") },onClick = { run("准备番剧封面") {
            expanded = false
            val result = context.imageLoader.execute(ImageRequest.Builder(context).data(subject.cover).allowHardware(false).build())
            require(result is SuccessResult && result.drawable is BitmapDrawable) { "封面加载失败，请重试" }
            cover = withContext(Dispatchers.Default) {
                val bitmap = (result.drawable as BitmapDrawable).bitmap
                java.io.ByteArrayOutputStream().use { out ->
                    check(bitmap.compress(Bitmap.CompressFormat.PNG,100,out)) { "封面转换失败" }; out.toByteArray()
                }
            }
            val name = subject.name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"),"_").take(60)
            save.launch("$name-${subject.id}.png")
        } },enabled = subject.cover.isNotBlank())
        }
    }
}
