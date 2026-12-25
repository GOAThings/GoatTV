// O som mais depressa ou mais devagar sem lhe mudar o tom (o catch-up a 1,5×, e o buffer automático a gastar o que tem a mais).
#pragma once
#include <cstddef>
#include <cstdint>
#include <vector>

/**
 * WSOLA: o som corta-se em bocados de [window] que se sobrepõem a meio; cada um tira-se de onde a velocidade manda, ou de um
 * sítio ali perto onde encaixe melhor na continuação do anterior (é isso que não deixa ouvir os cortes).
 */
class Stretch {
  public:
    void reset(int rate, int channels);

    /** Junta [frames] de som (canais intercalados), que começa em [pts] (µs). O que já está pronto fica em [out], a começar em [outPts]. */
    void push(const float* in, size_t frames, int64_t pts, double speed, std::vector<float>& out, int64_t& outPts);

  private:
    int64_t bestAt(int64_t wanted, int64_t follow) const;
    const float* at(int64_t frame) const { return &held[static_cast<size_t>(frame - first) * channels]; }

    int rate = 0;
    size_t channels = 0;
    size_t hop = 0, search = 0;
    std::vector<float> rise;
    std::vector<float> held;
    std::vector<float> tail;
    /** As posições contam-se em amostras desde o [reset]. */
    int64_t first = 0, last = 0, previous = -1;
    double ideal = 0;
    int64_t basePts = 0, baseFrame = 0;
};
