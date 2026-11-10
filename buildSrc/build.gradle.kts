import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `kotlin-dsl`
}

kotlin {
    jvmToolchain(27)
    // 编译器仍用最新 JDK；明确保留 JVM 17 字节码合同，避免内置 Kotlin 自动降到 JVM 26。
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(libs.asm.test.core)
    implementation(libs.asm.test.commons)
    testImplementation(libs.junit)
}

tasks.test {
    useJUnit()
    val windows = System.getProperty("os.name").lowercase().contains("windows")
    systemProperty("kiyori.test.python", rootProject.projectDir.parentFile.resolve(
        if (windows) ".venv/Scripts/python.exe" else ".venv/bin/python").absolutePath)
}
