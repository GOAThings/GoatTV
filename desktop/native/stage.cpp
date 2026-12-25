#include "stage.h"

#include <avrt.h>
#include <d3dcompiler.h>

#include <algorithm>
#include <cmath>

#include "player.h"

namespace {

const wchar_t* WINDOW_CLASS = L"GoatTvStage";

// Um retângulo com a imagem (NV12 ou P010, em duas texturas). Ao encolher um canal para um quadrado
// pequeno tiram-se várias amostras por píxel, senão a imagem ficava a tremelicar.
const char* SHADERS = R"(
cbuffer Draw : register(b0) {
    float4 place;
    float4 crop;
    float4 rowR, rowG, rowB;
    float4 look;
    float4 tune;
    float4 video;
};
struct Corner { float4 at : SV_Position; float2 uv : TEXCOORD0; };
Corner vs_main(uint i : SV_VertexID) {
    float2 c = float2(i & 1, i >> 1);
    Corner v;
    v.at = float4(place.x + c.x * place.z, place.y - c.y * place.w, 0, 1);
    v.uv = crop.xy + c * crop.zw;
    return v;
}
Texture2D<float> luma : register(t0);
Texture2D<float2> chroma : register(t1);
SamplerState soft : register(s0);
float bright(float2 uv) { return luma.SampleLevel(soft, uv, 0); }

// O aumento de sempre: uma curva de Catmull-Rom (cinco leituras), mais nítida do que o bilinear da placa.
float curve(float2 uv) {
    float2 p = uv * video.xy - 0.5, f = frac(p), c = floor(p) + 0.5;
    float2 a = f * (-0.5 + f * (1 - 0.5 * f)), b = 1 + f * f * (-2.5 + 1.5 * f), d = f * (0.5 + f * (2 - 1.5 * f)), e = f * f * (-0.5 + 0.5 * f);
    float2 m = b + d, t0 = (c - 1) / video.xy, t1 = (c + d / m) / video.xy, t2 = (c + 2) / video.xy;
    float up = m.x * a.y, left = a.x * m.y, mid = m.x * m.y, right = e.x * m.y, down = m.x * e.y;
    return (bright(float2(t1.x, t0.y)) * up + bright(float2(t0.x, t1.y)) * left + bright(t1) * mid + bright(float2(t2.x, t1.y)) * right + bright(float2(t1.x, t2.y)) * down) / (up + left + mid + right + down);
}

// O "Nítido" (Definições → Imagem → Aumentar a imagem): as contas do Android (Upscaler.fragmentSharp), que seguem as do FSR 1
// da AMD: o núcleo estica-se ao longo da aresta e o resultado nunca passa dos quatro píxeis do meio. Só no brilho.
void edge(inout float2 dir, inout float len, float w, float a, float b, float c, float d, float e) {
    float x = d - b, y = e - a;
    float lx = saturate(abs(x) / max(max(abs(d - c), abs(c - b)), 0.001)), ly = saturate(abs(y) / max(max(abs(e - c), abs(c - a)), 0.001));
    dir += float2(x, y) * w;
    len += (lx * lx + ly * ly) * w;
}
void tap(inout float sum, inout float total, float2 off, float2 dir, float2 len2, float lob, float clp, float c) {
    float2 v = float2(dot(off, dir), off.y * dir.x - off.x * dir.y) * len2;
    float d2 = min(dot(v, v), clp), wb = 0.4 * d2 - 1, wa = lob * d2 - 1;
    float w = (1.5625 * wb * wb - 0.5625) * wa * wa;
    sum += c * w;
    total += w;
}
float crisp(float2 uv) {
    float2 q = uv * video.xy - 0.5, p = frac(q);
    int2 o = int2(floor(q)), last = int2(video.xy) - 1;
#define AT(x, y) (luma.Load(int3(clamp(o + int2(x, y), 0, last), 0)) * 2)
    float b = AT(0, -1), c = AT(1, -1), e = AT(-1, 0), f = AT(0, 0), g = AT(1, 0), h = AT(2, 0), i = AT(-1, 1), j = AT(0, 1), k = AT(1, 1), l = AT(2, 1), n = AT(0, 2), m = AT(1, 2);
#undef AT
    float2 dir = 0;
    float len = 0;
    edge(dir, len, (1 - p.x) * (1 - p.y), b, e, f, g, j);
    edge(dir, len, p.x * (1 - p.y), c, f, g, h, k);
    edge(dir, len, (1 - p.x) * p.y, f, i, j, k, n);
    edge(dir, len, p.x * p.y, g, j, k, l, m);
    float r = dot(dir, dir);
    dir = r < 0.0001 ? float2(1, 0) : dir * rsqrt(r);
    len = len * 0.5;
    len *= len;
    float2 len2 = float2(1 + (1 / max(abs(dir.x), abs(dir.y)) - 1) * len, 1 - 0.5 * len);
    float lob = 0.5 - 0.29 * len, clp = 1 / lob, sum = 0, total = 0;
    tap(sum, total, float2(0, -1) - p, dir, len2, lob, clp, b);
    tap(sum, total, float2(1, -1) - p, dir, len2, lob, clp, c);
    tap(sum, total, float2(-1, 1) - p, dir, len2, lob, clp, i);
    tap(sum, total, float2(0, 1) - p, dir, len2, lob, clp, j);
    tap(sum, total, float2(0, 0) - p, dir, len2, lob, clp, f);
    tap(sum, total, float2(-1, 0) - p, dir, len2, lob, clp, e);
    tap(sum, total, float2(1, 1) - p, dir, len2, lob, clp, k);
    tap(sum, total, float2(2, 1) - p, dir, len2, lob, clp, l);
    tap(sum, total, float2(2, 0) - p, dir, len2, lob, clp, h);
    tap(sum, total, float2(1, 0) - p, dir, len2, lob, clp, g);
    tap(sum, total, float2(1, 2) - p, dir, len2, lob, clp, m);
    tap(sum, total, float2(0, 2) - p, dir, len2, lob, clp, n);
    float least = min(min(f, g), min(j, k)), most = max(max(f, g), max(j, k));
    float y = clamp(sum / max(total, 0.0001), least, most);
    // O realce: mais forte onde o contraste é pouco e longe do preto e do branco.
    float mean = lerp(lerp(f, g, p.x), lerp(j, k, p.x), p.y);
    float amount = sqrt(saturate(min(least, 2 - most) / max(most, 0.008)));
    return clamp(y + 0.4 * amount * (y - mean), least, most) * 0.5;
}

// O HDR (PQ ou HLG, em BT.2020) para um ecrã normal: as contas de media/ToneMapping, no núcleo partilhado.
static const float M1 = 0.1593017578125, M2 = 78.84375, C1 = 0.8359375, C2 = 18.8515625, C3 = 18.6875;
static const float SOURCE = 0.751827096, MOST = 0.772370248;
static const float3 WEIGHT = float3(0.2627, 0.6780, 0.0593);
static const float3x3 GAMUT = {1.660491, -0.587641, -0.072850, -0.124550, 1.132900, -0.008349, -0.018151, -0.100579, 1.118730};
float3 fromPq(float3 e) {
    float3 p = pow(max(e, 0), 1 / M2);
    return pow(max(p - C1, 0) / (C2 - C3 * p), 1 / M1);
}
float toPq(float y) {
    float v = pow(max(y, 0), M1);
    return pow((C1 + C2 * v) / (1 + C3 * v), M2);
}
float3 toSdr(float3 rgb) {
    float3 light;
    if (video.z > 1.5) {
        float3 v = max(rgb, 0);
        float3 s = lerp(v * v / 3, (exp((v - 0.55991073) / 0.17883277) + 0.28466892) / 12, step(0.5, v));
        light = s * 0.1 * pow(max(dot(WEIGHT, s), 1e-6), 0.2);
    } else {
        light = fromPq(rgb);
    }
    float y = dot(WEIGHT, light);
    float e = min(toPq(y) / SOURCE, 1), knee = 1.5 * MOST - 0.5;
    if (e >= knee) {
        float t = (e - knee) / (1 - knee), t2 = t * t, t3 = t2 * t;
        e = (2 * t3 - 3 * t2 + 1) * knee + (t3 - 2 * t2 + t) * (1 - knee) + (3 * t2 - 2 * t3) * MOST;
    }
    float k = y > 0 ? fromPq(e * SOURCE).x / y * 49.26108374 : 0;
    return pow(saturate(mul(GAMUT, light) * k), 1 / 2.4);
}

float4 ps_video(Corner v) : SV_Target {
    int n = (int) look.y;
    float2 dx = ddx(v.uv), dy = ddy(v.uv);
    float3 c = 0;
    if (n == 1) {
        float y;
        [branch] if (video.w > 1.5) y = crisp(v.uv);
        else [branch] if (video.w > 0.5) y = curve(v.uv);
        else y = bright(v.uv);
        c = float3(y, chroma.SampleLevel(soft, v.uv + float2(look.z, 0), 0));
    } else {
        [loop] for (int j = 0; j < n; j++) {
            [loop] for (int i = 0; i < n; i++) {
                float2 uv = v.uv + dx * ((i + 0.5) / n - 0.5) + dy * ((j + 0.5) / n - 0.5);
                c += float3(bright(uv), chroma.SampleLevel(soft, uv + float2(look.z, 0), 0));
            }
        }
        c /= n * n;
    }
    [branch] if (tune.w > 0) {
        float2 s = n / video.xy;
        c.x += (c.x - 0.25 * (bright(v.uv - float2(s.x, 0)) + bright(v.uv + float2(s.x, 0)) + bright(v.uv - float2(0, s.y)) + bright(v.uv + float2(0, s.y)))) * tune.w;
    }
    float3 rgb = float3(dot(rowR.xyz, c) + rowR.w, dot(rowG.xyz, c) + rowG.w, dot(rowB.xyz, c) + rowB.w);
    [branch] if (video.z > 0.5) rgb = toSdr(rgb);
    rgb = tune.x * lerp(dot(rgb, float3(0.2126, 0.7152, 0.0722)).xxx, rgb, tune.z) + tune.y;
    return float4(saturate(rgb) * look.x, look.x);
}

// Uma miniatura do brilho, para medir as barras pretas.
float4 ps_luma(Corner v) : SV_Target {
    float2 dx = ddx(v.uv), dy = ddy(v.uv);
    float y = 0;
    [loop] for (int j = 0; j < 4; j++) [loop] for (int i = 0; i < 4; i++) y += bright(v.uv + dx * ((i + 0.5) / 4 - 0.5) + dy * ((j + 0.5) / 4 - 0.5));
    return y / 16;
}
// O desentrelaçador: as linhas do campo que se mostra ficam como vêm; as do outro refazem-se com o que havia ali antes e
// o que há depois (numa parte parada, é a imagem inteira, sem perder nada) e, onde houve movimento, com as linhas de cima
// e de baixo. É o "bwdif" do FFmpeg (LGPL), feito na placa.
Texture2D<float4> was : register(t0);
Texture2D<float4> is : register(t1);
Texture2D<float4> will : register(t2);
float4 rowAt(Texture2D<float4> t, int2 p, int dy, int height) {
    int y = p.y + dy;
    if (y < 0) y = y & 1;
    if (y >= height) y = height - 2 + ((y - height) & 1);
    return t.Load(int3(p.x, y, 0));
}
float4 ps_fields(Corner v) : SV_Target {
    int2 p = int2(v.at.xy);
    int parity = (int) look.x, height = (int) look.w;
    float4 here = is.Load(int3(p, 0));
    float4 c = rowAt(is, p, -1, height), e = rowAt(is, p, 1, height);
    if (look.z > 1.5) return 0.5 * here + 0.25 * (c + e);
    if ((p.y & 1) == parity) return here;
    // As linhas do outro campo: as que vieram mesmo antes deste e as que vêm mesmo depois.
    float4 b0, n0, b2, n2, b4, n4;
    if (look.y > 0.5) {
        b0 = rowAt(was, p, 0, height); n0 = here;
        b2 = rowAt(was, p, -2, height) + rowAt(was, p, 2, height); n2 = rowAt(is, p, -2, height) + rowAt(is, p, 2, height);
        b4 = rowAt(was, p, -4, height) + rowAt(was, p, 4, height); n4 = rowAt(is, p, -4, height) + rowAt(is, p, 4, height);
    } else {
        b0 = here; n0 = rowAt(will, p, 0, height);
        b2 = rowAt(is, p, -2, height) + rowAt(is, p, 2, height); n2 = rowAt(will, p, -2, height) + rowAt(will, p, 2, height);
        b4 = rowAt(is, p, -4, height) + rowAt(is, p, 4, height); n4 = rowAt(will, p, -4, height) + rowAt(will, p, 4, height);
    }
    float4 d = 0.5 * (b0 + n0);
    float4 t0 = abs(b0 - n0);
    float4 t1 = 0.5 * (abs(rowAt(was, p, -1, height) - c) + abs(rowAt(was, p, 1, height) - e));
    float4 t2 = 0.5 * (abs(rowAt(will, p, -1, height) - c) + abs(rowAt(will, p, 1, height) - e));
    float4 diff = max(0.5 * t0, max(t1, t2));
    float4 up, down;
    if (look.y > 0.5) {
        up = 0.5 * (rowAt(was, p, -2, height) + rowAt(is, p, -2, height)) - c;
        down = 0.5 * (rowAt(was, p, 2, height) + rowAt(is, p, 2, height)) - e;
    } else {
        up = 0.5 * (rowAt(is, p, -2, height) + rowAt(will, p, -2, height)) - c;
        down = 0.5 * (rowAt(is, p, 2, height) + rowAt(will, p, 2, height)) - e;
    }
    float4 dc = d - c, de = d - e;
    float4 most = max(max(de, dc), min(up, down));
    float4 least = min(min(de, dc), max(up, down));
    diff = max(diff, max(least, -most));
    float4 far = rowAt(is, p, -3, height) + rowAt(is, p, 3, height);
    float4 moving = 0.169983 * (b0 + n0) - 0.115997 * (b2 + n2) + 0.031006 * (b4 + n4) + 0.526001 * (c + e) - 0.026001 * far;
    float4 flat = 0.619751 * (c + e) - 0.119751 * far;
    float4 guess = abs(c - e) > t0 ? moving : flat;
    return saturate(clamp(guess, d - diff, d + diff));
}
)";

