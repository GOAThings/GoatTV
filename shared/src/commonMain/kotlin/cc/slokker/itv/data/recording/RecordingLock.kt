package cc.slokker.itv.data.recording

/**
 * Uma gravação de um canal com PIN também o pede para se ver. Conta o bloqueio de agora, e não o de quando se gravou: bloquear o canal fecha as gravações dele, e
 * com o PIN certo (ou o canal já desbloqueado) abrem até a app fechar.
 */
object RecordingLock {
    /** Como fica guardado um canal desbloqueado nesta sessão, ao pé dos grupos ("lista:grupo"): uma chave de canal pode parecer um grupo. */
    fun channelUnlockKey(playlistId: String, channelKey: String): String = "ch|$playlistId:$channelKey"

    /**
     * [playlistId] e [channelKey] são os da gravação, e [groupId] o grupo do canal, se se souber (a lista dele está aberta). [hasPin]: há um PIN posto; sem ele
     * nenhum bloqueio conta. [unlocked]: o que já se desbloqueou nesta sessão.
     */
    fun asksPin(
        hasPin: Boolean, lockedChannels: Set<String>, lockedGroups: Set<String>, unlocked: Set<String>, playlistId: String?, channelKey: String?, groupId: String?,
    ): Boolean {
        if (!hasPin || playlistId == null || channelKey == null || channelUnlockKey(playlistId, channelKey) in unlocked) return false
        val group = "$playlistId:$groupId"
        return "$playlistId:$channelKey" in lockedChannels || groupId != null && group in lockedGroups && group !in unlocked
    }
}
