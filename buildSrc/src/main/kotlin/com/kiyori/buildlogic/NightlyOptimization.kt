package com.kiyori.buildlogic

/** 只供 Nightly 接线。产物名称和开关由同一选择决定，避免把实验包当成普通构建。 */
enum class NightlyOptimization(val minifyEnabled: Boolean, val apkName: String) {
    STANDARD(false, "app-nightly.apk"),
    R8_CHECK(true, "app-nightly-r8.apk");

    companion object {
        const val PROPERTY = "kiyori.nightly.r8"

        fun resolve(value: String?): NightlyOptimization =
            when (value) {
                null, "false" -> STANDARD
                "true" -> R8_CHECK
                else -> throw IllegalArgumentException("$PROPERTY must be true or false")
            }
    }
}
