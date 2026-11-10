package io.legado.app.help

import java.io.File

/** Run on a host with an `escape` link in root pointing to the sibling `reader-other`. */
fun main(args: Array<String>) {
    val root = File(args.single())
    check(root.resolve("escape").canonicalFile == root.resolveSibling("reader-other").canonicalFile)
    check(readerScriptFile(root, "/正常/章.txt") == root.resolve("正常/章.txt").canonicalFile)
    check(readerScriptFile(root, "ArchiveTemp/a.txt") == root.resolve("ArchiveTemp/a.txt").canonicalFile)
    for (path in listOf("", "/", "/.", "../secret", "a/../secret", "a/./file", "a//file", "..\\secret",
        "D:/secret", "text\u0000.txt", "text\n.txt", "escape/credential.txt")) {
        check(runCatching { readerScriptFile(root, path) }.exceptionOrNull() is SecurityException) {
            "Unsafe path was not rejected: $path"
        }
    }
    check(readerArchiveEntry(root, "./") == null)
    check(readerArchiveEntry(root, "./folder/a.txt") == root.resolve("folder/a.txt").canonicalFile)
    check(runCatching { readerArchiveEntry(root, "/folder/a.txt") }.exceptionOrNull() is SecurityException)
    check(runCatching { readerArchiveEntry(root, "./escape/new.txt") }.exceptionOrNull() is SecurityException)
    println("Reader script and archive files: 18 paths passed, including a link to a sibling with the same prefix.")
}
