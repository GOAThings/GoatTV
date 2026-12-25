package cc.slokker.itv.data

import java.io.File

/** Este ficheiro (acabado de escrever) toma o lugar de [target]. O Windows não troca um que já lá esteja: primeiro tira-se o velho. */
internal fun File.moveOver(target: File): Boolean = renameTo(target) || target.delete() && renameTo(target)
