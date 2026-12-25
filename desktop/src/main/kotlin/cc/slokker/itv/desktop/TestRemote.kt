package cc.slokker.itv.desktop

import com.sun.net.httpserver.HttpServer
import cc.slokker.itv.desktop.player.GoatNative
import cc.slokker.itv.desktop.player.VideoSpot
import java.awt.Component
import java.awt.Container
import java.awt.EventQueue
import java.awt.Window
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import javax.swing.SwingUtilities
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skiko.SkiaLayer

/**
 * Só nos testes (--remote PORTA, em 127.0.0.1): carrega e escreve na janela sem mexer no rato nem no teclado de quem está a usar
 * o computador. /click?x=&y=[&button=3][&count=2], /move?x=&y=, /drag?x=&y=&tx=&ty=, /wheel?x=&y=&by=, /key?code=[&ctrl=1], /type?text=
 * /shot?file= guarda o que está na janela (mesmo tapada, ou com um jogo no ecrã todo). O resto pergunta-se à app ([ask]):
 * /connections diz quantas ligações da lista aberta estão em uso.
 */
internal class TestRemote(private val window: Window, port: Int, private val ask: (String) -> String?) {
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0)

    init {
        server.createContext("/") { exchange ->
            val asked = exchange.requestURI.rawQuery.orEmpty().split('&').filter { '=' in it }
                .associate { it.substringBefore('=') to java.net.URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8) }
            val what = exchange.requestURI.path.trim('/')
            val answer = runCatching { ask(what) ?: "ok".also { act(what, asked) } }.getOrElse { it.toString() }
            val bytes = answer.toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    fun close() = server.stop(0)

    private fun act(what: String, q: Map<String, String>) {
        fun n(name: String, missing: Int = 0) = q[name]?.toInt() ?: missing
        when (what) {
            "move" -> mouse(MouseEvent.MOUSE_MOVED, n("x"), n("y"), 0)
            "click" -> click(n("x"), n("y"), n("button", 1), n("count", 1), n("hold").toLong())
            "drag" -> drag(n("x"), n("y"), n("tx"), n("ty"), n("ms", 320), n("hold").toLong())
            "wheel" -> on(n("x"), n("y")) { c, x, y -> MouseWheelEvent(c, MouseEvent.MOUSE_WHEEL, now(), 0, x, y, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, n("by", 1)) }
            "key" -> key(n("code"), (if ("ctrl" in q) InputEvent.CTRL_DOWN_MASK else 0) or (if ("shift" in q) InputEvent.SHIFT_DOWN_MASK else 0))
            "type" -> q["text"].orEmpty().forEach { c -> keys { KeyEvent(it, KeyEvent.KEY_TYPED, now(), 0, KeyEvent.VK_UNDEFINED, c) } }
            "shot" -> shot(File(q.getValue("file")))
        }
    }

    /** Os menus (transparentes no sítio dos vídeos) por cima do que está no palco. */
    private fun shot(file: File) {
        var menus: Bitmap? = null
        EventQueue.invokeAndWait { menus = layers(window).firstOrNull()?.screenshot() }
        val top = menus ?: return
        val out = Bitmap().apply { allocN32Pixels(top.width, top.height, true) }
        val canvas = Canvas(out)
        canvas.clear(0xFF000000.toInt())
        val size = IntArray(2)
        GoatNative.stagePicture(VideoSpot.stage, size)?.let {
            canvas.drawImage(Image.makeRaster(ImageInfo(size[0], size[1], ColorType.BGRA_8888, ColorAlphaType.OPAQUE), it, size[0] * 4), 0f, 0f)
        }
        canvas.drawImage(Image.makeFromBitmap(top), 0f, 0f)
        Image.makeFromBitmap(out).encodeToData(EncodedImageFormat.PNG)?.let { file.writeBytes(it.bytes) }
    }

    private fun layers(at: Container): List<SkiaLayer> = at.components.flatMap { c -> if (c is SkiaLayer) listOf(c) else if (c is Container) layers(c) else emptyList() }

    private fun now() = System.currentTimeMillis()

    /** Na thread da janela, com o ponto contado na peça que lá está. */
    private fun on(x: Int, y: Int, event: (Component, Int, Int) -> java.awt.AWTEvent) = EventQueue.invokeAndWait {
        val target = SwingUtilities.getDeepestComponentAt(window, x, y) ?: window
        val at = SwingUtilities.convertPoint(window, x, y, target)
        target.dispatchEvent(event(target, at.x, at.y))
    }

    private fun mouse(id: Int, x: Int, y: Int, button: Int, count: Int = 0) {
        val held = if (button == 0 || id == MouseEvent.MOUSE_RELEASED) 0 else InputEvent.getMaskForButton(button)
        on(x, y) { c, cx, cy -> MouseEvent(c, id, now(), held, cx, cy, count, false, if (id == MouseEvent.MOUSE_DRAGGED) 0 else button) }
    }

    private fun click(x: Int, y: Int, button: Int, count: Int, hold: Long) {
        mouse(MouseEvent.MOUSE_MOVED, x, y, 0)
        for (i in 1..count) {
            mouse(MouseEvent.MOUSE_PRESSED, x, y, button, i)
            Thread.sleep(maxOf(hold, 40))
            mouse(MouseEvent.MOUSE_RELEASED, x, y, button, i)
            Thread.sleep(40)
        }
    }

    /** O caminho conta-se no ecrã, como o de um rato: a janela pode vir atrás dele. Demora [ms], e fica lá [hold] antes de largar. */
    private fun drag(x: Int, y: Int, tx: Int, ty: Int, ms: Int, hold: Long) {
        val from = window.locationOnScreen
        val steps = (ms / STEP_MS).coerceAtLeast(1)
        fun at(id: Int, i: Int) {
            val now = window.locationOnScreen
            mouse(id, from.x - now.x + x + (tx - x) * i / steps, from.y - now.y + y + (ty - y) * i / steps, 1, 1)
        }
        mouse(MouseEvent.MOUSE_MOVED, x, y, 0)
        at(MouseEvent.MOUSE_PRESSED, 0)
        for (i in 1..steps) {
            at(MouseEvent.MOUSE_DRAGGED, i)
            Thread.sleep(STEP_MS.toLong())
        }
        Thread.sleep(hold)
        at(MouseEvent.MOUSE_RELEASED, steps)
    }

    /** O teclado do Windows só chega a quem está à frente; aqui entrega-se diretamente à peça que o ouve. */
    private fun keys(event: (Component) -> KeyEvent) = EventQueue.invokeAndWait {
        val target = SwingUtilities.getDeepestComponentAt(window, window.width / 2, window.height / 2) ?: return@invokeAndWait
        val e = event(target)
        for (listener in target.keyListeners) when (e.id) {
            KeyEvent.KEY_PRESSED -> listener.keyPressed(e)
            KeyEvent.KEY_RELEASED -> listener.keyReleased(e)
            else -> listener.keyTyped(e)
        }
    }

    private fun key(code: Int, modifiers: Int) {
        for (id in listOf(KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED)) keys { KeyEvent(it, id, now(), modifiers, code, KeyEvent.CHAR_UNDEFINED) }
    }

    private companion object {
        const val STEP_MS = 16
    }
}
