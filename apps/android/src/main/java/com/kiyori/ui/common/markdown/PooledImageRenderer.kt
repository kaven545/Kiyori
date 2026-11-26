package com.kiyori.ui.common.markdown

import android.util.Base64
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.platform.storage.KiyoriPublicLocation
import com.kiyori.platform.storage.KiyoriStorageService
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.util.ImagePoolManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface PooledImageState {
    data object Loading : PooledImageState
    data object Unavailable : PooledImageState
    data object Invalid : PooledImageState
    data class Ready(val bytes: ByteArray, val mimeType: String) : PooledImageState
}

/** 仅消费图片池中的最终标准图；XML 不提供任意磁盘路径或额外网络地址。 */
@Composable
internal fun PooledImageRenderer(
    imageId: String,
    modifier: Modifier = Modifier,
    enableDialogs: Boolean = true,
) = key(imageId) {
    val state by produceState<PooledImageState>(PooledImageState.Loading, imageId) {
        value = withContext(Dispatchers.IO) {
            try {
                val image = ImagePoolManager.getImage(imageId)
                if (image == null) {
                    PooledImageState.Unavailable
                } else {
                    val bytes = Base64.decode(image.base64, Base64.DEFAULT)
                    if (bytes.isEmpty()) PooledImageState.Invalid
                    else PooledImageState.Ready(bytes, image.mimeType)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                KiyoriLogger.e("PooledImageRenderer", "图片池预览读取失败", failure)
                PooledImageState.Invalid
            }
        }
    }
    when (val loaded = state) {
        PooledImageState.Loading -> Box(
            modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
            contentAlignment = Alignment.Center,
        ) { CircularProgressIndicator() }
        PooledImageState.Unavailable -> Text(
            text = stringResource(R.string.image_expired),
            modifier = modifier,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PooledImageState.Invalid -> Text(
            text = stringResource(R.string.image_load_failed),
            modifier = modifier,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        is PooledImageState.Ready -> ImagePreview(
            imageModel = loaded.bytes,
            imageAlt = stringResource(R.string.image_block),
            modifier = modifier,
            enableDialogs = enableDialogs,
            saveImage = { context ->
                withContext(Dispatchers.IO) {
                    try {
                        // 保存与 AI 实际接收相同的编码字节，不重新压缩或伪装成 JPEG。
                        val extension = if (loaded.mimeType == "image/jpeg") "jpg" else "png"
                        KiyoriStorageService.getInstance(context).publicStore.write(
                            location = KiyoriPublicLocation.PICTURE_MARKDOWN,
                            requestedFileName = "chat_${imageId}.$extension",
                            mimeType = loaded.mimeType,
                        ) { output -> output.write(loaded.bytes) }
                        true
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        KiyoriLogger.e("PooledImageRenderer", "保存对话图片失败", failure)
                        false
                    }
                }
            },
        )
    }
}