struct Constants {
    float place[4], crop[4], rowR[4], rowG[4], rowB[4], look[4], tune[4], video[4];
};

/** De YUV (como a textura o dá, 0..1) para RGB: cada linha é (y, cb, cr, constante). */
void colorRows(const Player::Texture& t, Constants& c) {
    double kr = 0.2126, kb = 0.0722;
    AVColorSpace space = t.space;
    // Sem dizer qual: BT.601 nos canais SD, BT.709 nos outros.
    if (space == AVCOL_SPC_UNSPECIFIED || space == AVCOL_SPC_RESERVED) space = t.height < 720 ? AVCOL_SPC_SMPTE170M : AVCOL_SPC_BT709;
    if (space == AVCOL_SPC_SMPTE170M || space == AVCOL_SPC_BT470BG) { kr = 0.299; kb = 0.114; }
    if (space == AVCOL_SPC_BT2020_NCL || space == AVCOL_SPC_BT2020_CL) { kr = 0.2627; kb = 0.0593; }
    const double kg = 1 - kr - kb;
    const bool ten = t.format == DXGI_FORMAT_P010;
    // Em 10 bits o valor está nos 10 bits de cima de cada 16.
    const double max = ten ? 1023 : 255, sample = ten ? 65535.0 / 64 : 255;
    const double unit = ten ? 4 : 1;
    const bool full = t.range == AVCOL_RANGE_JPEG;
    const double low = full ? 0 : 16 * unit, lumaSpan = full ? max : 219 * unit, chromaSpan = full ? max : 224 * unit, middle = 128 * unit;
    const double y = sample / lumaSpan, y0 = -low / lumaSpan, k = sample / chromaSpan, k0 = -middle / chromaSpan;
    const double rv = 2 * (1 - kr), bu = 2 * (1 - kb), gu = -2 * kb * (1 - kb) / kg, gv = -2 * kr * (1 - kr) / kg;
    const auto row = [&](float* out, double u, double v) {
        out[0] = static_cast<float>(y);
        out[1] = static_cast<float>(u * k);
        out[2] = static_cast<float>(v * k);
        out[3] = static_cast<float>(y0 + (u + v) * k0);
    };
    row(c.rowR, 0, rv);
    row(c.rowG, gu, gv);
    row(c.rowB, bu, 0);
}

