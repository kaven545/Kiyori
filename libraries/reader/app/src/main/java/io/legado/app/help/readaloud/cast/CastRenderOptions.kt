package io.legado.app.help.readaloud.cast

import io.legado.app.data.appDb
import io.legado.app.data.entities.HighlightRule
import io.legado.app.data.repository.configNames
import io.legado.app.feature.reader.core.cast.CastCapsuleGeometry
import io.legado.app.feature.reader.core.cast.CastMarkers
import io.legado.app.feature.reader.core.cast.CastSyntaxHolder
import io.legado.app.feature.reader.core.layout.ReaderCastOptions
import io.legado.app.feature.reader.core.layout.ReaderCastProfile
import io.legado.app.feature.reader.legacy.LegacyReaderStyleRangeMapper
import io.legado.app.help.config.ReadBookConfig
import io.legado.app.model.ReadBook
import io.legado.app.ui.config.readConfig.ReadConfig
import io.legado.app.utils.spToPx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 分页前的多角色分配渲染选项装配（开关 → 角色档案 → 头像预热 → 变声器状态）。
 *
 * core 层不触 DB，全部在此预取为 [ReaderCastOptions]；关闭开关时返回
 * [ReaderCastOptions.Disabled]，测量与分页走原版快路径。
 */
object CastRenderOptions {

    /**
     * 胶囊渲染签名：分页缓存的章节身份输入。
     *
     * 开关与变声器徽记都只在测量时读一次（见 [load]），所以它们变了而正文一个字没变时，
     * 按正文哈希算出的身份认不出「这一章要重排」，旧页会一直挂着：开着开关不出占位胶囊、
     * 给胶囊加了变声器徽记不亮，直到退出重进阅读器才重排一次。
     * 名字与池名写在注入的标记文本里，早已被 sourceHash 覆盖，这里只补它管不到的两样。
     */
    suspend fun signatureFor(bookUrl: String, chapterIndex: Int): Int =
        withContext(Dispatchers.IO) {
            if (!ReadConfig.multiRoleCast) return@withContext 0
            val chapterEffects = appDb.chapterRoleAssignmentDao
                .getForChapter(bookUrl, chapterIndex)
                .filter { it.voiceEffect.isNotBlank() }
                .associate { it.quoteOrdinal to it.voiceEffect }
            val characterEffects = appDb.castCharacterDao.getByBook(bookUrl)
                .filter { it.voiceEffect.isNotBlank() }
                .associate { it.name to it.voiceEffect }
            // 头像也要算进来：画胶囊时用的是分页那一刻解析出来的头像地址，
            // 不纳入身份的话换过头像回到正文，旧页仍显示分页时解析的头像。
            val avatars = appDb.bookKnowledgeDao.getCharacterProfiles(bookUrl, 500)
                .map { "${it.id}|${it.avatarUri.orEmpty()}" }
                .sorted()
            // 胶囊样式（头像位移）参与宽度，改了就得重排；签名每次写自增
            // 角色气泡同理：换图/切线/偏移后不能继续用分页时解析的气泡
            val bubbles = appDb.castCharacterDao.getByBook(bookUrl)
                .map { "${it.name}|${it.bubbleRuleJson}" }
                .sorted()
            listOf(chapterEffects, characterEffects, avatars, bubbles, CastCapsuleStyleStore.signature)
                .hashCode()
        }

