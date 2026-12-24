// Os botões de média do teclado e o painel de som do Windows: o canal a dar, o programa, e continuar, parar e mudar de canal.
#pragma once
#include <functional>
#include <memory>
#include <string>

#include "goat.h"

class MediaKeys {
  public:
    enum Button { PLAY = 0, PAUSE = 1, STOP = 2, NEXT = 3, PREVIOUS = 4 };
    enum State { CLOSED = 0, STOPPED = 1, PLAYING = 2, PAUSED = 3 };

    /** null se este Windows não os tem. [pressed] chama-se numa thread do Windows. */
    static std::unique_ptr<MediaKeys> create(HWND window, std::function<void(int)> pressed);
    ~MediaKeys();
    void show(State state, const std::wstring& title, const std::wstring& subtitle);

  private:
    MediaKeys() = default;
    struct Inside;
    std::unique_ptr<Inside> in;
};
