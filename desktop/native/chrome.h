// A janela sem a barra de título do Windows: a app desenha até ao cimo, e o Windows continua a tratar de tudo o resto
// (arrastar, redimensionar, encaixar nos lados, o menu de encaixe do botão de maximizar, a sombra e os cantos redondos).
#pragma once
#include <windows.h>

#include <cstdint>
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

    enum Mode { NORMAL = 0, FULL = 1, SMALL = 2 };
    /**
     * A janela normal, o ecrã todo, ou uma janela pequena por cima de todas as outras. [small]: onde fica a pequena (só o que
     * se vê dela, em píxeis do ecrã; vazio: no canto de baixo), e ao sair dela onde ficou.
     */
    void mode(Mode next, RECT& small);

    /** A moldura da janela numa cor escura ou clara, com o traço à volta em [line] (0xRRGGBB). */
    void look(bool dark, uint32_t line);

    /** O rato entrou ou saiu do botão de maximizar (que o Windows trata como dele). */
    std::function<void(bool)> onMaximizeHover;

  private:
    static LRESULT CALLBACK frameProc(HWND h, UINT m, WPARAM w, LPARAM l);
    static LRESULT CALLBACK contentProc(HWND h, UINT m, WPARAM w, LPARAM l);
    LRESULT frame(UINT m, WPARAM w, LPARAM l);
    /** Que parte da janela está no ponto do ecrã [at], na faixa de cima; HTCLIENT no resto. */
    LRESULT hit(POINT at);
    int border() const;
    void keepShape(WPARAM edge, RECT& r) const;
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
    Mode now = NORMAL;
    LONG_PTR styleBefore = 0;
    WINDOWPLACEMENT placeBefore{};
    RECT rectBefore{};
    bool away = false;
};
