package com.kiyori.design.theme

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.Normalizer
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 声明式主题包安全校验器与本地原子存储库（对齐 dsh-Go `theme_pack_validator.dart` + `theme_library.dart`）：
 * - 严格按流式读取上限约束 ZIP 条目，防止 ZIP 炸弹、路径穿越、扩展名伪装与超大解码内存；
 * - 唯一 `theme.json`（位于顶层或单一顶层目录内），拒绝未引用可执行文件与别名冲突；
 * - 先在 `.staging-*` 校验落盘再原子切换目录，失败保持当前已应用主题丝毫不变并给出可读诊断。
 */
object KiyoriThemePackLimits {
    const val THEME_JSON_BYTE_CAP: Int = 128 * 1024
    const val IMAGE_BYTE_CAP: Int = 8 * 1024 * 1024
    const val FONT_BYTE_CAP: Int = 16 * 1024 * 1024
    const val TOTAL_ASSET_BYTE_CAP: Int = 32 * 1024 * 1024
    const val ARCHIVE_MAX_ENTRIES: Int = 64
    const val IMAGE_SIDE_CAP: Int = 4096
    const val IMAGE_DECODED_CAP: Long = 16L * 1024L * 1024L
}

class KiyoriThemePackValidationException(
    val code: String,
    val detail: String? = null,
) : IllegalArgumentException("ThemePackValidationException($code${detail?.let { ": $it" } ?: ""})")

data class KiyoriValidatedThemePack(
    val pack: KiyoriThemePack,
    val normalizedJson: String,
    val assets: Map<String, ByteArray>,
)

object KiyoriThemePackValidator {
    private val strictJson = Json { ignoreUnknownKeys = false }

    /** 校验完整 ZIP 主题包字节流。 */
    fun validateZipBytes(zipBytes: ByteArray): KiyoriValidatedThemePack =
        validateZipStream(ByteArrayInputStream(zipBytes))

    /** 按流式上限校验 ZIP 主题包，绝不无界解压。 */
    fun validateZipStream(input: InputStream): KiyoriValidatedThemePack {
        val entries = linkedMapOf<String, ByteArray>()
        var totalReadBytes = 0L
        val hardTotalCap = (KiyoriThemePackLimits.TOTAL_ASSET_BYTE_CAP + KiyoriThemePackLimits.THEME_JSON_BYTE_CAP).toLong()

        ZipInputStream(input).use { zis ->
            var entryCount = 0
            while (true) {
                val entry = zis.nextEntry ?: break
                entryCount += 1
                need(entryCount <= KiyoriThemePackLimits.ARCHIVE_MAX_ENTRIES, "archive-too-many-entries")
                if (entry.isDirectory) {
                    zis.closeEntry()
                    continue
                }
                val normalizedPath = normalizeArchiveEntryPath(entry.name)
                need(normalizedPath != null, "archive-unsafe-path", entry.name)
                need(normalizedPath !in entries, "archive-duplicate-entry", normalizedPath)

                val lower = normalizedPath!!.lowercase(Locale.ROOT)
                val perEntryCap = when {
                    lower.endsWith("theme.json") -> KiyoriThemePackLimits.THEME_JSON_BYTE_CAP
                    KiyoriThemePack.ALLOWED_FONT_EXTENSIONS.any(lower::endsWith) -> KiyoriThemePackLimits.FONT_BYTE_CAP
                    KiyoriThemePack.ALLOWED_IMAGE_EXTENSIONS.any(lower::endsWith) -> KiyoriThemePackLimits.IMAGE_BYTE_CAP
                    else -> throw KiyoriThemePackValidationException("archive-unsupported-file", normalizedPath)
                }
                val remaining = (hardTotalCap - totalReadBytes).coerceAtLeast(0L)
                val cap = minOf(perEntryCap.toLong(), remaining).toInt()
                val bytes = readBounded(zis, cap, normalizedPath)
                totalReadBytes += bytes.size
                entries[normalizedPath] = bytes
                zis.closeEntry()
            }
        }

        val manifestPaths = entries.keys.filter { path ->
            path == "theme.json" || (path.endsWith("/theme.json") && path.count { it == '/' } == 1)
        }
        need(manifestPaths.size == 1, "archive-theme-count", "found=${manifestPaths.size}")
        val manifestPath = manifestPaths.single()
        val prefix = manifestPath.removeSuffix("theme.json")
        val jsonBytes = entries.getValue(manifestPath)
        val rawJsonText = runCatching { jsonBytes.toString(Charsets.UTF_8) }
            .getOrElse { throw KiyoriThemePackValidationException("theme-json-utf8") }

        val root = runCatching { strictJson.parseToJsonElement(rawJsonText) }
            .getOrElse { throw KiyoriThemePackValidationException("theme-json-syntax", it.message) }
        val rootObj = root as? JsonObject
            ?: throw KiyoriThemePackValidationException("theme-json-object")

        val pack = runCatching { KiyoriThemePack.parseJsonObject(rootObj) }
            .getOrElse { throw KiyoriThemePackValidationException("theme-schema", it.message) }

        val referenced = pack.referencedImages + pack.referencedFonts
        val assets = linkedMapOf<String, ByteArray>()
        for (name in referenced) {
            val fullPath = "$prefix$name"
            val bytes = entries[fullPath]
                ?: throw KiyoriThemePackValidationException("theme-asset-missing", name)
            assets[name] = bytes
        }

        return validateParts(pack, assets)
    }

