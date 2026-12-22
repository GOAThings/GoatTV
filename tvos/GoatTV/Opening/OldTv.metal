#include <metal_stdlib>
using namespace metal;

// A abertura "TV antiga": cópia do shader do Android (OldTvSurface.kt); mudar os dois. F são os números de OldTv.frame, pela
// mesma ordem; o desenho é em coordenadas de 1920×1080. Aqui vê-se o canal ao vivo através da chuva: a camada é transparente.
namespace oldtv {
constexpr sampler smooth(filter::linear, address::clamp_to_edge);
constexpr sampler exact(filter::nearest, address::repeat);
static float sm(float a, float b, float x) { float t = clamp((x - a) / (b - a), 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
// O acaso já feito (uma imagem de 512×512); cada imagem da chuva começa noutro sítio.
static float4 dice(float2 at, float n, texture2d<float> noise) { return noise.sample(exact, (at + 0.5 + floor(float2(n * 173.0, n * 97.0))) / 512.0); }
static float3 brand(float2 p) {
  float x = clamp((p.x - 631.5) / 663.0, 0.0, 1.0), y = clamp((p.y - 408.0) / 406.0, 0.0, 1.0);
  float3 c = x < 0.5 ? mix(float3(0.2745, 0.702, 0.9725), float3(0.3529, 0.651, 0.9725), x * 2.0) : mix(float3(0.3529, 0.651, 0.9725), float3(0.4784, 0.5765, 0.9725), x * 2.0 - 1.0);
  c = mix(c, float3(1.0), 0.28 * (1.0 - min(1.0, y / 0.6)));
  return mix(c, float3(1.0), y < 0.46 ? mix(0.42, 0.16, y / 0.46) : 0.16 * (1.0 - clamp((y - 0.46) / 0.01, 0.0, 1.0)));
}
static float edge(float2 p, float2 a, float2 b, thread float &d) {
  float2 e = b - a, w = p - a, q = w - e * clamp(dot(w, e) / dot(e, e), 0.0, 1.0);
  d = min(d, dot(q, q));
  bool3 c = bool3(p.y >= a.y, p.y < b.y, e.x * w.y > e.y * w.x);
  return all(c) || all(!c) ? -1.0 : 1.0;
}
static float sdT(float2 p) {
  float d = 1e12, s = 1.0;
  s *= edge(p, float2(631.5, 448.5), float2(631.5, 511.5), d); s *= edge(p, float2(921.0, 448.5), float2(631.5, 448.5), d);
  s *= edge(p, float2(921.0, 511.5), float2(921.0, 448.5), d); s *= edge(p, float2(814.5, 511.5), float2(921.0, 511.5), d);
  s *= edge(p, float2(814.5, 780.0), float2(814.5, 511.5), d); s *= edge(p, float2(736.5, 780.0), float2(814.5, 780.0), d);
  s *= edge(p, float2(736.5, 511.5), float2(736.5, 780.0), d); s *= edge(p, float2(631.5, 511.5), float2(736.5, 511.5), d);
  return s * sqrt(d);
}
static float sdV(float2 p) {
  float d = 1e12, s = 1.0;
  s *= edge(p, float2(933.0, 448.5), float2(1075.5, 780.0), d); s *= edge(p, float2(1017.0, 448.5), float2(933.0, 448.5), d);
  s *= edge(p, float2(1116.5, 681.0), float2(1017.0, 448.5), d); s *= edge(p, float2(1216.5, 448.5), float2(1116.5, 681.0), d);
  s *= edge(p, float2(1294.5, 448.5), float2(1216.5, 448.5), d); s *= edge(p, float2(1152.0, 780.0), float2(1294.5, 448.5), d);
  s *= edge(p, float2(1075.5, 780.0), float2(1152.0, 780.0), d);
  return s * sqrt(d);
}
// Um de quatro números.
static float pick(float4 v, float i) { return i < 0.5 ? v.x : i < 1.5 ? v.y : i < 2.5 ? v.z : v.w; }
static float txt(float2 p, texture2d<float> letters) {
  float2 o = float2(590.0, 236.0), s = float2(746.0, 190.0), q = clamp(p, o + 0.5, o + s - 0.5);
  float2 v = letters.sample(smooth, (q - o) / s).rg;
  float near = (v.r - 0.5) * 16.0, far = v.g * 255.0 - 32.0;
  return mix(near, far, sm(5.0, 7.0, abs(near))) + length(p - q);
}
static float3 shadeOf(float3 c, float2 p, float2 a, float2 b, float k) { float2 d = b - a; return mix(c, float3(0.0078, 0.0235, 0.1098), k * (1.0 - clamp(dot(p - a, d) / dot(d, d), 0.0, 1.0))); }
static void over(thread float4 &c, float3 rgb, float a) { c = float4(rgb, 1.0) * a + c * (1.0 - a); }
static float cov(float d, float px) { return clamp(d / px + 0.5, 0.0, 1.0); }
static float4 ribbons(float2 p, float px, constant float *F, texture2d<float> letters) {
  float4 c = float4(0.0);
  float3 b = brand(p);
  float k = (p.y - 448.5) / 331.5, top = p.y - 448.5, bottom = 780.0 - p.y;
  over(c, shadeOf(b, p, float2(0.0, 511.0), float2(0.0, 600.0), 0.62), cov(min(min(min(p.x - 736.5, 814.5 - p.x), top), min(bottom, 440.0 + 350.0 * F[18] - p.y)), px));
  over(c, b, cov(min(min(min(p.x - 631.5, 921.0 - p.x), top), min(511.5 - p.y, 625.0 + 300.0 * F[19] - p.x)), px));
  over(c, shadeOf(b, p, float2(1150.0, 800.0), float2(1040.0, 590.0), 0.72),
    cov(min(min((p.x - 933.0 - 142.5 * k) * 0.92, (1017.0 + 140.0 * k - p.x) * 0.92), min(min(top, bottom), 440.0 + 350.0 * F[20] - p.y)), px));
  over(c, shadeOf(b, p, float2(1085.0, 800.0), float2(1150.0, 640.0), 0.30),
    cov(min(min((p.x - 1216.5 + 142.5 * k) * 0.92, (1294.5 - 142.5 * k - p.x) * 0.92), min(min(top, bottom), p.y - 786.0 + 350.0 * F[21])), px));
  if (p.y < 440.0) {
    float i = clamp(floor((p.x - 631.5) / 165.75), 0.0, 3.0), a = pick(float4(F[26], F[27], F[28], F[29]), i);
    if (a > 0.0) over(c, float3(0.957, 0.969, 1.0), cov(-txt(p - float2(0.0, pick(float4(F[22], F[23], F[24], F[25]), i)), letters), px) * a);
  }
  return c;
}
}

struct OldTvPoint { float4 position [[position]]; };

vertex OldTvPoint oldTvVertex(uint i [[vertex_id]]) {
  // Um triângulo que cobre o ecrã.
  return { float4(i == 1 ? 3.0 : -1.0, i == 2 ? 3.0 : -1.0, 0.0, 1.0) };
}

fragment float4 oldTvFragment(OldTvPoint in [[stage_in]], constant float *F [[buffer(0)]], constant float2 &size [[buffer(1)]],
                              texture2d<float> letters [[texture(0)]], texture2d<float> noise [[texture(1)]]) {
  using namespace oldtv;
  float2 p = in.position.xy * float2(1920.0, 1080.0) / size;
  float alpha = F[33];
  if (abs(p.x - 960.0) > F[30] || abs(p.y - 540.0) > F[31]) return float4(0.0, 0.0, 0.0, alpha);
  bool logo = F[10] > 0.0;
  float Z = F[2];
  float2 w = (p - float2(F[0], F[1])) / Z + float2(775.5, 560.0);
  if (logo) {
    // Longe das letras não há contas a fazer.
    float2 away = max(float2(590.0, 236.0) - w, w - float2(1336.0, 800.0));
    if (max(away.x, away.y) > F[3] + 2.0) return float4(0.0, 0.0, 0.0, alpha);
  }
  float N = F[4], crt = F[9];
  float2 c0 = (p - float2(960.0, 540.0)) / float2(960.0, 540.0);
  float2 b = c0 * (1.0 + crt * 0.05 * dot(c0.yx, c0.yx)), q = b * float2(960.0, 540.0) / F[5];
  if (crt > 0.0) { float4 r = dice(float2(floor(q.y / 26.0), 9.0), N, noise); q.x += step(0.93, r.x) * (r.y - 0.5) * 60.0 * crt; }
  float2 cell = floor(q / float2(4.5, 3.0));
  float4 grain = dice(cell, N, noise);
  float n = grain.x, row = dice(float2(cell.y, 131.0), N, noise).z, big = dice(floor(q / float2(90.0, 24.0)) + 60.0, N, noise).w;
  float s = n * n * (0.80 + 0.36 * row) * (0.86 + 0.22 * big);
  float bar = fract((q.y + 540.0) / 1080.0 * 0.9 + F[6]);
  float shade = 1.0 - crt * 0.55 * sm(0.0, 0.06, bar) * (1.0 - sm(0.16, 0.24, bar));
  s = s * shade + crt * 0.10 * sm(0.24, 0.27, bar) * (1.0 - sm(0.27, 0.42, bar));
  float scan = 1.0 - crt * 0.22 * step(0.5, fract(p.y / 3.0));
  float2 e = abs(b) / F[7] - float2(0.955, 0.935);
  float tube = mix(1.0, 1.0 - sm(-0.03, 0.035, length(max(e + 0.10, 0.0)) - 0.10), crt);
  s *= scan * 1.38 * (1.0 - 0.36 * dot(c0, c0));
  float3 st = min(mix(max(s, 0.0) * float3(0.90, 0.97, 1.08), float3(0.93, 0.97, 1.0), F[32]) * tube, float3(1.0));
  if (logo) {
    float px = 1.0 / Z * 1920.0 / size.x;
    float dt = sdT(w), dv = sdV(w), dg = txt(w, letters), d = min(min(dt, dv), dg);
    float on = dg < min(dt, dv) ? pick(float4(F[14], F[15], F[16], F[17]), clamp(floor((w.x - 631.5) / 165.75), 0.0, 3.0)) : (dt < dv ? F[12] : F[13]);
    float4 rib = ribbons(w, px, F, letters);
    float lum = dot(rib.rgb, float3(0.3, 0.5, 0.2)) / max(rib.a, 0.01);
    float fold = mix(1.0, 0.50 + 0.72 * lum, rib.a * F[11]);
    float3 lit = min(st * 1.36 * fold, float3(1.0)) * sm(0.7, -0.7, (d - F[3]) * Z);
    return float4(mix(rib.rgb, lit, on), 1.0) * alpha;
  }
  float tune = F[8];
  if (tune > 0.0) {
    float n3 = mix(grain.y, dice(float2(cell.y, 57.0), N, noise).w, 0.38);
    float keep = 1.0 - sm(n3 - 0.04, n3 + 0.04, tune * 1.1 - 0.05);
    return float4(st * keep, 1.0 - (1.0 - keep) * shade * scan * tube) * alpha;
  }
  return float4(st, 1.0) * alpha;
}
