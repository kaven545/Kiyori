package com.abrah.nightmare.embedded

import com.abrah.nightmare.ModelCatalog
import com.abrah.nightmare.ModelSpec
import com.abrah.nightmare.ui.ModelRow
import java.util.Locale

/** native 是启动默认值，不能把可变 DiT 的 1024 起点描述成模型的固定能力。这里只投影，不改请求。 */
fun modelResolutionLabel(spec: ModelSpec): String = when {
    spec.isDit && !spec.fixedSizes -> "最高 ${ModelCatalog.DIT_MAX} × ${ModelCatalog.DIT_MAX} · 可变"
    spec.resolutions.size > 1 -> "${spec.native.width} × ${spec.native.height} 等 ${spec.resolutions.size} 种"
    else -> "${spec.native.width} × ${spec.native.height}"
}

fun installedModelDetails(row: ModelRow): String = modelResolutionLabel(row.spec) + " · " +
    if (row.onDisk > 0) String.format(Locale.ROOT, "%.2f GiB", row.onDisk / (1024.0 * 1024 * 1024))
    else "大小未知"
