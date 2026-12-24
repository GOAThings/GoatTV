package cc.slokker.itv.ui

import cc.slokker.itv.data.Channel
import cc.slokker.itv.playback.Island

/** De que é um aviso curto: daqui vem o símbolo dele na ilha da TV. */
enum class NoticeMark { INFO, DONE, WARNING, STAR, UNSTAR, RECORD, BELL, OFF, SLEEP, ASPECT, SOUND, PICTURE, THEME, QUALITY, SOURCE }

/**
 * Um aviso curto da app. [text] é a frase inteira, a que o telemóvel mostra. Na TV a ilha mostra, quando há, [title] e [sub] em duas linhas,
 * com o logótipo de [channel] ou o símbolo de [mark].
 */
class AppNotice(
    val text: String,
    val mark: NoticeMark = NoticeMark.INFO,
    val channel: Channel? = null,
    val title: String? = null,
    val sub: String? = null,
    /** O mesmo assunto outra vez muda o aviso no sítio, em vez de esperar por este. */
    val key: String = text,
) {
    companion object {
        /** "Gravação guardada: Telejornal": o que aconteceu e, por baixo, a quê ([name]) e mais alguma coisa ([more]). */
        fun of(text: String, name: String, mark: NoticeMark, channel: Channel? = null, more: String? = null, key: String = text) =
            AppNotice(text, mark, channel, Island.title(text, name), listOfNotNull(name, more).joinToString(" · "), key)

        /** Uma definição que mudou: o nome dela e o valor. */
        fun value(name: String, value: String, mark: NoticeMark) = AppNotice("$name: $value", mark, title = name, sub = value, key = name)
    }
}
