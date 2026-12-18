package com.kiyori.feature.chat.components

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.ScreenshotMonitor
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.ai.assistance.operit.R
import com.kiyori.data.skill.SkillRepository
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.integration.camera.launchPhotoAttachmentWorkbench
import com.kiyori.runtime.extensions.toolpkg.PackageManager as ToolPackageManager
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriLazyListScrollHandle
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.kiyoriIconColor
import kotlinx.coroutines.launch

/** 简约风格的附件选择器组件 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AttachmentSelectorPanel(
        visible: Boolean,
        onAttachImage: (String) -> Unit,
        onAttachFile: (String) -> Unit,
        onAttachScreenContent: () -> Unit,
        onAttachNotifications: () -> Unit = {},
        onAttachLocation: () -> Unit = {},
        onAttachMemory: () -> Unit = {},
        onAttachPackage: (String) -> Unit = {},
        photoChatId: String?,
        userQuery: String = "",
        externalCameraCaptureRequestId: Long? = null,
        onExternalCameraCaptureHandled: (Long) -> Unit = {},
        onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val coroutineScope = rememberCoroutineScope()
    val launchPhotoWorkbench = rememberPhotoWorkbenchLauncher(
        photoChatId = photoChatId,
        onDismiss = onDismiss,
    )

    LaunchedEffect(visible, externalCameraCaptureRequestId) {
        val requestId = externalCameraCaptureRequestId
        if (visible && requestId != null) {
            launchPhotoWorkbench()
            onExternalCameraCaptureHandled(requestId)
        }
    }

    var showPackageDialog by remember { mutableStateOf(false) }

    // 文件/图片选择器启动器
    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            coroutineScope.launch {
                uris.forEach { uri ->
                    getAttachmentSource(uri)?.let { path ->
                        onAttachImage(path)
                    }
                }
                onDismiss()
            }
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            coroutineScope.launch {
                uris.forEach { uri ->
                    getAttachmentSource(uri)?.let { path ->
                        onAttachFile(path)
                    }
                }
                onDismiss()
            }
        }
    }

    val reducedMotion = rememberKiyoriReducedMotion()

    // 附件选择面板 - 使用展开动画，从下方向上展开
    AnimatedVisibility(
            visible = visible,
            enter =
                    if (reducedMotion) {
                        fadeIn(animationSpec = KiyoriMotion.standardEffectsSpec(true))
                    } else {
                        expandVertically(
                                animationSpec = KiyoriMotion.standardEffectsSpec(false),
                                expandFrom = androidx.compose.ui.Alignment.Bottom
                        ) + fadeIn(animationSpec = KiyoriMotion.standardEffectsSpec(false))
                    },
            exit =
                    if (reducedMotion) {
                        fadeOut(animationSpec = KiyoriMotion.fastEffectsSpec(true))
                    } else {
                        shrinkVertically(
                                animationSpec = KiyoriMotion.fastEffectsSpec(false),
                                shrinkTowards = androidx.compose.ui.Alignment.Bottom
                        ) + fadeOut(animationSpec = KiyoriMotion.fastEffectsSpec(false))
                    }
    ) {
        Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 1.dp,
                shape = KiyoriUiShapes.sheet,
                modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
                // 顶部指示器
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    HorizontalDivider(
                            modifier =
                                    Modifier.width(32.dp)
                                            .height(3.dp)
                                            .clip(KiyoriUiShapes.pill),
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                val panelItems =
                        listOf(
                                AttachmentPanelItem(
                                        icon = Icons.Outlined.Image,
                                        label = localizedResources.getString(R.string.attachment_photo),
                                        onClick = { imagePickerLauncher.launch("image/*") }
                                ),
                                AttachmentPanelItem(
                                        icon = Icons.Outlined.PhotoCamera,
                                        label = localizedResources.getString(R.string.attachment_camera),
                                        onClick = launchPhotoWorkbench
                                ),
                                AttachmentPanelItem(
                                        icon = Icons.Outlined.Memory,
                                        label = localizedResources.getString(R.string.attachment_memory),
                                        onClick = {
                                            onAttachMemory()
                                            onDismiss()
                                        }
                                ),
                                AttachmentPanelItem(
                                        icon = Icons.Outlined.Description,
                                        label = localizedResources.getString(R.string.attachment_file),
                                        onClick = { filePickerLauncher.launch("*/*") }
                                ),
                                AttachmentPanelItem(
                                        icon = Icons.Outlined.ScreenshotMonitor,
                                        label = localizedResources.getString(R.string.attachment_screen_content),
                                        onClick = {
                                            onAttachScreenContent()
                                            onDismiss()
                                        }
                                ),
                                AttachmentPanelItem(
                                        icon = Icons.Outlined.Notifications,
                                        label = localizedResources.getString(R.string.attachment_notifications),
                                        onClick = {
                                            onAttachNotifications()
                                            onDismiss()
                                        }
                                ),
                                AttachmentPanelItem(
                                        icon = Icons.Outlined.LocationOn,
                                        label = localizedResources.getString(R.string.attachment_location),
                                        onClick = {
                                            onAttachLocation()
                                            onDismiss()
                                        }
                                ),
                                AttachmentPanelItem(
                                        icon = Icons.Outlined.AutoAwesome,
                                        label = localizedResources.getString(R.string.attachment_package),
                                        onClick = { showPackageDialog = true }
                                )
                        )

                val pages = panelItems.chunked(8).ifEmpty { listOf(emptyList()) }
                val pagerState = rememberPagerState(pageCount = { pages.size })

                HorizontalPager(state = pagerState, modifier = Modifier.fillMaxWidth()) { pageIndex ->
                    val pageItems = pages[pageIndex]
                    val paddedItems = pageItems + List(8 - pageItems.size) { null }

                    Column(modifier = Modifier.fillMaxWidth()) {
                        // 第一行选项
                        Row(
                                modifier =
                                        Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                                                .heightIn(min = 96.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                        ) {
                            paddedItems.take(4).forEach { item ->
                                if (item == null) {
                                    AttachmentOptionPlaceholder()
                                } else {
                                    AttachmentOption(
                                            icon = item.icon,
                                            label = item.label,
                                            onClick = item.onClick
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        // 第二行选项
                        Row(
                                modifier =
                                        Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                                                .heightIn(min = 96.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                        ) {
                            paddedItems.drop(4).take(4).forEach { item ->
                                if (item == null) {
                                    AttachmentOptionPlaceholder()
                                } else {
                                    AttachmentOption(
                                            icon = item.icon,
                                            label = item.label,
                                            onClick = item.onClick
                                    )
                                }
                            }
                        }
                    }
                }

                if (pages.size > 1) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(pages.size) { index ->
                            val selected = index == pagerState.currentPage
                            Box(
                                    modifier =
                                            Modifier.padding(horizontal = 4.dp)
                                                    .size(if (selected) 7.dp else 6.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                            if (selected)
                                                                MaterialTheme.colorScheme.primary
                                                            else
                                                                MaterialTheme.colorScheme.onSurface.copy(
                                                                        alpha = 0.2f
                                                                )
                                                    )
                            )
                        }
                    }
                }
            }
        }
    }

    // 包选择对话框
    PackageSelectorDialog(
        visible = showPackageDialog,
        onDismiss = { showPackageDialog = false },
        onPackageSelected = { packageName ->
            onAttachPackage(packageName)
            showPackageDialog = false
            onDismiss()
        }
    )
}
@Composable
fun AttachmentSelectorPopupPanel(
        visible: Boolean,
        onAttachImage: (String) -> Unit,
        onAttachFile: (String) -> Unit,
        onAttachScreenContent: () -> Unit,
        onAttachNotifications: () -> Unit = {},
        onAttachLocation: () -> Unit = {},
        onAttachMemory: () -> Unit = {},
        onAttachPackage: (String) -> Unit = {},
        photoChatId: String?,
        externalCameraCaptureRequestId: Long? = null,
        onExternalCameraCaptureHandled: (Long) -> Unit = {},
        onDismiss: () -> Unit
) {
    if (!visible) return

    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val coroutineScope = rememberCoroutineScope()
    val launchPhotoWorkbench = rememberPhotoWorkbenchLauncher(
            photoChatId = photoChatId,
            onDismiss = onDismiss,
    )

    LaunchedEffect(externalCameraCaptureRequestId) {
        val requestId = externalCameraCaptureRequestId
        if (requestId != null) {
            launchPhotoWorkbench()
            onExternalCameraCaptureHandled(requestId)
        }
    }

    var showPackageDialog by remember { mutableStateOf(false) }

    val imagePickerLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            coroutineScope.launch {
                uris.forEach { uri ->
                    getAttachmentSource(uri)?.let { path ->
                        onAttachImage(path)
                    }
                }
                onDismiss()
            }
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            coroutineScope.launch {
                uris.forEach { uri ->
                    getAttachmentSource(uri)?.let { path ->
                        onAttachFile(path)
                    }
                }
                onDismiss()
            }
        }
    }

    val panelItems =
            listOf(
                    AttachmentPanelItem(
                            icon = Icons.Outlined.Image,
                            label = localizedResources.getString(R.string.attachment_photo),
                            onClick = { imagePickerLauncher.launch("image/*") }
                    ),
                    AttachmentPanelItem(
                            icon = Icons.Outlined.PhotoCamera,
                            label = localizedResources.getString(R.string.attachment_camera),
                            onClick = launchPhotoWorkbench
                    ),
                    AttachmentPanelItem(
                            icon = Icons.Outlined.Memory,
                            label = localizedResources.getString(R.string.attachment_memory),
                            onClick = {
                                onAttachMemory()
                                onDismiss()
                            }
                    ),
                    AttachmentPanelItem(
                            icon = Icons.Outlined.Description,
                            label = localizedResources.getString(R.string.attachment_file),
                            onClick = { filePickerLauncher.launch("*/*") }
                    ),
                    AttachmentPanelItem(
                            icon = Icons.Outlined.ScreenshotMonitor,
                            label = localizedResources.getString(R.string.attachment_screen_content),
                            onClick = {
                                onAttachScreenContent()
                                onDismiss()
                            }
                    ),
                    AttachmentPanelItem(
                            icon = Icons.Outlined.Notifications,
                            label = localizedResources.getString(R.string.attachment_notifications),
                            onClick = {
                                onAttachNotifications()
                                onDismiss()
                            }
                    ),
                    AttachmentPanelItem(
                            icon = Icons.Outlined.LocationOn,
                            label = localizedResources.getString(R.string.attachment_location),
                            onClick = {
                                onAttachLocation()
                                onDismiss()
                            }
                    ),
                    AttachmentPanelItem(
                            icon = Icons.Outlined.AutoAwesome,
                            label = localizedResources.getString(R.string.attachment_package),
                            onClick = { showPackageDialog = true }
                    )
            )

    if (!showPackageDialog) {
        KiyoriModalBottomDrawer(
                onDismissRequest = onDismiss,
                partialVisibleFraction = 0.42f,
        ) { dismissDrawer ->
            KiyoriDrawerScaffold(
                    title = localizedResources.getString(R.string.input_drawer_attachment_title),
                    onClose = dismissDrawer,
                    compact = true,
            ) {
                val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val columns =
                        when {
                            maxWidth < 260.dp || fontScale >= 1.55f -> 2
                            maxWidth < 340.dp || fontScale >= 1.3f -> 3
                            else -> 4
                        }
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        panelItems.chunked(columns).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                rowItems.forEach { item ->
                                    val iconColors = com.kiyori.ui.components.kiyoriIconColors(item.icon)
                                    Surface(
                                        onClick = item.onClick,
                                        shape = KiyoriUiShapes.control,
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 4.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(40.dp)
                                                    .clip(KiyoriUiShapes.control)
                                                    .background(iconColors.container),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = item.icon,
                                                    contentDescription = item.label,
                                                    tint = iconColors.icon,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                            Text(
                                                text = item.label,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 2,
                                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                                repeat((columns - rowItems.size).coerceAtLeast(0)) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 包选择抽屉
    PackageSelectorDialog(
        visible = showPackageDialog,
        onDismiss = { showPackageDialog = false },
        onPackageSelected = { packageName ->
            onAttachPackage(packageName)
            showPackageDialog = false
            onDismiss()
        }
    )
}

private data class AttachmentPanelItem(
        val icon: ImageVector,
        val label: String,
        val onClick: () -> Unit
)

private enum class AttachmentPackageKind {
    PACKAGE,
    SKILL,
    MCP
}

private data class AttachmentPackageOption(
        val packageName: String,
        val title: String,
        val description: String,
        val kind: AttachmentPackageKind
)

@Composable
private fun rememberPhotoWorkbenchLauncher(
        photoChatId: String?,
        onDismiss: () -> Unit
): () -> Unit {
    val context = LocalContext.current
    val latestChatId by rememberUpdatedState(photoChatId)
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    // 直接启动工作台 Activity；不经过一次性组合状态，避免重组或重建时重复打开相机。
    return {
        launchPhotoAttachmentWorkbench(context, latestChatId)
        latestOnDismiss()
    }
}

private fun getAttachmentSource(uri: Uri): String? {
    return when (uri.scheme) {
        "file" -> uri.path
        "content" -> uri.toString()
        else -> null
    }
}

/** 简约的附件选项组件 */
@Composable
private fun AttachmentOption(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier =
                    Modifier.clickable(onClick = onClick)
                            .width(70.dp)
                            .padding(horizontal = 8.dp, vertical = 8.dp)
    ) {
        // 图标区域 - 改为圆角方形
        Box(
                modifier =
                        Modifier.size(56.dp)
                                .clip(KiyoriUiShapes.control)
                                .background(
                                        com.kiyori.ui.components.kiyoriIconColors(icon).container
                                ),
                contentAlignment = Alignment.Center
        ) {
            Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = kiyoriIconColor(icon),
                    modifier = Modifier.size(24.dp)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 标签
        Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AttachmentOptionPlaceholder() {
    Spacer(modifier = Modifier.width(70.dp).padding(horizontal = 8.dp, vertical = 8.dp))
}

/** 包选择对话框 */
@Composable
fun PackageSelectorDialog(
        visible: Boolean,
        onDismiss: () -> Unit,
        onPackageSelected: (String) -> Unit
) {
    if (!visible) return

    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val toolHandler = remember { AIToolHandler.getInstance(context.applicationContext) }
    val packageManager = remember {
        ToolPackageManager.getInstance(context.applicationContext, toolHandler)
    }
    val skillRepository = remember { SkillRepository.getInstance(context.applicationContext) }
    var packageOptions by remember { mutableStateOf<List<AttachmentPackageOption>>(emptyList()) }
    var searchQuery by remember { mutableStateOf("") }
    val filteredPackageOptions =
            remember(packageOptions, searchQuery) {
                val query = searchQuery.trim()
                if (query.isEmpty()) {
                    packageOptions
                } else {
                    packageOptions.filter { option ->
                        option.title.contains(query, ignoreCase = true) ||
                            option.packageName.contains(query, ignoreCase = true) ||
                            option.description.contains(query, ignoreCase = true)
                    }
                }
            }

    LaunchedEffect(visible) {
        if (visible) {
            searchQuery = ""
            packageOptions =
                buildAttachmentPackageOptions(
                    context = context.applicationContext,
                    packageManager = packageManager,
                    skillRepository = skillRepository
                )
        }
    }

    val listState = rememberLazyListState()
    KiyoriModalBottomDrawer(
            onDismissRequest = onDismiss,
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
                title = localizedResources.getString(R.string.attachment_package_select_title),
                onClose = dismissDrawer,
                scrollableContent = false,
                compact = true,
        ) {
            if (packageOptions.isEmpty()) {
                Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center,
                ) {
                    Text(
                            text = localizedResources.getString(R.string.attachment_package_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                KiyoriSearchField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        placeholder = {
                            Text(localizedResources.getString(R.string.attachment_package_search_placeholder))
                        },
                        leadingIcon = {
                            Icon(
                                    imageVector = Icons.Outlined.Search,
                                    contentDescription = localizedResources.getString(R.string.search),
                                    modifier = Modifier.size(18.dp),
                            )
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(
                                            imageVector = Icons.Outlined.Clear,
                                            contentDescription = localizedResources.getString(R.string.clear_search),
                                            modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
                Spacer(Modifier.height(4.dp))
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (filteredPackageOptions.isEmpty()) {
                        Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                    text = localizedResources.getString(R.string.attachment_package_search_empty),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            items(filteredPackageOptions, key = { "${it.kind.name}:${it.packageName}" }) { option ->
                                Surface(
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                                        shape = KiyoriUiShapes.control,
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        onClick = { onPackageSelected(option.packageName) },
                                ) {
                                    Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        val iconColors = com.kiyori.ui.components.kiyoriIconColors(Icons.Outlined.AutoAwesome)
                                        Box(
                                                modifier = Modifier
                                                        .size(36.dp)
                                                        .clip(KiyoriUiShapes.small)
                                                        .background(iconColors.container),
                                                contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                    imageVector = Icons.Outlined.AutoAwesome,
                                                    contentDescription = null,
                                                    tint = iconColors.icon,
                                                    modifier = Modifier.size(18.dp),
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                    text = option.title,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                    text = buildAttachmentPackageSubtitle(option),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        KiyoriLazyListScrollHandle(
                                listState = listState,
                                modifier = Modifier.fillMaxSize().padding(vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun buildAttachmentPackageOptions(
        context: Context,
        packageManager: ToolPackageManager,
        skillRepository: SkillRepository
): List<AttachmentPackageOption> {
    val options = linkedMapOf<String, AttachmentPackageOption>()

    packageManager.getAvailablePackages().toSortedMap().forEach { (packageName, toolPackage) ->
        if (packageManager.isToolPkgContainer(packageName)) {
            return@forEach
        }
        options.putIfAbsent(
                packageName,
                AttachmentPackageOption(
                        packageName = packageName,
                        title = toolPackage.displayName.resolve(context).ifBlank { packageName },
                        description = toolPackage.description.resolve(context),
                        kind = AttachmentPackageKind.PACKAGE
                )
        )
    }

    skillRepository.getAiVisibleSkillPackages().toSortedMap().forEach { (skillName, skillPackage) ->
        options.putIfAbsent(
                skillName,
                AttachmentPackageOption(
                        packageName = skillName,
                        title = skillName,
                        description = skillPackage.description,
                        kind = AttachmentPackageKind.SKILL
                )
        )
    }

    packageManager.getAvailableServerPackages().toSortedMap().forEach { (serverName, serverConfig) ->
        options.putIfAbsent(
                serverName,
                AttachmentPackageOption(
                        packageName = serverName,
                        title = serverConfig.name.ifBlank { serverName },
                        description = serverConfig.description,
                        kind = AttachmentPackageKind.MCP
                )
        )
    }

    return options.values.toList()
}

private fun buildAttachmentPackageSubtitle(option: AttachmentPackageOption): String {
    val typeLabel =
            when (option.kind) {
                AttachmentPackageKind.PACKAGE -> "包"
                AttachmentPackageKind.SKILL -> "技能"
                AttachmentPackageKind.MCP -> "MCP"
            }
    return if (option.description.isBlank()) {
        typeLabel
    } else {
        "$typeLabel · ${option.description}"
    }
}
