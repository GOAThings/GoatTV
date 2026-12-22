package cc.slokker.itv.ui.loading

import android.content.res.Resources
import android.graphics.BitmapFactory
import android.opengl.GLES20
import cc.slokker.itv.R
import cc.slokker.itv.opening.OldTv
import cc.slokker.itv.opening.OpeningTimeline
import cc.slokker.itv.ui.loading.OpeningGl.Program
import java.nio.ByteBuffer

/** A abertura "TV antiga" ([OldTv]) na [OpeningLayer]: a chuva desfaz-se e aparece o canal, a mexer-se por trás dela. */
internal class OldTvDrawing(private val resources: Resources, private val timeline: OpeningTimeline) : OpeningDrawing {
    /** O logo e as letras: as contas pesadas, a 720p e aumentadas. */
    private lateinit var logo: Program
    /** Só chuva, com o canal por trás: leve, à resolução da camada (a do canal que vem a seguir). */
    private lateinit var rain: Program
    private lateinit var copy: Program
    private var small = 0
    private var smallHeight = 0

    override fun setUp(gl: OpeningGl) {
        val units = mapOf("letters" to LETTERS, "noise" to NOISE, "picture" to SMALL)
        logo = Program(COMMON + LOGO, units)
        rain = Program(COMMON + OpeningGl.CHANNEL_GLSL + RAIN, units)
        copy = Program(COPY, units)
        smallHeight = SMALL_WIDTH * gl.height / gl.width

        val letters = BitmapFactory.decodeResource(resources, R.drawable.opening_letters, BitmapFactory.Options().apply { inScaled = false })
        gl.texture(LETTERS, letters)
        letters.recycle()
        gl.texture(NOISE, GLES20.GL_NEAREST, GLES20.GL_REPEAT)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, NOISE_SIZE, NOISE_SIZE, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE,
            ByteBuffer.wrap(kotlin.random.Random(7).nextBytes(NOISE_SIZE * NOISE_SIZE * 4)),
        )
        val picture = gl.texture(SMALL, GLES20.GL_LINEAR, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, SMALL_WIDTH, smallHeight, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        small = gl.target(picture)
        // A primeira vez de cada programa a GPU prepara-o: faz-se já aqui, sem se ver.
        val f = timeline.frame(0.0)
        for (p in arrayOf(logo, rain)) draw(gl, p, f, 8, 8)
    }

