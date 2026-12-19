package com.kite.zmusic.data.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AiCompanionGateTest {
    @Test
    fun emptyListIsNotConfigured() {
        val check = aiCompanionCheck(emptyList())
        assertEquals(AiCompanionCheck.Blocked(AiCompanionBlock.NoneConfigured), check)
        assertNull(aiCompanionCandidate(emptyList()))
    }

    @Test
    fun savedButDisabledIsNotEnabled() {
        val models = listOf(profile(enabled = false))
        val check = aiCompanionCheck(models)
        assertEquals(AiCompanionCheck.Blocked(AiCompanionBlock.NoneEnabled), check)
        assertNull(aiCompanionCandidate(models))
    }

    @Test
    fun enabledModelWithKeyNeedsProbe() {
        val chosen = profile(localId = "on", enabled = true, apiKey = "sk-live")
        val models = listOf(profile(localId = "off", enabled = false, apiKey = "sk-other"), chosen)
        assertEquals(AiCompanionCheck.NeedProbe, aiCompanionCheck(models))
        assertEquals("on", aiCompanionCandidate(models)?.localId)
    }

    @Test
    fun enabledModelMissingKeyIsIncomplete() {
        val models = listOf(profile(enabled = true, apiKey = "   "))
        assertEquals(AiCompanionCheck.Blocked(AiCompanionBlock.Incomplete), aiCompanionCheck(models))
        assertNull(aiCompanionCandidate(models))
    }

    @Test
    fun enabledModelMissingIdOrUrlIsIncomplete() {
        assertEquals(
            AiCompanionCheck.Blocked(AiCompanionBlock.Incomplete),
            aiCompanionCheck(listOf(profile(enabled = true, modelId = " "))),
        )
        assertEquals(
            AiCompanionCheck.Blocked(AiCompanionBlock.Incomplete),
            aiCompanionCheck(listOf(profile(enabled = true, baseUrl = ""))),
        )
    }

    @Test
    fun onlyTheEnabledModelIsProbed() {
        val first = profile(localId = "a", enabled = true, apiKey = "sk-a")
        val second = profile(localId = "b", enabled = false, apiKey = "sk-b", modelId = "other")
        assertSame(first, aiCompanionCandidate(listOf(second, first)))
    }

    @Test
    fun probeOkAllowsAndProbeErrRejects() {
        assertSame(AiCompanionReady, aiCompanionAfterProbe(AiRemote.Ok(Unit)))
        assertEquals(
            AiCompanionCheck.Blocked(AiCompanionBlock.KeyRejected),
            aiCompanionAfterProbe(AiRemote.Err("HTTP 401")),
        )
    }

    @Test
    fun failedCheckTurnsStoredSwitchOff() {
        assertTrue(aiCompanionKeepEnabled(stored = true, allowed = true))
        assertFalse(aiCompanionKeepEnabled(stored = true, allowed = false))
        assertFalse(aiCompanionKeepEnabled(stored = false, allowed = true))
        assertFalse(aiCompanionKeepEnabled(stored = false, allowed = false))
    }

    @Test
    fun probeKeyChangesWhenTheKeyChangesAndDoesNotContainIt() {
        val before = aiCompanionProbeKey(listOf(profile(enabled = true, apiKey = "sk-one")))
        val after = aiCompanionProbeKey(listOf(profile(enabled = true, apiKey = "sk-two")))
        assertNotEquals(before, after)
        assertFalse(before.contains("sk-one"))
        assertFalse(after.contains("sk-two"))
        assertEquals("none", aiCompanionProbeKey(listOf(profile(enabled = false))))
    }

    private fun profile(
        localId: String = "local",
        modelId: String = "gpt-test",
        baseUrl: String = "https://api.example.com/v1",
        apiKey: String = "sk-test",
        enabled: Boolean = false,
    ) = AiModelProfile(
        localId = localId,
        protocol = AiProtocol.OpenAi,
        baseUrl = baseUrl,
        apiKey = apiKey,
        modelId = modelId,
        multimodal = false,
        thinking = false,
        effort = AiEffort.Medium,
        streaming = true,
        systemPrompt = "",
        enabled = enabled,
    )
}
