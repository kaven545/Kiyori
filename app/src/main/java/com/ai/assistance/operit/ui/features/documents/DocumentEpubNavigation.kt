package com.ai.assistance.operit.ui.features.documents

import java.net.URI
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import org.jsoup.select.NodeTraversor
import org.jsoup.select.NodeVisitor

internal data class DocumentEpubReference(val path: String, val fragment: String?)
internal data class DocumentEpubNavigationItem(val title: String, val target: DocumentEpubReference?, val depth: Int)
internal data class DocumentEpubText(val text: String, val anchors: Map<String, Int>)

/** 目录是正文的定位投影，不改写 spine 顺序或既有分段，因此旧阅读进度仍有相同含义。 */
internal object DocumentEpubNavigation {
    private const val maxEntries = 4096
    private const val maxDepth = 32

    fun read(book: Document, packagePath: String, read: (String) -> String, entryLimit: Int = maxEntries): List<DocumentEpubNavigationItem> {
        val manifest = book.getAllElements().filter { it.localName() == "item" }
        val navItems = manifest.filter { "nav" in it.attr("properties").split(Regex("\\s+")) }
        require(navItems.size <= 1) { "EPUB 包含多个导航文档" }
        val result = mutableListOf<DocumentEpubNavigationItem>()
        fun add(title: String, href: String?, base: String, depth: Int) {
            require(result.size < entryLimit && depth <= maxDepth) { "EPUB 目录超过层级或条目上限" }
            require(title.isNotBlank()) { "EPUB 目录标题为空" }
            result += DocumentEpubNavigationItem(title.take(200), href?.let { reference(base, it) }, depth)
        }
        if (navItems.isNotEmpty()) {
            val path = reference(packagePath, navItems.single().attr("href")).also {
                require(it.fragment == null) { "EPUB 导航文档不能指定锚点" }
            }.path
            // 只解析字符串；不会加载链接、CSS、图片或运行脚本。TOC 与 landmarks/page-list 不混合。
            val document = Jsoup.parse(read(path))
            val toc = document.select("nav").filter { element ->
                element.attributes().any { attribute ->
                    val prefix = attribute.key.substringBefore(':', "")
                    attribute.key.endsWith(":type") && prefix.isNotEmpty() &&
                        (listOf(element) + element.parents()).firstOrNull { it.hasAttr("xmlns:$prefix") }?.attr("xmlns:$prefix") == "http://www.idpf.org/2007/ops" &&
                        "toc" in attribute.value.split(Regex("\\s+"))
                }
            }
            require(toc.size == 1) { "EPUB 导航文档必须包含一个阅读目录" }
            fun walk(list: Element, depth: Int) {
                require(depth <= maxDepth) { "EPUB 目录层级过深" }
                list.children().filter { it.localName() == "li" }.forEach { item ->
                    val label = requireNotNull(item.children().firstOrNull { it.localName() in setOf("a", "span") }) { "EPUB 目录缺少标题" }
                    add(label.text(), if (label.localName() == "a") label.attr("href").also { require(it.isNotBlank()) { "EPUB 目录缺少目标" } } else null, path, depth)
                    item.children().filter { it.localName() == "ol" }.forEach { walk(it, depth + 1) }
                }
            }
            val list = requireNotNull(toc.single().children().firstOrNull { it.localName() == "ol" }) { "EPUB 目录缺少列表" }
            walk(list, 0)
        } else {
            // EPUB 2 由 spine@toc 指定 NCX，不能凭文件名猜测，也不能混用 EPUB 3 的 landmarks。
            val tocId = book.getAllElements().firstOrNull { it.localName() == "spine" }?.attr("toc").orEmpty()
            if (tocId.isEmpty()) return emptyList()
            val item = requireNotNull(manifest.firstOrNull { it.attr("id") == tocId }) { "EPUB NCX 引用缺失" }
            require(item.attr("media-type") == "application/x-dtbncx+xml") { "EPUB NCX 类型无效" }
            val path = reference(packagePath, item.attr("href")).also { require(it.fragment == null) }.path
            val source = read(path)
            require(!source.contains("<!ENTITY", ignoreCase = true)) { "EPUB NCX 包含不支持的实体声明" }
            // 标准 EPUB 2 NCX 常带公共 DOCTYPE。Jsoup 只解析字符串，不加载 DTD 或展开外部实体。
            val map = requireNotNull(Jsoup.parse(source, "", Parser.xmlParser()).getAllElements().firstOrNull { it.localName() == "navMap" }) { "EPUB NCX 缺少目录" }
            fun walk(parent: Element, depth: Int) {
                require(depth <= maxDepth) { "EPUB 目录层级过深" }
                parent.children().filter { it.localName() == "navPoint" }.forEach { point ->
                    val label = point.children().firstOrNull { it.localName() == "navLabel" }?.text().orEmpty()
                    val target = point.children().firstOrNull { it.localName() == "content" }?.attr("src")
                    require(!target.isNullOrBlank()) { "EPUB NCX 目录缺少目标" }
                    add(label, target, path, depth)
                    if (point.children().any { it.localName() == "navPoint" }) walk(point, depth + 1)
                }
            }
            walk(map, 0)
        }
        require(result.isNotEmpty()) { "EPUB 阅读目录为空" }
        return result
    }

    fun reference(base: String, relative: String): DocumentEpubReference {
        require(relative.isNotEmpty() && relative.length <= 4096) { "EPUB 目录引用为空或过长" }
        val uri = URI(null, null, base, null).resolve(relative).normalize()
        require(!uri.isAbsolute && uri.authority == null && uri.query == null) { "EPUB 目录不支持外部引用" }
        val path = requireNotNull(uri.path)
        require(path.isNotBlank() && !path.startsWith('/') && '\\' !in path && '\u0000' !in path &&
            path.split('/').none { it == ".." }) { "EPUB 目录引用超出包范围" }
        return DocumentEpubReference(path, uri.fragment?.takeIf { it.isNotEmpty() })
    }

    fun project(body: Element, requestedAnchors: Set<String>, blockBreaks: Boolean = false,
        textLimit: Int = DOCUMENT_READ_LIMIT): DocumentEpubText {
        val text = StringBuilder()
        val anchors = linkedMapOf<String, Int>()
        NodeTraversor.traverse(object : NodeVisitor {
            override fun head(node: Node, depth: Int) {
                when (node) {
                    is TextNode -> {
                        require(text.length.toLong() + node.wholeText.length <= textLimit) { "EPUB 章节文字超过阅读上限" }
                        text.append(node.wholeText)
                    }
                    is Element -> {
                        listOf(node.id(), if (node.localName() == "a") node.attr("name") else "").filter { it in requestedAnchors }.distinct().forEach {
                            require(anchors.put(it, text.length) == null) { "EPUB 章节包含重复锚点" }
                        }
                        if (node.localName() == "br") text.append('\n')
                    }
                }
                require(text.length <= textLimit) { "EPUB 章节文字超过阅读上限" }
            }
            override fun tail(node: Node, depth: Int) {
                // 在一次遍历中投影段落边界，避免给数万兄弟节点逐个 after() 插入节点的平方级开销。
                if (blockBreaks && node is Element && node.localName() in blockTags) {
                    require(text.length < textLimit) { "EPUB 章节文字超过阅读上限" }
                    text.append('\n')
                }
            }
        }, body)
        return DocumentEpubText(text.toString(), anchors)
    }

    private fun Element.localName() = tagName().substringAfter(':')
    private val blockTags = setOf("p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "li")
}
