//Copyright (c) 2017. 章钦豪. All rights reserved.
package io.legado.app.utils

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import org.json.JSONArray
import org.json.JSONObject
import io.legado.app.embedded.appCtx
import java.io.*
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.BasicFileAttributes
import kotlin.math.min


internal class ACacheQuotaException(message: String) : IOException(message)

/** 本地缓存 */
@Suppress("unused", "MemberVisibilityCanBePrivate")
class ACache private constructor(cacheDir: File, max_size: Long, max_count: Int) {

    companion object {
        const val TIME_HOUR = 60 * 60
        const val TIME_DAY = TIME_HOUR * 24
        private const val MAX_SIZE = 1000 * 1000 * 50 // 50 mb
        private const val MAX_COUNT = Integer.MAX_VALUE // 不限制存放数据的数量
        private val mInstanceMap = HashMap<File, ACache>()

        @JvmOverloads
        fun get(
            cacheName: String = "ACache",
            maxSize: Long = MAX_SIZE.toLong(),
            maxCount: Int = MAX_COUNT,
            cacheDir: Boolean = true
        ): ACache {
            val f =
                if (cacheDir) File(appCtx.cacheDir, cacheName) else File(appCtx.filesDir, cacheName)
            return get(f, maxSize, maxCount)
        }

        @JvmOverloads
        fun get(
            cacheDir: File,
            maxSize: Long = MAX_SIZE.toLong(),
            maxCount: Int = MAX_COUNT
        ): ACache {
            // 进程内按实际目录共享同一管理器，避免别名产生并行配额账本。
            require(!Files.isSymbolicLink(cacheDir.toPath())) { "缓存目录不能是符号链接" }
            val directory = cacheDir.canonicalFile
            return synchronized(this) {
                mInstanceMap.getOrPut(directory) { ACache(directory, maxSize, maxCount) }
            }
        }
    }

    internal var mCache: ACacheManager? = null
        private set

    init {
        try {
            if (!cacheDir.exists() && !cacheDir.mkdirs()) {
                DebugLog.i(javaClass.name, "can't make dirs in %s" + cacheDir.absolutePath)
            }
            mCache = ACacheManager(cacheDir, max_size, max_count)
        } catch (e: Exception) {
            e.printOnDebug()
        }

    }

    // =======================================
    // ============ String数据 读写 ==============
    // =======================================

    /**
     * 保存 String数据 到 缓存中
     *
     * @param key   保存的key
     * @param value 保存的String数据
     */
    fun put(key: String, value: String) {
        try {
            put(key, value.toByteArray(Charsets.UTF_8))
        } catch (quota: ACacheQuotaException) {
            throw quota
        } catch (e: Exception) {
            e.printOnDebug()
        }
    }

    /**
     * 保存 String数据 到 缓存中
     *
     * @param key      保存的key
     * @param value    保存的String数据
     * @param saveTime 保存的时间，单位：秒
     */
    fun put(key: String, value: String, saveTime: Int) {
        if (saveTime == 0) put(key, value) else put(
            key,
            Utils.newStringWithDateInfo(saveTime, value)
        )
    }

    /**
     * 读取 String数据
     *
     * @return String 数据
     */
    fun getAsString(key: String): String? {
        val manager = mCache ?: return null
        synchronized(manager) {
            var removeFile = false
            try {
                val file = manager[key]
                if (!file.exists()) return null
                val text = file.readText()
                if (!Utils.isDue(text)) {
                    return Utils.clearDateInfo(text)
                } else {
                    removeFile = true
                }
            } catch (e: IOException) {
                e.printOnDebug()
            } finally {
                if (removeFile)
                    remove(key)
            }
        }
        return null
    }

    // =======================================
    // ========== JSONObject 数据 读写 =========
    // =======================================

    /**
     * 保存 JSONObject数据 到 缓存中
     *
     * @param key   保存的key
     * @param value 保存的JSON数据
     */
    fun put(key: String, value: JSONObject) {
        put(key, value.toString())
    }

    /**
     * 保存 JSONObject数据 到 缓存中
     *
     * @param key      保存的key
     * @param value    保存的JSONObject数据
     * @param saveTime 保存的时间，单位：秒
     */
    fun put(key: String, value: JSONObject, saveTime: Int) {
        put(key, value.toString(), saveTime)
    }

