package io.legado.app.lib.mobi

import io.legado.app.lib.mobi.entities.FdstHeader
import io.legado.app.lib.mobi.entities.Fragment
import io.legado.app.lib.mobi.entities.KF8Pos
import io.legado.app.lib.mobi.entities.KF8Resource
import io.legado.app.lib.mobi.entities.KF8Section
import io.legado.app.lib.mobi.entities.MobiEntryHeaders
import io.legado.app.lib.mobi.entities.NCX
import io.legado.app.lib.mobi.entities.Skeleton
import io.legado.app.lib.mobi.entities.TOC
import io.legado.app.lib.mobi.utils.readString
import io.legado.app.lib.mobi.utils.readUInt32
import java.nio.ByteBuffer
import java.util.Locale

/**
 * Kindle Format 8 Book
 */
@Suppress("SpellCheckingInspection")
class KF8Book(
    pdbFile: PDBFile,
    headers: MobiEntryHeaders,
    kf8BoundaryOffset: Int,
    resourceStart: Int
) : MobiBook(pdbFile, headers, kf8BoundaryOffset, resourceStart) {

    private var fdstTableStarts: IntArray? = null
    private var fdstTableEnds: IntArray? = null
    private lateinit var skelTable: List<Skeleton>
    private lateinit var fragTable: List<Fragment>
    private var kf8 = headers.kf8!!
    lateinit var sections: List<KF8Section>
    lateinit var sectionIdMap: LinkedHashMap<Int, ArrayList<TOC>>

    init {
        readFdstTable()
        readSkelTable()
        readFragTable()
        processSections()
        processNCX()
        processSectionsMap()
    }

    /**
     * 建立 section id -> toc 的 map
     */
    private fun processSectionsMap() {
        sectionIdMap = linkedMapOf()
        if (toc == null) {
            return
        }
        fun fmap(item: TOC) {
            val index = getIndexByHref(item.href)
            if (index == -1) return
            val array = sectionIdMap.getOrPut(index) { arrayListOf() }
            array.add(item)
            item.subitems?.forEach(::fmap)
        }
        toc!!.forEach(::fmap)
    }

    fun parsePosURI(href: String): KF8Pos? = parseKf8Position(href)

    private fun parseResourceURI(href: String): KF8Resource? {
        val match = kindleResourceRegex.find(href) ?: return null
        val resourceType = match.groupValues[1]
        val id = match.groupValues[2].toInt(32)
        val type = match.groupValues[3]
        return KF8Resource(resourceType, id, type)
    }

    fun getResourceByHref(href: String): ByteArray? {
        if (href.startsWith("recindex:")) {
            val recindex = href.substringAfter("recindex:").toIntOrNull() ?: return null
            return getResource(recindex - 1).array()
        }
        val resource = parseResourceURI(href) ?: return null
        if (resource.resourceType == "flow") return null
        return getResource(resource.id - 1).array()
    }

    fun getFlowText(href: String): String? {
        val resource = parseResourceURI(href) ?: return null
        if (resource.resourceType != "flow") return null
        val starts = fdstTableStarts ?: return null
        val ends = fdstTableEnds ?: return null
        val index = resource.id
        if (index !in starts.indices || index !in ends.indices) return null
        val start = starts[index]
        val len = ends[index] - start
        if (start < 0 || len <= 0) return null
        return runCatching { String(getRaw(start, len), charset) }.getOrNull()
    }

    fun getSectionByHref(href: String): KF8Section? {
        val index = getIndexByHref(href)
        return sections.getOrNull(index)
    }

    private fun getIndexByHref(href: String): Int {
        val pos = parsePosURI(href) ?: return -1
        return sections.indexByFid(pos.fid)
    }

    fun getTextByHref(href: String, nextHref: String): String {
        return String(kf8SectionBytes(sections, href, nextHref, ::getRaw), charset)
    }

    fun getSectionText(section: KF8Section): String {
        val skel = section.skeleton
        val frags = section.frags
        val length = section.length
        val raw = getRaw(skel.offset, length)
        val skeleton = ByteArray(raw.size)
        var leftBytes = raw.size
        raw.copyInto(skeleton, 0, 0, skel.length)
        leftBytes -= skel.length
        for (frag in frags) {
            val insertOffset = frag.insertOffset - skel.offset
            val offset = skel.length + frag.offset
            skeleton.copyInto(
                skeleton,
                insertOffset + frag.length,
                insertOffset,
                skeleton.size - leftBytes
            )
            raw.copyInto(skeleton, insertOffset, offset, offset + frag.length)
            leftBytes -= frag.length
        }
        return String(skeleton, charset)
    }

    private fun getRaw(offset: Int, len: Int): ByteArray {
        val inputStream = getTextRecordInputStream()
        val byteArray = ByteArray(len)
        inputStream.skip(offset.toLong())
        inputStream.read(byteArray)
        return byteArray
    }

    private fun processNCX() {
        val ncx = getNCX() ?: return
        fun fmap(item: NCX): TOC {
            val (fid, off) = item.pos!!
            val href = makePosURI(fid, off)
            return TOC(item.label, href, item.children?.map(::fmap))
        }
        toc = ncx.map(::fmap)
    }

    private fun makePosURI(fid: Int, off: Int): String {
        val encodedFid = fid.toString(32).uppercase(Locale.ROOT).padStart(4, '0')
        val encodedOff = off.toString(32).uppercase(Locale.ROOT).padStart(10, '0')
        return "kindle:pos:fid:$encodedFid:off:$encodedOff"
    }

    private fun processSections() {
        sections = skelTable.fold(arrayListOf()) { arr, skel ->
            val last = arr.lastOrNull()
            val index = arr.size
            val fragStart = last?.fragEnd ?: 0
            val fragEnd = fragStart + skel.numFrag
            val frags = fragTable.slice(fragStart..<fragEnd)
            val length = skel.length + frags.sumOf { it.length }
            val totalLength = (last?.totalLength ?: 0) + length
            val href = frags.firstOrNull()?.let { makePosURI(it.index, 0) } ?: ""
            val section = KF8Section(index, skel, frags, fragEnd, length, totalLength, href)
            last?.next = section
            arr.add(section)
            arr
        }
    }

    private fun readFragTable() {
        val fragData = getIndexData(kf8.frag)
        fragTable = fragData.table.map { indexEntry ->
            val tagMap = indexEntry.tagMap
            Fragment(
                indexEntry.label.toInt(),
                fragData.cncx[tagMap[2].tagValues[0]],
                tagMap[4].tagValues[0],
                tagMap[6].tagValues[0],
                tagMap[6].tagValues[1]
            )
        }
    }

    private fun readSkelTable() {
        skelTable = getIndexData(kf8.skel).table.mapIndexed { index, indexEntry ->
            val tagMap = indexEntry.tagMap
            Skeleton(
                index,
                indexEntry.label,
                tagMap[1].tagValues[0],
                tagMap[6].tagValues[0],
                tagMap[6].tagValues[1],
            )
        }
    }

    private fun readFdstTable() {
        try {
            val fdstBuffer = getRecord(kf8.fdst)
            val fdstHeader = readFdstHeader(fdstBuffer)
            fdstTableStarts = IntArray(fdstHeader.numEntries)
            fdstTableEnds = IntArray(fdstHeader.numEntries)
            fdstBuffer.position(12)
            for (i in 0..<fdstHeader.numEntries) {
                fdstTableStarts!![i] = fdstBuffer.readUInt32()
                fdstTableEnds!![i] = fdstBuffer.readUInt32()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun readFdstHeader(buffer: ByteBuffer): FdstHeader {
        val magic = buffer.readString(0, 4)
        if (magic != "FDST") error("Missing FDST record")
        val numEntries = buffer.readUInt32(8)
        return FdstHeader(magic, numEntries)
    }

    companion object {
        // 目录中的章地址带十进制序号，NCX 中的原地址不带序号。
        val kindlePosRegex = "(?:[0-9]+:)?kindle:pos:fid:([0-9A-Va-v]+):off:([0-9A-Va-v]+)".toRegex()
        val kindleResourceRegex =
            "kindle:(flow|embed):(\\w+)(?:\\?mime=(\\w+/[-+.\\w]+))?".toRegex()
    }

}

private fun parseKf8Position(href: String): KF8Pos? {
    val match = KF8Book.kindlePosRegex.matchEntire(href) ?: return null
    val fid = match.groupValues[1].toIntOrNull(32) ?: return null
    val off = match.groupValues[2].toIntOrNull(32) ?: return null
    return KF8Pos(fid, off)
}

private fun List<KF8Section>.indexByFid(fid: Int) =
    indexOfFirst { section -> section.frags.any { it.index == fid } }

/** 只拼当前节。末章没有下一锚点，后继线性节仍由 MobiFile 按原顺序追加。 */
internal fun kf8SectionBytes(
    sections: List<KF8Section>,
    href: String,
    nextHref: String,
    read: (offset: Int, length: Int) -> ByteArray,
): ByteArray {
    data class Anchor(val section: KF8Section, val fragment: Int, val offset: Int)

    fun locate(uri: String): Anchor {
        val pos = requireNotNull(parseKf8Position(uri)) { "Invalid KF8 position" }
        val section = requireNotNull(sections.getOrNull(sections.indexByFid(pos.fid))) { "Unknown KF8 fragment" }
        val index = section.frags.indexOfFirst { it.index == pos.fid }
        require(pos.offset in 0..section.frags[index].length) { "Invalid KF8 offset" }
        return Anchor(section, index, pos.offset)
    }

    val start = locate(href)
    val section = start.section
    val end = if (nextHref.isEmpty()) null else locate(nextHref)
    require(end == null || end.section.index >= section.index) { "Reversed KF8 section" }
    val stop = end?.takeIf { it.section === section }
    val first = start.fragment
    val last = stop?.fragment ?: section.frags.lastIndex
    val lastOffset = stop?.offset ?: section.frags[last].length
    require(first < last || first == last && start.offset <= lastOffset) { "Reversed KF8 range" }

    // fid/off 和骨架插入位置均以字节计。裁掉前面片段及首段前缀后，后续插入位置也须前移。
    val skel = section.skeleton
    var dropped = section.frags.subList(0, first).sumOf { it.length }
    val length = section.frags.subList(first, last + 1).sumOf { it.length }
    val tail = section.frags[last].length - lastOffset
    val result = ByteArray(skel.length + length - start.offset - tail)
    val raw = read(skel.offset, section.length)
    raw.copyInto(result, 0, 0, skel.length)
    var used = skel.length
    for (i in first..last) {
        val frag = section.frags[i]
        val from = if (i == first) start.offset else 0
        val until = if (i == last) lastOffset else frag.length
        val insert = frag.insertOffset - skel.offset - dropped
        val offset = skel.length + frag.offset
        result.copyInto(result, insert + until - from, insert, used)
        raw.copyInto(result, insert, offset + from, offset + until)
        used += until - from
        dropped += from
    }
    return result
}
