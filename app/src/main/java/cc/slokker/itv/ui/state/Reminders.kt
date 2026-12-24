package cc.slokker.itv.ui.state

import cc.slokker.itv.data.CacheStore
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.Reminder
import cc.slokker.itv.ui.AppNotice
import cc.slokker.itv.ui.NoticeMark
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.i18n.I18n
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Lembretes de programas (só nesta TV, na cache), da lista aberta ([playlistId]). */
class Reminders(
    private val scope: CoroutineScope,
    private val cache: CacheStore,
    private val playlistId: () -> String?,
    private val notify: (AppNotice) -> Unit,
    /** O logótipo de um canal, para a notificação do lembrete no telemóvel. */
    private val logoOf: (Channel) -> String? = { null },
    /** A lista mudou (marcada, desmarcada, mostrada ou lida): o alarme dos lembretes com a app fechada acompanha. */
    private val onChange: (List<Reminder>) -> Unit = {},
) {
    private val _reminders = MutableStateFlow<List<Reminder>>(emptyList())
    val reminders: StateFlow<List<Reminder>> = _reminders.asStateFlow()

    /** Uma gravação de cada vez, sempre da lista atual: duas seguidas podiam acabar ao contrário e deixar a antiga no disco. */
    private val saving = Mutex()

    private fun save() {
        onChange(_reminders.value)
        scope.launch { saving.withLock { cache.saveReminders(_reminders.value) } }
    }

    /** Lê os lembretes guardados, sem os que já passaram há mais de [GRACE_MS]. */
    suspend fun load(now: Long = System.currentTimeMillis()) {
        _reminders.value = cache.loadReminders().filter { it.startMs > now - GRACE_MS }
        onChange(_reminders.value)
    }

    fun has(channel: Channel, entry: EpgEntry): Boolean {
        val playlistId = playlistId() ?: return false
        return _reminders.value.any { it.playlistId == playlistId && it.channelKey == channel.key && it.startMs == entry.startMs }
    }

    /** Marca/desmarca o lembrete de um programa que ainda vai começar. */
    fun toggle(channel: Channel, entry: EpgEntry) {
        val playlistId = playlistId() ?: return
        val existing = _reminders.value.firstOrNull { it.playlistId == playlistId && it.channelKey == channel.key && it.startMs == entry.startMs }
        _reminders.value = if (existing != null) {
            notify(AppNotice(I18n.s.reminderRemoved, NoticeMark.OFF, channel, title = I18n.s.reminderRemoved, sub = entry.title, key = "reminder"))
            _reminders.value - existing
        } else {
            notify(AppNotice.of(I18n.s.reminderSet(entry.title), entry.title, NoticeMark.BELL, channel, more = formatTime(entry.startMs), key = "reminder"))
            (_reminders.value + Reminder(playlistId, channel.key, channel.name, entry.title, entry.startMs, logoOf(channel))).sortedBy { it.startMs }
        }
        save()
    }

    /** Lembrete a mostrar agora (o programa começa dentro de 1 min, ou começou há pouco). */
    fun due(now: Long): Reminder? {
        val playlistId = playlistId() ?: return null
        return _reminders.value.firstOrNull {
            it.playlistId == playlistId && it.startMs <= now + AHEAD_MS && it.startMs > now - GRACE_MS
        }
    }

    /** O lembrete já foi mostrado: sai da lista. */
    fun consume(reminder: Reminder) {
        _reminders.value = _reminders.value - reminder
        save()
    }

    companion object {
        const val AHEAD_MS = cc.slokker.itv.data.ReminderTimes.AHEAD_MS
        const val GRACE_MS = cc.slokker.itv.data.ReminderTimes.GRACE_MS
    }
}
