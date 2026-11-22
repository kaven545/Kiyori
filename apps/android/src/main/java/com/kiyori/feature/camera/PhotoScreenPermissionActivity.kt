package com.kiyori.feature.camera

import android.media.projection.MediaProjectionManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

/** 系统拥有来源选择与授权界面；取消不会创建 projection，不重用授权 Intent。 */
class PhotoScreenPermissionActivity : ComponentActivity() {
    private val permission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        PhotoQuestionFloatingService.consent(this, result.resultCode, result.data); finish()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) permission.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
    }
}
