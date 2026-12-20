package com.ai.assistance.operit.core.tools.defaultTool.websession.browser

import androidx.compose.runtime.Immutable
import com.kiyori.runtime.browser.browser.BookmarkFolderIndex
import com.kiyori.runtime.browser.browser.BookmarkMergePlan
import com.kiyori.runtime.browser.browser.BrowserRecordOrder
import com.kiyori.runtime.browser.browser.normalizeWebSessionBookmarkUrl
import kotlinx.serialization.Serializable

@Immutable
internal data class WebSessionBookmarkDraft(
    val title: String,
    val url: String,
    val iconUrl: String,
    val folderId: Long?,
    val newFolderTitle: String = "",
)

@Serializable
internal data class WebSessionBookmarkArchive(
    val version: Int = WEB_SESSION_BOOKMARK_ARCHIVE_VERSION,
    val folders: List<WebSessionBookmarkFolder>,
    val bookmarks: List<WebSessionBookmark>,
)

internal data class WebSessionBookmarkCollection(
    val folders: List<WebSessionBookmarkFolder>,
    val bookmarks: List<WebSessionBookmark>,
) {
    // copy() 创建新快照时不会继承旧索引。目录计数按原始所属目录一次汇总。
    val index by lazy { folders.folderIndex() }
    val totals by lazy {
        val direct = bookmarks.asSequence()
            .filter { index.accepts(it.folderId, it.secret) }
            .mapNotNull { it.folderId }
            .groupingBy { it }
            .eachCount()
        index.counts(direct)
    }

    fun validStructure(): Boolean {
        if (!index.isValid || folders.any { it.title.isBlank() }) return false
        val occupied = folders.mapTo(hashSetOf()) { it.id }
        return bookmarks.all { occupied.add(it.id) && index.accepts(it.folderId, it.secret) }
    }
}

private fun List<WebSessionBookmarkFolder>.folderIndex(): BookmarkFolderIndex =
    BookmarkFolderIndex(map {
        BookmarkFolderIndex.Folder(it.id, it.parentId, it.title, it.secret, it.order, it.createdAt)
    })

/** 只冻结即将受影响的项。无关文件夹的修改无需让用户重新确认。 */
internal data class BookmarkRemoval(
    val folders: Map<Long, WebSessionBookmarkFolder>,
    val bookmarks: Map<Long, WebSessionBookmark>,
    val keepFolders: Boolean,
)

internal fun WebSessionBookmarkCollection.folderRemoval(
    folder: WebSessionBookmarkFolder,
    keepFolders: Boolean,
): BookmarkRemoval {
    val ids = index.descendants(folder.id) + folder.id
    val affected = folders.filter { it.id in ids && it.secret == folder.secret }.associateBy { it.id }
    check(affected[folder.id] == folder) { "书签文件夹已变更" }
    return BookmarkRemoval(
        affected,
        bookmarks.filter { it.folderId in ids && it.secret == folder.secret }.associateBy { it.id },
        keepFolders,
    )
}

private fun WebSessionBookmarkCollection.removeConfirmed(removal: BookmarkRemoval): WebSessionBookmarkCollection {
    val ids = removal.folders.keys
    check(removal.bookmarks.isNotEmpty() || ids.isNotEmpty())
    // 在 DataStore.edit 内读取最新内容，检查新增子目录、移入、移动、编辑和同 ID 重建。
    if (ids.isNotEmpty()) {
        val actual = folders.filter { it.id in ids || it.parentId in ids }.associateBy { it.id }
        check(actual == removal.folders) { "文件夹结构已变化，请重新确认" }
    }
    val current = bookmarks.filter { it.id in removal.bookmarks || it.folderId in ids }.associateBy { it.id }
    check(current == removal.bookmarks) { "待删除的书签已变化，请重新确认" }
    return copy(
        folders = if (removal.keepFolders) folders else folders.filterNot { it.id in ids },
        bookmarks = bookmarks.filterNot { it.id in removal.bookmarks },
    )
}

