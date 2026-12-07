package com.kiyori.feature.documents

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

@Composable
internal fun DocumentOfficeImageDrawer(workspace: DocumentWorkspace, onDismiss: () -> Unit, onProblem: (String) -> Unit) {
    val palette = rememberDocumentOfficePalette()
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
    fun launchCamera() {
        workspace.prepareOfficeCamera()?.let { uri ->
            try { camera.launch(uri) }
            catch (_: android.content.ActivityNotFoundException) {
                workspace.finishOfficeCamera(false)
                onProblem("此设备没有可处理拍照的相机应用")
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else onProblem("相机权限未授予，可从相册或本地文件插入图片")
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        DocumentOfficeDrawerHeader(
            title = "添加图片",
            subtitle = "以原始内容嵌入当前光标位置",
            icon = Icons.Outlined.Image,
            palette = palette,
            onDismiss = onDismiss,
        )
        HorizontalDivider(color = palette.divider)
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(palette.panel)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ImageSourceButton("拍照", Icons.Outlined.PhotoCamera, palette, Modifier.weight(1f)) {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) launchCamera()
                    else permission.launch(Manifest.permission.CAMERA)
                }
                ImageSourceButton("系统相册", Icons.Outlined.PhotoLibrary, palette, Modifier.weight(1f)) {
                    gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                ImageSourceButton("本地文件", Icons.Outlined.FolderOpen, palette, Modifier.weight(1f)) {
                    local.launch(arrayOf("image/png", "image/jpeg", "image/webp"))
                }
            }
            Surface(shape = RoundedCornerShape(14.dp), color = palette.card, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("插入说明", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = palette.ink)
                    Text(
                        "• 支持 PNG、JPEG、WebP 格式，单张不超过 24 MiB / 2400 万像素。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryInk,
                    )
                    Text(
                        "• 图片将按原分辨率嵌入当前 Word 光标处，不压缩画质；如需恢复可使用撤销。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryInk,
                    )
                }
            }
        }
    }
}

@Composable
private fun ImageSourceButton(
    label: String,
    icon: ImageVector,
    palette: DocumentOfficePalette,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Surface(
        modifier = modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = palette.card,
    ) {
        Row(
            Modifier.padding(vertical = 14.dp, horizontal = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, Modifier.size(20.dp), tint = palette.accent)
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = palette.ink, maxLines = 1)
        }
    }
}
