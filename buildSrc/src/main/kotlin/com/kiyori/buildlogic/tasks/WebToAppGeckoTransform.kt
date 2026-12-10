package com.kiyori.buildlogic.tasks

import org.gradle.api.artifacts.transform.*
import org.gradle.api.attributes.Attribute
import org.gradle.api.file.FileSystemLocation
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.*
import java.util.zip.*

/** 上游按需供应 Gecko native。只裁剪 Gecko AAR，不能全 APK 排除同名 NSS/Office 库。 */
@CacheableTransform
abstract class WebToAppGeckoTransform : TransformAction<TransformParameters.None> {
    @get:InputArtifact @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val inputArtifact: Provider<FileSystemLocation>
    override fun transform(outputs: TransformOutputs) {
        val input = inputArtifact.get().asFile
        require(input.name == "geckoview-arm64-v8a-142.0.20250827004350.aar") { "Unreviewed Gecko artifact: ${input.name}" }
        ZipFile(input).use { zip ->
            ZipOutputStream(outputs.file(input.name).outputStream()).use { output ->
                zip.entries().asSequence().filterNot { it.isDirectory || it.name.startsWith("jni/") || it.name == "assets/omni.ja" }
                    .sortedBy { it.name }.forEach { entry ->
                        output.putNextEntry(ZipEntry(entry.name).apply { time = 0L })
                        zip.getInputStream(entry).use { it.copyTo(output) }
                        output.closeEntry()
                    }
            }
        }
    }
    companion object { val attribute: Attribute<String> = Attribute.of("com.kiyori.webtoapp.gecko", String::class.java) }
}
