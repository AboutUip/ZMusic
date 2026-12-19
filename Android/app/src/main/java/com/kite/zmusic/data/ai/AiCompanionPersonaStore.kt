package com.kite.zmusic.data.ai

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 陪伴人设。自定义提示词一直留着，只有选中自定义时才会用。 */
class AiCompanionPersonaStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _persona = MutableStateFlow(AiCompanionPersona.fromWire(prefs.getString(KEY_PERSONA, null)))
    val persona: StateFlow<AiCompanionPersona> = _persona.asStateFlow()

    private val _custom = MutableStateFlow(prefs.getString(KEY_CUSTOM, "").orEmpty())
    val custom: StateFlow<String> = _custom.asStateFlow()

    fun currentPersona(): AiCompanionPersona = _persona.value

    fun currentCustom(): String = _custom.value

    fun layer(): String = companionPersonaLayer(_persona.value, _custom.value)

    fun setPersona(persona: AiCompanionPersona) {
        if (persona == _persona.value) return
        prefs.edit().putString(KEY_PERSONA, persona.wire).apply()
        _persona.value = persona
    }

    fun setCustom(prompt: String) {
        val next = prompt.take(4_000)
        if (next == _custom.value) return
        prefs.edit().putString(KEY_CUSTOM, next).apply()
        _custom.value = next
    }

    companion object {
        private const val PREFS = "zmusic_ai_companion_persona"
        private const val KEY_PERSONA = "persona"
        private const val KEY_CUSTOM = "custom"
    }
}
