package cc.slokker.itv.ui.glass

/** A lente do vidro a sério (ver GlassLens): o AGSL do Android, que o Skia do Windows também lê. */
internal const val LENS_SHADER = """
        uniform shader video;
        uniform float2 size;
        uniform float radius;
        uniform float bezel;
        uniform float frost;
        uniform float4 veil;

        // A distância de [c] à borda de um painel de cantos [r] (para dentro), e para que lado a borda fica.
        float edge(float2 c, float r, out float2 n) {
            float2 q = abs(c) - size * 0.5 + r;
            float2 corner = max(q, 0.0);
            float far = length(corner);
            n = far > 0.001 ? corner / far : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
            n *= float2(c.x < 0.0 ? -1.0 : 1.0, c.y < 0.0 ? -1.0 : 1.0);
            return r - far - min(max(q.x, q.y), 0.0);
        }

        half4 main(float2 p) {
            float2 c = p - size * 0.5;
            // A curva da lente tem cantos mais redondos do que o painel: com os dele, mais apertados do que a
            // borda é larga, as dobras dos dois lados juntavam-se num canto vivo, e parecia uma moldura.
            float2 n;
            float curve = min(radius + bezel * 0.8, min(size.x, size.y) * 0.5);
            float t = clamp(1.0 - edge(c, curve, n) / bezel, 0.0, 1.0);
            float bend = t * t * (0.4 + 0.6 * t);
            float2 at = p - n * bend * bezel * 2.4;
            // O desfoque: 20 amostras em espiral, com o peso a cair para fora. Na borda é quase nítido.
            float reach = frost * (1.0 - 0.7 * t);
            float3 s = float3(0.0);
            float total = 0.0;
            for (int i = 0; i < 20; i++) {
                float k = (float(i) + 0.5) / 20.0;
                float a = float(i) * 2.39996;
                float w = 1.0 - 0.75 * k;
                s += float3(video.eval(at + float2(cos(a), sin(a)) * sqrt(k) * reach).rgb) * w;
                total += w;
            }
            s /= total;
            // Cores um pouco mais vivas, como o vidro da Apple, e o véu, mais leve na borda.
            s = clamp(mix(float3(dot(s, float3(0.2126, 0.7152, 0.0722))), s, 1.25), 0.0, 1.0);
            s = mix(s, veil.rgb, veil.a * (1.0 - 0.45 * t * t));
            // A luz na borda: mais forte em cima, à esquerda, e um eco do lado oposto.
            float2 m;
            float l = clamp(1.0 - edge(c, radius, m) / bezel, 0.0, 1.0);
            float facing = dot(m, normalize(float2(-0.6, -1.0)));
            float light = l * l * l * (0.08 + 0.42 * max(facing, 0.0) + 0.20 * max(-facing, 0.0));
            return half4(half3(mix(s, float3(1.0), light)), 1.0);
        }
"""
