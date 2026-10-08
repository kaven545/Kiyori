package com.kiyori.runtime.avatar.impl.factory

import androidx.compose.runtime.Composable
import com.kiyori.runtime.avatar.common.control.AvatarController
import com.kiyori.runtime.avatar.common.factory.AvatarControllerFactory
import com.kiyori.runtime.avatar.common.model.AvatarModel
import com.kiyori.runtime.avatar.common.model.AvatarType
import com.kiyori.runtime.avatar.common.model.ISkeletalAvatarModel
import com.kiyori.runtime.avatar.impl.dragonbones.control.rememberDragonBonesAvatarController
import com.kiyori.runtime.avatar.impl.fbx.control.rememberFbxAvatarController
import com.kiyori.runtime.avatar.impl.fbx.model.FbxAvatarModel
import com.kiyori.runtime.avatar.impl.gltf.control.rememberGltfAvatarController
import com.kiyori.runtime.avatar.impl.gltf.model.GltfAvatarModel
import com.kiyori.runtime.avatar.impl.mmd.control.rememberMmdAvatarController
import com.kiyori.runtime.avatar.impl.mmd.model.MmdAvatarModel
import com.kiyori.runtime.avatar.impl.mp4.control.rememberMp4AvatarController
import com.kiyori.runtime.avatar.impl.mp4.model.Mp4AvatarModel
import com.kiyori.runtime.avatar.impl.webp.control.rememberWebPAvatarController
import com.kiyori.runtime.avatar.impl.webp.model.WebPAvatarModel

class AvatarControllerFactoryImpl : AvatarControllerFactory {

    @Composable
    override fun createController(model: AvatarModel): AvatarController? {
        return when (model.type) {
            AvatarType.DRAGONBONES -> {
                val skeletalModel = model as? ISkeletalAvatarModel
                if (skeletalModel != null) {
                    rememberDragonBonesAvatarController()
                } else {
                    null
                }
            }
            AvatarType.WEBP -> {
                val webpModel = model as? WebPAvatarModel
                if (webpModel != null) {
                    rememberWebPAvatarController(webpModel)
                } else {
                    null
                }
            }
            AvatarType.MP4 -> {
                val mp4Model = model as? Mp4AvatarModel
                if (mp4Model != null) {
                    rememberMp4AvatarController(mp4Model)
                } else {
                    null
                }
            }
            AvatarType.MMD -> {
                val mmdModel = model as? MmdAvatarModel
                if (mmdModel != null) {
                    rememberMmdAvatarController(mmdModel)
                } else {
                    null
                }
            }
            AvatarType.GLTF -> {
                val gltfModel = model as? GltfAvatarModel
                if (gltfModel != null) {
                    rememberGltfAvatarController(gltfModel)
                } else {
                    null
                }
            }
            AvatarType.FBX -> {
                val fbxModel = model as? FbxAvatarModel
                if (fbxModel != null) {
                    rememberFbxAvatarController(fbxModel)
                } else {
                    null
                }
            }
        }
    }

    override fun canCreateController(model: AvatarModel): Boolean {
        return when (model.type) {
            AvatarType.DRAGONBONES -> model is ISkeletalAvatarModel
            AvatarType.WEBP -> model is WebPAvatarModel
            AvatarType.MP4 -> model is Mp4AvatarModel
            AvatarType.MMD -> model is MmdAvatarModel
            AvatarType.GLTF -> model is GltfAvatarModel
            AvatarType.FBX -> model is FbxAvatarModel
        }
    }

    override val supportedTypes: List<String>
        get() = listOf(
            AvatarType.DRAGONBONES.name,
            AvatarType.WEBP.name,
            AvatarType.MP4.name,
            AvatarType.MMD.name,
            AvatarType.GLTF.name,
            AvatarType.FBX.name
        )
}
