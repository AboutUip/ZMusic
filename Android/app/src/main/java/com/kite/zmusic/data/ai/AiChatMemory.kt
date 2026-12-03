package com.kite.zmusic.data.ai

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import java.util.concurrent.atomic.AtomicLong

/**
 * 当前对话只放内存。关掉对话页还在；离开主壳或进程结束时由壳清掉。
 * 不落盘。音乐和播客来回切不会经过这里。
 */
class AiChatMemory {
    val turns: SnapshotStateList<AiChatTurn> = mutableStateListOf()
    private val ids = AtomicLong(1)

    fun nextId(): Long = ids.incrementAndGet()

    fun add(turn: AiChatTurn) {
        turns.add(turn)
    }

    fun update(id: Long, block: (AiChatTurn) -> AiChatTurn) {
        val index = turns.indexOfFirst { it.id == id }
        if (index < 0) return
        turns[index] = block(turns[index])
    }

    fun remove(id: Long) {
        turns.removeAll { it.id == id }
    }

    fun clear() {
        turns.clear()
    }

    fun transcript(): List<AiOutgoingTurn> = aiTranscript(
        turns.map { turn ->
            AiHistoryMessage(
                role = turn.role,
                text = turn.text,
                images = turn.images,
                pending = turn.pending,
            )
        },
    )
}

data class AiToolTrace(
    val callId: String,
    val name: String,
    val arguments: String,
    val result: String = "",
    val running: Boolean = true,
    val open: Boolean = true,
    val locked: Boolean = false,
)

data class AiChatTurn(
    val id: Long,
    val role: AiChatRole,
    val text: String = "",
    val images: List<AiImagePayload> = emptyList(),
    val thinking: String = "",
    val thinkingOpen: Boolean = false,
    val thinkingLocked: Boolean = false,
    val thinkingEnabled: Boolean = false,
    val pending: Boolean = false,
    val tools: List<AiToolTrace> = emptyList(),
)