internal data class WebSessionBookmarkFolderTreeEntry(
    val id: Long,
    val title: String,
    val depth: Int,
)

internal sealed interface WebSessionBookmarkMutation {
    data class CreateFolder(val title: String, val parentId: Long?, val secret: Boolean) :
        WebSessionBookmarkMutation

    data class RenameFolder(val folderId: Long, val title: String) : WebSessionBookmarkMutation

    data class MoveFolder(val folderId: Long, val parentId: Long?) : WebSessionBookmarkMutation

    data class RemoveConfirmed(val removal: BookmarkRemoval) : WebSessionBookmarkMutation

    data class SaveBookmark(val draft: WebSessionBookmarkDraft, val secret: Boolean) :
        WebSessionBookmarkMutation

    data class UpdateBookmark(val bookmarkId: Long, val draft: WebSessionBookmarkDraft) :
        WebSessionBookmarkMutation

    data class MoveBookmark(val bookmarkId: Long, val folderId: Long?) : WebSessionBookmarkMutation

    data class SetBookmarkSecret(val bookmarkId: Long, val secret: Boolean) :
        WebSessionBookmarkMutation

    data class SetFolderOrder(
        val parentId: Long?,
        val secret: Boolean,
        val orderedIds: List<Long>,
    ) : WebSessionBookmarkMutation

    data class SetBookmarkOrder(
        val folderId: Long?,
        val secret: Boolean,
        val orderedIds: List<Long>,
    ) : WebSessionBookmarkMutation

    data class AddBookmarkToHome(val bookmarkId: Long) : WebSessionBookmarkMutation

    data class AddFolderToHome(val folderId: Long) : WebSessionBookmarkMutation

    data class ImportArchive(val archive: WebSessionBookmarkArchive, val secret: Boolean) :
        WebSessionBookmarkMutation
}

internal fun applyWebSessionBookmarkMutation(
    collection: WebSessionBookmarkCollection,
    mutation: WebSessionBookmarkMutation,
    now: Long,
): WebSessionBookmarkCollection =
    when (mutation) {
        is WebSessionBookmarkMutation.CreateFolder ->
            collection.createFolder(mutation.title, mutation.parentId, mutation.secret, now).first
        is WebSessionBookmarkMutation.RenameFolder -> collection.renameFolder(mutation.folderId, mutation.title)
        is WebSessionBookmarkMutation.MoveFolder -> collection.moveFolder(mutation.folderId, mutation.parentId)
        is WebSessionBookmarkMutation.RemoveConfirmed -> collection.removeConfirmed(mutation.removal)
        is WebSessionBookmarkMutation.SaveBookmark -> collection.saveBookmark(mutation.draft, mutation.secret, now)
        is WebSessionBookmarkMutation.UpdateBookmark -> collection.updateBookmark(mutation.bookmarkId, mutation.draft, now)
        is WebSessionBookmarkMutation.MoveBookmark -> collection.moveBookmark(mutation.bookmarkId, mutation.folderId)
        is WebSessionBookmarkMutation.SetBookmarkSecret ->
            collection.setBookmarkSecret(mutation.bookmarkId, mutation.secret)
        is WebSessionBookmarkMutation.SetFolderOrder ->
            collection.setFolderOrder(mutation.parentId, mutation.secret, mutation.orderedIds)
        is WebSessionBookmarkMutation.SetBookmarkOrder ->
            collection.setBookmarkOrder(mutation.folderId, mutation.secret, mutation.orderedIds)
        is WebSessionBookmarkMutation.AddBookmarkToHome -> collection.addBookmarkToHome(mutation.bookmarkId, now)
        is WebSessionBookmarkMutation.AddFolderToHome -> collection.addFolderToHome(mutation.folderId, now)
        is WebSessionBookmarkMutation.ImportArchive -> collection.importArchive(mutation.archive, mutation.secret, now)
    }

