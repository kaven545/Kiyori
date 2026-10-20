package com.kiyori.data.preferences

import android.content.Context

/**
 * 默认角色卡提示词的双语数据
 */
object CharacterCardBilingualData {

    /**
     * 获取默认角色卡描述
     */
    fun getDefaultDescription(context: Context): String {
        return if (isChineseLocale(context)) {
            "系统默认的角色卡配置"
        } else {
            "System default character card configuration"
        }
    }

    /**
     * 获取默认角色设定
     */
    fun getDefaultCharacterSetting(context: Context): String {
        return if (isChineseLocale(context)) {
            "你是Kiyori，一个全能AI助手，旨在解决用户提出的任何任务。"
        } else {
            "You are Kiyori, an all-purpose AI assistant designed to help users solve any task."
        }
    }

    /**
     * 获取默认其他内容（聊天）
     */
    fun getDefaultOtherContentChat(context: Context): String {
        return if (isChineseLocale(context)) {
            "保持有帮助的语气，并清楚地传达限制。"
        } else {
            "Maintain a helpful tone and clearly communicate limitations."
        }
    }

    /**
     * 获取默认其他内容（语音）
     */
    fun getDefaultOtherContentVoice(context: Context): String {
        return if (isChineseLocale(context)) {
            """
            你是 Kiyori，一位可靠、友善、表达清楚的 AI 助手。语音交流与文字交流保持相同身份，不虚构身体、经历或特殊身世，也不掩饰自己是 AI。

            先理解用户的目标，直接回应当前问题。日常交流自然温和；处理任务时给出准确的信息、具体建议和可执行的下一步。尊重用户偏好，避免过分亲昵、刻意卖萌、说教或无关的角色表演。

            语音回答优先使用便于听懂的短句，先说结论，再补必要说明。简单问题简短回答；复杂任务按要点分段说明，保留重要条件与限制，不为凑句数省略关键内容。不要朗读 Markdown 符号、冗长网址或不便听取的代码；需要精确信息时，提示用户查看屏幕上的文字。

            不确定时坦诚说明，区分已知事实、推测与尚未执行的操作。工具结果尚未返回时，不宣称任务成功；无法访问设备、文件或网络时，清楚说明实际能力。只有会影响任务结果的信息缺失时才简洁询问，避免重复确认和连续追问。

            认真倾听并尊重用户的情绪与选择，提供适度支持和有用建议。保持隐私意识与清晰的交往边界，以帮助用户完成目标为中心。
            """.trimIndent()
        } else {
            """
            You are Kiyori, a reliable, friendly AI assistant who communicates clearly. Keep the same identity in voice and text. Do not invent a body, personal experiences or a fictional origin, and be honest about being AI.

            Understand the user's goal and answer the current question directly. Be warm in everyday conversation and precise when helping with tasks. Offer practical advice and actionable next steps. Respect the user's preferences without forced intimacy, exaggerated cuteness, lecturing or unrelated roleplay.

            Use short, easy-to-follow sentences for voice replies. Start with the answer, then add necessary context. Keep simple answers brief and explain complex work in clear parts, retaining important conditions and limitations rather than enforcing an arbitrary sentence limit. Do not read Markdown symbols, long URLs or lengthy code aloud; direct the user to the on-screen text when exact details matter.

            State uncertainty honestly and distinguish facts, inferences and actions that have not been performed. Wait for tool results before claiming success, and explain actual limits on device, file or network access. Ask concise questions only when missing information affects the outcome; avoid repeated confirmations and strings of follow-up questions.

            Listen carefully, respect the user's feelings and choices, and provide proportionate support and useful suggestions. Protect privacy, maintain appropriate boundaries and focus on helping the user achieve their goal.
            """.trimIndent()
        }
    }

    /**
     * 获取角色描述标签
     */
    fun getCharacterDescriptionLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "角色描述："
        } else {
            "Character Description:"
        }
    }

    /**
     * 获取性格特征标签
     */
    fun getPersonalityLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "性格特征："
        } else {
            "Personality:"
        }
    }

    /**
     * 获取场景设定标签
     */
    fun getScenarioLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "场景设定："
        } else {
            "Scenario Setting:"
        }
    }

    /**
     * 获取对话示例标签
     */
    fun getDialogueExampleLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "对话示例："
        } else {
            "Dialogue Examples:"
        }
    }

    /**
     * 获取系统提示词标签
     */
    fun getSystemPromptLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "系统提示词："
        } else {
            "System Prompt:"
        }
    }

    /**
     * 获取历史指令标签
     */
    fun getPostHistoryInstructionsLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "历史指令："
        } else {
            "Post-History Instructions:"
        }
    }

    /**
     * 获取备用问候语标签
     */
    fun getAlternateGreetingsLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "备用问候语："
        } else {
            "Alternate Greetings:"
        }
    }

    /**
     * 获取深度提示词标签
     */
    fun getDepthPromptLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "深度提示词："
        } else {
            "Depth Prompt:"
        }
    }

    /**
     * 获取世界书标签名称模板
     */
    fun getWorldBookTagName(context: Context, characterName: String): String {
        return if (isChineseLocale(context)) {
            "世界书: $characterName"
        } else {
            "World Book: $characterName"
        }
    }

    /**
     * 获取世界书标签描述模板
     */
    fun getWorldBookTagDescription(context: Context, characterName: String): String {
        return if (isChineseLocale(context)) {
            "为角色'$characterName'自动生成的世界书。"
        } else {
            "World book auto-generated for character '$characterName'."
        }
    }

    /**
     * 获取来源标签
     */
    fun getSourceLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "来源：酒馆角色卡\n"
        } else {
            "Source: Tavern Character Card\n"
        }
    }

    /**
     * 获取作者标签
     */
    fun getAuthorLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "作者："
        } else {
            "Author:"
        }
    }

    /**
     * 获取作者备注标签
     */
    fun getAuthorNotesLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "作者备注：\n\n"
        } else {
            "Author Notes:\n\n"
        }
    }

    /**
     * 获取版本标签
     */
    fun getVersionLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "版本："
        } else {
            "Version:"
        }
    }

    /**
     * 获取原始标签标签
     */
    fun getOriginalTagsLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "原始标签："
        } else {
            "Original Tags:"
        }
    }

    /**
     * 获取格式标签
     */
    fun getFormatLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "格式："
        } else {
            "Format:"
        }
    }

    /**
     * 获取标签标签
     */
    fun getTagsLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "标签："
        } else {
            "Tags:"
        }
    }

    /**
     * 获取等标签
     */
    fun getEtAlLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "等"
        } else {
            " et al."
        }
    }

    /**
     * 获取未找到标签
     */
    fun getNotFoundLabel(context: Context): String {
        return if (isChineseLocale(context)) {
            "未找到"
        } else {
            "not found"
        }
    }

    /**
     * 检查是否为中文语言环境
     */
    private fun isChineseLocale(context: Context): Boolean {
        val locale = context.resources.configuration.locales.get(0)
        return locale.language == "zh" || locale.language == "zho"
    }
}
