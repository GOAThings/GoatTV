#include <metal_stdlib>
using namespace metal;

// A lente do menu do iPhone (PhoneMenuBar.swift): aumenta um pouco os ícones que tem por baixo, e dobra-os na beira. [lens]: o canto e o tamanho da cápsula;
// [more]: quanto já é uma lente (0 a 1). Devolve de onde vem o que se vê em [at].
[[ stitchable ]] float2 menuLens(float2 at, float4 lens, float more) {
    float2 reach = lens.zw / 2, middle = lens.xy + reach, p = at - middle;
    float round = min(reach.x, reach.y);
    // A cápsula é uma linha com a mesma grossura para todos os lados: conta-se dela para fora.
    float2 away = p - float2(clamp(p.x, round - reach.x, reach.x - round), clamp(p.y, round - reach.y, reach.y - round));
    float far = length(away);
    if (far >= round) return at;
    float e = clamp(1.0 + (far - round) / 17.0, 0.0, 1.0), bend = 1.0 - sqrt(max(1.0 - e * e, 0.0));
    float2 out = far > 0.001 ? away / far : float2(0.0);
    return middle + p / (1.0 + 0.10 * more) - out * bend * 22.0 * more;
}
