#include "chrome.h"

#include <dwmapi.h>
#include <windowsx.h>

namespace {
const wchar_t* PROP = L"GoatTvChrome";
constexpr DWORD NO_TRANSITIONS = 3, DARK_MODE = 20, BORDER_COLOR = 34;

/** O mais pequenas que as janelas podem ficar, a 96 ppp: abaixo disto o desenho dos tablets não cabe; e a pequena. */
constexpr SIZE SMALLEST = {800, 520}, SMALLEST_SMALL = {240, 135};
}  // namespace

Chrome::Chrome(HWND window) : window(window) {
    SetPropW(window, PROP, this);
    windowProc = reinterpret_cast<WNDPROC>(SetWindowLongPtrW(window, GWLP_WNDPROC, reinterpret_cast<LONG_PTR>(frameProc)));
    // Os menus estão numa janela filha por cima desta: é a ela que o Windows pergunta primeiro o que está em cada ponto.
    EnumChildWindows(window, [](HWND h, LPARAM self) -> BOOL {
        wchar_t name[64] = L"";
        GetClassNameW(h, name, 64);
        if (wcsncmp(name, L"SunAwt", 6) != 0) return TRUE;
        auto* c = reinterpret_cast<Chrome*>(self);
        SetPropW(h, PROP, c);
        c->contents.push_back({h, reinterpret_cast<WNDPROC>(SetWindowLongPtrW(h, GWLP_WNDPROC, reinterpret_cast<LONG_PTR>(contentProc)))});
        return TRUE;
    }, reinterpret_cast<LPARAM>(this));
    look(true, 0x262830);
    // Duas vezes: à primeira muda a moldura, à segunda o Java vê a que já está (é assim que ele sabe onde começa o conteúdo).
    for (int i = 0; i < 2; i++) SetWindowPos(window, nullptr, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOZORDER | SWP_NOACTIVATE | SWP_FRAMECHANGED);
}

void Chrome::look(bool dark, uint32_t line) {
    const BOOL on = dark;
    const COLORREF color = RGB(line >> 16 & 255, line >> 8 & 255, line & 255);
    DwmSetWindowAttribute(window, DARK_MODE, &on, sizeof on);
    DwmSetWindowAttribute(window, BORDER_COLOR, &color, sizeof color);
}

Chrome::~Chrome() {
    if (IsWindow(window)) {
        SetWindowLongPtrW(window, GWLP_WNDPROC, reinterpret_cast<LONG_PTR>(windowProc));
        RemovePropW(window, PROP);
    }
    for (const Content& c : contents) {
        if (!IsWindow(c.window)) continue;
        SetWindowLongPtrW(c.window, GWLP_WNDPROC, reinterpret_cast<LONG_PTR>(c.proc));
        RemovePropW(c.window, PROP);
    }
}

void Chrome::layout(int height, std::vector<RECT> places, RECT max) {
    std::lock_guard<std::mutex> hold(lock);
    caption = height;
    controls = std::move(places);
    maximize = max;
}