    /** 校验单个 `theme.json` 文本（无附件资源）。 */
    fun validateStandaloneJson(rawJson: String): KiyoriValidatedThemePack {
        val bytes = rawJson.toByteArray(Charsets.UTF_8)
        need(bytes.size <= KiyoriThemePackLimits.THEME_JSON_BYTE_CAP, "theme-size")
        val root = runCatching { strictJson.parseToJsonElement(rawJson) }
            .getOrElse { throw KiyoriThemePackValidationException("theme-json-syntax", it.message) }
        val rootObj = root as? JsonObject
            ?: throw KiyoriThemePackValidationException("theme-json-object")
        val pack = runCatching { KiyoriThemePack.parseJsonObject(rootObj) }
            .getOrElse { throw KiyoriThemePackValidationException("theme-schema", it.message) }
        return validateParts(pack, emptyMap())
    }

    fun validateParts(
        pack: KiyoriThemePack,
        assets: Map<String, ByteArray>,
    ): KiyoriValidatedThemePack {
        val referencedImages = pack.referencedImages
        val referencedFonts = pack.referencedFonts
        val allReferenced = referencedImages + referencedFonts

        val aliases = hashSetOf<String>()
        for (name in allReferenced) {
            val alias = canonicalAssetAlias(name)
            need(aliases.add(alias), "theme-asset-alias", name)
        }

        val kept = linkedMapOf<String, ByteArray>()
        var totalAssetBytes = 0L

        for (name in referencedImages) {
            val data = assets[name] ?: throw KiyoriThemePackValidationException("theme-asset-missing", name)
            need(data.isNotEmpty() && data.size <= KiyoriThemePackLimits.IMAGE_BYTE_CAP, "theme-asset-too-large", name)
            totalAssetBytes += data.size
            need(totalAssetBytes <= KiyoriThemePackLimits.TOTAL_ASSET_BYTE_CAP, "theme-asset-total-size")
            need(imageHeaderMatches(name, data), "theme-image-header", name)
            val dims = parseImageDimensions(name, data)
                ?: throw KiyoriThemePackValidationException("theme-image-dimensions", name)
            need(withinImageCaps(dims.first, dims.second), "theme-image-dimensions", "${dims.first}x${dims.second}")
            kept[name] = data
        }

        for (name in referencedFonts) {
            val data = assets[name] ?: throw KiyoriThemePackValidationException("theme-asset-missing", name)
            need(data.isNotEmpty() && data.size <= KiyoriThemePackLimits.FONT_BYTE_CAP, "theme-asset-too-large", name)
            totalAssetBytes += data.size
            need(totalAssetBytes <= KiyoriThemePackLimits.TOTAL_ASSET_BYTE_CAP, "theme-asset-total-size")
            need(isValidFontBytes(data), "theme-font-invalid", name)
            kept[name] = data
        }

        val normalizedJson = pack.toPrettyJson()
        need(normalizedJson.toByteArray(Charsets.UTF_8).size <= KiyoriThemePackLimits.THEME_JSON_BYTE_CAP, "theme-size")
        return KiyoriValidatedThemePack(pack = pack, normalizedJson = normalizedJson, assets = kept.toMap())
    }