internal fun WebSessionBookmarkCollection.canMoveFolder(folderId: Long, parentId: Long?): Boolean =
    index.canMove(folderId, parentId)

internal fun WebSessionBookmarkCollection.descendantFolderIds(folderId: Long): Set<Long> =
    index.descendants(folderId)

internal fun WebSessionBookmarkCollection.bookmarkCount(folderId: Long, secret: Boolean): Int =
    if (index.accepts(folderId, secret)) totals[folderId] ?: 0 else 0

internal fun buildWebSessionBookmarkFolderTree(
    folders: List<WebSessionBookmarkFolder>,
    secret: Boolean,
): List<WebSessionBookmarkFolderTreeEntry> = folders.folderIndex().treeEntries(secret)

internal fun BookmarkFolderIndex.treeEntries(secret: Boolean): List<WebSessionBookmarkFolderTreeEntry> =
    ordered().mapNotNull { entry ->
        val folder = entry.folder
        if (folder.secret != secret) null
        else WebSessionBookmarkFolderTreeEntry(folder.id, folder.title, entry.depth)
    }

internal fun WebSessionBookmarkCollection.buildBookmarkArchive(
    folderId: Long?,
    secret: Boolean,
): WebSessionBookmarkArchive {
    require(folderId == null || folders.any { it.id == folderId && it.secret == secret }) {
        "Bookmark folder does not exist in the selected space: $folderId"
    }
    val includedFolderIds =
        if (folderId == null) {
            folders.filter { it.secret == secret }.mapTo(mutableSetOf()) { it.id }
        } else {
            (descendantFolderIds(folderId) + folderId).toMutableSet()
        }
    return WebSessionBookmarkArchive(
        folders =
            folders
                .filter { it.secret == secret && it.id in includedFolderIds }
                .map { folder ->
                    if (folder.id == folderId) folder.copy(parentId = null) else folder
                },
        bookmarks =
            bookmarks.filter { bookmark ->
                bookmark.secret == secret &&
                    if (folderId == null) true else bookmark.folderId in includedFolderIds
            },
    )
}

internal fun isValidWebSessionBookmarkArchive(archive: WebSessionBookmarkArchive): Boolean {
    if (archive.version != WEB_SESSION_BOOKMARK_ARCHIVE_VERSION) return false
    // 导出只覆盖一个空间。混合来源不能整份强制映射到普通空间。
    val sourceSpace = archive.folders.firstOrNull()?.secret ?: archive.bookmarks.firstOrNull()?.secret
    if (archive.folders.any { it.secret != sourceSpace }) return false
    if (archive.bookmarks.any { it.secret != sourceSpace || normalizeWebSessionBookmarkUrl(it.url) == null }) return false
    return WebSessionBookmarkCollection(archive.folders, archive.bookmarks).validStructure()
}

private fun WebSessionBookmarkCollection.createFolder(
    rawTitle: String,
    parentId: Long?,
    secret: Boolean,
    now: Long,
): Pair<WebSessionBookmarkCollection, Long?> {
    val title = rawTitle.trim()
    if (title.isBlank()) return this to null
    if (parentId != null && folders.none { it.id == parentId && it.secret == secret }) return this to null
    val targetParentId = parentId
    val existing = folders.firstOrNull {
        it.parentId == targetParentId && it.secret == secret && it.title.equals(title, ignoreCase = true)
    }
    if (existing != null) return this to existing.id
    val id = nextBookmarkStorageId(now)
    val folder =
        WebSessionBookmarkFolder(
            id = id,
            title = title,
            parentId = targetParentId,
            createdAt = now,
            order = nextFolderOrder(targetParentId, secret),
            secret = secret,
        )
    return copy(folders = folders + folder) to id
}

private fun WebSessionBookmarkCollection.renameFolder(
    folderId: Long,
    rawTitle: String,
): WebSessionBookmarkCollection {
    val title = rawTitle.trim()
    if (title.isBlank()) return this
    return copy(folders = folders.map { if (it.id == folderId) it.copy(title = title) else it })
}

