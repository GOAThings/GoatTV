package cc.slokker.itv.data.recording

/**
 * Uma gravação de um canal com PIN também o pede para se ver. Conta o bloqueio de agora, e não o de quando se gravou: bloquear o canal fecha as gravações dele, e
 * com o PIN certo (ou o canal já desbloqueado) abrem até a app fechar.
 */
object RecordingLock {
    /** Como fica guardado um canal desbloqueado nesta sessão, ao pé dos grupos ("lista:grupo"): uma chave de canal pode parecer um grupo. */
    fun channelUnlockKey(playlistId: String, channelKey: String): String = "ch|$playlistId:$channelKey"

    /**
     * [playlistId] e [channelKey] são os da gravação, e [groupId] o grupo do canal; null se não se sabe (é de outra lista): aí pede-se o PIN desde que essa lista
     * tenha algum grupo bloqueado. [hasPin]: há um PIN posto; sem ele nenhum bloqueio conta. [unlocked]: o que já se desbloqueou nesta sessão.
     */
    fun asksPin(
        hasPin: Boolean, lockedChannels: Set<String>, lockedGroups: Set<String>, unlocked: Set<String>, playlistId: String?, channelKey: String?, groupId: String?,
    ): Boolean {
        if (!hasPin || playlistId == null || channelKey == null || channelUnlockKey(playlistId, channelKey) in unlocked) return false
        if ("$playlistId:$channelKey" in lockedChannels) return true
        if (groupId == null) return lockedGroups.any { it.startsWith("$playlistId:") && it !in unlocked }
        val group = "$playlistId:$groupId"
        return group in lockedGroups && group !in unlocked
    }
}