    /**
     * 读取JSONObject数据
     *
     * @return JSONObject数据
     */
    fun getAsJSONObject(key: String): JSONObject? {
        val json = getAsString(key) ?: return null
        return try {
            JSONObject(json)
        } catch (e: Exception) {
            null
        }
    }

    // =======================================
    // ============ JSONArray 数据 读写 =============
    // =======================================

    /**
     * 保存 JSONArray数据 到 缓存中
     *
     * @param key   保存的key
     * @param value 保存的JSONArray数据
     */
    fun put(key: String, value: JSONArray) {
        put(key, value.toString())
    }

    /**
     * 保存 JSONArray数据 到 缓存中
     *
     * @param key      保存的key
     * @param value    保存的JSONArray数据
     * @param saveTime 保存的时间，单位：秒
     */
    fun put(key: String, value: JSONArray, saveTime: Int) {
        put(key, value.toString(), saveTime)
    }

    /**
     * 读取JSONArray数据
     *
     * @return JSONArray数据
     */
    fun getAsJSONArray(key: String): JSONArray? {
        val json = getAsString(key)
        return try {
            JSONArray(json)
        } catch (e: Exception) {
            null
        }

    }

    // =======================================
    // ============== byte 数据 读写 =============
    // =======================================

    /**
     * 保存 byte数据 到 缓存中
     *
     * @param key   保存的key
     * @param value 保存的数据
     */
    fun put(key: String, value: ByteArray) {
        mCache?.write(key, value)
    }

    /**
     * 保存 byte数据 到 缓存中
     *
     * @param key      保存的key
     * @param value    保存的数据
     * @param saveTime 保存的时间，单位：秒
     */
    fun put(key: String, value: ByteArray, saveTime: Int) {
        if (saveTime == 0) put(key, value)
        else put(key, Utils.newByteArrayWithDateInfo(saveTime, value))
    }

    /**
     * 获取 byte 数据
     *
     * @return byte 数据
     */
    fun getAsBinary(key: String): ByteArray? {
        val manager = mCache ?: return null
        synchronized(manager) {
            var removeFile = false
            try {
                val file = manager[key]
                if (!file.exists())
                    return null

                val byteArray = file.readBytes()
                return if (!Utils.isDue(byteArray)) {
                    Utils.clearDateInfo(byteArray)
                } else {
                    removeFile = true
                    null
                }
            } catch (e: Exception) {
                e.printOnDebug()
            } finally {
                if (removeFile)
                    remove(key)
            }
        }
        return null
    }

    /**
     * 保存 Serializable数据到 缓存中
     *
     * @param key      保存的key
     * @param value    保存的value
     * @param saveTime 保存的时间，单位：秒
     */
    @JvmOverloads
    fun put(key: String, value: Serializable, saveTime: Int = -1) {
        try {
            val byteArrayOutputStream = ByteArrayOutputStream()
            ObjectOutputStream(byteArrayOutputStream).use { oos ->
                oos.writeObject(value)
                val data = byteArrayOutputStream.toByteArray()
                if (saveTime != -1) {
                    put(key, data, saveTime)
                } else {
                    put(key, data)
                }
            }
        } catch (quota: ACacheQuotaException) {
            throw quota
        } catch (e: Exception) {
            e.printOnDebug()
        }
    }

    /**
     * 读取 Serializable数据
     *
     * @return Serializable 数据
     */
    fun getAsObject(key: String): Any? {
        val data = getAsBinary(key)
        if (data != null) {
            var bis: ByteArrayInputStream? = null
            var ois: ObjectInputStream? = null
            try {
                bis = ByteArrayInputStream(data)
                ois = ObjectInputStream(bis)
                return ois.readObject()
            } catch (e: Exception) {
                e.printOnDebug()
            } finally {
                try {
                    bis?.close()
                } catch (e: IOException) {
                    e.printOnDebug()
                }

                try {
                    ois?.close()
                } catch (e: IOException) {
                    e.printOnDebug()
                }

            }
        }
        return null

    }

    // =======================================
    // ============== bitmap 数据 读写 =============
    // =======================================

    /**
     * 保存 bitmap 到 缓存中
     *
     * @param key   保存的key
     * @param value 保存的bitmap数据
     */
    fun put(key: String, value: Bitmap) {
        put(key, Utils.bitmap2Bytes(value))
    }

    /**
     * 保存 bitmap 到 缓存中
     *
     * @param key      保存的key
     * @param value    保存的 bitmap 数据
     * @param saveTime 保存的时间，单位：秒
     */
    fun put(key: String, value: Bitmap, saveTime: Int) {
        put(key, Utils.bitmap2Bytes(value), saveTime)
    }