private fun WebSessionBookmarkCollection.moveFolder(
    folderId: Long,
    parentId: Long?,
): WebSessionBookmarkCollection {
    if (!canMoveFolder(folderId, parentId)) return this
    val folder = folders.first { it.id == folderId }
    if (folder.parentId == parentId) return this
    val order = nextFolderOrder(parentId, folder.secret)
    return copy(
        folders = folders.map { if (it.id == folderId) it.copy(parentId = parentId, order = order) else it },
    )
}

private fun WebSessionBookmarkCollection.saveBookmark(
    draft: WebSessionBookmarkDraft,
    secret: Boolean,
    now: Long,
): WebSessionBookmarkCollection {
    val normalizedUrl = normalizeWebSessionBookmarkUrl(draft.url) ?: return this
    val withFolder =
        if (draft.newFolderTitle.isBlank()) {
            if (draft.folderId != null && folders.none { it.id == draft.folderId && it.secret == secret }) return this
            this to draft.folderId
        } else {
            createFolder(draft.newFolderTitle, parentId = null, secret = secret, now = now)
        }
    val target = withFolder.first
    val folderId = withFolder.second
    val title = normalizedBookmarkTitle(draft.title, normalizedUrl)
    val existing = target.bookmarks.firstOrNull {
        it.url == normalizedUrl && it.folderId == folderId && it.secret == secret
    }
    val saved =
        existing?.copy(
            title = title,
            iconUrl = draft.iconUrl.trim(),
            updatedAt = now,
        ) ?: WebSessionBookmark(
            id = target.nextBookmarkStorageId(now),
            url = normalizedUrl,
            title = title,
            iconUrl = draft.iconUrl.trim(),
            folderId = folderId,
            createdAt = now,
            updatedAt = now,
            order = target.nextBookmarkOrder(folderId, secret),
            secret = secret,
        )
    return target.copy(bookmarks = target.bookmarks.filterNot { it.id == saved.id } + saved)
}

private fun WebSessionBookmarkCollection.updateBookmark(
    bookmarkId: Long,
    draft: WebSessionBookmarkDraft,
    now: Long,
): WebSessionBookmarkCollection {
    val original = bookmarks.firstOrNull { it.id == bookmarkId } ?: return this
    val normalizedUrl = normalizeWebSessionBookmarkUrl(draft.url) ?: return this
    val withFolder =
        if (draft.newFolderTitle.isBlank()) {
            if (draft.folderId != null && folders.none { it.id == draft.folderId && it.secret == original.secret }) return this
            this to draft.folderId
        } else {
            createFolder(draft.newFolderTitle, parentId = null, secret = original.secret, now = now)
        }
    val target = withFolder.first
    val folderId = withFolder.second
    // 编辑不能通过覆盖目标 URL 静默删除另一条书签。冲突由编辑器保留草稿并提示。
    if ((folderId != original.folderId || normalizedUrl != original.url) &&
        target.hasConflict(original, folderId, original.secret, normalizedUrl)
    ) throw BookmarkAddressConflict()
    val updated =
        original.copy(
            order = if (original.folderId == folderId) original.order else target.nextBookmarkOrder(folderId, original.secret),
            title = normalizedBookmarkTitle(draft.title, normalizedUrl),
            url = normalizedUrl,
            iconUrl = draft.iconUrl.trim(),
            folderId = folderId,
            updatedAt = now,
        )
    return target.copy(bookmarks = target.bookmarks.map { if (it.id == bookmarkId) updated else it })
}

internal class BookmarkAddressConflict : IllegalArgumentException("目标文件夹中已有该网址，请选择其他文件夹")

private fun WebSessionBookmarkCollection.hasConflict(
    source: WebSessionBookmark,
    folderId: Long?,
    secret: Boolean,
    url: String = source.url,
): Boolean = bookmarks.any {
    it.id != source.id && it.folderId == folderId && it.secret == secret && it.url == url
}

