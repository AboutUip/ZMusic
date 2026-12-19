package com.kite.zmusic.data.ai

/**
 * 陪伴页进入时的门槛。只认当前启用的那一条模型：
 * 模型号、地址、密钥都在，才值得去探测密钥是否真能用。
 * 探测本身沿用保存模型时的确认，不在这里发请求。
 */
fun aiCompanionCandidate(models: List<AiModelProfile>): AiModelProfile? =
    models.firstOrNull { it.enabled && aiCompanionConfigured(it) }

private fun aiCompanionConfigured(model: AiModelProfile): Boolean =
    model.modelId.isNotBlank() &&
        normalizeAiBaseUrl(model.baseUrl).isNotEmpty() &&
        normalizeAiApiKey(model.apiKey).isNotEmpty()

enum class AiCompanionBlock {
    NoneConfigured,
    NoneEnabled,
    Incomplete,
    KeyRejected,
}

sealed interface AiCompanionCheck {
    data object NeedProbe : AiCompanionCheck
    data class Blocked(val block: AiCompanionBlock) : AiCompanionCheck
}

fun aiCompanionCheck(models: List<AiModelProfile>): AiCompanionCheck {
    val enabled = models.firstOrNull { it.enabled }
    if (enabled == null) {
        val block = if (models.isEmpty()) {
            AiCompanionBlock.NoneConfigured
        } else {
            AiCompanionBlock.NoneEnabled
        }
        return AiCompanionCheck.Blocked(block)
    }
    if (!aiCompanionConfigured(enabled)) {
        return AiCompanionCheck.Blocked(AiCompanionBlock.Incomplete)
    }
    return AiCompanionCheck.NeedProbe
}

/** 探测通过。和 [AiCompanionCheck.NeedProbe] 分开，避免把「还没探」当成「已经能开」。 */
data object AiCompanionReady : AiCompanionCheck

fun aiCompanionAfterProbe(result: AiRemote<Unit>): AiCompanionCheck = when (result) {
    is AiRemote.Ok -> AiCompanionReady
    is AiRemote.Err -> AiCompanionCheck.Blocked(AiCompanionBlock.KeyRejected)
}

/**
 * 确认失败时把已打开的开关收回。还在探测、或用户中途离开，不要改已保存的值。
 */
fun aiCompanionKeepEnabled(stored: Boolean, allowed: Boolean): Boolean = stored && allowed

/**
 * 页面开着时，启用模型的身份变了就重新探测。密钥只参与摘要，不把原文放进这个字符串。
 */
fun aiCompanionProbeKey(models: List<AiModelProfile>): String {
    val model = aiCompanionCandidate(models) ?: return "none"
    return listOf(
        model.localId,
        model.protocol.wire,
        normalizeAiBaseUrl(model.baseUrl),
        model.modelId.trim(),
        normalizeAiApiKey(model.apiKey).hashCode().toUInt().toString(16),
        model.streaming.toString(),
        model.thinking.toString(),
        model.effort.wire,
    ).joinToString("|")
}
