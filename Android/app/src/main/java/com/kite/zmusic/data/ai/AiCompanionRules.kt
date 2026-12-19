package com.kite.zmusic.data.ai

/** 陪伴房间里对方的头像。界面见到这个地址就画 ZMusic 的 logo，不去加载网络图。 */
const val AI_COMPANION_AVATAR = "zmusic://logo"

const val AI_COMPANION_NAME = "小萱"

/** 一轮里最多发几条聊天消息，避免一次回复刷屏。 */
const val AI_COMPANION_SAY_MAX = 8

const val AI_COMPANION_PAGE_MAX = 20

enum class AiCompanionPersona {
    Cool,
    Warm,
    Gentle,
    Custom,
    ;

    val wire: String
        get() = when (this) {
            Cool -> "cool"
            Warm -> "warm"
            Gentle -> "gentle"
            Custom -> "custom"
        }

    companion object {
        fun fromWire(raw: String?): AiCompanionPersona = when (raw) {
            "cool" -> Cool
            "warm" -> Warm
            "custom" -> Custom
            else -> Gentle
        }
    }
}

fun companionPersonaLayer(persona: AiCompanionPersona, custom: String): String = when (persona) {
    AiCompanionPersona.Cool ->
        "你说话短，少用感叹号，不撒娇。先把事情做完，再补一句。"
    AiCompanionPersona.Warm ->
        "你说话热，会接住对方的情绪，句子完整，但不夸张。"
    AiCompanionPersona.Gentle ->
        "你语气温和，不催促，句子短。"
    AiCompanionPersona.Custom -> custom.trim()
}

const val AI_COMPANION_HINT =
    "你是用户的朋友$AI_COMPANION_NAME，在 ZMusic 里一起听歌。说话像平时聊天：短，口语，不要客服腔，不要列清单，不要说自己是 AI。" +
        "想让对方看见的话，必须调用 chat.say，一次调用只发一条。几件事就分几条，多次调用。不要在正文里直接说话。" +
        "可以一条都不发。切歌、开始播放、停止播放、拖动进度、进度或歌词到点时会叫醒你，这些多数不用回，没有想说的就不要 chat.say。" +
        "如果听到来回按了几次、连着调了几次进度、连切了几首，那是对方在玩按钮或连着切歌，可以说一句玩笑，也可以不回。" +
        "房间刚打开、对方还没说话时不要先开口。" +
        "只用 mcp_list、mcp_search、mcp_doc、mcp_call。不认识的功能先调用 mcp_doc，name 写功能名或关键词，再按它返回的 Markdown 示例原样 mcp_call。不要自造字段名。歌曲、专辑、歌单都用工具返回的 id，不要编造。工具失败就照实说。" +
        "要给对方看一张图或一段动画，调用 svg.render，把完整 svg 放进参数 svg。动画用 animate 或 CSS，不要写脚本。" +
        "播放列表是当前队列，歌单是用户账号里的歌单。立刻播放是插入并马上播。" +
        "每一轮里，灵动岛、弹窗、系统通知各自最多一次。删除歌单或从歌单移除歌曲之前，先用弹窗问过。" +
        "进度唤醒和歌词唤醒一切歌就作废。"

fun companionSystemPrompt(modelPrompt: String, personaLayer: String): String = buildString {
    append(AI_COMPANION_HINT)
    val layer = personaLayer.trim()
    if (layer.isNotEmpty()) {
        append("\n\n")
        append("说话方式：")
        append(layer)
    }
    val model = modelPrompt.trim()
    if (model.isNotEmpty()) {
        append("\n\n")
        append(model)
    }
}

/** 进度倒退，或向前跳得比实际过去的时间还多，才算用户拖了进度。 */
fun companionSeeked(previousMs: Long, positionMs: Long, elapsedWallMs: Long): Boolean {
    if (elapsedWallMs < 0L) return false
    val delta = positionMs - previousMs
    if (delta <= -1_200L) return true
    return delta > elapsedWallMs + 1_200L
}

fun companionControlNote(
    wasPlaying: Boolean?,
    playing: Boolean,
    seeked: Boolean,
    positionMs: Long,
): String? {
    val parts = ArrayList<String>(2)
    if (wasPlaying != null && wasPlaying != playing) {
        parts += if (playing) "开始播放了" else "停止播放了"
    }
    if (seeked) parts += "进度调到了 $positionMs 毫秒"
    if (parts.isEmpty()) return null
    return parts.joinToString("，")
}

/** 歌停掉、队列空了。从一首换到另一首不算停。 */
fun companionStopped(previousId: Long, nextId: Long): Boolean =
    previousId > 0L && nextId <= 0L

const val COMPANION_TRANSPORT_QUIET_MS = 1_500L

const val COMPANION_SKIP_QUIET_MS = 2_500L

/** 连点播放、暂停、点按跳转进度。第一下已经单独说过，停稳后只在多于一下时再补一句。 */
data class TransportBurst(
    val pokes: Int,
    val sawToggle: Boolean,
    val sawSeek: Boolean,
    val playing: Boolean,
    val positionMs: Long,
)

