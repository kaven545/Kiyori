package io.legado.app.ui.book.read.sheet

import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy
import com.bumptech.glide.request.RequestOptions
import io.legado.app.R
import io.legado.app.help.book.BookHelp
import io.legado.app.help.glide.ImageLoader
import io.legado.app.help.glide.OkHttpModelLoader
import io.legado.app.model.BookCover
import io.legado.app.model.ImageProvider
import io.legado.app.model.ReadBook
import io.legado.app.ui.widget.components.modalBottomSheet.AppModalBottomSheet
import io.legado.app.ui.widget.image.PhotoView
import io.legado.app.utils.ImageSaveUtils.saveBitmapToGallery
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.launch

@Composable
fun PhotoSheet(
    show: Boolean,
    src: String,
    sourceOrigin: String? = null,
    onDismissRequest: () -> Unit,
) {
    val context = LocalContext.current
    val currentResources by rememberUpdatedState(LocalResources.current)
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }

    AppModalBottomSheet(
        show = show,
        onDismissRequest = onDismissRequest,
        title = stringResource(R.string.photo),
    ) {
        AndroidView(
            factory = { ctx ->
                PhotoView(ctx).apply {
                    // Try to load from ImageProvider first
                    val bitmap = ImageProvider.get(src)
                    if (bitmap != null) {
                        setImageBitmap(bitmap)
                    } else {
                        // Try to load from local file
                        val file = ReadBook.book?.let { book ->
                            BookHelp.getImage(book, src)
                        }
                        if (file?.exists() == true) {
                            ImageLoader.load(ctx, file)
                                .error(R.drawable.image_loading_error)
                                .dontTransform()
                                .downsample(DownsampleStrategy.NONE)
                                .diskCacheStrategy(DiskCacheStrategy.NONE)
                                .into(this)
                        } else {
                            // Load from URL
                            val request = ImageLoader.load(ctx, src).let { builder ->
                                sourceOrigin?.let { origin ->
                                    builder.apply(
                                        RequestOptions().set(
                                            OkHttpModelLoader.sourceOriginOption,
                                            origin
                                        )
                                    )
                                } ?: builder
                            }
                            request.error(BookCover.defaultDrawable)
                                .dontTransform()
                                .downsample(DownsampleStrategy.NONE)
                                .into(this)
                        }
                    }

                    // Long press to save
                    setOnLongClickListener {
                        if (saving) return@setOnLongClickListener true
                        val drawable = drawable
                        val bmp = (drawable as? BitmapDrawable)?.bitmap
                        if (bmp != null) {
                            saving = true
                            scope.launch {
                                try {
                                    val success = saveBitmapToGallery(context, bmp)
                                    context.toastOnUi(
                                        currentResources.getString(
                                            if (success) R.string.save_success else R.string.legado_md3_save_failed
                                        )
                                    )
                                } finally {
                                    saving = false
                                }
                            }
                        }
                        true
                    }
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 8.dp),
        )
    }
}
