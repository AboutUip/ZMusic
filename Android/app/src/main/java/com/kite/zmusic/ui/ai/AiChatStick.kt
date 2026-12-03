package com.kite.zmusic.ui.ai

/**
 * 消息列表要不要跟着新内容往下走。
 *
 * - 用户还没介入：跟着走，哪怕这一帧测量还不在底部。
 * - 用户停在底部：跟着走。
 * - 用户滑离底部：停住。
 * - 用户再滚回底部：恢复跟着走。
 */
data class AiChatStick(
    val userIntervened: Boolean = false,
    val atBottom: Boolean = true,
)

fun aiChatFollowsTail(stick: AiChatStick): Boolean =
    !stick.userIntervened || stick.atBottom

fun aiChatStickAfterUserScroll(stick: AiChatStick, atBottom: Boolean): AiChatStick {
    val intervened = stick.userIntervened || !atBottom
    return AiChatStick(userIntervened = intervened, atBottom = atBottom)
}

/** 程序自己滚动只更新「是否贴底」，不算用户介入。 */
fun aiChatStickAfterProgrammaticScroll(stick: AiChatStick, atBottom: Boolean): AiChatStick =
    stick.copy(atBottom = atBottom)

fun aiChatListAtBottom(
    lastVisibleIndex: Int,
    totalItems: Int,
    lastItemEnd: Int,
    viewportEnd: Int,
    thresholdPx: Int = 24,
): Boolean {
    if (totalItems <= 0) return true
    if (lastVisibleIndex < totalItems - 1) return false
    return lastItemEnd <= viewportEnd + thresholdPx
}

/**
 * 思考区默认：生成中、正文还没出来时展开；正文一开始或流结束就收起。
 * 用户手动展开或收起之后，后面的 token 不再改这个状态。
 */
fun aiThinkingOpen(
    userLocked: Boolean,
    lockedOpen: Boolean,
    thinkingEnabled: Boolean,
    bodyStarted: Boolean,
    finished: Boolean,
): Boolean {
    if (!thinkingEnabled) return false
    if (userLocked) return lockedOpen
    return !bodyStarted && !finished
}