    /**
     * 读取 bitmap 数据
     *
     * @return bitmap 数据
     */
    fun getAsBitmap(key: String): Bitmap? {
        return if (getAsBinary(key) == null) {
            null
        } else Utils.bytes2Bitmap(getAsBinary(key)!!)
    }

    // =======================================
    // ============= drawable 数据 读写 =============
    // =======================================

    /**
     * 保存 drawable 到 缓存中
     *
     * @param key   保存的key
     * @param value 保存的drawable数据
     */
    fun put(key: String, value: Drawable) {
        put(key, Utils.drawable2Bitmap(value))
    }

    /**
     * 保存 drawable 到 缓存中
     *
     * @param key      保存的key
     * @param value    保存的 drawable 数据
     * @param saveTime 保存的时间，单位：秒
     */
    fun put(key: String, value: Drawable, saveTime: Int) {
        put(key, Utils.drawable2Bitmap(value), saveTime)
    }

    /**
     * 读取 Drawable 数据
     *
     * @return Drawable 数据
     */
    fun getAsDrawable(key: String): Drawable? {
        return if (getAsBinary(key) == null) {
            null
        } else Utils.bitmap2Drawable(
            Utils.bytes2Bitmap(
                getAsBinary(key)!!
            )
        )
    }

    /**
     * 获取缓存文件
     *
     * @return value 缓存的文件
     */
    fun file(key: String): File? {
        mCache?.let { mCache ->
            try {
                val f = mCache.newFile(key)
                if (Files.isRegularFile(f.toPath(), NOFOLLOW_LINKS)) {
                    return f
                }
            } catch (e: Exception) {
                e.printOnDebug()
            }
        }
        return null
    }

    /**
     * 移除某个key
     *
     * @return 是否移除成功
     */
    fun remove(key: String): Boolean {
        return mCache?.remove(key) == true
    }

    /**
     * 清除所有数据
     */
    fun clear() {
        mCache?.clear()
    }

    /**
     * @author 杨福海（michael） www.yangfuhai.com
     * @version 1.0
     * title 时间计算工具类
     */
    private object Utils {
        @Suppress("ConstPropertyName")
        private const val mSeparator = ' '

        /**
         * 判断缓存的String数据是否到期
         *
         * @return true：到期了 false：还没有到期
         */
        fun isDue(str: String): Boolean {
            return isDue(str.toByteArray())
        }

        /**
         * 判断缓存的byte数据是否到期
         *
         * @return true：到期了 false：还没有到期
         */
        fun isDue(data: ByteArray): Boolean {
            try {
                val text = getDateInfoFromDate(data)
                if (text != null && text.size == 2) {
                    var saveTimeStr = text[0]
                    while (saveTimeStr.startsWith("0")) {
                        saveTimeStr = saveTimeStr
                            .substring(1)
                    }
                    val saveTime = java.lang.Long.valueOf(saveTimeStr)
                    val deleteAfter = java.lang.Long.valueOf(text[1])
                    if (System.currentTimeMillis() > saveTime + deleteAfter * 1000) {
                        return true
                    }
                }
            } catch (e: Exception) {
                e.printOnDebug()
            }

            return false
        }

        fun newStringWithDateInfo(second: Int, strInfo: String): String {
            return createDateInfo(second) + strInfo
        }

        fun newByteArrayWithDateInfo(second: Int, data2: ByteArray): ByteArray {
            val data1 = createDateInfo(second).toByteArray()
            val retData = ByteArray(data1.size + data2.size)
            System.arraycopy(data1, 0, retData, 0, data1.size)
            System.arraycopy(data2, 0, retData, data1.size, data2.size)
            return retData
        }

        fun clearDateInfo(strInfo: String?): String? {
            strInfo?.let {
                if (hasDateInfo(strInfo.toByteArray())) {
                    return strInfo.substring(strInfo.indexOf(mSeparator) + 1)
                }
            }
            return strInfo
        }

        fun clearDateInfo(data: ByteArray): ByteArray {
            return if (hasDateInfo(data)) {
                copyOfRange(
                    data, indexOf(data, mSeparator) + 1,
                    data.size
                )
            } else data
        }

        fun hasDateInfo(data: ByteArray?): Boolean {
            return (data != null && data.size > 15 && data[13] == '-'.code.toByte()
                    && indexOf(data, mSeparator) > 14)
        }