void Chrome::mode(Mode next, RECT& small) {
    if (now == next) return;
    const int edge = border();
    if (now == NORMAL) {
        placeBefore.length = sizeof placeBefore;
        GetWindowPlacement(window, &placeBefore);
        styleBefore = GetWindowLongPtrW(window, GWL_STYLE);
        // Fora de todos os ecrãs (os testes, para não taparem o que se está a fazer): fica por lá em todos os modos.
        GetWindowRect(window, &rectBefore);
        away = !IsIconic(window) && !MonitorFromWindow(window, MONITOR_DEFAULTTONULL);
    }
    // A moldura por onde se redimensiona não se vê: aos lados e em baixo, a janela é um pouco maior do que parece.
    if (now == SMALL) {
        GetWindowRect(window, &small);
        small.left += edge;
        small.right -= edge;
        small.bottom -= edge;
    }
    now = next;
    // Muda de uma vez: a animação do Windows mostrava a janela a meio caminho.
    const BOOL still = TRUE, moving = FALSE;
    DwmSetWindowAttribute(window, NO_TRANSITIONS, &still, sizeof still);
    MONITORINFO m{};
    m.cbSize = sizeof m;
    GetMonitorInfoW(MonitorFromWindow(window, MONITOR_DEFAULTTONEAREST), &m);
    if (away) {
        OffsetRect(&m.rcMonitor, rectBefore.left - m.rcMonitor.left, rectBefore.top - m.rcMonitor.top);
        m.rcWork = m.rcMonitor;
        small = {};
    }
    if (next == FULL) {
        SetWindowLongPtrW(window, GWL_STYLE, styleBefore & ~static_cast<LONG_PTR>(WS_CAPTION | WS_THICKFRAME | WS_MAXIMIZE));
        SetWindowPos(window, HWND_NOTOPMOST, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE);
        SetWindowPos(window, HWND_TOP, m.rcMonitor.left, m.rcMonitor.top, m.rcMonitor.right - m.rcMonitor.left, m.rcMonitor.bottom - m.rcMonitor.top, SWP_FRAMECHANGED | SWP_NOOWNERZORDER);
    } else if (next == SMALL) {
        // O ecrã onde ela estava já não existe: volta ao canto.
        if (small.right - small.left < 100 || !MonitorFromRect(&small, MONITOR_DEFAULTTONULL)) {
            const int dpi = static_cast<int>(GetDpiForWindow(window));
            const int w = MulDiv(440, dpi, 96), h = w * 9 / 16, gap = MulDiv(20, dpi, 96);
            small = {m.rcWork.right - gap - w, m.rcWork.bottom - gap - h, m.rcWork.right - gap, m.rcWork.bottom - gap};
        }
        SetWindowLongPtrW(window, GWL_STYLE, styleBefore & ~static_cast<LONG_PTR>(WS_MAXIMIZE));
        SetWindowPos(window, HWND_TOPMOST, small.left - edge, small.top, small.right - small.left + edge * 2, small.bottom - small.top + edge, SWP_FRAMECHANGED | SWP_NOOWNERZORDER);
    } else {
        // Se estava maximizada, é o Windows que a volta a maximizar (já com o estilo de maximizada, não fazia nada).
        SetWindowLongPtrW(window, GWL_STYLE, styleBefore & ~static_cast<LONG_PTR>(WS_MAXIMIZE));
        SetWindowPos(window, HWND_NOTOPMOST, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE);
        SetWindowPlacement(window, &placeBefore);
        if (away) SetWindowPos(window, nullptr, rectBefore.left, rectBefore.top, rectBefore.right - rectBefore.left, rectBefore.bottom - rectBefore.top, SWP_NOZORDER | SWP_NOOWNERZORDER | SWP_NOACTIVATE);
        SetWindowPos(window, nullptr, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOZORDER | SWP_NOOWNERZORDER | SWP_FRAMECHANGED);
    }
    DwmSetWindowAttribute(window, NO_TRANSITIONS, &moving, sizeof moving);
}

/** A janela pequena fica com a forma da imagem (16:9) enquanto se redimensiona por [edge]. */
void Chrome::keepShape(WPARAM edge, RECT& r) const {
    const int b = border();
    int w = r.right - r.left - b * 2, h = r.bottom - r.top - b;
    if (edge == WMSZ_TOP || edge == WMSZ_BOTTOM) w = h * 16 / 9; else h = w * 9 / 16;
    if (edge == WMSZ_LEFT || edge == WMSZ_TOPLEFT || edge == WMSZ_BOTTOMLEFT) r.left = r.right - w - b * 2; else r.right = r.left + w + b * 2;
    if (edge == WMSZ_TOP || edge == WMSZ_TOPLEFT || edge == WMSZ_TOPRIGHT) r.top = r.bottom - h - b; else r.bottom = r.top + h + b;
}

/** A grossura da moldura invisível por onde se redimensiona. */
int Chrome::border() const {
    const UINT dpi = GetDpiForWindow(window);
    return GetSystemMetricsForDpi(SM_CYSIZEFRAME, dpi) + GetSystemMetricsForDpi(SM_CXPADDEDBORDER, dpi);
}

LRESULT Chrome::hit(POINT at) {
    if (now == FULL) return HTCLIENT;
    RECT r;
    GetWindowRect(window, &r);
    POINT p = at;
    ScreenToClient(window, &p);
    RECT inside;
    GetClientRect(window, &inside);
    if (p.x < 0 || p.x >= inside.right || p.y < 0) return HTCLIENT;
    // A borda de cima ficou dentro do conteúdo: os primeiros píxeis dela continuam a redimensionar.
    if (!IsZoomed(window) && p.y < border() / 2) return p.x < border() ? HTTOPLEFT : p.x >= inside.right - border() ? HTTOPRIGHT : HTTOP;
    // A pequena arrasta-se por qualquer sítio, mas quem o faz é a app (senão ela não via o rato em cima dos botões).
    if (now == SMALL) return HTCLIENT;
    std::lock_guard<std::mutex> hold(lock);
    if (PtInRect(&maximize, p)) return HTMAXBUTTON;
    if (p.y >= caption) return HTCLIENT;
    for (const RECT& c : controls) if (PtInRect(&c, p)) return HTCLIENT;
    return HTCAPTION;
}

