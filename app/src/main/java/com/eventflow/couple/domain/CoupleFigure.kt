package com.eventflow.couple.domain

/** 纸片小人的动作（v4.3）：默认牵手，点一下换一个。 */
enum class CoupleAction(val label: String) {
    HOLD("牵着手"),
    HUG("抱一下"),
    HIGH_FIVE("击个掌"),
    HEAD_PAT("摸摸头")
}

/**
 * 纸片小人纯规则（v4.3）：
 * - 身高只做整体等比缩放（不拉宽、不改骨架），避免「调身高就穿模」；
 * - 摸头只在高个子明显高时可用（≥ [HEAD_PAT_MIN_DIFF] cm），否则自动换成击掌；
 * - 其余动作与身高无关，不会因为身高差大而穿模。
 */
object CoupleFigure {

    const val DEFAULT_HEIGHT_CM = 170
    const val MIN_HEIGHT_CM = 140
    const val MAX_HEIGHT_CM = 210
    const val HEAD_PAT_MIN_DIFF = 12

    /** 规范身高：未设置/非法值回退到 170，超范围夹紧。 */
    fun effectiveHeight(heightCm: Int): Int = when {
        heightCm == 0 -> DEFAULT_HEIGHT_CM
        heightCm < MIN_HEIGHT_CM -> MIN_HEIGHT_CM
        heightCm > MAX_HEIGHT_CM -> MAX_HEIGHT_CM
        else -> heightCm
    }

    /** 相对 170cm 的整体缩放（约 0.82..1.24）。 */
    fun heightScale(heightCm: Int): Float = effectiveHeight(heightCm) / DEFAULT_HEIGHT_CM.toFloat()

    /** 身高差是否足够摸头（高者 - 低者 ≥ 12cm）。 */
    fun canHeadPat(myHeightCm: Int, partnerHeightCm: Int): Boolean =
        kotlin.math.abs(effectiveHeight(myHeightCm) - effectiveHeight(partnerHeightCm)) >= HEAD_PAT_MIN_DIFF

    /** 谁更高：返回 true 表示「我」更高，摸头由我抬手；相等时按 false（对方抬手，视觉上无所谓）。 */
    fun meIsTaller(myHeightCm: Int, partnerHeightCm: Int): Boolean =
        effectiveHeight(myHeightCm) > effectiveHeight(partnerHeightCm)

    /**
     * 点击后轮换的下一个动作（v4.3.3）：只在 HUG → HIGH_FIVE → HEAD_PAT → HUG 之间循环；
     * HOLD（牵着手）只是默认姿态，不再作为点击动作/文案出现；身高差不够时跳过 HEAD_PAT。
     */
    fun nextAction(current: CoupleAction, canPatHead: Boolean): CoupleAction = when (current) {
        CoupleAction.HOLD -> CoupleAction.HUG
        CoupleAction.HUG -> CoupleAction.HIGH_FIVE
        CoupleAction.HIGH_FIVE -> if (canPatHead) CoupleAction.HEAD_PAT else CoupleAction.HUG
        CoupleAction.HEAD_PAT -> CoupleAction.HUG
    }
}