    override fun draw(gl: OpeningGl, t: Double, nanos: Long) {
        val f = timeline.frame(t)
        if (f[OldTv.F_LOGO] > 0f) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, small)
            draw(gl, logo, f, SMALL_WIDTH, smallHeight)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            gl.draw(copy, gl.width, gl.height)
        } else {
            gl.channel(rain, t, nanos)
            draw(gl, rain, f, gl.width, gl.height)
        }
        gl.show()
    }

    private fun draw(gl: OpeningGl, program: Program, frame: FloatArray, w: Int, h: Int) {
        GLES20.glUseProgram(program.id)
        GLES20.glUniform1fv(program.at("F"), OldTv.FRAME_SIZE, frame, 0)
        gl.draw(program, w, h)
    }

    private companion object {
        const val SMALL_WIDTH = 1280
        const val NOISE_SIZE = 512

        // As unidades de textura.
        const val LETTERS = 0
        const val NOISE = 1
        const val SMALL = 2

        const val COPY = """precision mediump float;
uniform highp vec2 size;
uniform sampler2D picture;
void main() { gl_FragColor = vec4(texture2D(picture, gl_FragCoord.xy / size).rgb, 1.0); }"""

        /**
         * F são os números de [OldTv.frame], pela mesma ordem, e o desenho é em coordenadas de 1920×1080. O da Apple TV
         * (OldTv.metal) é uma cópia deste: mudar os dois. Aqui, a chuva: st é a cor dela; o resto é o que a TV antiga faz
         * à imagem (a barra escura que desce, as linhas, os cantos do tubo).
         */
        const val COMMON = """precision highp float;
precision highp int;
uniform float F[35];
uniform vec2 size;
uniform sampler2D letters;
uniform sampler2D noise;
vec2 p, cell;
vec3 st;
vec4 grain;
float shade, scan, tube;
float sm(float a, float b, float x) { float t = clamp((x - a) / (b - a), 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
// O acaso já feito (uma imagem de 512×512): calculá-lo em cada ponto era o mais caro. Cada imagem da chuva começa noutro sítio.
vec4 dice(vec2 at) { return texture2D(noise, (at + 0.5 + floor(vec2(F[4] * 173.0, F[4] * 97.0))) / 512.0); }
void rainAt() {
  float crt = F[9];
  vec2 c0 = (p - vec2(960.0, 540.0)) / vec2(960.0, 540.0);
  vec2 b = c0 * (1.0 + crt * 0.05 * dot(c0.yx, c0.yx)), q = b * vec2(960.0, 540.0) / F[5];
  if (crt > 0.0) { vec4 r = dice(vec2(floor(q.y / 26.0), 9.0)); q.x += step(0.93, r.x) * (r.y - 0.5) * 60.0 * crt; }
  cell = floor(q / vec2(4.5, 3.0));
  grain = dice(cell);
  float n = grain.x, row = dice(vec2(cell.y, 131.0)).z, big = dice(floor(q / vec2(90.0, 24.0)) + 60.0).w;
  float s = n * n * (0.80 + 0.36 * row) * (0.86 + 0.22 * big);
  float bar = fract((q.y + 540.0) / 1080.0 * 0.9 + F[6]);
  shade = 1.0 - crt * 0.55 * sm(0.0, 0.06, bar) * (1.0 - sm(0.16, 0.24, bar));
  s = s * shade + crt * 0.10 * sm(0.24, 0.27, bar) * (1.0 - sm(0.27, 0.42, bar));
  scan = 1.0 - crt * 0.22 * step(0.5, fract(p.y / 3.0));
  vec2 e = abs(b) / F[7] - vec2(0.955, 0.935);
  tube = mix(1.0, 1.0 - sm(-0.03, 0.035, length(max(e + 0.10, 0.0)) - 0.10), crt);
  s *= scan * 1.38 * (1.0 - 0.36 * dot(c0, c0));
  st = min(mix(max(s, 0.0) * vec3(0.90, 0.97, 1.08), vec3(0.93, 0.97, 1.0), F[32]) * tube, vec3(1.0));
}
"""

        /** A chuva a encher o ecrã, e o canal a aparecer grão a grão por trás dela; sem canal, a TV a desligar-se. */
        const val RAIN = """void main() {
  p = vec2(gl_FragCoord.x, size.y - gl_FragCoord.y) * (1920.0 / size.x);
  float middle = size.y * 960.0 / size.x;
  vec2 full = p;
  // Num ecrã que não seja 16:9, a chuva estica.
  p.y *= 540.0 / middle;
  if (abs(p.x - 960.0) > F[30] || abs(p.y - 540.0) > F[31]) { gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0); return; }
  rainAt();
  float tune = F[8];
  vec3 c = st;
  if (tune > 0.0) {
    float n3 = mix(grain.y, dice(vec2(cell.y, 57.0)).w, 0.38);
    float keep = 1.0 - sm(n3 - 0.04, n3 + 0.04, tune * 1.1 - 0.05);
    c = st * keep + channelAt(full, middle) * (1.0 - keep) * shade * scan * tube;
  }
  gl_FragColor = vec4(c, 1.0);
}"""

        /** O logo de fitas a dobrar-se, as letras a passarem a chuva e a câmara a entrar no T. */
        const val LOGO = """vec3 brand(vec2 p) {
  float x = clamp((p.x - 631.5) / 663.0, 0.0, 1.0), y = clamp((p.y - 408.0) / 406.0, 0.0, 1.0);
  vec3 c = x < 0.5 ? mix(vec3(0.2745, 0.702, 0.9725), vec3(0.3529, 0.651, 0.9725), x * 2.0) : mix(vec3(0.3529, 0.651, 0.9725), vec3(0.4784, 0.5765, 0.9725), x * 2.0 - 1.0);
  c = mix(c, vec3(1.0), 0.28 * (1.0 - min(1.0, y / 0.6)));
  return mix(c, vec3(1.0), y < 0.46 ? mix(0.42, 0.16, y / 0.46) : 0.16 * (1.0 - clamp((y - 0.46) / 0.01, 0.0, 1.0)));
}
float edge(vec2 p, vec2 a, vec2 b, inout float d) {
  vec2 e = b - a, w = p - a, q = w - e * clamp(dot(w, e) / dot(e, e), 0.0, 1.0);
  d = min(d, dot(q, q));
  bvec3 c = bvec3(p.y >= a.y, p.y < b.y, e.x * w.y > e.y * w.x);
  return all(c) || all(not(c)) ? -1.0 : 1.0;
}
float sdT(vec2 p) {
  float d = 1e12, s = 1.0;
  s *= edge(p, vec2(631.5, 448.5), vec2(631.5, 511.5), d); s *= edge(p, vec2(921.0, 448.5), vec2(631.5, 448.5), d);
  s *= edge(p, vec2(921.0, 511.5), vec2(921.0, 448.5), d); s *= edge(p, vec2(814.5, 511.5), vec2(921.0, 511.5), d);
  s *= edge(p, vec2(814.5, 780.0), vec2(814.5, 511.5), d); s *= edge(p, vec2(736.5, 780.0), vec2(814.5, 780.0), d);
  s *= edge(p, vec2(736.5, 511.5), vec2(736.5, 780.0), d); s *= edge(p, vec2(631.5, 511.5), vec2(736.5, 511.5), d);
  return s * sqrt(d);
}
float sdV(vec2 p) {
  float d = 1e12, s = 1.0;
  s *= edge(p, vec2(933.0, 448.5), vec2(1075.5, 780.0), d); s *= edge(p, vec2(1017.0, 448.5), vec2(933.0, 448.5), d);
  s *= edge(p, vec2(1116.5, 681.0), vec2(1017.0, 448.5), d); s *= edge(p, vec2(1216.5, 448.5), vec2(1116.5, 681.0), d);
  s *= edge(p, vec2(1294.5, 448.5), vec2(1216.5, 448.5), d); s *= edge(p, vec2(1152.0, 780.0), vec2(1294.5, 448.5), d);
  s *= edge(p, vec2(1075.5, 780.0), vec2(1152.0, 780.0), d);
  return s * sqrt(d);
}
// Um de quatro números (o GLSL do ES 2 não deixa escolher num uniform com um índice calculado).
float pick(vec4 v, float i) { return i < 0.5 ? v.x : i < 1.5 ? v.y : i < 2.5 ? v.z : v.w; }
float txt(vec2 p) {
  vec2 o = vec2(590.0, 236.0), s = vec2(746.0, 190.0), q = clamp(p, o + 0.5, o + s - 0.5);
  vec2 v = texture2D(letters, (q - o) / s).rg;
  float near = (v.r - 0.5) * 16.0, far = v.g * 255.0 - 32.0;
  return mix(near, far, sm(5.0, 7.0, abs(near))) + length(p - q);
}
vec3 shadeOf(vec3 c, vec2 p, vec2 a, vec2 b, float k) { vec2 d = b - a; return mix(c, vec3(0.0078, 0.0235, 0.1098), k * (1.0 - clamp(dot(p - a, d) / dot(d, d), 0.0, 1.0))); }
void over(inout vec4 c, vec3 rgb, float a) { c = vec4(rgb, 1.0) * a + c * (1.0 - a); }
float cov(float d, float px) { return clamp(d / px + 0.5, 0.0, 1.0); }
vec4 ribbons(vec2 p, float px) {
  vec4 c = vec4(0.0);
  vec3 b = brand(p);
  float k = (p.y - 448.5) / 331.5, top = p.y - 448.5, bottom = 780.0 - p.y;
  over(c, shadeOf(b, p, vec2(0.0, 511.0), vec2(0.0, 600.0), 0.62), cov(min(min(min(p.x - 736.5, 814.5 - p.x), top), min(bottom, 440.0 + 350.0 * F[18] - p.y)), px));
  over(c, b, cov(min(min(min(p.x - 631.5, 921.0 - p.x), top), min(511.5 - p.y, 625.0 + 300.0 * F[19] - p.x)), px));
  over(c, shadeOf(b, p, vec2(1150.0, 800.0), vec2(1040.0, 590.0), 0.72),
    cov(min(min((p.x - 933.0 - 142.5 * k) * 0.92, (1017.0 + 140.0 * k - p.x) * 0.92), min(min(top, bottom), 440.0 + 350.0 * F[20] - p.y)), px));
  over(c, shadeOf(b, p, vec2(1085.0, 800.0), vec2(1150.0, 640.0), 0.30),
    cov(min(min((p.x - 1216.5 + 142.5 * k) * 0.92, (1294.5 - 142.5 * k - p.x) * 0.92), min(min(top, bottom), p.y - 786.0 + 350.0 * F[21])), px));
  if (p.y < 440.0) {
    float i = clamp(floor((p.x - 631.5) / 165.75), 0.0, 3.0), a = pick(vec4(F[26], F[27], F[28], F[29]), i);
    if (a > 0.0) over(c, vec3(0.957, 0.969, 1.0), cov(-txt(p - vec2(0.0, pick(vec4(F[22], F[23], F[24], F[25]), i))), px) * a);
  }
  return c;
}
void main() {
  p = vec2(gl_FragCoord.x, size.y - gl_FragCoord.y) * vec2(1920.0, 1080.0) / size;
  float Z = F[2], px = 1.0 / Z * 1920.0 / size.x;
  vec2 w = (p - vec2(F[0], F[1])) / Z + vec2(775.5, 560.0);
  vec3 night = vec3(0.0431, 0.0627, 0.1255) * (1.0 - F[34]);
  // Longe das letras não há contas a fazer.
  vec2 far = max(vec2(590.0, 236.0) - w, w - vec2(1336.0, 800.0));
  if (max(far.x, far.y) > F[3] + 2.0) { gl_FragColor = vec4(night, 1.0); return; }
  rainAt();
  float dt = sdT(w), dv = sdV(w), dg = txt(w), d = min(min(dt, dv), dg);
  float on = dg < min(dt, dv) ? pick(vec4(F[14], F[15], F[16], F[17]), clamp(floor((w.x - 631.5) / 165.75), 0.0, 3.0)) : (dt < dv ? F[12] : F[13]);
  vec4 rib = ribbons(w, px);
  float lum = dot(rib.rgb, vec3(0.3, 0.5, 0.2)) / max(rib.a, 0.01);
  float fold = mix(1.0, 0.50 + 0.72 * lum, rib.a * F[11]);
  vec3 lit = min(st * 1.36 * fold, vec3(1.0)) * sm(0.7, -0.7, (d - F[3]) * Z);
  gl_FragColor = vec4(mix(rib.rgb + night * (1.0 - rib.a), lit, on), 1.0);
}"""
    }
}
