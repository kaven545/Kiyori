plugins {
    alias(libs.plugins.android.library)
}

// 仅承载混合入口 Manifest/Flutter 依赖；实际适配源码在 app Debug 中消费宿主 owner。
android {
    namespace = "com.kiyori.embedding"
    compileSdk = 37
    defaultConfig { minSdk = 26 }
}

dependencies {
    api(project(":flutter"))
}
