#include "chrome.h"

#include <dwmapi.h>
#include <windowsx.h>

namespace {
const wchar_t* PROP = L"GoatTvChrome";
constexpr DWORD DARK_MODE = 20, BORDER_COLOR = 34;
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
    const BOOL dark = TRUE;
    const COLORREF line = RGB(0x26, 0x28, 0x30);
    DwmSetWindowAttribute(window, DARK_MODE, &dark, sizeof dark);
    DwmSetWindowAttribute(window, BORDER_COLOR, &line, sizeof line);
    // Duas vezes: à primeira muda a moldura, à segunda o Java vê a que já está (é assim que ele sabe onde começa o conteúdo).
    for (int i = 0; i < 2; i++) SetWindowPos(window, nullptr, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOZORDER | SWP_NOACTIVATE | SWP_FRAMECHANGED);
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

void Chrome::fullscreen(bool on) {
    if (full == on) return;
    full = on;
    if (on) {
        placeBefore.length = sizeof placeBefore;
        GetWindowPlacement(window, &placeBefore);
        styleBefore = GetWindowLongPtrW(window, GWL_STYLE);
        MONITORINFO m{};
        m.cbSize = sizeof m;
        GetMonitorInfoW(MonitorFromWindow(window, MONITOR_DEFAULTTONEAREST), &m);
        SetWindowLongPtrW(window, GWL_STYLE, styleBefore & ~static_cast<LONG_PTR>(WS_CAPTION | WS_THICKFRAME | WS_MAXIMIZE));
        SetWindowPos(window, HWND_TOP, m.rcMonitor.left, m.rcMonitor.top, m.rcMonitor.right - m.rcMonitor.left, m.rcMonitor.bottom - m.rcMonitor.top, SWP_FRAMECHANGED | SWP_NOOWNERZORDER);
    } else {
        SetWindowLongPtrW(window, GWL_STYLE, styleBefore);
        SetWindowPlacement(window, &placeBefore);
        SetWindowPos(window, nullptr, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOZORDER | SWP_NOOWNERZORDER | SWP_FRAMECHANGED);
    }
}

/** A grossura da moldura invisível por onde se redimensiona. */
int Chrome::border() const {
    const UINT dpi = GetDpiForWindow(window);
    return GetSystemMetricsForDpi(SM_CYSIZEFRAME, dpi) + GetSystemMetricsForDpi(SM_CXPADDEDBORDER, dpi);
}

LRESULT Chrome::hit(POINT at) {
    if (full) return HTCLIENT;
    RECT r;
    GetWindowRect(window, &r);
    POINT p = at;
    ScreenToClient(window, &p);
    RECT inside;
    GetClientRect(window, &inside);
    if (p.x < 0 || p.x >= inside.right || p.y < 0) return HTCLIENT;
    // A borda de cima ficou dentro do conteúdo: os primeiros píxeis dela continuam a redimensionar.
    if (!IsZoomed(window) && p.y < border() / 2) return p.x < border() ? HTTOPLEFT : p.x >= inside.right - border() ? HTTOPRIGHT : HTTOP;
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
            if (full) p->rgrc[0] = all;
            // Maximizada, a janela passa um pouco do ecrã por cima: o conteúdo começa onde o ecrã começa.
            else p->rgrc[0].top = all.top + (IsZoomed(window) ? border() : 0);
            return 0;
        }
        case WM_NCHITTEST: {
            const LRESULT r = CallWindowProcW(windowProc, window, m, w, l);
            if (r != HTCLIENT && r != HTCAPTION && r != HTTOP && r != HTMINBUTTON && r != HTMAXBUTTON && r != HTCLOSE && r != HTSYSMENU) return r;
            return hit({GET_X_LPARAM(l), GET_Y_LPARAM(l)});
        }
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
