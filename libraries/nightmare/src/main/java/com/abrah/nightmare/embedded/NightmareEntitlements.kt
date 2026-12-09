package com.abrah.nightmare.embedded

import android.content.Context
import android.net.Uri

/** Query the main-process owner immediately before admitting a new render. */
object NightmareEntitlements {
    private val workbenchRenderOperations = setOf(
        "canvas", "batch", "sample", "graph", "encode_text", "vae_decode",
        "upscale", "face edit", "ultrafix", "diagnose", "diagnose picture",
    )
    // Named harness commands can also run from OpService. Keep storage, model
    // management and backend controls available without admitting new inference.
    private val freeHarnessOperations = setOf(
        "start", "stop", "health", "api", "workflow_io", "save_image", "save_big",
        "plugin_dir", "plugin_zip", "upscalers", "upscaler_install", "lp_install",
        "models", "temp_clean", "thermal", "model_install", "model_delete", "model_use",
        "spillfill", "resolutions", "res_use", "aspect", "model_scan", "model_import", "model_import_uri",
        "results_list", "loras", "video_models", "video_install", "engine_sideload", "dit_gpu", "models_place",
        "segmenter_install", "pose_install", "interp_install", "wholebody_install", "detailer_install",
        "depth_install", "ip_install", "cn_install", "describe_install",
    )

    fun requiresModelAccess(operation: String): Boolean = operation in workbenchRenderOperations

    fun requiresHarnessAccess(operation: String): Boolean = operation !in freeHarnessOperations

    fun canRender(context: Context): Boolean = runCatching {
        val uri = Uri.parse("content://${context.packageName}.account.entitlement")
        context.contentResolver.call(uri, "require_entitlement", "toolbox.model", null)
            ?.getBoolean("allowed") == true
    }.getOrDefault(false)
}