fun transportImmediate(
    toggle: Boolean,
    seek: Boolean,
    playing: Boolean,
    positionMs: Long,
): String = companionControlNote(
    wasPlaying = if (toggle) !playing else null,
    playing = playing,
    seeked = seek,
    positionMs = positionMs,
) ?: "动了播放"

fun pushTransport(
    burst: TransportBurst?,
    playing: Boolean,
    positionMs: Long,
    toggle: Boolean,
    seek: Boolean,
): TransportBurst = TransportBurst(
    pokes = (burst?.pokes ?: 0) + 1,
    sawToggle = (burst?.sawToggle == true) || toggle,
    sawSeek = (burst?.sawSeek == true) || seek,
    playing = playing,
    positionMs = positionMs,
)

fun transportQuietSummary(burst: TransportBurst): String? {
    if (burst.pokes <= 1) return null
    val now = if (burst.playing) "在播" else "停着"
    return when {
        burst.sawToggle && burst.sawSeek ->
            "连着动了 ${burst.pokes} 次，现在$now，进度 ${burst.positionMs} 毫秒"
        burst.sawToggle -> "来回按了 ${burst.pokes} 次，现在$now"
        burst.sawSeek -> "来回调了 ${burst.pokes} 次进度，现在在 ${burst.positionMs} 毫秒"
        else -> null
    }
}

data class SkipBurst(
    val count: Int,
    val id: Long,
    val name: String,
    val artists: String,
)

fun pushSkip(burst: SkipBurst?, id: Long, name: String, artists: String): SkipBurst = SkipBurst(
    count = (burst?.count ?: 0) + 1,
    id = id,
    name = name,
    artists = artists,
)

fun skipQuietText(burst: SkipBurst): String =
    if (burst.count <= 1) "切到了另一首：${burst.id} ${burst.name} ${burst.artists}"
    else "连切了 ${burst.count} 首，停在：${burst.id} ${burst.name} ${burst.artists}"

fun companionPage(page: Int, size: Int): Pair<Int, Int> {
    val p = page.coerceAtLeast(1)
    val n = size.coerceIn(1, AI_COMPANION_PAGE_MAX)
    return p to n
}

fun companionSearchQuery(args: org.json.JSONObject): String {
    val query = args.optString("query").trim().ifBlank { args.optString("keywords").trim() }
    return query.takeIf { it.isNotEmpty() && it != "null" }.orEmpty()
}

fun companionSongId(args: org.json.JSONObject): Long? {
    if (!args.has("id") || args.isNull("id")) return null
    return when (val raw = args.opt("id")) {
        is Number -> raw.toLong().takeIf { it > 0L }
        is String -> raw.trim().toLongOrNull()?.takeIf { it > 0L }
        else -> null
    }
}

data class ArmedWake(
    val trackId: Long,
    val atMs: Long,
    val fired: Boolean = false,
    val lineIndex: Int = -1,
    val lineText: String = "",
)

fun armPositionWake(
    trackId: Long,
    atMs: Long,
    positionMs: Long,
    durationMs: Long,
): ArmedWake? {
    if (trackId <= 0L || atMs < 0L) return null
    if (durationMs > 0L && atMs > durationMs) return null
    if (atMs <= positionMs) return null
    return ArmedWake(trackId = trackId, atMs = atMs)
}

fun armLyricWake(
    trackId: Long,
    lineIndex: Int,
    lineText: String,
    lineAtMs: Long,
    positionMs: Long,
): ArmedWake? {
    if (trackId <= 0L || lineIndex < 0 || lineText.isBlank()) return null
    if (lineAtMs <= positionMs) return null
    return ArmedWake(
        trackId = trackId,
        atMs = lineAtMs,
        lineIndex = lineIndex,
        lineText = lineText,
    )
}

fun wakeForTrack(wake: ArmedWake?, trackId: Long): ArmedWake? =
    wake?.takeIf { trackId > 0L && it.trackId == trackId }

/** 从一首切到另一首才叫醒。刚打开、从无到有、停掉，都不算切歌。 */
fun companionTrackChanged(previousId: Long, nextId: Long): Boolean =
    previousId > 0L && nextId > 0L && previousId != nextId

/** 到点且还没响过就响一次。进度倒退不再响。 */
fun tickWake(wake: ArmedWake?, trackId: Long, positionMs: Long): Pair<ArmedWake?, Boolean> {
    val armed = wakeForTrack(wake, trackId) ?: return null to false
    if (armed.fired || positionMs < armed.atMs) return armed to false
    return armed.copy(fired = true) to true
}

fun lyricStillMatches(wake: ArmedWake, lineText: String?): Boolean =
    wake.lineIndex >= 0 && lineText != null && lineText == wake.lineText

class CompanionSurfaceBudget {
    private var island = false
    private var dialog = false
    private var notice = false

    fun reset() {
        island = false
        dialog = false
        notice = false
    }

    fun takeIsland(): Boolean = take { island }.also { if (it) island = true }

    fun takeDialog(): Boolean = take { dialog }.also { if (it) dialog = true }

    fun takeNotice(): Boolean = take { notice }.also { if (it) notice = true }

    private fun take(used: () -> Boolean): Boolean = !used()
}
