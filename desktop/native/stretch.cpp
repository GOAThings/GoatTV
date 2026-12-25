#include "stretch.h"

#include <algorithm>
#include <cmath>

void Stretch::reset(int newRate, int newChannels) {
    rate = newRate;
    channels = static_cast<size_t>(newChannels);
    hop = static_cast<size_t>(rate) * 15 / 1000;
    search = static_cast<size_t>(rate) * 9 / 1000;
    rise.resize(hop);
    for (size_t i = 0; i < hop; i++) rise[i] = static_cast<float>(0.5 - 0.5 * std::cos(3.14159265358979 * (static_cast<double>(i) + 0.5) / static_cast<double>(hop)));
    held.clear();
    tail.assign(hop * channels, 0);
    first = last = 0;
    previous = -1;
    ideal = 0;
    baseFrame = 0;
}

/** O sítio à volta de [wanted] que melhor continua o que se ouviu até [follow]. */
int64_t Stretch::bestAt(int64_t wanted, int64_t follow) const {
    const int64_t from = std::max(first, wanted - static_cast<int64_t>(search)), to = std::min(last - static_cast<int64_t>(hop) * 2, wanted + static_cast<int64_t>(search));
    const float* target = at(follow);
    int64_t best = std::clamp(wanted, from, std::max(from, to));
    double bestScore = -1e30;
    // Primeiro de 4 em 4 amostras e só com o primeiro canal, depois à volta da melhor.
    const auto score = [&](int64_t place, size_t step) {
        const float* p = at(place);
        double sum = 0, power = 1e-9;
        for (size_t i = 0; i < hop; i += step) {
            const double a = p[i * channels], b = target[i * channels];
            sum += a * b;
            power += a * a;
        }
        return sum / std::sqrt(power);
    };
    for (int64_t p = from; p <= to; p += 4) {
        const double s = score(p, 4);
        if (s > bestScore) { bestScore = s; best = p; }
    }
    const int64_t middle = best;
    bestScore = -1e30;
    for (int64_t p = std::max(from, middle - 3); p <= std::min(to, middle + 3); p++) {
        const double s = score(p, 1);
        if (s > bestScore) { bestScore = s; best = p; }
    }
    return best;
}

void Stretch::push(const float* in, size_t frames, int64_t pts, double speed, std::vector<float>& out, int64_t& outPts) {
    if (last == first) {
        basePts = pts;
        baseFrame = last;
    }
    held.insert(held.end(), in, in + frames * channels);
    last += static_cast<int64_t>(frames);
    outPts = basePts + static_cast<int64_t>((ideal - static_cast<double>(baseFrame)) * 1e6 / rate);
    while (static_cast<int64_t>(ideal) + static_cast<int64_t>(search + hop * 2) <= last && (previous < 0 || previous + static_cast<int64_t>(hop) * 2 <= last)) {
        const int64_t place = previous < 0 ? static_cast<int64_t>(ideal) : bestAt(static_cast<int64_t>(ideal), previous + static_cast<int64_t>(hop));
        const float* a = at(place);
        const size_t start = out.size();
        out.resize(start + hop * channels);
        for (size_t i = 0; i < hop; i++)
            for (size_t c = 0; c < channels; c++) {
                const float fresh = a[i * channels + c];
                out[start + i * channels + c] = previous < 0 ? fresh : tail[i * channels + c] + fresh * rise[i];
            }
        const float* b = a + hop * channels;
        for (size_t i = 0; i < hop; i++) for (size_t c = 0; c < channels; c++) tail[i * channels + c] = b[i * channels + c] * (1 - rise[i]);
        previous = place;
        ideal += static_cast<double>(hop) * speed;
        const int64_t keep = std::min(static_cast<int64_t>(ideal) - static_cast<int64_t>(search), previous + static_cast<int64_t>(hop));
        if (keep - first > rate / 5) {
            held.erase(held.begin(), held.begin() + static_cast<ptrdiff_t>(static_cast<size_t>(keep - first) * channels));
            first = keep;
        }
    }
}
