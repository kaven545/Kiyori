package com.kiyori.feature.floating.ui.pet

import com.kiyori.runtime.avatar.common.state.AvatarEmotion
import com.kiyori.runtime.avatar.common.state.AvatarMoodTypes

/**
 * Avatar表情管理器
 * 从PetOverlayService迁移的表情推理逻辑
 */
object AvatarEmotionManager {

    /**
     * 从文本内容推理情感
     * 通过关键词匹配来判断应该使用哪种表情
     */
    fun inferEmotionFromText(text: String): AvatarEmotion {
        val t = text.lowercase()
        val happyKeywords = listOf("开心", "高兴", "不错", "棒", "太好了", "😀", "🙂", "😊", "😄", "赞")
        val angryKeywords = listOf("生气", "愤怒", "气死", "讨厌", "糟糕", "😡", "怒")
        val cryKeywords = listOf("难过", "伤心", "沮丧", "忧伤", "哭", "😭", "😢")
        val shyKeywords = listOf("害羞", "羞", "脸红", "不好意思", "///")
        
        fun containsAny(keys: List<String>): Boolean = 
            keys.any { t.contains(it) || text.contains(it) }
        
        return when {
            containsAny(happyKeywords) -> AvatarEmotion.HAPPY
            containsAny(angryKeywords) -> AvatarEmotion.SAD
            containsAny(cryKeywords) -> AvatarEmotion.SAD
            containsAny(shyKeywords) -> AvatarEmotion.CONFUSED
            else -> AvatarEmotion.IDLE
        }
    }
    
    /**
     * 从文本中提取mood标签
     * AI可能会在回复中包含<mood>标签来明确指定情感
     */
    fun extractMoodTagValue(text: String): String? {
        return try {
            val regex = Regex("<mood>([^<]+)</mood>", RegexOption.IGNORE_CASE)
            val all = regex.findAll(text).toList()
            if (all.isEmpty()) return null
            AvatarMoodTypes.normalizeKey(all.last().groupValues[1])
                .takeIf { it.isNotBlank() }
        } catch (_: Exception) { null }
    }
    
    /**
     * 将Mood转换为AvatarEmotion
     */
    private fun moodToEmotion(mood: String): AvatarEmotion? {
        return AvatarMoodTypes.builtInFallbackEmotion(mood)
    }
    
    /**
     * 综合分析文本，返回最合适的表情
     * 优先使用mood标签，如果没有则使用关键词推理
     */
    fun analyzeEmotion(text: String): AvatarEmotion {
        // 回复正文和自定义触发键都可能包含私人内容，通用日志脱敏无法识别这些自由文本。
        return extractMoodTagValue(text)?.let(::moodToEmotion) ?: inferEmotionFromText(text)
    }
    
    /**
     * 清除文本中的XML标签
     * 用于显示给用户时移除mood等标记标签
     */
    fun stripXmlLikeTags(text: String): String {
        var s = text
        // 匹配成对的标签 <tag>...</tag>
        val paired = Regex(
            pattern = "<([A-Za-z][A-Za-z0-9:_-]*)(\\s[^>]*)?>[\\s\\S]*?</\\1>",
            options = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        repeat(5) { _ ->
            val updated = s.replace(paired, "")
            if (updated == s) return@repeat
            s = updated
        }
        // 匹配自闭合标签 <tag />
        s = s.replace(
            Regex("<[A-Za-z][A-Za-z0-9:_-]*(\\s[^>]*)?/\\s*>", RegexOption.IGNORE_CASE),
            ""
        )
        // 匹配任何剩余的标签
        s = s.replace(
            Regex("</?[^>]+>", RegexOption.IGNORE_CASE),
            ""
        )
        return s.trim()
    }
} 