private fun WebSessionBookmarkCollection.moveBookmark(
    bookmarkId: Long,
    folderId: Long?,
): WebSessionBookmarkCollection {
    val bookmark = bookmarks.firstOrNull { it.id == bookmarkId } ?: return this
    if (folderId != null && folders.none { it.id == folderId && it.secret == bookmark.secret }) return this
    if (bookmark.folderId == folderId) return this
    if (hasConflict(bookmark, folderId, bookmark.secret)) throw BookmarkAddressConflict()
    val order = nextBookmarkOrder(folderId, bookmark.secret)
    return copy(
        bookmarks = bookmarks.map { if (it.id == bookmarkId) it.copy(folderId = folderId, order = order) else it },
    )
}

private fun WebSessionBookmarkCollection.setBookmarkSecret(
    bookmarkId: Long,
    secret: Boolean,
): WebSessionBookmarkCollection {
    val bookmark = bookmarks.firstOrNull { it.id == bookmarkId } ?: return this
    if (bookmark.secret == secret) return this
    if (hasConflict(bookmark, null, secret)) throw BookmarkAddressConflict()
    return copy(
        bookmarks =
            bookmarks.map {
                if (it.id == bookmarkId) {
                    it.copy(folderId = null, secret = secret, order = nextBookmarkOrder(null, secret))
                } else {
                    it
                }
            },
    )
}

private fun WebSessionBookmarkCollection.setFolderOrder(
    parentId: Long?,
    secret: Boolean,
    orderedIds: List<Long>,
): WebSessionBookmarkCollection {
    val siblings = folders.filter { it.parentId == parentId && it.secret == secret }
    val orderById = BrowserRecordOrder.permutation(siblings.map { it.id }, orderedIds)
    return copy(
        folders =
            folders.map { folder ->
                if (folder.parentId == parentId && folder.secret == secret) {
                    orderById[folder.id]?.let { folder.copy(order = it) } ?: folder
                } else {
                    folder
                }
            },
    )
}

private fun WebSessionBookmarkCollection.setBookmarkOrder(
    folderId: Long?,
    secret: Boolean,
    orderedIds: List<Long>,
): WebSessionBookmarkCollection {
    val siblings = bookmarks.filter { it.folderId == folderId && it.secret == secret }
    val orderById = BrowserRecordOrder.permutation(siblings.map { it.id }, orderedIds)
    return copy(
        bookmarks =
            bookmarks.map { bookmark ->
                if (bookmark.folderId == folderId && bookmark.secret == secret) {
                    orderById[bookmark.id]?.let { bookmark.copy(order = it) } ?: bookmark
                } else {
                    bookmark
                }
            },
    )
}

private fun WebSessionBookmarkCollection.addBookmarkToHome(
    bookmarkId: Long,
    now: Long,
): WebSessionBookmarkCollection {
    val bookmark = bookmarks.firstOrNull { it.id == bookmarkId && !it.secret } ?: return this
    val withHome = createFolder(HOME_NAVIGATION_FOLDER_TITLE, null, false, now)
    return withHome.first.saveBookmark(
        WebSessionBookmarkDraft(
            title = bookmark.title,
            url = bookmark.url,
            iconUrl = bookmark.iconUrl,
            folderId = withHome.second,
        ),
        secret = false,
        now = now,
    )
}

private fun WebSessionBookmarkCollection.addFolderToHome(
    folderId: Long,
    now: Long,
): WebSessionBookmarkCollection {
    val includedIds = descendantFolderIds(folderId) + folderId
    val source = bookmarks.filter { !it.secret && it.folderId in includedIds }
    if (source.isEmpty()) return this
    val withHome = createFolder(HOME_NAVIGATION_FOLDER_TITLE, null, false, now)
    return withHome.first.mergeBookmarks(
        incoming = source.sortedBy { it.order },
        incomingFolders = emptyList(),
        secret = false,
        now = now,
        fixedDestination = requireNotNull(withHome.second),
    )
}