        fun getDateInfoFromDate(data: ByteArray): Array<String>? {
            if (hasDateInfo(data)) {
                val saveDate = String(copyOfRange(data, 0, 13))
                val deleteAfter = String(
                    copyOfRange(
                        data, 14,
                        indexOf(data, mSeparator)
                    )
                )
                return arrayOf(saveDate, deleteAfter)
            }
            return null
        }

        @Suppress("SameParameterValue")
        private fun indexOf(data: ByteArray, c: Char): Int {
            for (i in data.indices) {
                if (data[i] == c.code.toByte()) {
                    return i
                }
            }
            return -1
        }

        private fun copyOfRange(original: ByteArray, from: Int, to: Int): ByteArray {
            val newLength = to - from
            require(newLength >= 0) { "$from > $to" }
            val copy = ByteArray(newLength)
            System.arraycopy(
                original, from, copy, 0,
                min(original.size - from, newLength)
            )
            return copy
        }

        private fun createDateInfo(second: Int): String {
            val currentTime = StringBuilder(System.currentTimeMillis().toString() + "")
            while (currentTime.length < 13) {
                currentTime.insert(0, "0")
            }
            return "$currentTime-$second$mSeparator"
        }

        /*
         * Bitmap → byte[]
         */
        fun bitmap2Bytes(bm: Bitmap): ByteArray {
            val byteArrayOutputStream = ByteArrayOutputStream()
            bm.compress(Bitmap.CompressFormat.PNG, 100, byteArrayOutputStream)
            return byteArrayOutputStream.toByteArray()
        }

        /*
         * byte[] → Bitmap
         */
        fun bytes2Bitmap(b: ByteArray): Bitmap? {
            return if (b.isEmpty()) {
                null
            } else BitmapFactory.decodeByteArray(b, 0, b.size)
        }

        /*
         * Drawable → Bitmap
         */
        fun drawable2Bitmap(drawable: Drawable): Bitmap {
            // 取 drawable 的长宽
            val w = drawable.intrinsicWidth
            val h = drawable.intrinsicHeight
            // 取 drawable 的颜色格式
            @Suppress("DEPRECATION")
            val config = if (drawable.opacity != PixelFormat.OPAQUE)
                Bitmap.Config.ARGB_8888
            else
                Bitmap.Config.RGB_565
            // 建立对应 bitmap
            val bitmap = Bitmap.createBitmap(w, h, config)
            // 建立对应 bitmap 的画布
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, w, h)
            // 把 drawable 内容画到画布中
            drawable.draw(canvas)
            return bitmap
        }

