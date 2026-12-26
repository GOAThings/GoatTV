package cc.slokker.itv.ui.lists

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Um número que se mexe como uma mola do telemóvel, ou em linha: sabe-se onde está a qualquer hora (em segundos), e muda de destino a meio
 * sem dar um salto. Quem desenha pergunta-lhe o valor em cada frame; nada corre por trás.
 */
class Moving(start: Float = 0f) {
    /** Para onde vai. */
    var to = start
        private set
    private var from = start
    private var speed = 0f
    private var at = 0.0

    /** A frequência da mola; 0: em linha, durante [length]. */
    private var w = 0f
    private var z = 1f
    private var length = 0f

    /** Já lá está. */
    fun snap(value: Float) {
        to = value
        from = value
        speed = 0f
        w = 0f
        length = 0f
    }

    /** Vai para [target]: [response] é quanto demora a responder (s) e [damping] quanto ressalta (1 = nada). */
    fun go(target: Float, response: Float, damping: Float, now: Double, after: Double = 0.0) {
        val was = value(now)
        speed = if (after > 0) 0f else velocity(now)
        from = was
        to = target
        at = now + after
        w = (2 * PI / response).toFloat()
        z = damping
    }

    /** O mesmo, com a velocidade com que o dedo o largou ([speed], por segundo): segue daí, sem um salto. */
    fun fling(target: Float, response: Float, damping: Float, now: Double, speed: Float) {
        go(target, response, damping, now)
        this.speed = speed
    }

    /** Vai para [target] em [seconds], a arrancar e a parar devagar. */
    fun ease(target: Float, seconds: Float, now: Double, after: Double = 0.0) {
        from = value(now)
        speed = 0f
        to = target
        at = now + after
        w = 0f
        length = seconds
    }

    fun value(now: Double): Float {
        val t = (now - at).toFloat()
        if (w == 0f) {
            if (t >= length) return to
            return if (t <= 0f) from else from + (to - from) * smooth(t / length)
        }
        if (t <= 0f) return from
        val off = from - to
        if (z >= 1f) return to + (off + (speed + w * off) * t) * exp(-w * t)
        val d = w * sqrt(1 - z * z)
        return to + exp(-z * w * t) * (off * cos(d * t) + (speed + z * w * off) / d * sin(d * t))
    }

    private fun velocity(now: Double): Float {
        val t = (now - at).toFloat()
        if (w == 0f || t <= 0f) return 0f
        val off = from - to
        if (z >= 1f) return (speed - (speed + w * off) * w * t) * exp(-w * t)
        val d = w * sqrt(1 - z * z)
        val b = (speed + z * w * off) / d
        return exp(-z * w * t) * ((b * d - z * w * off) * cos(d * t) - (off * d + z * w * b) * sin(d * t))
    }

    /** Já parou, a menos de [near]. */
    fun rests(now: Double, near: Float): Boolean {
        val t = (now - at).toFloat()
        if (w == 0f) return t >= length || from == to
        if (t <= 0f) return from == to && speed == 0f
        val off = abs(from - to)
        val most = if (z >= 1f) off + (abs(speed) + w * off) * t else off + (abs(speed) + z * w * off) / (w * sqrt(1 - z * z))
        return most * exp(-z.coerceAtMost(1f) * w * t) < near
    }

    companion object {
        fun smooth(x: Float): Float = x.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

        /** De 0 a 1 entre [start] e [end], a arrancar e a parar devagar. */
        fun ramp(start: Double, end: Double, now: Double): Float = smooth(((now - start) / (end - start)).toFloat())

        fun mix(a: Float, b: Float, k: Float): Float = a + (b - a) * k

        /** Um toque: afunda e volta. [t]: há quanto tempo foi (s). */
        fun bump(t: Double): Float = if (t <= 0 || t > 1.5) 0f else (exp(-t * 8) * sin(min(t * 15, PI))).toFloat()

        /** De 0 para 1 como uma mola, ao fim de [t] segundos. */
        fun spring(t: Double, response: Float, damping: Float): Float {
            if (t <= 0) return 0f
            val w = 2 * PI / response
            if (damping >= 1f) return (1 - exp(-w * t) * (1 + w * t)).toFloat()
            val d = w * sqrt(1 - damping * damping)
            return (1 - exp(-damping * w * t) * (cos(d * t) + damping * w / d * sin(d * t))).toFloat()
        }
    }
}
