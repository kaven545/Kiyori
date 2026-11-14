package io.legado.app.ui.widget.dialog

import android.annotation.SuppressLint
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy
import com.bumptech.glide.request.RequestOptions
import io.legado.app.R
import io.legado.app.base.BaseBottomSheetDialogFragment
import io.legado.app.databinding.DialogPhotoViewBinding
import io.legado.app.help.book.BookHelp
import io.legado.app.help.glide.ImageLoader
import io.legado.app.help.glide.OkHttpModelLoader
import io.legado.app.model.BookCover
import io.legado.app.model.ImageProvider
import io.legado.app.model.ReadBook
import io.legado.app.utils.ImageSaveUtils.saveBitmapToGallery
import io.legado.app.utils.toastOnUi
import io.legado.app.utils.viewbindingdelegate.viewBinding
import kotlinx.coroutines.launch

/**
 * 显示图片
 */
class PhotoDialog() : BaseBottomSheetDialogFragment(R.layout.dialog_photo_view) {

    constructor(src: String, sourceOrigin: String? = null, isBook: Boolean = false) : this() {
        arguments = Bundle().apply {
            putString("src", src)
            putString("sourceOrigin", sourceOrigin)
            putBoolean("isBook", isBook)
        }
    }

    override fun onStart() {
        super.onStart()
        val sheet = dialog
            ?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
        sheet?.layoutParams?.height = ViewGroup.LayoutParams.MATCH_PARENT
    }

    private val binding by viewBinding(DialogPhotoViewBinding::bind)
    private var saving = false

    @SuppressLint("CheckResult")
    override fun onFragmentCreated(view: View, savedInstanceState: Bundle?) {
        val arguments = arguments ?: return
        val src = arguments.getString("src") ?: return
        // 内存图片也必须保留保存入口；不能让缓存命中的提前返回跳过监听器。
        binding.photoView.setOnLongClickListener {
            saveCurrentImage()
            true
        }
        ImageProvider.get(src)?.let {
            binding.photoView.setImageBitmap(it)
            return
        }
        val file = ReadBook.book?.let { book ->
            BookHelp.getImage(book, src)
        }
        if (file?.exists() == true) {
            ImageLoader.load(requireContext(), file)
                .error(R.drawable.image_loading_error)
                .dontTransform()
                .downsample(DownsampleStrategy.NONE)
                .diskCacheStrategy(DiskCacheStrategy.NONE)
                .into(binding.photoView)
        } else {
            ImageLoader.load(requireContext(), src).apply {
                arguments.getString("sourceOrigin")?.let { sourceOrigin ->
                    apply(RequestOptions().set(OkHttpModelLoader.sourceOriginOption, sourceOrigin))
                }
            }.error(BookCover.defaultDrawable)
                .dontTransform()
                .downsample(DownsampleStrategy.NONE)
                .into(binding.photoView)
        }
    }

    private fun saveCurrentImage() {
        if (saving) return
        val drawable = binding.photoView.drawable ?: return
        val bitmap = (drawable as? BitmapDrawable)?.bitmap ?: return

        val context = requireContext().applicationContext
        val resources = resources
        saving = true
        // 压缩和 MediaStore 写入不占用 UI 线程，结果返回视图生命周期。
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val success = saveBitmapToGallery(context, bitmap)
                context.toastOnUi(resources.getString(
                    if (success) R.string.save_success else R.string.legado_md3_save_failed
                ))
            } finally {
                saving = false
            }
        }
    }

}
