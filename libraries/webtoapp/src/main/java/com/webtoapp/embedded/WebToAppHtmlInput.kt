package com.webtoapp.embedded

import com.webtoapp.data.model.HtmlConfig
import com.webtoapp.data.model.HtmlFile
import com.webtoapp.util.HtmlProjectHelper
import java.io.File
import kotlinx.coroutines.*

/** 上游预检依赖完整文件清单；目录与清单来自同一个已冻结快照。 */
object WebToAppHtmlInput {
    suspend fun fromDirectory(id: String, directory: File): HtmlConfig = withContext(Dispatchers.IO) {
        require(directory.isDirectory)
        val operation = currentCoroutineContext()
        val files = directory.walkTopDown().filter { it.isFile }.map { file ->
            operation.ensureActive()
            require(!java.nio.file.Files.isSymbolicLink(file.toPath())) { "Symbolic links are not export inputs" }
            val name = file.relativeTo(directory).invariantSeparatorsPath
            HtmlFile(name = name, path = file.path, type = HtmlProjectHelper.detectFileType(name))
        }.toList().sortedBy { it.name }
        require(files.any { it.name == "index.html" }) { "HTML export requires index.html" }
        HtmlConfig(projectId = id, projectDir = directory.path, files = files)
    }
}