LRESULT CALLBACK stageProc(HWND window, UINT message, WPARAM w, LPARAM l) {
    switch (message) {
        case WM_NCHITTEST: return HTTRANSPARENT;
        case WM_ERASEBKGND: return 1;
        case WM_MOUSEACTIVATE: return MA_NOACTIVATE;
        case WM_CLOSE: DestroyWindow(window); return 0;
        case WM_DESTROY: PostQuitMessage(0); return 0;
        default: return DefWindowProcW(window, message, w, l);
    }
}

void lockGpu(void* section) { EnterCriticalSection(static_cast<CRITICAL_SECTION*>(section)); }
void unlockGpu(void* section) { LeaveCriticalSection(static_cast<CRITICAL_SECTION*>(section)); }

}  // namespace

std::shared_ptr<Stage> Stage::create(HWND parent, bool silent) {
    std::shared_ptr<Stage> s(new Stage(parent, silent));
    return s->open() ? s : nullptr;
}

Stage::Stage(HWND parent, bool silent) : parent(parent), mute(silent) { InitializeCriticalSection(&gpuSection); }

Stage::~Stage() {
    close();
    av_buffer_unref(&hwDevice);
    target.reset();
    chain.reset();
    if (frameReady) CloseHandle(frameReady);
    if (ctx) {
        ctx->ClearState();
        ctx->Flush();
    }
    DeleteCriticalSection(&gpuSection);
}

