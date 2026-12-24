package com.eventflow.couple.domain

/**
 * 帖子的轻回应规则（v4.5）：
 * - 长按表情只用固定的 12 个白名单（服务端同样校验，不信客户端自造）；
 * - 文字评论 1..50 字，发出后不能改，只能作者本人删除。
 */
object Reactions {
    const val MAX_COMMENT_LEN = 50

    /** 12 个常用表情，界面按 6 列 × 2 行排布。 */
    val EMOJIS = listOf("❤️", "🥰", "😘", "🤗", "😂", "🥺", "😭", "😍", "👍", "🎉", "🌙", "🍲")

    enum class Toggle { ADD, SWITCH, REMOVE }

    fun isAllowed(emoji: String): Boolean = emoji in EMOJIS

    /** 再点同一个表情 = 取消；还没点过 = 新增；已经点了别的 = 直接换。 */
    fun toggle(currentEmoji: String?, nextEmoji: String): Toggle = when {
        currentEmoji == nextEmoji -> Toggle.REMOVE
        currentEmoji.isNullOrEmpty() -> Toggle.ADD
        else -> Toggle.SWITCH
    }

    /** 评论内容归一化：去首尾空白，按 UTF-16 长度截到 50（与服务端 length 口径一致）。 */
    fun normalizeComment(raw: String): String = raw.trim().take(MAX_COMMENT_LEN)

    fun canSendComment(raw: String): Boolean {
        val text = raw.trim()
        return text.isNotEmpty() && text.length <= MAX_COMMENT_LEN
    }
}