    /** 将任意主题包导出为展开 `extends` 后的标准 ZIP 字节数组。 */
    fun exportToZipBytes(pack: KiyoriThemePack, assets: Map<String, ByteArray> = emptyMap()): ByteArray {
        val validated = validateParts(pack, assets)
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            zos.putNextEntry(ZipEntry("theme.json"))
            zos.write(validated.normalizedJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            validated.assets.forEach { (name, data) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    internal fun normalizeArchiveEntryPath(raw: String): String? {
        val cleaned = raw.replace('\\', '/').trimStart('/')
        if (cleaned.isEmpty() || cleaned.contains('\u0000')) return null
        val segments = cleaned.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) return null
        if (segments.size > 2) return null
        return cleaned
    }

    internal fun canonicalAssetAlias(name: String): String =
        Normalizer.normalize(name, Normalizer.Form.NFKC).lowercase(Locale.ROOT)

    internal fun isValidFontBytes(bytes: ByteArray): Boolean {
        if (bytes.size < 12 || bytes.size > KiyoriThemePackLimits.FONT_BYTE_CAP) return false
        val isTtf = bytes[0] == 0x00.toByte() && bytes[1] == 0x01.toByte() &&
            bytes[2] == 0x00.toByte() && bytes[3] == 0x00.toByte()
        if (isTtf) return true
        val tag = String(bytes, 0, 4, Charsets.US_ASCII)
        return tag == "OTTO" || tag == "true"
    }

    internal fun imageHeaderMatches(name: String, bytes: ByteArray): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return when {
            lower.endsWith(".png") -> bytes.size >= 8 &&
                bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() &&
                bytes[4] == 0x0D.toByte() && bytes[5] == 0x0A.toByte() &&
                bytes[6] == 0x1A.toByte() && bytes[7] == 0x0A.toByte()
            lower.endsWith(".webp") -> bytes.size >= 12 &&
                String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP"
            lower.endsWith(".gif") -> bytes.size >= 6 &&
                (String(bytes, 0, 6, Charsets.US_ASCII) == "GIF87a" ||
                    String(bytes, 0, 6, Charsets.US_ASCII) == "GIF89a")
            else -> false
        }
    }

    internal fun parseImageDimensions(name: String, bytes: ByteArray): Pair<Int, Int>? {
        val lower = name.lowercase(Locale.ROOT)
        return when {
            lower.endsWith(".png") -> {
                if (bytes.size < 24) return null
                if (String(bytes, 12, 4, Charsets.US_ASCII) != "IHDR") return null
                val bb = ByteBuffer.wrap(bytes, 16, 8).order(ByteOrder.BIG_ENDIAN)
                bb.int to bb.int
            }
            lower.endsWith(".gif") -> {
                if (bytes.size < 10) return null
                val w = (bytes[6].toInt() and 0xFF) or ((bytes[7].toInt() and 0xFF) shl 8)
                val h = (bytes[8].toInt() and 0xFF) or ((bytes[9].toInt() and 0xFF) shl 8)
                w to h
            }
            lower.endsWith(".webp") -> parseWebpDimensions(bytes)
            else -> null
        }
    }

    private fun parseWebpDimensions(bytes: ByteArray): Pair<Int, Int>? {
        if (bytes.size < 30) return null
        fun le16(at: Int): Int = (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8)
        fun le24(at: Int): Int = le16(at) or ((bytes[at + 2].toInt() and 0xFF) shl 16)
        val chunk = String(bytes, 12, 4, Charsets.US_ASCII)
        return when (chunk) {
            "VP8X" -> (le24(24) + 1) to (le24(27) + 1)
            "VP8 " -> (le16(26) and 0x3FFF) to (le16(28) and 0x3FFF)
            "VP8L" -> {
                val bits = le16(21) or (le16(23) shl 16)
                ((bits and 0x3FFF) + 1) to (((bits ushr 14) and 0x3FFF) + 1)
            }
            else -> null
        }
    }

    private fun withinImageCaps(w: Int, h: Int): Boolean =
        w in 1..KiyoriThemePackLimits.IMAGE_SIDE_CAP &&
            h in 1..KiyoriThemePackLimits.IMAGE_SIDE_CAP &&
            w.toLong() * h.toLong() * 4L <= KiyoriThemePackLimits.IMAGE_DECODED_CAP

    private fun readBounded(stream: InputStream, maxBytes: Int, path: String): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val read = stream.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                throw KiyoriThemePackValidationException("theme-asset-too-large", path)
            }
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    private fun need(condition: Boolean, code: String, detail: String? = null) {
        if (!condition) throw KiyoriThemePackValidationException(code, detail)
    }
}