void Stage::close() {
    if (!running.exchange(false)) return;
    if (renderThread.joinable()) renderThread.join();
    if (window) PostMessageW(window, WM_CLOSE, 0, 0);
    if (windowThread.joinable()) windowThread.join();
    jobDone.notify_all();
    std::lock_guard<std::mutex> hold(layoutLock);
    wanted.clear();
}

bool Stage::open() {
    if (!openDevice() || !openShaders() || !openWindow() || !openSwapChain()) return false;
    renderThread = std::thread([this] { renderLoop(); });
    return true;
}

bool Stage::openDevice() {
    const D3D_FEATURE_LEVEL levels[] = {D3D_FEATURE_LEVEL_11_1, D3D_FEATURE_LEVEL_11_0};
    const UINT flags = D3D11_CREATE_DEVICE_VIDEO_SUPPORT | D3D11_CREATE_DEVICE_BGRA_SUPPORT;
    HRESULT r = D3D11CreateDevice(nullptr, D3D_DRIVER_TYPE_HARDWARE, nullptr, flags, levels, 2, D3D11_SDK_VERSION, dev.out(), nullptr, ctx.out());
    if (FAILED(r)) {
        // Sem placa que sirva (uma máquina virtual): desenha o processador, e o vídeo também é ele que o descodifica.
        r = D3D11CreateDevice(nullptr, D3D_DRIVER_TYPE_WARP, nullptr, D3D11_CREATE_DEVICE_BGRA_SUPPORT, levels, 2, D3D11_SDK_VERSION, dev.out(), nullptr, ctx.out());
        if (FAILED(r)) {
            say("no Direct3D 11 device (0x%08lx)", static_cast<unsigned long>(r));
            return false;
        }
        say("no graphics card for video, using the processor");
        return true;
    }
    Com<ID3D11Multithread> threads;
    if (SUCCEEDED(ctx.as(threads))) threads->SetMultithreadProtected(TRUE);
    Com<IDXGIDevice> dxgi;
    Com<IDXGIAdapter> adapter;
    if (SUCCEEDED(dev.as(dxgi)) && SUCCEEDED(dxgi->GetAdapter(adapter.out()))) {
        DXGI_ADAPTER_DESC d;
        adapter->GetDesc(&d);
        say("graphics card: %ls", d.Description);
    }
    AVBufferRef* device = av_hwdevice_ctx_alloc(AV_HWDEVICE_TYPE_D3D11VA);
    if (!device) return true;
    auto* hw = static_cast<AVD3D11VADeviceContext*>(reinterpret_cast<AVHWDeviceContext*>(device->data)->hwctx);
    hw->device = dev.get();
    hw->device->AddRef();
    hw->lock = lockGpu;
    hw->unlock = unlockGpu;
    hw->lock_ctx = &gpuSection;
    if (av_hwdevice_ctx_init(device) < 0) {
        say("the graphics card cannot decode video, using the processor");
        av_buffer_unref(&device);
    }
    hwDevice = device;
    return true;
}

bool Stage::openShaders() {
    const auto compile = [](const char* entry, const char* model, Com<ID3DBlob>& code) {
        Com<ID3DBlob> why;
        const HRESULT r = D3DCompile(SHADERS, strlen(SHADERS), "stage", nullptr, nullptr, entry, model, D3DCOMPILE_OPTIMIZATION_LEVEL3, 0, code.out(), why.out());
        if (FAILED(r)) say("shader %s: %s", entry, why ? static_cast<const char*>(why->GetBufferPointer()) : "?");
        return SUCCEEDED(r);
    };
    Com<ID3DBlob> v, p, f, l0;
    if (!compile("vs_main", "vs_5_0", v) || !compile("ps_video", "ps_5_0", p) || !compile("ps_fields", "ps_5_0", f) || !compile("ps_luma", "ps_5_0", l0)) return false;
    D3D11_BUFFER_DESC b{};
    b.ByteWidth = sizeof(Constants);
    b.Usage = D3D11_USAGE_DYNAMIC;
    b.BindFlags = D3D11_BIND_CONSTANT_BUFFER;
    b.CPUAccessFlags = D3D11_CPU_ACCESS_WRITE;
    D3D11_SAMPLER_DESC l{};
    l.Filter = D3D11_FILTER_MIN_MAG_LINEAR_MIP_POINT;
    l.AddressU = l.AddressV = l.AddressW = D3D11_TEXTURE_ADDRESS_CLAMP;
    l.MaxLOD = D3D11_FLOAT32_MAX;
    D3D11_BLEND_DESC m{};
    m.RenderTarget[0].BlendEnable = TRUE;
    m.RenderTarget[0].SrcBlend = m.RenderTarget[0].SrcBlendAlpha = D3D11_BLEND_ONE;
    m.RenderTarget[0].DestBlend = m.RenderTarget[0].DestBlendAlpha = D3D11_BLEND_INV_SRC_ALPHA;
    m.RenderTarget[0].BlendOp = m.RenderTarget[0].BlendOpAlpha = D3D11_BLEND_OP_ADD;
    m.RenderTarget[0].RenderTargetWriteMask = D3D11_COLOR_WRITE_ENABLE_ALL;
    return SUCCEEDED(dev->CreateVertexShader(v->GetBufferPointer(), v->GetBufferSize(), nullptr, vertex.out())) &&
        SUCCEEDED(dev->CreatePixelShader(p->GetBufferPointer(), p->GetBufferSize(), nullptr, pixel.out())) &&
        SUCCEEDED(dev->CreatePixelShader(f->GetBufferPointer(), f->GetBufferSize(), nullptr, fields.out())) &&
        SUCCEEDED(dev->CreatePixelShader(l0->GetBufferPointer(), l0->GetBufferSize(), nullptr, lumaOnly.out())) &&
        SUCCEEDED(dev->CreateBuffer(&b, nullptr, constants.out())) && SUCCEEDED(dev->CreateSamplerState(&l, sampler.out())) &&
        SUCCEEDED(dev->CreateBlendState(&m, blend.out()));
}