    suspend fun load(bookUrl: String, chapterIndex: Int): ReaderCastOptions {
        if (!ReadConfig.multiRoleCast) return ReaderCastOptions.Disabled
        // 朗读和整书校正也调用此入口。空会话不能冒充在读书，替换同书实例仍沿用书籍地址。
        fun activeChapter() = avatarChapter(bookUrl, ReadBook.book?.bookUrl, ReadBook.durChapterIndex)
        val reading = activeChapter() != null
        val (profiles, assignments) = withContext(Dispatchers.IO) {
            val profiles = appDb.bookKnowledgeDao.getCharacterProfiles(bookUrl, 500).associate {
                it.name to ReaderCastProfile(it.id, it.avatarUri.orEmpty())
            }
            profiles to appDb.chapterRoleAssignmentDao.getForChapter(bookUrl, chapterIndex)
        }
        val style = CastCapsuleStyleStore.current(CastCapsuleStyleStore.ROLE)
        if (reading && style.showAvatar && activeChapter()?.let { kotlin.math.abs(chapterIndex.toLong() - it) <= 1 } == true) {
            val height = CastCapsuleGeometry.heightPx(ReadBookConfig.textSize.toFloat().spToPx())
            CastAvatarCache.preload(
                bookUrl = bookUrl,
                chapter = chapterIndex,
                currentChapter = ::activeChapter,
                visible = withContext(Dispatchers.IO) { visibleAvatars(bookUrl, profiles) },
                assigned = assignments.asSequence().mapNotNull { profiles[it.characterName]?.avatarUri },
                profiles = profiles.values.asSequence().map { it.avatarUri },
                displayPx = style.avatarDiameter(height),
            )
        }
        // 胶囊底图同理：画的时候只同步取缓存，未命中就只铺底色
        CastCapsuleStyleStore.TYPES.forEach { type ->
            CastCapsuleStyleStore.preload(CastCapsuleStyleStore.current(type))
        }
        return withContext(Dispatchers.IO) {
            ReaderCastOptions(
                enabled = true,
                profiles = profiles,
                // 胶囊右端的变声器标记：段级看本章的分配行，全局看 cast_characters
                chapterEffects = assignments
                    .filter { it.voiceEffect.isNotBlank() }
                    .associate { it.quoteOrdinal to it.voiceEffect },
                characterEffects = appDb.castCharacterDao.getByBook(bookUrl)
                    .filter { it.voiceEffect.isNotBlank() }
                    .associate { it.name to it.voiceEffect },
                // 角色自己设的气泡：dp→px 与位图尺寸在这里换算完，core 层只拿现成的样式。
                // 位图走正文那一份 ReaderTextBackgroundLoader（与高亮规则同一套缓存与异步加载）。
                // 「应用排版」那一栏照样生效：绑定了排版的角色气泡只在那些排版下出现，
                // 口径与高亮规则的 matchesConfig 一致。
                bubbles = appDb.castCharacterDao.getByBook(bookUrl)
                    .mapNotNull { character ->
                        character.bubbleRule()
                            ?.takeIf { it.appliesToCurrentConfig() }
                            ?.let { character.name to LegacyReaderStyleRangeMapper.styleOf(it) }
                    }
                    .toMap(),
            )
        }
    }

    internal fun avatarChapter(bookUrl: String, activeBookUrl: String?, current: Int): Int? =
        current.takeIf { activeBookUrl == bookUrl }

    /** 首次排版尚无页界。沿现有标记语法从阅读位置向后取候选，避免只预热章首的 64 个角色。 */
    internal fun avatarsFromPosition(
        text: String,
        position: Int,
        profiles: Map<String, ReaderCastProfile>,
    ): List<String> {
        if (position !in text.indices || profiles.size <= CastBitmapPolicy.AVATAR_COUNT) return emptyList()
        return CastSyntaxHolder.current.markerRegex.findAll(text, position)
            .mapNotNull { profiles[it.groupValues[1].trim()]?.avatarUri }
            .filter { it.isNotBlank() }
            .distinct()
            .take(CastBitmapPolicy.AVATAR_COUNT)
            .toList()
    }

    /** 有分页快照时优先保留在读页的角色，包括首批 64 个分配之外的标记。 */
    private fun visibleAvatars(bookUrl: String, profiles: Map<String, ReaderCastProfile>): Sequence<String> {
        val chapter = ReadBook.durChapterIndex
        val input = ReadBook.readerChapterInputFor(chapter) ?: return emptySequence()
        if (input.book.bookUrl != bookUrl) return emptySequence()
        val text = input.source.semanticContent
        val position = ReadBook.durChapterPos
        val pages = ReadBook.readerPagination(chapter)
            ?: return avatarsFromPosition(text, position, profiles).asSequence()
        val index = pages.pageIndex(position)
        val start = pages.pageStart(index) ?: return emptySequence()
        val end = pages.pageStart(index + 1) ?: pages.contentEnd
        if (start < 0 || end <= start || end > text.length) return emptySequence()
        return CastMarkers.findMarkers(text.substring(start, end)).asSequence()
            .mapNotNull { profiles[it.name]?.avatarUri }
    }

    /** 这条规则有没有绑到当前正在用的排版上（`configName` 为空 = 全局，永远生效）。 */
    private fun HighlightRule.appliesToCurrentConfig(): Boolean {
        val bound = configName.orEmpty().configNames()
        return bound.isEmpty() || bound.contains(ReadBookConfig.durConfig.name)
    }
}
