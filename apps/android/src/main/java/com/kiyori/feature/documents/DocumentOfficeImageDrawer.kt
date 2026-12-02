package com.kiyori.feature.documents

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

@Composable
internal fun DocumentOfficeImageDrawer(workspace: DocumentWorkspace, onDismiss: () -> Unit, onProblem: (String) -> Unit) {
    val context = LocalContext.current
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) { workspace.insertOfficeImage(uri); onDismiss() }
    }
    val local = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { workspace.insertOfficeImage(uri); onDismiss() }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        workspace.finishOfficeCamera(success)
        if (success) onDismiss()
    }
    fun launchCamera() { workspace.prepareOfficeCamera()?.let { uri ->
        try { camera.launch(uri) }
        catch (_: android.content.ActivityNotFoundException) { workspace.finishOfficeCamera(false); onProblem("此设备没有可处理拍照的相机应用") }
    } }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else onProblem("相机权限未授予，可从相册或本地文件插入图片")
    }
    Column(Modifier.fillMaxWidth().background(DocumentOfficePanel).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("添加图片", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = onDismiss) { Icon(Icons.Outlined.ExpandMore, "关闭图片面板") }
        }
        Surface(shape = RoundedCornerShape(14.dp), color = Color.White) {
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                OfficeBarAction("拍照", Icons.Outlined.PhotoCamera) {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) launchCamera()
                    else permission.launch(Manifest.permission.CAMERA)
                }
                OfficeBarAction("相册", Icons.Outlined.PhotoLibrary) { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                OfficeBarAction("本地图片", Icons.Outlined.FolderOpen) { local.launch(arrayOf("image/png", "image/jpeg", "image/webp")) }
            }
        }
        Text("图片以原始内容嵌入文档；支持 PNG、JPEG、WebP，单张不超过 24 MiB / 2400 万像素。",
            style = MaterialTheme.typography.bodySmall, color = Color(0xFF777B84))
    }
}