bool Stage::openWindow() {
    windowReady = CreateEventW(nullptr, TRUE, FALSE, nullptr);
    windowThread = std::thread([this] { windowLoop(); });
    WaitForSingleObject(windowReady, 5000);
    CloseHandle(windowReady);
    windowReady = nullptr;
    return window != nullptr;
}

/** A janela filha tem uma thread só dela, que só trata das mensagens: nada do que se desenha a faz esperar. */
void Stage::windowLoop() {
    static const ATOM registered = [] {
        WNDCLASSEXW c{};
        c.cbSize = sizeof c;
        c.lpfnWndProc = stageProc;
        c.hInstance = GetModuleHandleW(nullptr);
        c.lpszClassName = WINDOW_CLASS;
        return RegisterClassExW(&c);
    }();
    RECT r{};
    GetClientRect(parent, &r);
    // Desligada: o rato e o teclado são todos dos menus.
    window = registered ? CreateWindowExW(WS_EX_NOACTIVATE | WS_EX_NOPARENTNOTIFY, WINDOW_CLASS, L"", WS_CHILD | WS_VISIBLE | WS_DISABLED | WS_CLIPSIBLINGS, 0, 0,
                                          std::max<LONG>(r.right, 8), std::max<LONG>(r.bottom, 8), parent, nullptr, GetModuleHandleW(nullptr), nullptr)
                        : nullptr;
    if (!window) say("no window for the video (%lu)", GetLastError());
    if (window) SetWindowPos(window, HWND_BOTTOM, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE);
    SetEvent(windowReady);
    if (!window) return;
    MSG m;
    while (GetMessageW(&m, nullptr, 0, 0) > 0) {
        TranslateMessage(&m);
        DispatchMessageW(&m);
    }
    window = nullptr;
}

bool Stage::openSwapChain() {
    RECT r{};
    GetClientRect(window, &r);
    width = std::max<LONG>(r.right, 8);
    height = std::max<LONG>(r.bottom, 8);
    Com<IDXGIDevice1> dxgi;
    Com<IDXGIAdapter> adapter;
    Com<IDXGIFactory2> factory;
    if (FAILED(dev.as(dxgi)) || FAILED(dxgi->GetAdapter(adapter.out())) || FAILED(adapter->GetParent(IID_PPV_ARGS(factory.out())))) return false;
    DXGI_SWAP_CHAIN_DESC1 d{};
    d.Width = static_cast<UINT>(width);
    d.Height = static_cast<UINT>(height);
    d.Format = DXGI_FORMAT_B8G8R8A8_UNORM;
    d.SampleDesc.Count = 1;
    d.BufferUsage = DXGI_USAGE_RENDER_TARGET_OUTPUT;
    d.BufferCount = 3;
    d.Scaling = DXGI_SCALING_NONE;
    d.SwapEffect = DXGI_SWAP_EFFECT_FLIP_DISCARD;
    d.AlphaMode = DXGI_ALPHA_MODE_IGNORE;
    d.Flags = DXGI_SWAP_CHAIN_FLAG_FRAME_LATENCY_WAITABLE_OBJECT;
    Com<IDXGISwapChain1> first;
    HRESULT h = factory->CreateSwapChainForHwnd(dev.get(), window, &d, nullptr, nullptr, first.out());
    if (FAILED(h) || FAILED(first.as(chain))) {
        say("no screen for the video (0x%08lx)", static_cast<unsigned long>(h));
        return false;
    }
    factory->MakeWindowAssociation(window, DXGI_MWA_NO_ALT_ENTER | DXGI_MWA_NO_WINDOW_CHANGES);
    // Uma imagem à espera do ecrã de cada vez: escolhe-se a do refrescamento seguinte, e não mais cedo.
    chain->SetMaximumFrameLatency(1);
    frameReady = chain->GetFrameLatencyWaitableObject();
    numbers.width = width;
    numbers.height = height;
    Com<ID3D11Texture2D> back;
    return SUCCEEDED(chain->GetBuffer(0, IID_PPV_ARGS(back.out()))) && SUCCEEDED(dev->CreateRenderTargetView(back.get(), nullptr, target.out()));
}

bool Stage::resize(int w, int h) {
    GpuLock hold(gpuSection);
    ctx->OMSetRenderTargets(0, nullptr, nullptr);
    target.reset();
    ctx->Flush();
    SetWindowPos(window, HWND_BOTTOM, 0, 0, w, h, SWP_NOACTIVATE);
    if (FAILED(chain->ResizeBuffers(0, static_cast<UINT>(w), static_cast<UINT>(h), DXGI_FORMAT_UNKNOWN, DXGI_SWAP_CHAIN_FLAG_FRAME_LATENCY_WAITABLE_OBJECT))) return false;
    width = w;
    height = h;
    numbers.width = w;
    numbers.height = h;
    Com<ID3D11Texture2D> back;
    return SUCCEEDED(chain->GetBuffer(0, IID_PPV_ARGS(back.out()))) && SUCCEEDED(dev->CreateRenderTargetView(back.get(), nullptr, target.out()));
}

void Stage::layout(std::vector<Tile> tiles) {
    std::lock_guard<std::mutex> hold(layoutLock);
    wanted = std::move(tiles);
    layoutChanged = true;
    layoutAt = nowUs();
    layoutMoved.notify_one();
}

void Stage::background(uint32_t rgb) {
    std::lock_guard<std::mutex> hold(layoutLock);
    clear[0] = static_cast<float>((rgb >> 16) & 255) / 255;
    clear[1] = static_cast<float>((rgb >> 8) & 255) / 255;
    clear[2] = static_cast<float>(rgb & 255) / 255;
    layoutChanged = true;
}

bool Stage::picture(std::vector<uint8_t>& pixels, int& w, int& h) {
    std::unique_lock<std::mutex> hold(pictureLock);
    pictureWanted = true;
    if (!pictureDone.wait_for(hold, std::chrono::milliseconds(1500), [this] { return !pictureWanted; })) {
        pictureWanted = false;
        return false;
    }
    pixels = std::move(pictureData);
    w = pictureWidth;
    h = pictureHeight;
    return !pixels.empty();
}

// ---- O ritmo ----