void Chrome::hover(bool on) {
    if (hovering == on) return;
    hovering = on;
    if (onMaximizeHover) onMaximizeHover(on);
}

LRESULT Chrome::frame(UINT m, WPARAM w, LPARAM l) {
    switch (m) {
        case WM_NCCALCSIZE: {
            if (!w) break;
            auto* p = reinterpret_cast<NCCALCSIZE_PARAMS*>(l);
            const RECT all = p->rgrc[0];
            const LRESULT r = CallWindowProcW(windowProc, window, m, w, l);
            if (r) return r;
            if (now == FULL) p->rgrc[0] = all;
            // Maximizada, a janela passa um pouco do ecrã por cima: o conteúdo começa onde o ecrã começa.
            else p->rgrc[0].top = all.top + (IsZoomed(window) ? border() : 0);
            return 0;
        }
        case WM_NCHITTEST: {
            const LRESULT r = CallWindowProcW(windowProc, window, m, w, l);
            if (r != HTCLIENT && r != HTCAPTION && r != HTTOP && r != HTMINBUTTON && r != HTMAXBUTTON && r != HTCLOSE && r != HTSYSMENU) return r;
            return hit({GET_X_LPARAM(l), GET_Y_LPARAM(l)});
        }
        // (O Java também tem um tamanho mínimo, mas ao mudar de modo punha a janela onde ela já não estava.)
        case WM_GETMINMAXINFO: {
            const LRESULT r = CallWindowProcW(windowProc, window, m, w, l);
            if (now == FULL) return r;
            const int dpi = static_cast<int>(GetDpiForWindow(window));
            const SIZE least = now == SMALL ? SMALLEST_SMALL : SMALLEST;
            reinterpret_cast<MINMAXINFO*>(l)->ptMinTrackSize = {MulDiv(least.cx, dpi, 96) + border() * 2, MulDiv(least.cy, dpi, 96) + border()};
            return r;
        }
        case WM_SIZING:
            if (now != SMALL) break;
            keepShape(w, *reinterpret_cast<RECT*>(l));
            return TRUE;
        case WM_NCMOUSEMOVE:
            hover(w == HTMAXBUTTON);
            if (w == HTMAXBUTTON) {
                TRACKMOUSEEVENT t{sizeof t, TME_LEAVE | TME_NONCLIENT, window, 0};
                TrackMouseEvent(&t);
            }
            break;
        case WM_NCMOUSELEAVE: hover(false); break;
        // O Windows não pode desenhar o botão dele: só se faz o que ele faria.
        case WM_NCLBUTTONDOWN:
        case WM_NCLBUTTONDBLCLK:
            if (w == HTMAXBUTTON) return 0;
            break;
        case WM_NCLBUTTONUP:
            if (w == HTMAXBUTTON) {
                hover(false);
                PostMessageW(window, WM_SYSCOMMAND, IsZoomed(window) ? SC_RESTORE : SC_MAXIMIZE, 0);
                return 0;
            }
            break;
        default: break;
    }
    return CallWindowProcW(windowProc, window, m, w, l);
}

LRESULT CALLBACK Chrome::frameProc(HWND h, UINT m, WPARAM w, LPARAM l) {
    auto* c = static_cast<Chrome*>(GetPropW(h, PROP));
    return c ? c->frame(m, w, l) : DefWindowProcW(h, m, w, l);
}

LRESULT CALLBACK Chrome::contentProc(HWND h, UINT m, WPARAM w, LPARAM l) {
    auto* c = static_cast<Chrome*>(GetPropW(h, PROP));
    if (!c) return DefWindowProcW(h, m, w, l);
    // O que é da janela (arrastar, a borda de cima) passa para ela.
    if (m == WM_NCHITTEST && c->hit({GET_X_LPARAM(l), GET_Y_LPARAM(l)}) != HTCLIENT) return HTTRANSPARENT;
    for (const Content& o : c->contents) if (o.window == h) return CallWindowProcW(o.proc, h, m, w, l);
    return DefWindowProcW(h, m, w, l);
}