        /*
         * Bitmap → Drawable
         */
        fun bitmap2Drawable(bm: Bitmap?): Drawable? {
            return if (bm == null) {
                null
            } else BitmapDrawable(appCtx.resources, bm)
        }
    }

    /**
     * @author 杨福海（michael） www.yangfuhai.com
     * @version 1.0
     * title 缓存管理器
     */
    open inner class ACacheManager(
        private val cacheDir: File,
        private val sizeLimit: Long,
        private val countLimit: Int
    ) {
        // 只在本管理器的锁内扫描和更新。插入顺序即 LRU，计数从同一份记录派生。
        private val sizes = LinkedHashMap<File, Long>()
        private var bytes = 0L
        private var loaded = false

        private fun checkDirectory() {
            if (!Files.isDirectory(cacheDir.toPath(), NOFOLLOW_LINKS)) throw IOException("缓存目录不可用")
        }

        private fun attributes(file: File): BasicFileAttributes? = try {
            Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        } catch (_: NoSuchFileException) {
            null
        }

        private fun scan() {
            checkDirectory()
            val files = cacheDir.listFiles() ?: throw IOException("无法读取缓存目录")
            val current = files.mapNotNull { file ->
                if (file.name.toIntOrNull()?.toString() != file.name) return@mapNotNull null
                val attrs = attributes(file)?.takeIf { it.isRegularFile } ?: return@mapNotNull null
                file to attrs
            }.sortedWith(compareBy({ it.second.lastModifiedTime() }, { it.first.name }))
            val total = current.fold(0L) { sum, (_, attrs) -> Math.addExact(sum, attrs.size()) }
            // 重扫只移除已消失项，保留已知项的实际访问顺序，不依赖文件时间精度。
            if (loaded) sizes.keys.retainAll(current.mapTo(HashSet()) { it.first })
            current.forEach { (file, attrs) -> sizes[file] = attrs.size() }
            bytes = total
            loaded = true
        }

        private fun record(file: File, size: Long, touch: Boolean = true) {
            bytes = Math.addExact(bytes - (sizes[file] ?: 0L), size)
            if (touch) sizes.remove(file)
            sizes[file] = size
        }

        // 只对账，不改变访问顺序。读取失败不表示文件已删除。
        private fun reconcile(file: File): Boolean {
            val current = try {
                attributes(file)
            } catch (_: IOException) {
                return false
            } catch (_: SecurityException) {
                return false
            }
            if (current == null) {
                bytes -= sizes.remove(file) ?: 0L
                return false
            }
            if (!current.isRegularFile) return false
            record(file, current.size(), touch = false)
            return true
        }

        private fun removeEntry(file: File, delete: (File) -> Boolean): Boolean {
            if (!reconcile(file)) return false
            val reported = try {
                delete(file)
            } catch (_: IOException) {
                false
            } catch (_: SecurityException) {
                false
            }
            // 回执失败时文件也可能已消失；回执成功时同名文件也可能已重现。
            reconcile(file)
            return reported && file !in sizes
        }

        private fun reserve(target: File, size: Long, delete: (File) -> Boolean) {
            if (size > sizeLimit || countLimit < 1) throw ACacheQuotaException("缓存项目超过配额")
            checkDirectory()
            if (!loaded) scan()
            val existing = attributes(target)
            if (existing != null && !existing.isRegularFile) throw IOException("缓存目标不是普通文件")

            fun fits(): Boolean {
                val old = sizes[target]
                val count = sizes.size.toLong() + if (old == null) 1L else 0L
                return count <= countLimit && bytes - (old ?: 0L) <= sizeLimit - size
            }
            if (fits()) return
            // 系统可能先清除了较新的缓存。先核对已登记项，避免为已释放的空间误删另一件。
            val candidates = sizes.keys.filter { it != target }
            for (candidate in candidates) reconcile(candidate)
            if (fits()) return
            // 固定一次候选集，删除失败或零字节条目都不能导致反复选择同一文件。
            for (candidate in candidates) {
                if (candidate !in sizes) continue
                removeEntry(candidate, delete)
                if (fits()) return
            }
            scan()
            if (!fits()) throw ACacheQuotaException("缓存空间不足，保留原值")
        }

        @Synchronized
        internal fun write(key: String, data: ByteArray, delete: (File) -> Boolean = File::delete) {
            val file = newFile(key)
            val size = data.size.toLong()
            reserve(file, size, delete)
            // 先写同目录独占临时文件，失败不能截断正在使用的旧值。
            val pending = Files.createTempFile(cacheDir.toPath(), ".acache-", ".pending")
            try {
                Files.write(pending, data)
                Files.move(pending, file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            } catch (failure: Exception) {
                try { Files.deleteIfExists(pending) } catch (cleanup: Exception) { failure.addSuppressed(cleanup) }
                throw failure
            }
            record(file, size)
        }

        /** 兼容旧调用方登记已经写好的同目录缓存件。 */
        @Synchronized
        fun put(file: File) {
            require(file.parentFile == cacheDir && file.name.toIntOrNull()?.toString() == file.name)
            val size = attributes(file)?.takeIf { it.isRegularFile }?.size() ?: throw IOException("缓存文件不可用")
            reserve(file, size, File::delete)
            record(file, size)
        }

        @Synchronized
        operator fun get(key: String): File {
            checkDirectory()
            val file = newFile(key)
            val attrs = attributes(file) ?: return file
            if (!attrs.isRegularFile) throw IOException("缓存目标不是普通文件")
            if (!loaded) scan()
            file.setLastModified(System.currentTimeMillis())
            record(file, attrs.size())
            return file
        }

        fun newFile(key: String): File = File(cacheDir, key.hashCode().toString())

        @Synchronized
        fun remove(key: String): Boolean {
            checkDirectory()
            if (!loaded) scan()
            val removed = removeEntry(newFile(key), File::delete)
            if (!removed) scan()
            return removed
        }

        @Synchronized
        fun clear() {
            scan()
            for (file in sizes.keys.toList()) removeEntry(file, File::delete)
        }

        @Synchronized
        internal fun usage(rescan: Boolean = false): Pair<Long, Long> {
            if (!loaded || rescan) scan()
            return bytes to sizes.size.toLong()
        }
    }

}
