package com.kiyori.runtime.api.speech

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

/** Only remove files owned by this model. Keep unknown files in the directory. */
internal fun deleteSherpaFiles(directory: File, names: List<String>, includeParts: Boolean) {
    val root = directory.toPath()
    if (Files.notExists(root, NOFOLLOW_LINKS)) return
    check(Files.isDirectory(root, NOFOLLOW_LINKS))
    val candidates = names.flatMap { name ->
        require(name.isNotBlank() && name != "." && name != ".." && File(name).name == name)
        if (includeParts) listOf(name, "$name.part") else listOf(name)
    }.map(root::resolve)
    check(candidates.all { Files.notExists(it, NOFOLLOW_LINKS) || Files.isRegularFile(it, NOFOLLOW_LINKS) })
    candidates.forEach { Files.deleteIfExists(it) }
    if (directory.list()?.isEmpty() == true) Files.deleteIfExists(root)
}
