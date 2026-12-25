#include <metal_stdlib>
#include <SwiftUI/SwiftUI_Metal.h>
using namespace metal;

// A lente do menu do iPhone por cima dos ícones (PhoneMenuBar.swift), como a do sistema: o meio fica como está, e numa zona junto à beira o que lá está dobra-se
// para dentro e separa-se em cores. [lens]: o canto e o tamanho da cápsula; [more]: quanto já é uma lente (0 a 1). A mesma conta do Android (PageGlass.kt).
[[ stitchable ]] half4 menuLens(float2 at, SwiftUI::Layer icons, float4 lens, float more) {
    float2 reach = lens.zw / 2, middle = lens.xy + reach, c = at - middle;
    float round = min(reach.x, reach.y);
    // A cápsula é uma linha com a mesma grossura para todos os lados: conta-se dela para fora.
    float2 away = c - clamp(c, round - reach, reach - round);
    float far = length(away), inside = round - far;
    if (inside <= 0) return icons.sample(at);
    float e = clamp(1.0 - inside / 11.5, 0.0, 1.0), k = (1.0 - sqrt(max(1.0 - e * e, 0.0))) * more;
    float2 out = far > 0.001 ? away / far : float2(0.0);
    float2 from = middle + c / (1.0 + 0.04 * more) - out * k * 14.0, apart = out * k * 3.5;
    half4 r = icons.sample(from + apart), g = icons.sample(from), b = icons.sample(from - apart);
    // (As cores juntam-se ao vidro, como luz; a tapá-lo, onde só há uma ficava uma mancha.)
    return half4(r.r, g.g, b.b, (r.a + g.a + b.a) / 3.0h);
}
