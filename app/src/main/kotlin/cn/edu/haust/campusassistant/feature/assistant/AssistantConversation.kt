package cn.edu.haust.campusassistant.feature.assistant

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@Immutable
internal data class AssistantMessage(
    val id: Long,
    val isUser: Boolean,
    val text: String,
    val status: String? = null,
)

/** Lives only in the current signed-in identity's composition. All row changes run on the UI scope. */
@Stable
internal class AssistantConversation {
    private var nextId = 0L
    private var active by mutableStateOf<Job?>(null)
    private val rows = mutableStateListOf<AssistantMessage>()
    val messages: List<AssistantMessage> get() = rows
    val streaming: Boolean get() = active != null

    fun answer(question: String, result: String) {
        rows.add(AssistantMessage(++nextId, true, question))
        rows.add(AssistantMessage(++nextId, false, result))
    }

    fun ask(
        scope: CoroutineScope,
        question: String,
        send: suspend (onSnapshot: (String) -> Unit) -> Result<String>,
    ) {
        if (streaming || question.isBlank()) return
        answer(question, "")
        val index = rows.lastIndex
        val slot = rows[index]
        fun update(text: String, status: String? = null) {
            if (rows.getOrNull(index)?.id == slot.id && active != null) rows[index] = slot.copy(text = text, status = status)
        }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val owner = coroutineContext[Job]
            try {
                // A producer never touches snapshot state or queues one main-thread job per token.
                val frames = Channel<String>(Channel.CONFLATED)
                val result = coroutineScope {
                    launch { for (value in frames) if (owner === active) update(value) }
                    try { send { frames.trySend(it) } } finally { frames.close() }
                }
                if (owner === active) {
                    result.onSuccess { update(it) }.onFailure { update(rows[index].text, it.modelHint()) }
                }
            } finally {
                if (owner === active) active = null
            }
        }
        active = job
        job.start()
    }

    fun stop() {
        val job = active ?: return
        active = null
        job.cancel()
        if (rows.isNotEmpty()) rows[rows.lastIndex] = rows.last().copy(status = "已停止生成")
    }

    fun clear() {
        stop()
        rows.clear()
    }
}
