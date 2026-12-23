// A janela sem a barra de título do Windows: a app desenha até ao cimo, e o Windows continua a tratar de tudo o resto
// (arrastar, redimensionar, encaixar nos lados, o menu de encaixe do botão de maximizar, a sombra e os cantos redondos).
#pragma once
#include <windows.h>

#include <functional>
#include <mutex>
#include <vector>

class Chrome {
  public:
    /** [window]: a janela da app (a do AWT). Os menus estão nas janelas filhas dela. */
    explicit Chrome(HWND window);
    ~Chrome();

    /**
     * A faixa de cima por onde se arrasta ([caption] píxeis), os sítios dela que são dos menus ([controls]) e o botão de
     * maximizar. Tudo em píxeis, a contar do canto da janela.
     */
    void layout(int caption, std::vector<RECT> controls, RECT maximize);
    void fullscreen(bool on);

    /** O rato entrou ou saiu do botão de maximizar (que o Windows trata como dele). */
    std::function<void(bool)> onMaximizeHover;

  private:
    static LRESULT CALLBACK frameProc(HWND h, UINT m, WPARAM w, LPARAM l);
    static LRESULT CALLBACK contentProc(HWND h, UINT m, WPARAM w, LPARAM l);
    LRESULT frame(UINT m, WPARAM w, LPARAM l);
    /** Que parte da janela está no ponto do ecrã [at], na faixa de cima; HTCLIENT no resto. */
    LRESULT hit(POINT at);
    int border() const;
    void hover(bool on);

    HWND window;
    WNDPROC windowProc = nullptr;
    struct Content { HWND window; WNDPROC proc; };
    std::vector<Content> contents;
    std::mutex lock;
    int caption = 0;
    std::vector<RECT> controls;
    RECT maximize{};
    bool hovering = false;
    bool full = false;
    LONG_PTR styleBefore = 0;
    WINDOWPLACEMENT placeBefore{};
};
