package cc.slokker.itv.recording

import cc.slokker.itv.data.recording.RecordingPlan

/** Guarda o motivo do atraso até haver ligação ou acabar a janela de gravação. */
internal class RecordingConnectionWait {
    private val waiting = mutableSetOf<String>()

    fun admit(id: String, hasRoom: Boolean): Boolean {
        if (hasRoom) waiting.remove(id) else waiting.add(id)
        return hasRoom
    }

    fun expiryReason(id: String): String? =
        if (waiting.remove(id)) RecordingPlan.SKIP_CONNECTION_LIMIT else null

    fun retain(ids: Set<String>) {
        waiting.retainAll(ids)
    }
}