/** O próximo refrescamento do ecrã depois de [now] que ainda se apanha. */
double Stage::nextVsync(double now) {
    if (vsyncAt <= 0) return now + period;
    const double n = std::ceil((now + 1500 - vsyncAt) / period);
    return vsyncAt + n * period;
}

void Stage::waitVsync() {
    Com<IDXGIOutput> output;
    if (SUCCEEDED(chain->GetContainingOutput(output.out())) && SUCCEEDED(output->WaitForVBlank())) return;
    Sleep(static_cast<DWORD>(period / 1000));
}

/** O que o DXGI diz das imagens que já se viram: quando foi o último refrescamento, e em qual entrou cada imagem. */
void Stage::measure() {
    DXGI_FRAME_STATISTICS s{};
    if (FAILED(chain->GetFrameStatistics(&s))) {
        lastPresentCount = 0;
        baseRefresh = 0;
        return;
    }
    if (s.PresentCount != lastPresentCount) {
        if (lastPresentCount && s.PresentCount == lastPresentCount + 1) {
            const UINT gap = s.PresentRefreshCount - lastPresentRefresh;
            if (gap > 0) numbers.gaps[std::min<UINT>(gap, 4) - 1]++;
        }
        lastPresentCount = s.PresentCount;
        lastPresentRefresh = s.PresentRefreshCount;
    }
    if (!s.SyncQPCTime.QuadPart) return;
    const double at = qpcToUs(s.SyncQPCTime.QuadPart);
    if (!baseRefresh || s.SyncRefreshCount < baseRefresh || at - baseTime > 20e6) {
        baseRefresh = s.SyncRefreshCount;
        baseTime = at;
    } else if (s.SyncRefreshCount - baseRefresh >= 30) {
        const double p = (at - baseTime) / (s.SyncRefreshCount - baseRefresh);
        if (p > 2'000 && p < 60'000) {
            period = p;
            numbers.refreshMilliHz = static_cast<int64_t>(1e9 / p);
        }
    }
    vsyncAt = at;
}

