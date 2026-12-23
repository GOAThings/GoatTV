// O que as duas partes nativas do GoatCore no Windows partilham (ver stage.h, a imagem, e player.h, um canal).
#pragma once
#ifndef NOMINMAX
#define NOMINMAX
#endif
#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#include <windows.h>

#include <d3d11_4.h>
#include <dxgi1_6.h>

#include <atomic>
#include <condition_variable>
#include <cstdarg>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <deque>
#include <functional>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

extern "C" {
#include <libavcodec/avcodec.h>
#include <libavutil/hwcontext.h>
#include <libavutil/hwcontext_d3d11va.h>
#include <libavutil/imgutils.h>
#include <libavutil/opt.h>
#include <libavutil/pixdesc.h>
#include <libswresample/swresample.h>
#include <libswscale/swscale.h>
}

/** Um objeto COM que se larga sozinho. */
template <class T>
class Com {
  public:
    Com() = default;
    Com(const Com& o) : p(o.p) { if (p) p->AddRef(); }
    Com(Com&& o) noexcept : p(o.p) { o.p = nullptr; }
    ~Com() { reset(); }
    Com& operator=(Com o) noexcept { std::swap(p, o.p); return *this; }
    T* get() const { return p; }
    T* operator->() const { return p; }
    explicit operator bool() const { return p != nullptr; }
    void reset() { if (p) p->Release(); p = nullptr; }
    /** Para receber um objeto novo. */
    T** out() { reset(); return &p; }
    template <class U> HRESULT as(Com<U>& to) const { return p->QueryInterface(__uuidof(U), reinterpret_cast<void**>(to.out())); }

  private:
    T* p = nullptr;
};

/** A hora do relógio de alta resolução, em microssegundos (a mesma que o DXGI e o WASAPI usam). */
inline double nowUs() {
    static const double ticks = [] { LARGE_INTEGER f; QueryPerformanceFrequency(&f); return 1e6 / static_cast<double>(f.QuadPart); }();
    LARGE_INTEGER t;
    QueryPerformanceCounter(&t);
    return static_cast<double>(t.QuadPart) * ticks;
}

inline double qpcToUs(LONGLONG qpc) {
    static const double ticks = [] { LARGE_INTEGER f; QueryPerformanceFrequency(&f); return 1e6 / static_cast<double>(f.QuadPart); }();
    return static_cast<double>(qpc) * ticks;
}

/** Uma linha no registo (o stderr; o Kotlin guarda-a no diário do player). */
__attribute__((format(gnu_printf, 1, 2))) inline void say(const char* format, ...) {
    char line[512];
    va_list args;
    va_start(args, format);
    vsnprintf(line, sizeof line, format, args);
    va_end(args);
    static std::mutex one;
    std::lock_guard<std::mutex> hold(one);
    fprintf(stderr, "%10.3f GoatCore: %s\n", nowUs() / 1e6, line);
    fflush(stderr);
}

/** O cadeado da placa gráfica: o contexto do Direct3D 11 é um só, para o ecrã e para todos os descodificadores. */
class GpuLock {
  public:
    explicit GpuLock(CRITICAL_SECTION& s) : section(s) { EnterCriticalSection(&section); }
    ~GpuLock() { LeaveCriticalSection(&section); }
    GpuLock(const GpuLock&) = delete;
    GpuLock& operator=(const GpuLock&) = delete;

  private:
    CRITICAL_SECTION& section;
};

constexpr int64_t NO_TIME = INT64_MIN;