/**
 * 本地自定义主题包原子存储仓库：保存在 `<filesDir>/kiyori_theme_packs/user-<id>/`。
 * 支持原子导入、保存编辑副本、删除清理及无损导出，绝不影响共享资源或已应用主题的完整性。
 */
class KiyoriThemePackLibrary(
    private val rootDir: File,
) {
    private val lock = Any()

    fun listUserPacks(): List<KiyoriThemePack> = synchronized(lock) {
        tidyTransientDirs()
        if (!rootDir.exists()) return emptyList()
        val dirs = rootDir.listFiles { file ->
            file.isDirectory && file.name.startsWith(KiyoriThemePack.USER_THEME_PREFIX)
        }?.sortedBy { File(it, "theme.json").lastModified() }.orEmpty()
        dirs.mapNotNull { dir -> loadFromFolder(dir) }
    }

    fun resolveById(id: String?): KiyoriThemePack? {
        if (id.isNullOrBlank()) return null
        KiyoriThemePack.builtInById(id)?.let { return it }
        if (!KiyoriThemePack.isUserThemeId(id)) return null
        return synchronized(lock) {
            val dir = File(rootDir, id)
            if (!dir.isDirectory) null else loadFromFolder(dir)
        }
    }

    /** 从 ZIP 字节流校验并原子安装主题包；返回安装后的本地 [KiyoriThemePack]（id 带 `user-` 前缀）。 */
    fun installZipBytes(
        zipBytes: ByteArray,
        replaceExisting: Boolean = false,
    ): KiyoriThemePack = synchronized(lock) {
        val validated = KiyoriThemePackValidator.validateZipBytes(zipBytes)
        installValidated(validated, replaceExisting = replaceExisting)
    }

    /** 保存新建或编辑后的自定义主题包（自动携带原有未改动资源）。 */
    fun saveCustomPack(
        pack: KiyoriThemePack,
        assets: Map<String, ByteArray> = emptyMap(),
        replaceExisting: Boolean = true,
    ): KiyoriThemePack = synchronized(lock) {
        val publicId = KiyoriThemePack.publicThemeIdFor(pack.id)
        if (!KiyoriThemePack.isValidThemeId(publicId)) {
            throw KiyoriThemePackValidationException("theme-schema", "invalid id: $publicId")
        }
        val mergedAssets = linkedMapOf<String, ByteArray>()
        mergedAssets.putAll(assets)
        val sourceDirs = listOfNotNull(
            pack.folderPath?.let(::File),
            File(rootDir, KiyoriThemePack.userThemeIdFor(publicId)).takeIf { replaceExisting && it.isDirectory },
        )
        for (name in pack.referencedImages + pack.referencedFonts) {
            if (name in mergedAssets) continue
            for (dir in sourceDirs) {
                val candidate = File(dir, name)
                if (candidate.isFile) {
                    mergedAssets[name] = candidate.readBytes()
                    break
                }
            }
        }
        val validated = KiyoriThemePackValidator.validateParts(pack.copy(id = publicId, builtIn = false), mergedAssets)
        installValidated(validated, replaceExisting = replaceExisting)
    }

    /** 导出内置或本地主题包为可分享的标准 ZIP 字节数组。 */
    fun exportPackZipBytes(pack: KiyoriThemePack): ByteArray = synchronized(lock) {
        val assets = linkedMapOf<String, ByteArray>()
        val folder = pack.folderPath?.let(::File)
        if (folder != null && folder.isDirectory) {
            for (name in pack.referencedImages + pack.referencedFonts) {
                val f = File(folder, name)
                if (f.isFile) assets[name] = f.readBytes()
            }
        }
        KiyoriThemePackValidator.exportToZipBytes(pack, assets)
    }

    /** 安全删除用户本地主题包（拒绝删除内置主题或越界目录）。 */
    fun deleteUserPack(localId: String): Boolean = synchronized(lock) {
        if (!KiyoriThemePack.isUserThemeId(localId)) return false
        val publicId = KiyoriThemePack.publicThemeIdFor(localId)
        if (!KiyoriThemePack.isValidThemeId(publicId)) return false
        val target = File(rootDir, localId)
        if (!target.exists() || target.parentFile?.canonicalPath != rootDir.canonicalPath) return false
        target.deleteRecursively()
    }

    private fun installValidated(
        validated: KiyoriValidatedThemePack,
        replaceExisting: Boolean,
    ): KiyoriThemePack {
        rootDir.mkdirs()
        tidyTransientDirs()
        val publicId = KiyoriThemePack.publicThemeIdFor(validated.pack.id)
        val localId = KiyoriThemePack.userThemeIdFor(publicId)
        val liveDir = File(rootDir, localId)
        if (!replaceExisting && liveDir.exists()) {
            throw KiyoriThemePackValidationException("theme-exists", publicId)
        }
        val stamp = System.nanoTime()
        val stagingDir = File(rootDir, ".staging-$stamp")
        val backupDir = File(rootDir, ".old-$stamp-$localId")
        try {
            stagingDir.mkdirs()
            validated.assets.forEach { (name, data) ->
                File(stagingDir, name).writeBytes(data)
            }
            File(stagingDir, "theme.json").writeText(validated.normalizedJson, Charsets.UTF_8)
            val replaced = liveDir.exists()
            if (replaced && !liveDir.renameTo(backupDir)) {
                throw KiyoriThemePackValidationException("theme-storage", "backup rename failed")
            }
            if (!stagingDir.renameTo(liveDir)) {
                if (replaced) backupDir.renameTo(liveDir)
                throw KiyoriThemePackValidationException("theme-storage", "atomic publish failed")
            }
            if (replaced) backupDir.deleteRecursively()
            return loadFromFolder(liveDir)
                ?: throw KiyoriThemePackValidationException("theme-storage", "reload failed")
        } finally {
            if (stagingDir.exists()) stagingDir.deleteRecursively()
        }
    }

    private fun loadFromFolder(dir: File): KiyoriThemePack? {
        val manifest = File(dir, "theme.json")
        if (!manifest.isFile) return null
        return runCatching {
            val validated = KiyoriThemePackValidator.validateStandaloneJson(manifest.readText(Charsets.UTF_8))
            validated.pack.copy(
                id = dir.name,
                builtIn = false,
                folderPath = dir.absolutePath,
                assetRevision = (manifest.lastModified() and 0x7FFFFFFFL).toInt(),
            )
        }.getOrNull()
    }

    private fun tidyTransientDirs() {
        if (!rootDir.isDirectory) return
        rootDir.listFiles()?.forEach { child ->
            if (child.isDirectory && (child.name.startsWith(".staging-") || child.name.startsWith(".old-"))) {
                child.deleteRecursively()
            }
        }
    }

    companion object {
        @Volatile
        private var instance: KiyoriThemePackLibrary? = null

        fun getInstance(context: Context): KiyoriThemePackLibrary =
            instance ?: synchronized(this) {
                instance ?: KiyoriThemePackLibrary(
                    File(context.applicationContext.filesDir, "kiyori_theme_packs"),
                ).also { instance = it }
            }
    }
}