void Stage::renderLoop() {
    DWORD task = 0;
    HANDLE priority = AvSetMmThreadCharacteristicsW(L"Playback", &task);
    bool presented = false;
    while (running) {
        if (presented) WaitForSingleObject(frameReady, 100);
        else waitVsync();
        presented = false;
        RECT r{};
        GetClientRect(parent, &r);
        const bool hidden = r.right < 8 || r.bottom < 8;
        bool changed = false;
        if (!hidden && (r.right != width || r.bottom != height)) {
            if (!resize(r.right, r.bottom)) {
                say("the video window could not change size");
                Sleep(100);
                continue;
            }
            changed = true;
        }
        std::vector<Tile> tiles;
        {
            std::unique_lock<std::mutex> hold(layoutLock);
            // Um vídeo a andar (o mini-leitor a abrir): espera pelo sítio dele neste refrescamento, que os menus só dizem uns
            // milissegundos depois de ele começar. Sem isto, o vídeo ia sempre um refrescamento atrás do buraco dele.
            const double now = nowUs();
            if (now - layoutAt < 120'000) {
                const auto patience = static_cast<int64_t>(nextVsync(now) - 5'000 - now);
                if (patience > 0) layoutMoved.wait_for(hold, std::chrono::microseconds(patience), [this] { return layoutChanged; });
            }
            tiles = wanted;
            changed |= layoutChanged;
            layoutChanged = false;
        }
        // O gestor de janelas do Windows compõe num refrescamento e mostra no seguinte.
        const double shownAt = nextVsync(nowUs()) + period;
        for (const Tile& t : tiles) if (t.player) changed |= t.player->advance(shownAt, period) | t.player->lookChanged();
        runJobs();
        bool wantsPicture;
        {
            std::lock_guard<std::mutex> hold(pictureLock);
            wantsPicture = pictureWanted;
        }
        if (hidden || (!changed && !wantsPicture)) {
            measure();
            continue;
        }
        const double started = nowUs();
        {
            GpuLock hold(gpuSection);
            draw(tiles);
            if (wantsPicture) {
                Com<ID3D11Texture2D> back, copy;
                chain->GetBuffer(0, IID_PPV_ARGS(back.out()));
                D3D11_TEXTURE2D_DESC d;
                back->GetDesc(&d);
                d.Usage = D3D11_USAGE_STAGING;
                d.BindFlags = 0;
                d.MiscFlags = 0;
                d.CPUAccessFlags = D3D11_CPU_ACCESS_READ;
                D3D11_MAPPED_SUBRESOURCE m;
                std::vector<uint8_t> pixels;
                if (SUCCEEDED(dev->CreateTexture2D(&d, nullptr, copy.out()))) {
                    ctx->CopyResource(copy.get(), back.get());
                    if (SUCCEEDED(ctx->Map(copy.get(), 0, D3D11_MAP_READ, 0, &m))) {
                        pixels.resize(static_cast<size_t>(d.Width) * d.Height * 4);
                        for (UINT y = 0; y < d.Height; y++) memcpy(&pixels[static_cast<size_t>(y) * d.Width * 4], static_cast<uint8_t*>(m.pData) + static_cast<size_t>(y) * m.RowPitch, static_cast<size_t>(d.Width) * 4);
                        ctx->Unmap(copy.get(), 0);
                    }
                }
                std::lock_guard<std::mutex> done(pictureLock);
                pictureData = std::move(pixels);
                pictureWidth = static_cast<int>(d.Width);
                pictureHeight = static_cast<int>(d.Height);
                pictureWanted = false;
                pictureDone.notify_all();
            }
            const HRESULT h = chain->Present(1, 0);
            presented = SUCCEEDED(h);
            if (FAILED(h)) {
                say("the graphics card stopped (0x%08lx)", static_cast<unsigned long>(h));
                Sleep(100);
            }
        }
        const auto took = static_cast<int64_t>(nowUs() - started);
        numbers.drawUs = numbers.drawUs ? (numbers.drawUs * 15 + took) / 16 : took;
        if (took > numbers.worstDrawUs) numbers.worstDrawUs = took;
        numbers.presents++;
        measure();
    }
    if (priority) AvRevertMmThreadCharacteristics(priority);
}

// ---- O desenho ----

/** Prepara a placa para desenhar em [to], de [w]×[h]. */
void Stage::begin(ID3D11RenderTargetView* to, int w, int h) {
    ID3D11RenderTargetView* views[] = {to};
    ctx->OMSetRenderTargets(1, views, nullptr);
    canvasWidth = static_cast<float>(w);
    canvasHeight = static_cast<float>(h);
    D3D11_VIEWPORT port{0, 0, canvasWidth, canvasHeight, 0, 1};
    ctx->RSSetViewports(1, &port);
    ctx->IASetPrimitiveTopology(D3D11_PRIMITIVE_TOPOLOGY_TRIANGLESTRIP);
    ctx->IASetInputLayout(nullptr);
    ctx->VSSetShader(vertex.get(), nullptr, 0);
    ID3D11Buffer* buffers[] = {constants.get()};
    ctx->VSSetConstantBuffers(0, 1, buffers);
    ctx->PSSetConstantBuffers(0, 1, buffers);
    ID3D11SamplerState* samplers[] = {sampler.get()};
    ctx->PSSetSamplers(0, 1, samplers);
    ctx->OMSetBlendState(blend.get(), nullptr, 0xffffffff);
}

void Stage::draw(const std::vector<Tile>& tiles) {
    float base[4];
    {
        std::lock_guard<std::mutex> hold(layoutLock);
        memcpy(base, clear, sizeof base);
    }
    ctx->ClearRenderTargetView(target.get(), base);
    begin(target.get(), width, height);
    for (const Tile& t : tiles) if (t.w >= 1 && t.h >= 1) drawTile(t, pixel.get());
}

// ---- As imagens que se pedem por fora ----

/** Corre [work] na thread do palco (é ela que tem as imagens dos canais) e espera por ele. */
bool Stage::onStage(std::function<void()> work) {
    auto job = std::make_shared<Job>();
    job->work = std::move(work);
    std::unique_lock<std::mutex> hold(jobLock);
    jobs.push_back(job);
    return jobDone.wait_for(hold, std::chrono::milliseconds(1500), [&] { return job->done || !running; }) && job->done;
}

void Stage::runJobs() {
    std::deque<std::shared_ptr<Job>> now;
    {
        std::lock_guard<std::mutex> hold(jobLock);
        now.swap(jobs);
    }
    if (now.empty()) return;
    {
        GpuLock hold(gpuSection);
        for (auto& job : now) job->work();
    }
    std::lock_guard<std::mutex> hold(jobLock);
    for (auto& job : now) job->done = true;
    jobDone.notify_all();
}

/** A imagem que [player] mostra, em [w]×[h]: as cores (BGRA) ou só o brilho ([onlyLuma], um byte por ponto). */
bool Stage::capture(const std::shared_ptr<Player>& player, int w, int h, bool onlyLuma, std::vector<uint8_t>& pixels) {
    Com<ID3D11Texture2D> copy;
    const size_t unit = onlyLuma ? 1 : 4;
    const bool drawn = onStage([&] {
        if (!player->texture()) return;
        D3D11_TEXTURE2D_DESC d{};
        d.Width = static_cast<UINT>(w);
        d.Height = static_cast<UINT>(h);
        d.MipLevels = d.ArraySize = 1;
        d.SampleDesc.Count = 1;
        d.Format = onlyLuma ? DXGI_FORMAT_R8_UNORM : DXGI_FORMAT_B8G8R8A8_UNORM;
        d.BindFlags = D3D11_BIND_RENDER_TARGET;
        Com<ID3D11Texture2D> canvas;
        Com<ID3D11RenderTargetView> view;
        if (FAILED(dev->CreateTexture2D(&d, nullptr, canvas.out())) || FAILED(dev->CreateRenderTargetView(canvas.get(), nullptr, view.out()))) return;
        d.Usage = D3D11_USAGE_STAGING;
        d.BindFlags = 0;
        d.CPUAccessFlags = D3D11_CPU_ACCESS_READ;
        Com<ID3D11Texture2D> read;
        if (FAILED(dev->CreateTexture2D(&d, nullptr, read.out()))) return;
        // (Uma textura nova traz o que lá estava: sem a limpar, as miniaturas somavam-se umas às outras.)
        const float none[4] = {};
        ctx->ClearRenderTargetView(view.get(), none);
        begin(view.get(), w, h);
        Tile t;
        t.player = player;
        t.w = static_cast<float>(w);
        t.h = static_cast<float>(h);
        t.fit = 2;
        t.whole = onlyLuma;
        drawTile(t, onlyLuma ? lumaOnly.get() : pixel.get());
        ctx->CopyResource(read.get(), canvas.get());
        ctx->Flush();
        copy = read;
    });
    if (!drawn || !copy) return false;
    // Espera-se pela placa aqui, e não na thread do palco: o ecrã não perde nenhum refrescamento.
    for (int i = 0; i < 400; i++) {
        {
            GpuLock hold(gpuSection);
            D3D11_MAPPED_SUBRESOURCE m;
            const HRESULT r = ctx->Map(copy.get(), 0, D3D11_MAP_READ, D3D11_MAP_FLAG_DO_NOT_WAIT, &m);
            if (SUCCEEDED(r)) {
                pixels.resize(static_cast<size_t>(w) * static_cast<size_t>(h) * unit);
                for (int y = 0; y < h; y++) memcpy(&pixels[static_cast<size_t>(y) * static_cast<size_t>(w) * unit], static_cast<uint8_t*>(m.pData) + static_cast<size_t>(y) * m.RowPitch, static_cast<size_t>(w) * unit);
                ctx->Unmap(copy.get(), 0);
                return true;
            }
            if (r != DXGI_ERROR_WAS_STILL_DRAWING) return false;
        }
        Sleep(1);
    }
    return false;
}

void Stage::deinterlace(const Player::Texture& before, const Player::Texture& now, const Player::Texture& after, Player::Texture& out, bool first, int parity, int mode) {
    ctx->IASetPrimitiveTopology(D3D11_PRIMITIVE_TOPOLOGY_TRIANGLESTRIP);
    ctx->IASetInputLayout(nullptr);
    ctx->VSSetShader(vertex.get(), nullptr, 0);
    ctx->PSSetShader(fields.get(), nullptr, 0);
    ID3D11Buffer* buffers[] = {constants.get()};
    ctx->VSSetConstantBuffers(0, 1, buffers);
    ctx->PSSetConstantBuffers(0, 1, buffers);
    ctx->OMSetBlendState(nullptr, nullptr, 0xffffffff);
    for (int plane = 0; plane < 2; plane++) {
        const int w = plane ? (out.width + 1) / 2 : out.width, h = plane ? (out.height + 1) / 2 : out.height;
        Constants c{};
        c.place[0] = -1;
        c.place[1] = 1;
        c.place[2] = c.place[3] = 2;
        c.look[0] = static_cast<float>(parity);
        c.look[1] = first ? 1.f : 0.f;
        c.look[2] = static_cast<float>(mode);
        c.look[3] = static_cast<float>(h & ~1);
        D3D11_MAPPED_SUBRESOURCE m;
        if (FAILED(ctx->Map(constants.get(), 0, D3D11_MAP_WRITE_DISCARD, 0, &m))) return;
        memcpy(m.pData, &c, sizeof c);
        ctx->Unmap(constants.get(), 0);
        D3D11_VIEWPORT port{0, 0, static_cast<float>(w), static_cast<float>(h), 0, 1};
        ctx->RSSetViewports(1, &port);
        ID3D11RenderTargetView* targets[] = {plane ? out.chromaTarget.get() : out.lumaTarget.get()};
        ctx->OMSetRenderTargets(1, targets, nullptr);
        ID3D11ShaderResourceView* views[3];
        const Player::Texture* from[] = {&before, &now, &after};
        for (int i = 0; i < 3; i++) views[i] = plane ? from[i]->chromaView.get() : from[i]->lumaView.get();
        ctx->PSSetShaderResources(0, 3, views);
        ctx->Draw(4, 0);
        ID3D11ShaderResourceView* none[] = {nullptr, nullptr, nullptr};
        ctx->PSSetShaderResources(0, 3, none);
    }
    ID3D11RenderTargetView* nothing[] = {nullptr};
    ctx->OMSetRenderTargets(1, nothing, nullptr);
}

void Stage::drawTile(const Tile& t, ID3D11PixelShader* with) {
    const Player::Texture* v = t.player ? t.player->texture() : nullptr;
    if (!v || !v->lumaView || !v->chromaView) return;
    float x = t.x, y = t.y, w = t.w, h = t.h;
    const Player::Look look = t.player->look();
    Constants c{};
    // Só se vê uma parte do quadro (as barras pretas cortadas): é a forma dela que conta. (Para as medir, conta o quadro todo.)
    c.crop[0] = t.whole ? 0 : look.x;
    c.crop[1] = t.whole ? 0 : look.y;
    c.crop[2] = t.whole ? 1 : look.w;
    c.crop[3] = t.whole ? 1 : look.h;
    const float shape = w / h, picture = v->aspect * c.crop[2] / c.crop[3];
    if (t.fit == 0) {
        // Em píxeis inteiros: um canal do tamanho do ecrã fica píxel por píxel, sem se desfocar.
        if (shape > picture) w = std::round(h * picture);
        else h = std::round(w / picture);
        x = std::round(t.x + (t.w - w) / 2);
        y = std::round(t.y + (t.h - h) / 2);
    } else if (t.fit == 1) {
        const float across = shape > picture ? 1 : shape / picture, down = shape > picture ? picture / shape : 1;
        c.crop[0] += c.crop[2] * (1 - across) / 2;
        c.crop[1] += c.crop[3] * (1 - down) / 2;
        c.crop[2] *= across;
        c.crop[3] *= down;
    }
    c.place[0] = 2 * x / canvasWidth - 1;
    c.place[1] = 1 - 2 * y / canvasHeight;
    c.place[2] = 2 * w / canvasWidth;
    c.place[3] = 2 * h / canvasHeight;
    colorRows(*v, c);
    c.tune[0] = look.gain;
    c.tune[1] = look.bias;
    c.tune[2] = look.saturation;
    c.tune[3] = look.sharpen;
    const float shrink = std::max(static_cast<float>(v->width) * c.crop[2] / w, static_cast<float>(v->height) * c.crop[3] / h);
    c.look[0] = t.alpha;
    c.look[1] = shrink > 3 ? 4.f : shrink > 1.3f ? 2.f : 1.f;
    // A cor vem alinhada à esquerda do par de píxeis (H.264 e HEVC), e não ao meio.
    c.look[2] = 0.5f / static_cast<float>(v->width);
    c.video[0] = static_cast<float>(v->width);
    c.video[1] = static_cast<float>(v->height);
    c.video[2] = look.tone;
    // Do tamanho certo, as leituras caem mesmo em cima de cada píxel. Maior: a curva, ou o "Nítido" se for bem maior.
    c.video[3] = shrink > 0.99f ? 0.f : look.upscale > 0 && shrink < 0.84f && v->format == DXGI_FORMAT_NV12 ? 2.f : 1.f;
    t.player->numbers.toneMapped = look.tone > 0 ? 1 : 0;
    t.player->numbers.upscaled = c.video[3] > 1.5f ? 1 : 0;
    D3D11_MAPPED_SUBRESOURCE m;
    if (FAILED(ctx->Map(constants.get(), 0, D3D11_MAP_WRITE_DISCARD, 0, &m))) return;
    memcpy(m.pData, &c, sizeof c);
    ctx->Unmap(constants.get(), 0);
    ID3D11ShaderResourceView* views[] = {v->lumaView.get(), v->chromaView.get()};
    ctx->PSSetShaderResources(0, 2, views);
    ctx->PSSetShader(with, nullptr, 0);
    ctx->Draw(4, 0);
    ID3D11ShaderResourceView* none[] = {nullptr, nullptr};
    ctx->PSSetShaderResources(0, 2, none);
}
