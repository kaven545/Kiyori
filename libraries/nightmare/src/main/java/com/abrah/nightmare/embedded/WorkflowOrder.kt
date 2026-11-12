package com.abrah.nightmare.embedded

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** 顺序是 WorkflowStore 的旁车；原图 JSON 和 savedAt 不受排序影响。 */
class WorkflowOrder(private val dir: File) {
    private val file = File(dir, ".kiyori-workflow-order")

    fun read(): List<String> = if (file.exists())
        file.bufferedReader(Charsets.UTF_8).use { it.readLines() }.filter { it.isNotBlank() }.distinct()
        else emptyList()

    fun write(names: List<String>) {
        // 名称已由 WorkflowStore 校验，不含换行。一次原子替换，禁止先删旧文件；
        // move 失败会明确抛出，不能使用仅记录失败却不返回结果的 finishWrite。
        dir.mkdirs()
        val temp = File.createTempFile(".kiyori-workflow-order-", ".tmp", dir)
        try {
            FileOutputStream(temp).use { stream ->
                stream.write(names.distinct().joinToString("\n", postfix = "\n").toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { temp.delete() }
    }

    fun ordered(names: List<String>): List<String> {
        val existing = names.toSet()
        val pinned = read().filter { it in existing }
        val pinnedSet = pinned.toSet()
        return pinned + names.filter { it !in pinnedSet }
    }
}
