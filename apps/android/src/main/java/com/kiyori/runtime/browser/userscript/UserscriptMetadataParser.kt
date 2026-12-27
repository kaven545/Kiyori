package com.kiyori.runtime.browser.userscript

import com.ai.assistance.operit.core.tools.defaultTool.websession.userscript.ParsedUserscriptMetadata
import com.ai.assistance.operit.core.tools.defaultTool.websession.userscript.UserscriptHeaderEntry
import com.ai.assistance.operit.core.tools.defaultTool.websession.userscript.UserscriptIconSet
import com.ai.assistance.operit.core.tools.defaultTool.websession.userscript.UserscriptInjectInto
import com.ai.assistance.operit.core.tools.defaultTool.websession.userscript.UserscriptRequireEntry
import com.ai.assistance.operit.core.tools.defaultTool.websession.userscript.UserscriptResourceEntry
import com.ai.assistance.operit.core.tools.defaultTool.websession.userscript.UserscriptRunAt

internal object UserscriptMetadataParser {
    private val metadataBlockRegex =
        Regex("""(?m)^[ \t]*//[ \t]*==UserScript==\s*$([\s\S]*?)(?m)^[ \t]*//[ \t]*==/UserScript==\s*$""")
    private val metadataLineRegex = Regex("""^[ \t]*//[ \t]*@([A-Za-z0-9:_-]+)(?:[ \t]+(.*))?$""")

    private fun metadataBlock(rawSource: String): MatchResult =
        metadataBlockRegex.find(rawSource)
            ?: throw IllegalArgumentException("Missing userscript metadata block")

    // 与编辑器 splitSource 一致，只看元数据块结束后的非空内容，不把头部前的说明算作正文。
    fun hasBody(rawSource: String): Boolean {
        val start = metadataBlock(rawSource).range.last + 1
        return (start until rawSource.length).any { index ->
            val ch = rawSource[index]
            !ch.isWhitespace() && ch != '\uFEFF'
        }
    }

    fun parse(rawSource: String): ParsedUserscriptMetadata {
        val match = metadataBlock(rawSource)
        val block = match.groupValues[1]
        val fields = linkedMapOf<String, MutableList<String>>()
        val rawHeaders = mutableListOf<UserscriptHeaderEntry>()

        block.lineSequence().forEach { line ->
            val lineMatch = metadataLineRegex.find(line) ?: return@forEach
            val key = lineMatch.groupValues[1].trim()
            val value = lineMatch.groupValues.getOrNull(2)?.trim().orEmpty()
            fields.getOrPut(key) { mutableListOf() }.add(value)
            rawHeaders += UserscriptHeaderEntry(key = key, value = value)
        }

        val name = fields.firstValue("name")?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("Missing @name in userscript metadata")

        val resourceEntries =
            fields["resource"].orEmpty().mapNotNull { raw ->
                val parts = raw.split(Regex("""\s+"""), limit = 2)
                if (parts.size < 2) {
                    null
                } else {
                    val resourceName = parts[0].trim()
                    val url = parts[1].trim()
                    if (resourceName.isBlank() || url.isBlank()) {
                        null
                    } else {
                        UserscriptResourceEntry(name = resourceName, url = url)
                    }
                }
            }

        val noFrames =
            fields.containsKey("noframes") ||
                fields["noframe"]?.any { it.equals("true", ignoreCase = true) } == true

        return ParsedUserscriptMetadata(
            name = name,
            namespace = fields.firstValue("namespace")?.takeIf { it.isNotBlank() },
            version = fields.firstValue("version")?.takeIf { it.isNotBlank() } ?: "0",
            description = fields.firstValue("description")?.takeIf { it.isNotBlank() },
            author = fields.firstValue("author")?.takeIf { it.isNotBlank() },
            homepage =
                fields.firstValue("homepage")
                    ?.takeIf { it.isNotBlank() }
                    ?: fields.firstValue("homepageURL")?.takeIf { it.isNotBlank() },
            website =
                fields.firstValue("website")
                    ?.takeIf { it.isNotBlank() }
                    ?: fields.firstValue("source")?.takeIf { it.isNotBlank() },
            supportUrl = fields.firstValue("supportURL")?.takeIf { it.isNotBlank() },
            downloadUrl = fields.firstValue("downloadURL")?.takeIf { it.isNotBlank() },
            updateUrl = fields.firstValue("updateURL")?.takeIf { it.isNotBlank() },
            runAt = UserscriptRunAt.fromRaw(fields.firstValue("run-at")),
            grants = fields["grant"].orEmpty().map { it.trim() }.filter { it.isNotBlank() }.distinct(),
            matches = fields["match"].orEmpty().map { it.trim() }.filter { it.isNotBlank() }.distinct(),
            includes = fields["include"].orEmpty().map { it.trim() }.filter { it.isNotBlank() }.distinct(),
            excludes = fields["exclude"].orEmpty().map { it.trim() }.filter { it.isNotBlank() }.distinct(),
            excludeMatches =
                fields["exclude-match"].orEmpty().map { it.trim() }.filter { it.isNotBlank() }.distinct(),
            connects = fields["connect"].orEmpty().map { it.trim() }.filter { it.isNotBlank() }.distinct(),
            requires =
                fields["require"].orEmpty().mapNotNull { value ->
                    value.trim().takeIf { it.isNotBlank() }?.let(::UserscriptRequireEntry)
                },
            resources = resourceEntries,
            icons =
                UserscriptIconSet(
                    icon = fields.firstValue("icon")?.takeIf { it.isNotBlank() },
                    icon64 =
                        fields.firstValue("icon64")
                            ?.takeIf { it.isNotBlank() }
                            ?: fields.firstValue("icon64URL")?.takeIf { it.isNotBlank() },
                    defaultIcon = fields.firstValue("defaulticon")?.takeIf { it.isNotBlank() }
            ),
            tags = fields["tag"].orEmpty().map { it.trim() }.filter { it.isNotBlank() }.distinct(),
            injectInto = UserscriptInjectInto.fromRaw(fields.firstValue("inject-into")),
            sandbox = fields.firstValue("sandbox")?.takeIf { it.isNotBlank() },
            runIn = fields.firstValue("run-in")?.takeIf { it.isNotBlank() },
            unwrap =
                fields.containsKey("unwrap") ||
                    fields["unwrap"]?.any { it.equals("true", ignoreCase = true) } == true,
            webRequestRules =
                fields["webRequest"].orEmpty().map { it.trim() }.filter { it.isNotBlank() }.distinct(),
            rawHeaders = rawHeaders,
            noFrames = noFrames,
            metadataBlock = block.trim()
        )
    }

    private fun Map<String, List<String>>.firstValue(key: String): String? = this[key]?.firstOrNull()
}
