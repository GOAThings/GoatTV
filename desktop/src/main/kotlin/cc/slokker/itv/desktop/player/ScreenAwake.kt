package cc.slokker.itv.desktop.player

/** O ecrã do computador não se apaga enquanto algum canal com imagem estiver a dar. */
internal object ScreenAwake {
    private val holders = HashSet<Any>()

    @Synchronized
    fun set(holder: Any, on: Boolean) {
        val before = holders.isNotEmpty()
        if (on) holders += holder else holders -= holder
        if (holders.isNotEmpty() != before) GoatNative.keepAwake(!before)
    }
}