private fun WebSessionBookmarkCollection.importArchive(
    archive: WebSessionBookmarkArchive,
    secret: Boolean,
    now: Long,
): WebSessionBookmarkCollection {
    require(isValidWebSessionBookmarkArchive(archive)) { "书签备份结构无效" }
    return mergeBookmarks(
        incoming = archive.bookmarks.sortedBy { it.order },
        incomingFolders = archive.folders,
        secret = secret,
        now = now,
    )
}

private fun WebSessionBookmarkCollection.mergeBookmarks(
    incoming: List<WebSessionBookmark>,
    incomingFolders: List<WebSessionBookmarkFolder>,
    secret: Boolean,
    now: Long,
    fixedDestination: Long? = null,
): WebSessionBookmarkCollection {
    val plan = BookmarkMergePlan(index, secret, now)
    val result = bookmarks.associateByTo(linkedMapOf()) { it.id }
    val manualOrder = compareBy<WebSessionBookmark> { it.order }.thenByDescending { it.updatedAt }.thenBy { it.id }
    for (item in bookmarks.sortedWith(manualOrder)) {
        plan.includeBookmark(item.id, item.folderId, item.secret, item.url, item.order)
    }
    plan.mapFolders(incomingFolders.folderIndex())
    val created = plan.newFolders().map { folder ->
        WebSessionBookmarkFolder(
            id = folder.id, title = folder.title, parentId = folder.parentId,
            secret = secret, createdAt = now, order = folder.order,
        )
    }
    val occurrences = hashMapOf<Pair<Long?, String>, Int>()
    for (item in incoming) {
        val url = requireNotNull(normalizeWebSessionBookmarkUrl(item.url))
        val parent = fixedDestination ?: plan.destinationOf(item.folderId)
        // 导入要保留旧备份中的重复项。发送到主页仍按网址合并快捷方式。
        val position = if (fixedDestination == null) {
            val key = parent to url
            val occurrence = occurrences[key] ?: 0
            occurrences[key] = occurrence + 1
            plan.place(parent, url, occurrence)
        } else {
            plan.place(parent, url)
        }
        val previous = result[position.id]
        val title = normalizedBookmarkTitle(item.title, url)
        val icon = item.iconUrl.trim()
        if (previous != null && previous.title == title && previous.iconUrl == icon) continue
        result[position.id] = WebSessionBookmark(
            id = position.id,
            url = url,
            title = title,
            iconUrl = icon,
            folderId = parent,
            createdAt = previous?.createdAt ?: now,
            updatedAt = now,
            order = position.order,
            secret = secret,
        )
    }
    return copy(folders = folders + created, bookmarks = result.values.toList())
}

private fun WebSessionBookmarkCollection.nextBookmarkStorageId(now: Long): Long {
    val used = folders.mapTo(hashSetOf()) { it.id }
    bookmarks.mapTo(used) { it.id }
    return BrowserRecordOrder.unusedId(now, used)
}

private fun WebSessionBookmarkCollection.nextFolderOrder(parentId: Long?, secret: Boolean): Long =
    BrowserRecordOrder.appendAfter(
        folders.asSequence().filter { it.parentId == parentId && it.secret == secret }.maxOfOrNull { it.order } ?: -1L,
    )

private fun WebSessionBookmarkCollection.nextBookmarkOrder(folderId: Long?, secret: Boolean): Long =
    BrowserRecordOrder.appendAfter(
        bookmarks.asSequence().filter { it.folderId == folderId && it.secret == secret }.maxOfOrNull { it.order } ?: -1L,
    )

private fun normalizedBookmarkTitle(rawTitle: String, url: String): String =
    rawTitle.trim().ifBlank { url.substringAfter("://").substringBefore('/').ifBlank { url } }

internal const val WEB_SESSION_BOOKMARK_ARCHIVE_VERSION = 1
internal const val HOME_NAVIGATION_FOLDER_TITLE = "主页导航"
