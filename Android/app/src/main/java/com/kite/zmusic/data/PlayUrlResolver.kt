package com.kite.zmusic.data

/**
 * 按偏好音质解析播放 / 导出 URL。
 *
 * 官方 `/song/url/v1` 先取目标档位，空链沿档位回退，最后走旧 `/song/url` 与云盘。
 *
 * 「解灰+免VIP」在本层收口：官方只下发试听片段（`freeTrialInfo` 非空）或压根没给地址时，
 * 且调用方允许换源，才用同一接口加 `unblock=true` 取整曲直链。
 *
 * 为什么不在入口查 `/vip/info`：有会员的账号官方本来就返回整曲，`trialOnly` 为 false，
 * 直接命中第一条分支，不会走到换源，也不会多付一次会员状态查询和跨平台搜索的延迟。
 * 换句话说，「官方给不给整曲」本身就是权限判定的结果，比再查一次账号更准也更快。
 */
internal object PlayUrlResolver {

    /**
     * 一次解析的结果。
     *
     * @param trialOnly 官方只给了试听片段：能播，但不是整首，需要换源才完整
     * @param unlocked 该地址由「解灰+免VIP」换源得到
     */
    data class PlayUrl(
        val url: String,
        val trialOnly: Boolean = false,
        val unlocked: Boolean = false,
    )

    /**
     * 播放用解析。
     *
     * 顺序：官方整曲 →（允许时）换源整曲 → 官方试听兜底。
     * 换源失败时不吞掉原本可用的试听，避免「开了开关反而一点都放不出来」。
     */
    suspend fun resolveTrack(
        userClient: NcmUserClient,
        trackId: Long,
        cookie: String,
        quality: AudioQuality,
        allowUnblock: Boolean,
    ): PlayUrl? {
        val official = resolveOfficial(userClient, trackId, cookie, quality)
        if (official != null && !official.trialOnly) return official
        if (allowUnblock) {
            resolveUnblocked(userClient, trackId, cookie, quality)?.let { return it }
        }
        return official
    }

    /** 只取地址的调用方（导出、实时缓存）。保持既有语义：不区分试听，也不换源。 */
    suspend fun resolve(
        userClient: NcmUserClient,
        trackId: Long,
        cookie: String,
        quality: AudioQuality,
    ): String? = resolveOfficial(userClient, trackId, cookie, quality)?.url

    /** 只拉指定档，不回退。实时缓存按 (歌, 音质) 存，降档会串档。 */
    suspend fun resolveExact(
        userClient: NcmUserClient,
        trackId: Long,
        cookie: String,
        quality: AudioQuality,
    ): String? {
        val cookieForUrl = if (quality.needsPcOs) cookieWithPlaybackOs(cookie) else cookie
        val json = userClient.songUrlV1(
            ids = listOf(trackId),
            cookie = cookieForUrl,
            level = quality.level,
            encodeType = quality.encodeType,
        )
        return NcmPlaybackParse.songUrlForId(json, trackId)
    }

    private suspend fun resolveOfficial(
        userClient: NcmUserClient,
        trackId: Long,
        cookie: String,
        quality: AudioQuality,
    ): PlayUrl? {
        songUrlAt(userClient, trackId, cookie, quality)?.let { return it }
        for (fallback in quality.fallbacks()) {
            songUrlAt(userClient, trackId, cookie, fallback)?.let { return it }
        }
        val legacy = userClient.songUrl(listOf(trackId), cookie, br = quality.legacyBr)
        NcmPlaybackParse.songUrlForId(legacy, trackId)?.let { return PlayUrl(it) }
        return runCatching {
            NcmCloudParse.downloadUrl(userClient.songCloudDownload(trackId, cookie), trackId)
        }.getOrNull()?.let { PlayUrl(it) }
    }

    /**
     * 换源取整曲。
     *
     * 服务端没接入换源依赖时，`unblock` 会被忽略、返回的仍是官方试听；
     * 这里把它当作失败，交给调用方回落到试听，不把 30 秒片段冒充成整曲。
     */
    private suspend fun resolveUnblocked(
        userClient: NcmUserClient,
        trackId: Long,
        cookie: String,
        quality: AudioQuality,
    ): PlayUrl? {
        val json = userClient.songUrlV1Unblocked(
            id = trackId,
            cookie = cookie,
            level = quality.level,
            encodeType = quality.encodeType,
        )
        val detail = NcmPlaybackParse.songUrlDetail(json, trackId) ?: return null
        if (detail.trialOnly) return null
        return PlayUrl(url = detail.url, trialOnly = false, unlocked = true)
    }

    private suspend fun songUrlAt(
        userClient: NcmUserClient,
        trackId: Long,
        cookie: String,
        quality: AudioQuality,
    ): PlayUrl? {
        val cookieForUrl = if (quality.needsPcOs) cookieWithPlaybackOs(cookie) else cookie
        val json = userClient.songUrlV1(
            ids = listOf(trackId),
            cookie = cookieForUrl,
            level = quality.level,
            encodeType = quality.encodeType,
        )
        val detail = NcmPlaybackParse.songUrlDetail(json, trackId) ?: return null
        return PlayUrl(url = detail.url, trialOnly = detail.trialOnly)
    }
}
