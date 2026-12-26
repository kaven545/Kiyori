package com.kiyori.design.theme

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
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
    val contentFingerprint: String = KiyoriThemePackValidator.computeContentFingerprint(normalizedJson, assets),
)

/**
 * 结合用户自定义字体设置与当前激活主题包解析出的最终生效字体请求。
 * 位于 `com.kiyori.design.theme` 以便主进程与隔离进程（`:reader`/`:webtoapp`/`:nightmare`）共用且不引入 `com.kiyori.data` 依赖。
 */
data class KiyoriEffectiveFontSpec(
    val useCustomFont: Boolean,
    val fontType: String,
    val systemFontName: String,
    val customFontPath: String?,
)

fun resolveEffectiveFontSpec(
    useCustomFont: Boolean,
    fontType: String,
    systemFontName: String,
    customFontPath: String?,
    activePack: KiyoriThemePack?,
): KiyoriEffectiveFontSpec {
    if (useCustomFont || activePack == null) {
        return KiyoriEffectiveFontSpec(
            useCustomFont = useCustomFont,
            fontType = fontType,
            systemFontName = systemFontName,
            customFontPath = customFontPath,
        )
    }
    val uiFont = activePack.typography.uiFont
    return when {
        uiFont == "system" -> KiyoriEffectiveFontSpec(
            useCustomFont = false,
            fontType = fontType,
            systemFontName = systemFontName,
            customFontPath = customFontPath,
        )
        uiFont == "serif" -> KiyoriEffectiveFontSpec(
            useCustomFont = true,
            fontType = "system",
            systemFontName = "serif",
            customFontPath = null,
        )
        uiFont in setOf("mono", "monospace", "JetBrainsMono") -> KiyoriEffectiveFontSpec(
            useCustomFont = true,
            fontType = "system",
            systemFontName = "monospace",
            customFontPath = null,
        )
        KiyoriThemePack.isSafeAssetName(uiFont, KiyoriThemePack.ALLOWED_FONT_EXTENSIONS) -> {
            val folderPath = activePack.folderPath
            val bundledPath = if (!folderPath.isNullOrBlank()) {
                runCatching {
                    val dir = File(folderPath).canonicalFile
                    val fontFile = File(dir, uiFont).canonicalFile
                    if (fontFile.parentFile == dir && fontFile.isFile) fontFile.absolutePath else null
                }.getOrNull()
            } else {
                null
            }
            if (bundledPath != null) {
                KiyoriEffectiveFontSpec(
                    useCustomFont = true,
                    fontType = "file",
                    systemFontName = systemFontName,
                    customFontPath = bundledPath,
                )
            } else {
                KiyoriEffectiveFontSpec(
                    useCustomFont = false,
                    fontType = fontType,
                    systemFontName = systemFontName,
                    customFontPath = customFontPath,
                )
            }
        }
        else -> KiyoriEffectiveFontSpec(
            useCustomFont = false,
            fontType = fontType,
            systemFontName = systemFontName,
            customFontPath = customFontPath,
        )
    }
}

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

    /**
     * 校验已解包落盘的主题包目录：
     * - 检查 `theme.json` 与所有引用图片/字体均严格位于 `dir` 规范路径内（阻断软链/路径穿越）；
     * - 按与 ZIP 导入完全一致的字节上限、魔数、尺寸与像素上限规则读取并校验附件；
     * - 生成覆盖 `theme.json` 与排序后附件字节的确定性内容指纹。
     */
    fun validateFolder(dir: File): KiyoriValidatedThemePack {
        need(dir.isDirectory, "theme-storage", "directory missing")
        val canonicalDir = runCatching { dir.canonicalFile }
            .getOrElse { throw KiyoriThemePackValidationException("theme-storage", it.message) }
        val manifest = File(canonicalDir, "theme.json")
        val canonicalManifest = runCatching { manifest.canonicalFile }
            .getOrElse { throw KiyoriThemePackValidationException("theme-storage", it.message) }
        need(canonicalManifest.parentFile == canonicalDir, "archive-unsafe-path", "theme.json")
        need(canonicalManifest.isFile, "theme-asset-missing", "theme.json")

        val jsonBytes = FileInputStream(canonicalManifest).use { stream ->
            readBounded(stream, KiyoriThemePackLimits.THEME_JSON_BYTE_CAP, "theme.json")
        }
        val rawJsonText = runCatching { jsonBytes.toString(Charsets.UTF_8) }
            .getOrElse { throw KiyoriThemePackValidationException("theme-json-utf8") }
        val root = runCatching { strictJson.parseToJsonElement(rawJsonText) }
            .getOrElse { throw KiyoriThemePackValidationException("theme-json-syntax", it.message) }
        val rootObj = root as? JsonObject
            ?: throw KiyoriThemePackValidationException("theme-json-object")
        val pack = runCatching { KiyoriThemePack.parseJsonObject(rootObj) }
            .getOrElse { throw KiyoriThemePackValidationException("theme-schema", it.message) }

        val referencedImages = pack.referencedImages
        val referencedFonts = pack.referencedFonts
        val assets = linkedMapOf<String, ByteArray>()
        var totalReadBytes = 0L
        val totalCap = KiyoriThemePackLimits.TOTAL_ASSET_BYTE_CAP.toLong()

        for (name in referencedImages + referencedFonts) {
            val candidate = File(canonicalDir, name)
            val canonicalAsset = runCatching { candidate.canonicalFile }
                .getOrElse { throw KiyoriThemePackValidationException("archive-unsafe-path", name) }
            need(canonicalAsset.parentFile == canonicalDir, "archive-unsafe-path", name)
            need(canonicalAsset.isFile, "theme-asset-missing", name)
            val perEntryCap = if (name in referencedFonts) {
                KiyoriThemePackLimits.FONT_BYTE_CAP
            } else {
                KiyoriThemePackLimits.IMAGE_BYTE_CAP
            }
            val remaining = (totalCap - totalReadBytes).coerceAtLeast(0L)
            val cap = minOf(perEntryCap.toLong(), remaining).toInt()
            val bytes = FileInputStream(canonicalAsset).use { stream ->
                readBounded(stream, cap, name)
            }
            totalReadBytes += bytes.size
            assets[name] = bytes
        }

        return validateParts(pack, assets)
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
        val assetMap = kept.toMap()
        return KiyoriValidatedThemePack(
            pack = pack,
            normalizedJson = normalizedJson,
            assets = assetMap,
            contentFingerprint = computeContentFingerprint(normalizedJson, assetMap),
        )
    }

    /** 计算由规范化 `theme.json` 与按名称排序的引用附件字节构成的确定性 SHA-256 指纹。 */
    fun computeContentFingerprint(
        normalizedJson: String,
        assets: Map<String, ByteArray>,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val jsonBytes = normalizedJson.toByteArray(Charsets.UTF_8)
        digest.update("theme.json\u0000${jsonBytes.size}\u0000".toByteArray(Charsets.UTF_8))
        digest.update(jsonBytes)
        digest.update('\n'.code.toByte())
        assets.entries.sortedBy { it.key }.forEach { (name, bytes) ->
            digest.update("$name\u0000${bytes.size}\u0000".toByteArray(Charsets.UTF_8))
            digest.update(bytes)
            digest.update('\n'.code.toByte())
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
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
 * 支持原子导入、保存编辑副本、崩溃自动恢复、跨进程文件锁保护的临时目录清理、内存指纹缓存与无损导出，
 * 绝不影响共享资源或已应用主题的完整性。
 */
class KiyoriThemePackLibrary(
    private val rootDir: File,
) {
    private data class CacheKey(
        val id: String,
        val manifestLength: Long,
        val manifestLastModified: Long,
        val contentFingerprint: String,
    )

    private data class CachedPackEntry(
        val key: CacheKey,
        val pack: KiyoriThemePack,
        val assetStats: Map<String, Pair<Long, Long>>,
    )

    private val lock = Any()
    private val cache = ConcurrentHashMap<String, CachedPackEntry>()

    /** 仅用于测试在原子切换后、重新加载前注入故障，验证回滚保留旧包。 */
    internal var onBeforeReloadForTesting: ((File) -> Unit)? = null

    /** 仅用于测试覆盖临时目录清理 TTL。 */
    internal var transientTtlMsForTesting: Long = DEFAULT_TRANSIENT_TTL_MS

    /** 仅用于测试断言缓存命中避免了重复磁盘校验。 */
    internal var folderValidationCountForTesting: Int = 0
        private set

    fun listUserPacks(): List<KiyoriThemePack> = synchronized(lock) {
        if (!rootDir.isDirectory) return emptyList()
        recoverTransientState()
        val dirs = rootDir.listFiles { file ->
            file.isDirectory && file.name.startsWith(KiyoriThemePack.USER_THEME_PREFIX)
        }?.sortedBy { File(it, "theme.json").lastModified() }.orEmpty()
        dirs.mapNotNull { dir -> loadFromFolderLocked(dir, forceRefresh = false) }
    }

    /** 同步零磁盘 I/O 快速查询：优先命中内置包与已预热的内存缓存。 */
    fun resolveCachedById(id: String?): KiyoriThemePack? {
        if (id.isNullOrBlank()) return null
        KiyoriThemePack.builtInById(id)?.let { return it }
        if (!KiyoriThemePack.isUserThemeId(id)) return null
        return cache[id]?.pack
    }

    /** 同步零磁盘 I/O 查询主题包内容指纹（供主线程跨进程快照发布使用）。 */
    fun cachedFingerprintForId(id: String?): String? {
        if (id.isNullOrBlank()) return null
        KiyoriThemePack.builtInById(id)?.let { return "builtin:${it.id}" }
        if (!KiyoriThemePack.isUserThemeId(id)) return null
        return cache[id]?.key?.contentFingerprint
    }

    /** 查询主题包内容指纹（缓存未命中时按需校验目录并写入缓存）。 */
    fun fingerprintForId(id: String?): String? {
        if (id.isNullOrBlank()) return null
        KiyoriThemePack.builtInById(id)?.let { return "builtin:${it.id}" }
        if (!KiyoriThemePack.isUserThemeId(id)) return null
        cache[id]?.key?.contentFingerprint?.let { return it }
        resolveById(id)
        return cache[id]?.key?.contentFingerprint
    }

    fun resolveById(id: String?): KiyoriThemePack? =
        resolveByIdWithFingerprint(id = id, expectedFingerprint = null)

    /**
     * 按 ID 解析主题包；当调用方携带跨进程新指纹且与本地缓存不一致时强制重读磁盘，
     * 解决同 ID 覆盖替换后隔离进程缓存滞后问题。
     */
    fun resolveByIdWithFingerprint(
        id: String?,
        expectedFingerprint: String?,
    ): KiyoriThemePack? {
        if (id.isNullOrBlank()) return null
        KiyoriThemePack.builtInById(id)?.let { return it }
        if (!KiyoriThemePack.isUserThemeId(id)) return null
        return synchronized(lock) {
            if (!rootDir.isDirectory) return null
            var dir = File(rootDir, id)
            if (!dir.isDirectory) {
                recoverTransientState()
                dir = File(rootDir, id)
            }
            if (!dir.isDirectory) {
                cache.remove(id)
                return null
            }
            val cached = cache[id]
            val forceRefresh = expectedFingerprint != null && cached?.key?.contentFingerprint != expectedFingerprint
            loadFromFolderLocked(dir, forceRefresh = forceRefresh)
        }
    }

    /**
     * 崩溃恢复：若某主题包存在 `.old-*-<localId>` 备份目录且对应的 `liveDir` 缺失或已损坏，
     * 在校验备份完整无损后自动恢复回 `liveDir`。绝不删除 `.staging-*` 或活动备份目录。
     */
    fun recoverTransientState(): Int = synchronized(lock) {
        if (!rootDir.isDirectory) return 0
        withCrossProcessTryLock {
            recoverTransientStateLocked()
        } ?: 0
    }

    /**
     * 在跨进程文件锁与陈旧 TTL（默认 5 分钟）保护下清理遗留临时目录：
     * - 仅清理超过 TTL 的 `.staging-*`；
     * - 仅清理超过 TTL 且对应 `liveDir` 已完好（或备份自身已损坏）的 `.old-*`。
     */
    fun tidyTransientDirs(nowMs: Long = System.currentTimeMillis()) = synchronized(lock) {
        if (!rootDir.isDirectory) return@synchronized
        withCrossProcessTryLock {
            recoverTransientStateLocked()
            tidyTransientDirsLocked(nowMs)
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
                val canonicalDir = runCatching { dir.canonicalFile }.getOrNull() ?: continue
                val candidate = runCatching { File(canonicalDir, name).canonicalFile }.getOrNull() ?: continue
                if (candidate.parentFile == canonicalDir && candidate.isFile) {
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
            val canonicalDir = runCatching { folder.canonicalFile }.getOrNull()
            if (canonicalDir != null) {
                for (name in pack.referencedImages + pack.referencedFonts) {
                    val candidate = runCatching { File(canonicalDir, name).canonicalFile }.getOrNull() ?: continue
                    if (candidate.parentFile == canonicalDir && candidate.isFile) {
                        assets[name] = candidate.readBytes()
                    }
                }
            }
        }
        KiyoriThemePackValidator.exportToZipBytes(pack, assets)
    }

    /** 安全删除用户本地主题包（拒绝删除内置主题或越界目录）。 */
    fun deleteUserPack(localId: String): Boolean = synchronized(lock) {
        if (!KiyoriThemePack.isUserThemeId(localId)) return false
        val publicId = KiyoriThemePack.publicThemeIdFor(localId)
        if (!KiyoriThemePack.isValidThemeId(publicId)) return false
        if (!rootDir.isDirectory) return false
        withCrossProcessWriteLock {
            val target = File(rootDir, localId)
            if (!target.exists() || target.parentFile?.canonicalPath != rootDir.canonicalPath) {
                return@withCrossProcessWriteLock false
            }
            cache.remove(localId)
            target.deleteRecursively()
        }
    }

    private fun installValidated(
        validated: KiyoriValidatedThemePack,
        replaceExisting: Boolean,
    ): KiyoriThemePack = withCrossProcessWriteLock {
        recoverTransientStateLocked()
        tidyTransientDirsLocked(System.currentTimeMillis())
        val publicId = KiyoriThemePack.publicThemeIdFor(validated.pack.id)
        val localId = KiyoriThemePack.userThemeIdFor(publicId)
        val liveDir = File(rootDir, localId)
        if (!replaceExisting && liveDir.exists()) {
            throw KiyoriThemePackValidationException("theme-exists", publicId)
        }
        val stamp = System.nanoTime()
        val stagingDir = File(rootDir, ".staging-$stamp-$localId")
        val backupDir = File(rootDir, ".old-$stamp-$localId")
        var movedToBackup = false
        var promotedStaging = false
        try {
            if (!stagingDir.mkdirs()) {
                throw KiyoriThemePackValidationException("theme-storage", "staging mkdir failed")
            }
            val canonicalStaging = stagingDir.canonicalFile
            validated.assets.forEach { (name, data) ->
                val target = File(canonicalStaging, name).canonicalFile
                if (target.parentFile != canonicalStaging) {
                    throw KiyoriThemePackValidationException("archive-unsafe-path", name)
                }
                target.writeBytes(data)
            }
            File(canonicalStaging, "theme.json").writeText(validated.normalizedJson, Charsets.UTF_8)

            val replaced = liveDir.exists()
            if (replaced) {
                if (!liveDir.renameTo(backupDir)) {
                    throw KiyoriThemePackValidationException("theme-storage", "backup rename failed")
                }
                movedToBackup = true
            }
            if (!stagingDir.renameTo(liveDir)) {
                if (movedToBackup && !liveDir.exists() && backupDir.exists()) {
                    backupDir.renameTo(liveDir)
                }
                throw KiyoriThemePackValidationException("theme-storage", "atomic publish failed")
            }
            promotedStaging = true

            // 先完成真实目录重载校验，确认无损后再删除 backupDir；任何异常立即完整回滚。
            val reloaded = runCatching {
                onBeforeReloadForTesting?.invoke(liveDir)
                loadFromFolderLocked(liveDir, forceRefresh = true)
            }.getOrNull()

            if (reloaded == null) {
                cache.remove(localId)
                if (liveDir.exists()) liveDir.deleteRecursively()
                if (movedToBackup && backupDir.exists()) {
                    if (backupDir.renameTo(liveDir)) {
                        loadFromFolderLocked(liveDir, forceRefresh = true)
                    }
                }
                throw KiyoriThemePackValidationException("theme-storage", "reload failed")
            }

            if (movedToBackup && backupDir.exists()) {
                backupDir.deleteRecursively()
            }
            reloaded
        } catch (t: Throwable) {
            if (promotedStaging && movedToBackup && backupDir.exists()) {
                cache.remove(localId)
                if (liveDir.exists()) liveDir.deleteRecursively()
                if (!liveDir.exists()) {
                    backupDir.renameTo(liveDir)
                }
            }
            throw t
        } finally {
            if (stagingDir.exists()) stagingDir.deleteRecursively()
        }
    }

    private fun loadFromFolderLocked(
        dir: File,
        forceRefresh: Boolean,
    ): KiyoriThemePack? {
        val manifest = File(dir, "theme.json")
        if (!manifest.isFile) {
            cache.remove(dir.name)
            return null
        }
        val manifestLen = manifest.length()
        val manifestMod = manifest.lastModified()
        if (!forceRefresh) {
            val cached = cache[dir.name]
            if (cached != null &&
                cached.key.manifestLength == manifestLen &&
                cached.key.manifestLastModified == manifestMod &&
                assetStatsMatch(dir, cached.assetStats)
            ) {
                return cached.pack
            }
        }
        return runCatching {
            folderValidationCountForTesting += 1
            val validated = KiyoriThemePackValidator.validateFolder(dir)
            val assetStats = validated.assets.keys.associateWith { name ->
                val f = File(dir, name)
                f.length() to f.lastModified()
            }
            val revision = revisionFromFingerprint(validated.contentFingerprint)
            val loaded = validated.pack.copy(
                id = dir.name,
                builtIn = false,
                folderPath = dir.absolutePath,
                assetRevision = revision,
            )
            cache[dir.name] = CachedPackEntry(
                key = CacheKey(
                    id = dir.name,
                    manifestLength = manifest.length(),
                    manifestLastModified = manifest.lastModified(),
                    contentFingerprint = validated.contentFingerprint,
                ),
                pack = loaded,
                assetStats = assetStats,
            )
            loaded
        }.onFailure {
            cache.remove(dir.name)
        }.getOrNull()
    }

    private fun assetStatsMatch(dir: File, expected: Map<String, Pair<Long, Long>>): Boolean {
        for ((name, stat) in expected) {
            val f = File(dir, name)
            if (!f.isFile || f.length() != stat.first || f.lastModified() != stat.second) {
                return false
            }
        }
        return true
    }

    private fun recoverTransientStateLocked(): Int {
        if (!rootDir.isDirectory) return 0
        val backupsById = linkedMapOf<String, MutableList<File>>()
        rootDir.listFiles()?.forEach { child ->
            if (child.isDirectory && child.name.startsWith(".old-")) {
                val localId = parseBackupLocalId(child.name) ?: return@forEach
                backupsById.getOrPut(localId) { mutableListOf() }.add(child)
            }
        }
        var restoredCount = 0
        for ((localId, candidates) in backupsById) {
            val liveDir = File(rootDir, localId)
            val liveValid = liveDir.isDirectory && loadFromFolderLocked(liveDir, forceRefresh = true) != null
            if (liveValid) continue
            val ordered = candidates.sortedWith(
                compareByDescending<File> { it.lastModified() }.thenByDescending { it.name },
            )
            for (backup in ordered) {
                val backupValid = runCatching { KiyoriThemePackValidator.validateFolder(backup) }.isSuccess
                if (!backupValid) continue
                cache.remove(localId)
                if (liveDir.exists()) liveDir.deleteRecursively()
                if (backup.renameTo(liveDir)) {
                    loadFromFolderLocked(liveDir, forceRefresh = true)
                    restoredCount += 1
                    break
                }
            }
        }
        return restoredCount
    }

    private fun tidyTransientDirsLocked(nowMs: Long) {
        if (!rootDir.isDirectory) return
        val ttlMs = transientTtlMsForTesting.coerceAtLeast(0L)
        rootDir.listFiles()?.forEach { child ->
            if (!child.isDirectory) return@forEach
            val ageMs = nowMs - child.lastModified()
            if (ageMs < ttlMs) return@forEach
            when {
                child.name.startsWith(".staging-") -> {
                    child.deleteRecursively()
                }
                child.name.startsWith(".old-") -> {
                    val localId = parseBackupLocalId(child.name)
                    if (localId == null) {
                        child.deleteRecursively()
                    } else {
                        val liveDir = File(rootDir, localId)
                        val liveValid = liveDir.isDirectory && loadFromFolderLocked(liveDir, forceRefresh = false) != null
                        val backupValid = runCatching { KiyoriThemePackValidator.validateFolder(child) }.isSuccess
                        if (liveValid || !backupValid) {
                            child.deleteRecursively()
                        }
                    }
                }
            }
        }
    }

    private fun parseBackupLocalId(dirName: String): String? {
        if (!dirName.startsWith(".old-")) return null
        val marker = "-${KiyoriThemePack.USER_THEME_PREFIX}"
        val idx = dirName.indexOf(marker)
        if (idx <= 4) return null
        val localId = dirName.substring(idx + 1)
        val publicId = KiyoriThemePack.publicThemeIdFor(localId)
        return if (KiyoriThemePack.isUserThemeId(localId) && KiyoriThemePack.isValidThemeId(publicId)) {
            localId
        } else {
            null
        }
    }

    private fun revisionFromFingerprint(fingerprint: String): Int =
        Companion.revisionFromFingerprint(fingerprint)

    private inline fun <T> withCrossProcessTryLock(block: () -> T): T? {
        val dirKey = runCatching { rootDir.canonicalPath }.getOrDefault(rootDir.absolutePath)
        val jvmLock = jvmDirLocks.computeIfAbsent(dirKey) { Any() }
        return synchronized(jvmLock) {
            val lockFile = File(rootDir, LOCK_FILE_NAME)
            val raf = runCatching { RandomAccessFile(lockFile, "rw") }.getOrNull() ?: return@synchronized null
            raf.use { file ->
                val fileLock = try {
                    file.channel.tryLock()
                } catch (_: OverlappingFileLockException) {
                    null
                } catch (_: Throwable) {
                    null
                } ?: return@synchronized null
                try {
                    block()
                } finally {
                    runCatching { fileLock.release() }
                }
            }
        }
    }

    private inline fun <T> withCrossProcessWriteLock(block: () -> T): T {
        rootDir.mkdirs()
        val dirKey = runCatching { rootDir.canonicalPath }.getOrDefault(rootDir.absolutePath)
        val jvmLock = jvmDirLocks.computeIfAbsent(dirKey) { Any() }
        return synchronized(jvmLock) {
            val lockFile = File(rootDir, LOCK_FILE_NAME)
            RandomAccessFile(lockFile, "rw").use { file ->
                val fileLock = file.channel.lock()
                try {
                    block()
                } finally {
                    runCatching { fileLock.release() }
                }
            }
        }
    }

    companion object {
        private const val LOCK_FILE_NAME = ".lock"
        const val DEFAULT_TRANSIENT_TTL_MS: Long = 5L * 60L * 1000L
        private val jvmDirLocks = ConcurrentHashMap<String, Any>()

        internal fun revisionFromFingerprint(fingerprint: String): Int {
            val parsed = runCatching { fingerprint.take(8).toLong(16).toInt() and 0x7FFFFFFF }
                .getOrDefault(fingerprint.hashCode() and 0x7FFFFFFF)
            return if (parsed == 0) 1 else parsed
        }

        internal fun jvmLockFor(dir: File): Any {
            val dirKey = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
            return jvmDirLocks.computeIfAbsent(dirKey) { Any() }
        }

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

/** 隔离工具进程只读校验主题包的显式结果：禁止静默回退默认包或创建目录/锁文件。 */
internal sealed interface ToolThemePackReadResult {
    data class Verified(
        val pack: KiyoriThemePack,
        val contentFingerprint: String,
    ) : ToolThemePackReadResult

    data class Missing(val id: String) : ToolThemePackReadResult
    data class Busy(val id: String) : ToolThemePackReadResult
    data class Invalid(val id: String, val code: String) : ToolThemePackReadResult
}

/**
 * 隔离进程专用的受限只读主题包读者：
 * - 只访问由宿主进程在包装前确认的 `files/kiyori_theme_packs` 根目录；
 * - 绝不执行 mkdirs、recoverTransientState、tidyTransientDirs 或任何写入/新建 `.lock`；
 * - 对已有 `.lock` 使用只读 `FileInputStream.channel.tryLock(..., shared = true)` 与主进程独占写锁互斥。
 */
internal class KiyoriReadOnlyThemePackReader(
    private val trustedFilesDir: File,
    private val packsDirName: String = "kiyori_theme_packs",
) {
    @Volatile
    internal var validationCountForTesting: Int = 0

    internal fun resolveRootDirOrNull(): File? {
        if (!trustedFilesDir.isDirectory || isSymbolicLinkSafe(trustedFilesDir)) return null
        val canonicalFiles = runCatching { trustedFilesDir.canonicalFile }.getOrNull() ?: return null
        val rawRoot = File(canonicalFiles, packsDirName)
        if (isSymbolicLinkSafe(rawRoot)) return null
        val canonicalRoot = runCatching { rawRoot.canonicalFile }.getOrNull() ?: return null
        if (canonicalRoot != rawRoot.absoluteFile || canonicalRoot.parentFile != canonicalFiles) return null
        return canonicalRoot.takeIf { it.isDirectory }
    }

    fun readVerified(
        id: String,
        expectedFingerprint: String?,
    ): ToolThemePackReadResult = readVerifiedWithLock(id, expectedFingerprint) { _, _ -> }

    fun <T> readVerifiedWithLock(
        id: String,
        expectedFingerprint: String?,
        onLockedVerified: (pack: KiyoriThemePack, dir: File) -> T,
    ): ToolThemePackReadResult {
        KiyoriThemePack.builtInById(id)?.let { builtIn ->
            return ToolThemePackReadResult.Verified(builtIn, "builtin:${builtIn.id}")
        }
        val publicId = KiyoriThemePack.publicThemeIdFor(id)
        if (!KiyoriThemePack.isUserThemeId(id) || !KiyoriThemePack.isValidThemeId(publicId)) {
            return ToolThemePackReadResult.Invalid(id, "invalid-id")
        }
        val root = resolveRootDirOrNull() ?: return ToolThemePackReadResult.Missing(id)
        val lockFile = File(root, ".lock")
        if (isSymbolicLinkSafe(lockFile)) {
            return ToolThemePackReadResult.Invalid(id, "unsafe-lock")
        }
        if (!lockFile.isFile) {
            return ToolThemePackReadResult.Missing(id)
        }
        val jvmLock = KiyoriThemePackLibrary.jvmLockFor(root)
        return synchronized(jvmLock) {
            val fis = runCatching { FileInputStream(lockFile) }.getOrNull()
                ?: return@synchronized ToolThemePackReadResult.Busy(id)
            fis.use { stream ->
                val sharedLock = try {
                    stream.channel.tryLock(0L, Long.MAX_VALUE, true)
                } catch (_: OverlappingFileLockException) {
                    null
                } catch (_: Throwable) {
                    null
                } ?: return@synchronized ToolThemePackReadResult.Busy(id)
                try {
                    val rawDir = File(root, id)
                    if (isSymbolicLinkSafe(rawDir)) {
                        return@synchronized ToolThemePackReadResult.Invalid(id, "unsafe-pack-link")
                    }
                    val canonicalDir = runCatching { rawDir.canonicalFile }.getOrNull()
                        ?: return@synchronized ToolThemePackReadResult.Missing(id)
                    if (canonicalDir != rawDir.absoluteFile || canonicalDir.parentFile != root) {
                        return@synchronized ToolThemePackReadResult.Invalid(id, "pack-path-escape")
                    }
                    if (!canonicalDir.isDirectory) {
                        return@synchronized ToolThemePackReadResult.Missing(id)
                    }
                    validationCountForTesting += 1
                    val validated = runCatching {
                        KiyoriThemePackValidator.validateFolder(canonicalDir)
                    }.getOrElse { err ->
                        val code = (err as? KiyoriThemePackValidationException)?.code ?: "pack-invalid"
                        return@synchronized ToolThemePackReadResult.Invalid(id, code)
                    }
                    if (KiyoriThemePack.publicThemeIdFor(validated.pack.id) != publicId) {
                        return@synchronized ToolThemePackReadResult.Invalid(id, "pack-id-mismatch")
                    }
                    if (expectedFingerprint != null && expectedFingerprint != validated.contentFingerprint) {
                        return@synchronized ToolThemePackReadResult.Invalid(id, "fingerprint-mismatch")
                    }
                    val pack = validated.pack.copy(
                        id = id,
                        builtIn = false,
                        folderPath = canonicalDir.absolutePath,
                        assetRevision = KiyoriThemePackLibrary.revisionFromFingerprint(validated.contentFingerprint),
                    )
                    runCatching { onLockedVerified(pack, canonicalDir) }.onFailure { err ->
                        val code = err.javaClass.simpleName.ifBlank { "asset-load-failed" }
                        return@synchronized ToolThemePackReadResult.Invalid(id, code)
                    }
                    ToolThemePackReadResult.Verified(pack, validated.contentFingerprint)
                } finally {
                    runCatching { sharedLock.release() }
                }
            }
        }
    }

    private fun isSymbolicLinkSafe(file: File): Boolean =
        runCatching { Files.isSymbolicLink(file.toPath()) }.getOrDefault(false)
}

/**
 * 在 IO 中校验未包装的宿主 `filesDir` 与 `applicationInfo.dataDir/files` 等价后再创建只读主题包读者；
 * 若设备保护存储或路径异常导致不等价，则拒绝越权切换根目录。
 */
internal fun createVerifiedHostThemePackReader(
    unwrappedDataDirPath: String?,
    unwrappedFilesDirPath: String?,
): KiyoriReadOnlyThemePackReader? {
    val filesPath = unwrappedFilesDirPath?.takeIf { it.isNotBlank() } ?: return null
    val filesDir = File(filesPath)
    if (!unwrappedDataDirPath.isNullOrBlank()) {
        val expectedFiles = runCatching { File(unwrappedDataDirPath, "files").canonicalFile }.getOrNull()
        val actualFiles = runCatching { filesDir.canonicalFile }.getOrNull()
        if (expectedFiles == null || actualFiles == null || expectedFiles != actualFiles) {
            return null
        }
    }
    return KiyoriReadOnlyThemePackReader(trustedFilesDir = filesDir)
}
