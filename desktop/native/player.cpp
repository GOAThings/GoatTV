#include "player.h"

#include <audioclient.h>
#include <avrt.h>
#include <mmdeviceapi.h>
#include <mmreg.h>

#include <algorithm>
#include <cmath>

#include "stage.h"

namespace {

/** As imagens já descodificadas à espera da hora (cada uma ocupa a placa). */
constexpr size_t PICTURES_AHEAD = 5;
/** Quanto tem de haver depois da primeira imagem para começar, e quanto se espera por isso. */
constexpr int64_t START_US = 300'000;
constexpr double START_PATIENCE_US = 1'500'000;
/** O som que vai à frente na placa de som. */
constexpr REFERENCE_TIME OUTPUT_100NS = 1'000'000;
/** Um buraco no som até aqui enche-se com silêncio; maior do que isto é um salto no tempo do canal. */
constexpr int64_t GAP_US = 40'000, JUMP_US = 5'000'000;

AVPixelFormat pickFormat(AVCodecContext*, const AVPixelFormat* formats) {
    for (const AVPixelFormat* f = formats; *f != AV_PIX_FMT_NONE; f++) if (*f == AV_PIX_FMT_D3D11) return *f;
    // A placa não faz este vídeo: o primeiro que não seja de uma placa.
    for (const AVPixelFormat* f = formats; *f != AV_PIX_FMT_NONE; f++) {
        const AVPixFmtDescriptor* d = av_pix_fmt_desc_get(*f);
        if (d && !(d->flags & AV_PIX_FMT_FLAG_HWACCEL)) return *f;
    }
    return AV_PIX_FMT_NONE;
}

}  // namespace

Player::Player(Stage& stage, const Options& o, std::unique_ptr<Host> host)
    : stage(stage), host(std::move(host)), hasVideo(o.video), hasAudio(o.audio), shaped(o.shaped), softwareWanted(o.software) {}

Player::~Player() {
    close();
    for (Picture& p : pictures) av_frame_free(&p.frame);
    if (audioWake) CloseHandle(audioWake);
}

void Player::start() {
    audioWake = CreateEventW(nullptr, FALSE, FALSE, nullptr);
    if (hasVideo) videoThread = std::thread([this] { videoLoop(); });
    if (hasAudio) audioThread = std::thread([this] { audioLoop(); });
}

void Player::close() {
    if (!running.exchange(false)) return;
    {
        std::lock_guard<std::mutex> v(videoLock);
        std::lock_guard<std::mutex> p(pictureLock);
    }
    videoMore.notify_all();
    pictureRoom.notify_all();
    if (audioWake) SetEvent(audioWake);
    if (videoThread.joinable()) videoThread.join();
    if (audioThread.joinable()) audioThread.join();
}

// ---- O que chega do Kotlin ----

void Player::videoFormat(AVCodecID codec, const uint8_t* extra, int size) {
    Packet p;
    p.format = true;
    p.codec = codec;
    p.data.assign(extra, extra + size);
    p.generation = generation;
    std::lock_guard<std::mutex> hold(videoLock);
    videoPackets.push_back(std::move(p));
    videoMore.notify_one();
}

void Player::video(const uint8_t* data, int size, int64_t pts, bool key) {
    Packet p;
    // O FFmpeg lê um pouco para lá do fim: a folga vai a zeros.
    p.data.resize(static_cast<size_t>(size) + AV_INPUT_BUFFER_PADDING_SIZE);
    memcpy(p.data.data(), data, static_cast<size_t>(size));
    p.pts = pts;
    p.key = key;
    p.generation = generation;
    videoBytes += size;
    if (lastVideoPts == NO_TIME || pts > lastVideoPts || lastVideoPts - pts > JUMP_US) lastVideoPts = pts;
    std::lock_guard<std::mutex> hold(videoLock);
    videoPackets.push_back(std::move(p));
    videoMore.notify_one();
}

void Player::audioFormat(AVCodecID codec, int rate, int channels, const uint8_t* extra, int size) {
    Packet p;
    p.format = true;
    p.codec = codec;
    p.rate = rate;
    p.channels = channels;
    p.data.assign(extra, extra + size);
    std::lock_guard<std::mutex> hold(audioLock);
    audioPackets.push_back(std::move(p));
}

void Player::audio(const uint8_t* data, int size, int64_t pts) {
    Packet p;
    p.data.resize(static_cast<size_t>(size) + AV_INPUT_BUFFER_PADDING_SIZE);
    memcpy(p.data.data(), data, static_cast<size_t>(size));
    p.pts = pts;
    lastAudioPts = pts;
    std::lock_guard<std::mutex> hold(audioLock);
    audioPackets.push_back(std::move(p));
}

void Player::format(const AVCodecParameters* parameters) {
    Packet p;
    p.format = true;
    p.codec = parameters->codec_id;
    p.parameters = {avcodec_parameters_alloc(), [](AVCodecParameters* x) { avcodec_parameters_free(&x); }};
    avcodec_parameters_copy(p.parameters.get(), parameters);
    if (parameters->codec_type == AVMEDIA_TYPE_AUDIO) {
        p.rate = parameters->sample_rate;
        p.channels = parameters->ch_layout.nb_channels;
        std::lock_guard<std::mutex> hold(audioLock);
        audioPackets.push_back(std::move(p));
        return;
    }
    p.generation = generation;
    std::lock_guard<std::mutex> hold(videoLock);
    videoPackets.push_back(std::move(p));
    videoMore.notify_one();
}

void Player::flush(bool soundOnly) {
    {
        std::lock_guard<std::mutex> hold(audioLock);
        // O formato que ainda não se leu continua a valer.
        std::deque<Packet> kept;
        for (Packet& p : audioPackets) if (p.format) { kept.clear(); kept.push_back(std::move(p)); }
        audioPackets = std::move(kept);
    }
    if (soundOnly) return;
    std::lock_guard<std::mutex> hold(videoLock);
    std::deque<Packet> kept;
    for (Packet& p : videoPackets) if (p.format) { kept.clear(); kept.push_back(std::move(p)); }
    videoPackets = std::move(kept);
    videoBytes = 0;
    generation++;
    std::lock_guard<std::mutex> pics(pictureLock);
    for (Picture& p : pictures) av_frame_free(&p.frame);
    pictures.clear();
    firstPicture = NO_TIME;
    pictureRoom.notify_all();
}

void Player::pause(bool on) {
    if (paused.exchange(on) == on) return;
    std::lock_guard<std::mutex> hold(clockLock);
    const double now = nowUs();
    if (on && clockRunning) {
        clockMedia = std::min<int64_t>(clockMedia + static_cast<int64_t>((now - clockTime) * clockRate), clockLimit);
        clockRunning = false;
    } else if (!on && clockMedia != NO_TIME && !hasAudio) {
        clockTime = now;
        clockRunning = true;
    }
    // Enquanto esteve parado não faltou nada.
    if (!on && numbers.lastOutput > 0) numbers.lastOutput = now;
    if (audioWake) SetEvent(audioWake);
}

void Player::volume(float level) { gain = std::clamp(level, 0.f, 1.f); }

void Player::speed(float next) {
    rate = std::clamp(next, 0.25f, 4.f);
    if (hasAudio) return;
    // Sem som, é o relógio do sistema que passa a andar mais depressa, a partir de onde está.
    std::lock_guard<std::mutex> hold(clockLock);
    const double now = nowUs();
    if (clockRunning) {
        clockMedia += static_cast<int64_t>((now - clockTime) * clockRate);
        clockTime = now;
    }
    clockRate = rate;
}

void Player::videoOff(bool off) {
    if (hidden.exchange(off) == off) return;
    std::lock_guard<std::mutex> hold(videoLock);
    std::lock_guard<std::mutex> pics(pictureLock);
    generation++;
    for (Packet& p : videoPackets) p.generation = generation;
    for (Picture& p : pictures) av_frame_free(&p.frame);
    pictures.clear();
    waitKey = true;
    pictureRoom.notify_all();
    videoMore.notify_all();
    if (audioWake) SetEvent(audioWake);
}

void Player::look(const Look& next) {
    std::lock_guard<std::mutex> hold(lookLock);
    shownAs = next;
    redraw = true;
}

Player::Look Player::look() {
    std::lock_guard<std::mutex> hold(lookLock);
    return shownAs;
}

/** Diz, uma vez só, que o canal já dá. */
void Player::tellStarted() {
    if (!startTold.exchange(true)) host->event(Host::STARTED, 0, 0, 0, 0);
}

int64_t Player::bufferedUs() {
    const int64_t last = hasVideo ? lastVideoPts.load() : lastAudioPts.load();
    if (last == NO_TIME) return 0;
    int64_t from = positionUs();
    if (from == NO_TIME) from = firstPicture;
    if (from == NO_TIME) return 0;
    return std::clamp<int64_t>(last - from, 0, 60'000'000);
}

// ---- O relógio ----

int64_t Player::clockAt(double when) {
    std::lock_guard<std::mutex> hold(clockLock);
    if (clockMedia == NO_TIME) return NO_TIME;
    if (!clockRunning) return clockMedia;
    return std::min<int64_t>(clockMedia + static_cast<int64_t>((when - clockTime) * clockRate), clockLimit);
}

// ---- O vídeo (uma thread) ----

void Player::videoLoop() {
    int current = 0;
    while (running) {
        if (hidden) {
            skipVideo();
            continue;
        }
        Packet p;
        {
            std::unique_lock<std::mutex> hold(videoLock);
            videoMore.wait(hold, [this] { return !videoPackets.empty() || !running || hidden; });
            if (!running) break;
            if (videoPackets.empty() || hidden) continue;
            p = std::move(videoPackets.front());
            videoPackets.pop_front();
            if (!p.format) videoBytes -= static_cast<int64_t>(p.data.size()) - AV_INPUT_BUFFER_PADDING_SIZE;
        }
        if (p.generation != current) {
            current = p.generation;
            if (decoder) avcodec_flush_buffers(decoder);
        }
        if (p.format) openVideo(p, softwareWanted);
        else decodeVideo(p);
    }
    closeVideo();
}

/** Sem imagem: deita fora o vídeo que já passou, menos o que vem da última imagem-chave (é por lá que ela volta). */
void Player::skipVideo() {
    Packet format;
    {
        std::unique_lock<std::mutex> hold(videoLock);
        videoMore.wait_for(hold, std::chrono::milliseconds(50), [this] { return !hidden || !running; });
        if (!hidden || !running) return;
        int64_t now = clockAt(nowUs());
        if (now == NO_TIME && !hasAudio && !videoPackets.empty() && !videoPackets.front().format) {
            std::lock_guard<std::mutex> c(clockLock);
            clockMedia = now = videoPackets.front().pts;
            clockTime = nowUs();
            clockLimit = INT64_MAX;
            clockRunning = !paused;
        }
        size_t key = 0;
        for (size_t i = 0; i < videoPackets.size() && !videoPackets[i].format && now != NO_TIME && videoPackets[i].pts <= now; i++) if (videoPackets[i].key) key = i;
        for (; key > 0; key--) {
            videoBytes -= static_cast<int64_t>(videoPackets.front().data.size()) - AV_INPUT_BUFFER_PADDING_SIZE;
            videoPackets.pop_front();
        }
        if (videoPackets.empty() || !videoPackets.front().format) return;
        format = std::move(videoPackets.front());
        videoPackets.pop_front();
    }
    openVideo(format, softwareWanted);
}

void Player::closeVideo() {
    // Largar o descodificador mexe no contexto da placa.
    GpuLock hold(stage.gpu());
    avcodec_free_context(&decoder);
    sws_freeContext(scaler);
    scaler = nullptr;
}

void Player::openVideo(const Packet& p, bool software) {
    closeVideo();
    videoCodec = p.codec;
    videoExtra = p.data;
    videoParameters = p.parameters;
    softwareOnly = software;
    const AVCodec* codec = avcodec_find_decoder(p.codec);
    if (!codec) {
        say("no decoder for %s", avcodec_get_name(p.codec));
        numbers.errors++;
        host->event(Host::NO_DECODER, 0, 0, 0, 0);
        return;
    }
    decoder = avcodec_alloc_context3(codec);
    if (videoParameters) avcodec_parameters_to_context(decoder, videoParameters.get());
    decoder->pkt_timebase = {1, 1'000'000};
    if (!videoExtra.empty()) {
        decoder->extradata = static_cast<uint8_t*>(av_mallocz(videoExtra.size() + AV_INPUT_BUFFER_PADDING_SIZE));
        memcpy(decoder->extradata, videoExtra.data(), videoExtra.size());
        decoder->extradata_size = static_cast<int>(videoExtra.size());
    }
    if (!software && stage.decoderDevice()) {
        decoder->hw_device_ctx = av_buffer_ref(stage.decoderDevice());
        decoder->get_format = pickFormat;
        decoder->extra_hw_frames = static_cast<int>(PICTURES_AHEAD) + 4;
        decoder->thread_count = 1;
    } else {
        decoder->thread_count = 0;
    }
    const int r = avcodec_open2(decoder, codec, nullptr);
    if (r < 0) {
        char why[AV_ERROR_MAX_STRING_SIZE];
        av_strerror(r, why, sizeof why);
        say("%s did not open: %s", codec->name, why);
        numbers.errors++;
        avcodec_free_context(&decoder);
        // Com a placa não deu: tenta-se o processador, e só se nem ele abrir é que não há como.
        if (!software) openVideo(p, true);
        else host->event(Host::NO_DECODER, 0, 0, 0, 0);
    }
}

void Player::decodeVideo(const Packet& p) {
    if (!decoder) return;
    if (waitKey) {
        // A imagem voltou (ver videoOff): recomeça-se numa imagem-chave.
        if (!p.key) return;
        waitKey = false;
        avcodec_flush_buffers(decoder);
    }
    AVPacket* packet = av_packet_alloc();
    packet->data = const_cast<uint8_t*>(p.data.data());
    packet->size = static_cast<int>(p.data.size()) - AV_INPUT_BUFFER_PADDING_SIZE;
    packet->pts = p.pts;
    packet->flags = p.key ? AV_PKT_FLAG_KEY : 0;
    int r = avcodec_send_packet(decoder, packet);
    while (r == AVERROR(EAGAIN) && running) {
        takePictures(p.generation);
        r = avcodec_send_packet(decoder, packet);
    }
    av_packet_free(&packet);
    if (r < 0) {
        numbers.errors++;
        // A placa disse que sim ao formato e depois não o faz: passa para o processador, na imagem-chave seguinte.
        if (!softwareOnly && decoder->hw_device_ctx && ++hardwareFailures > 10 && !numbers.decoded) {
            say("the graphics card fails on this video, using the processor");
            Packet again;
            again.codec = videoCodec;
            again.data = videoExtra;
            again.parameters = videoParameters;
            openVideo(again, true);
        }
        return;
    }
    takePictures(p.generation);
}

/** As imagens que o descodificador já tem prontas vão para a fila (espera por lugar: é isto que dá o ritmo a esta thread). */
void Player::takePictures(int made) {
    while (running) {
        AVFrame* f = av_frame_alloc();
        if (avcodec_receive_frame(decoder, f) < 0) {
            av_frame_free(&f);
            return;
        }
        numbers.decoded++;
        const bool hardware = f->format == AV_PIX_FMT_D3D11;
        if (numbers.width != f->width || numbers.height != f->height || (numbers.hardware != 0) != hardware || numbers.decoded == 1) {
            say("video %s %dx%d %s%s", avcodec_get_name(decoder->codec_id), f->width, f->height, hardware ? "graphics card" : "processor",
                f->flags & AV_FRAME_FLAG_INTERLACED ? ", interlaced" : "");
        }
        const bool resized = numbers.width != f->width || numbers.height != f->height;
        numbers.width = f->width;
        numbers.height = f->height;
        numbers.hardware = hardware ? 1 : 0;
        numbers.interlaced = f->flags & AV_FRAME_FLAG_INTERLACED ? 1 : 0;
        if (f->sample_aspect_ratio.num > 0 && f->sample_aspect_ratio.den > 0) {
            const bool reshaped = numbers.pixelNum * f->sample_aspect_ratio.den != numbers.pixelDen * f->sample_aspect_ratio.num;
            numbers.pixelNum = f->sample_aspect_ratio.num;
            numbers.pixelDen = f->sample_aspect_ratio.den;
            if (reshaped && !resized) host->event(Host::PICTURE_SIZE, f->width, f->height, f->sample_aspect_ratio.num, f->sample_aspect_ratio.den);
        }
        if (resized) host->event(Host::PICTURE_SIZE, f->width, f->height, static_cast<int>(numbers.pixelNum), static_cast<int>(numbers.pixelDen));
        const int64_t pts = f->best_effort_timestamp != AV_NOPTS_VALUE ? f->best_effort_timestamp : f->pts;
        if (!hardware) {
            // Do processador vem em muitas formas: passa às duas que o palco desenha.
            const AVPixFmtDescriptor* d = av_pix_fmt_desc_get(static_cast<AVPixelFormat>(f->format));
            const AVPixelFormat want = d && d->comp[0].depth > 8 ? AV_PIX_FMT_P010 : AV_PIX_FMT_NV12;
            if (f->format != want) {
                AVFrame* c = av_frame_alloc();
                c->format = want;
                c->width = f->width;
                c->height = f->height;
                scaler = sws_getCachedContext(scaler, f->width, f->height, static_cast<AVPixelFormat>(f->format), f->width, f->height, want, SWS_POINT, nullptr, nullptr, nullptr);
                if (!scaler || av_frame_get_buffer(c, 0) < 0) {
                    av_frame_free(&c);
                    av_frame_free(&f);
                    numbers.errors++;
                    continue;
                }
                sws_scale(scaler, f->data, f->linesize, 0, f->height, c->data, c->linesize);
                av_frame_copy_props(c, f);
                av_frame_free(&f);
                f = c;
            }
        }
        std::unique_lock<std::mutex> hold(pictureLock);
        pictureRoom.wait(hold, [&] { return pictures.size() < PICTURES_AHEAD || !running || generation != made; });
        if (!running || generation != made) {
            av_frame_free(&f);
            return;
        }
        pictures.push_back({f, pts});
        if (firstPicture == NO_TIME) {
            firstPicture = pts;
            if (audioWake) SetEvent(audioWake);
        }
    }
}

// ---- A thread do palco ----

/** Traz para a placa a imagem a mostrar e a que vem a seguir a ela. */
void Player::bringNear() {
    if (nearGeneration != generation) {
        // Outro ponto do canal: o que estava à espera já não serve (a que se vê fica até chegar outra).
        nearGeneration = generation;
        while (around.size() > at + 1) {
            spare.push_back(std::move(around.back()));
            around.pop_back();
        }
        fresh = true;
    }
    while (around.size() < at + 2) {
        Picture p;
        {
            std::lock_guard<std::mutex> hold(pictureLock);
            if (pictures.empty()) return;
            p = pictures.front();
            pictures.pop_front();
        }
        pictureRoom.notify_one();
        std::unique_ptr<Texture> t = upload(p.frame, p.pts);
        av_frame_free(&p.frame);
        if (!t) return;
        if (!around.empty()) {
            const int64_t step = p.pts - around.back()->pts;
            if (step > 0 && step < 200'000) frameUs = (frameUs * 7 + step) / 8;
        }
        around.push_back(std::move(t));
    }
}

/** Metade do tempo de uma imagem: quanto o segundo campo dela vem depois do primeiro. */
int64_t Player::halfFrame() const {
    const int64_t step = around.size() > at + 1 ? around[at + 1]->pts - around[at]->pts : 0;
    return (step > 10'000 && step < 100'000 ? step : frameUs) / 2;
}

bool Player::advance(double target, double period) {
    bringNear();
    if (around.empty()) return false;
    int64_t now = clockAt(target);
    bool moved = false;
    if (fresh) {
        // A primeira imagem (ou a primeira depois de um salto) vê-se logo; antes de o canal começar, fica parada.
        if (around.size() > at + 1 && shown) at++;
        else if (shown) return false;
        field = 0;
        fresh = false;
        moved = true;
        if (now == NO_TIME && !hasAudio) {
            std::lock_guard<std::mutex> c(clockLock);
            clockMedia = around[at]->pts;
            clockTime = target;
            clockRate = rate;
            clockLimit = INT64_MAX;
            clockRunning = !paused;
        }
    }
    if (now != NO_TIME) {
        // A que está mais perto da hora deste refrescamento. A folga evita que, com a cadência do canal igual à do ecrã,
        // uma imagem fique ora para um refrescamento ora para o outro (uma repetida, outra saltada).
        const double slack = period * 0.25;
        bool stepped = false;
        while (true) {
            const bool second = deinterlacing == 1 && around[at]->interlaced && field == 0;
            if (!second && around.size() < at + 2) bringNear();
            if (!second && around.size() < at + 2) {
                // Já devia haver outra imagem: conta-se uma vez por cada que falta.
                const int64_t due = around[at]->pts + frameUs * 5 / 2;
                if (!paused && now > due && (missedAt == NO_TIME || now > missedAt + frameUs)) {
                    numbers.missing++;
                    missedAt = now;
                }
                break;
            }
            const int64_t next = second ? around[at]->pts + halfFrame() : around[at + 1]->pts;
            const double early = static_cast<double>(next - now) / rate;
            if (early > period / 2 + (stepped ? -slack : slack) && early < JUMP_US) break;
            if (stepped) numbers.late++;
            if (second) {
                field = 1;
            } else {
                at++;
                field = 0;
                // Só faz falta a anterior.
                while (at > 1) {
                    spare.push_back(std::move(around.front()));
                    around.pop_front();
                    at--;
                }
                bringNear();
            }
            // Sem som, a rede parou e voltou: o relógio recomeça na imagem que chegou.
            if (!hasAudio && now - next > 500'000) {
                std::lock_guard<std::mutex> c(clockLock);
                clockMedia = next;
                clockTime = target;
                now = next;
            }
            stepped = moved = true;
        }
    }
    if (!moved) return false;
    prepare();
    numbers.shownUs = around[at]->pts + (field ? halfFrame() : 0);
    numbers.shown++;
    numbers.lastOutput = nowUs();
    tellStarted();
    return true;
}

/** A imagem a mostrar fica pronta: tal como vem, ou o campo dela com as linhas que faltam refeitas. */
void Player::prepare() {
    const Texture& now = *around[at];
    const int mode = now.interlaced && now.format == DXGI_FORMAT_NV12 ? deinterlacing.load() : 0;
    numbers.fields = mode ? 1 : 0;
    if (!mode) {
        shown = &now;
        return;
    }
    GpuLock hold(stage.gpu());
    if (woven.width != now.width || woven.height != now.height || !woven.luma) {
        woven = Texture{};
        if (!allocate(woven, now.width, now.height, DXGI_FORMAT_NV12, true, true)) {
            shown = &now;
            return;
        }
    }
    woven.space = now.space;
    woven.range = now.range;
    woven.transfer = now.transfer;
    woven.aspect = now.aspect;
    woven.pts = now.pts;
    const auto same = [&](size_t i) { return i < around.size() && around[i]->width == now.width && around[i]->height == now.height && around[i]->format == now.format; };
    const Texture& before = at > 0 && same(at - 1) ? *around[at - 1] : now;
    const Texture& after = same(at + 1) ? *around[at + 1] : now;
    stage.deinterlace(before, now, after, woven, field == 0, (field == 0) == now.topFirst ? 0 : 1, mode);
    shown = &woven;
}

bool Player::allocate(Texture& t, int width, int height, DXGI_FORMAT format, bool software, bool drawn) {
    const bool ten = format == DXGI_FORMAT_P010;
    ID3D11Device* dev = stage.device();
    t.width = width;
    t.height = height;
    t.format = format;
    t.software = software;
    D3D11_TEXTURE2D_DESC d{};
    d.Width = static_cast<UINT>((width + 1) & ~1);
    d.Height = static_cast<UINT>((height + 1) & ~1);
    d.MipLevels = d.ArraySize = 1;
    d.SampleDesc.Count = 1;
    d.BindFlags = D3D11_BIND_SHADER_RESOURCE | (drawn ? D3D11_BIND_RENDER_TARGET : 0);
    const DXGI_FORMAT one = ten ? DXGI_FORMAT_R16_UNORM : DXGI_FORMAT_R8_UNORM, two = ten ? DXGI_FORMAT_R16G16_UNORM : DXGI_FORMAT_R8G8_UNORM;
    D3D11_SHADER_RESOURCE_VIEW_DESC v{};
    v.ViewDimension = D3D11_SRV_DIMENSION_TEXTURE2D;
    v.Texture2D.MipLevels = 1;
    HRESULT r;
    if (software) {
        if (!drawn) {
            d.Usage = D3D11_USAGE_DYNAMIC;
            d.CPUAccessFlags = D3D11_CPU_ACCESS_WRITE;
        }
        d.Format = one;
        r = dev->CreateTexture2D(&d, nullptr, t.luma.out());
        d.Format = two;
        d.Width /= 2;
        d.Height /= 2;
        if (SUCCEEDED(r)) r = dev->CreateTexture2D(&d, nullptr, t.chroma.out());
    } else {
        d.Format = format;
        r = dev->CreateTexture2D(&d, nullptr, t.luma.out());
        t.chroma = t.luma;
    }
    v.Format = one;
    if (SUCCEEDED(r)) r = dev->CreateShaderResourceView(t.luma.get(), &v, t.lumaView.out());
    v.Format = two;
    if (SUCCEEDED(r)) r = dev->CreateShaderResourceView(t.chroma.get(), &v, t.chromaView.out());
    if (SUCCEEDED(r) && drawn) r = dev->CreateRenderTargetView(t.luma.get(), nullptr, t.lumaTarget.out());
    if (SUCCEEDED(r) && drawn) r = dev->CreateRenderTargetView(t.chroma.get(), nullptr, t.chromaTarget.out());
    if (FAILED(r)) {
        say("no texture for the picture (0x%08lx)", static_cast<unsigned long>(r));
        t = Texture{};
    }
    return SUCCEEDED(r);
}

/** Copia a imagem para texturas nossas (as do descodificador voltam logo para ele). */
std::unique_ptr<Player::Texture> Player::upload(AVFrame* f, int64_t pts) {
    const bool hardware = f->format == AV_PIX_FMT_D3D11;
    ID3D11Texture2D* source = hardware ? reinterpret_cast<ID3D11Texture2D*>(f->data[0]) : nullptr;
    DXGI_FORMAT format = f->format == AV_PIX_FMT_P010 ? DXGI_FORMAT_P010 : DXGI_FORMAT_NV12;
    if (source) {
        D3D11_TEXTURE2D_DESC d;
        source->GetDesc(&d);
        format = d.Format;
    }
    ID3D11DeviceContext* ctx = stage.context();
    GpuLock hold(stage.gpu());
    std::unique_ptr<Texture> t;
    while (!spare.empty() && !t) {
        t = std::move(spare.back());
        spare.pop_back();
        // De outro tamanho (o canal mudou de qualidade), já não serve; e a que está no ecrã ainda se está a usar.
        if (t->width != f->width || t->height != f->height || t->format != format || t->software == hardware) t.reset();
    }
    if (!t) {
        t = std::make_unique<Texture>();
        if (!allocate(*t, f->width, f->height, format, !hardware, false)) return nullptr;
    }
    t->pts = pts;
    t->space = f->colorspace;
    t->range = f->color_range;
    t->transfer = f->color_trc;
    t->interlaced = (f->flags & AV_FRAME_FLAG_INTERLACED) != 0;
    t->topFirst = (f->flags & AV_FRAME_FLAG_TOP_FIELD_FIRST) != 0;
    const double ratio = static_cast<double>(numbers.pixelNum) / static_cast<double>(std::max<int64_t>(numbers.pixelDen, 1));
    t->aspect = static_cast<float>(static_cast<double>(f->width) * ratio / f->height);
    if (hardware) {
        const D3D11_BOX box{0, 0, 0, static_cast<UINT>((f->width + 1) & ~1), static_cast<UINT>((f->height + 1) & ~1), 1};
        ctx->CopySubresourceRegion(t->luma.get(), 0, 0, 0, 0, source, static_cast<UINT>(reinterpret_cast<intptr_t>(f->data[1])), &box);
        return t;
    }
    const bool ten = format == DXGI_FORMAT_P010;
    for (int plane = 0; plane < 2; plane++) {
        ID3D11Texture2D* to = plane ? t->chroma.get() : t->luma.get();
        D3D11_MAPPED_SUBRESOURCE m;
        if (FAILED(ctx->Map(to, 0, D3D11_MAP_WRITE_DISCARD, 0, &m))) return nullptr;
        const int rows = plane ? (f->height + 1) / 2 : f->height;
        const size_t bytes = static_cast<size_t>((f->width + 1) & ~1) * (ten ? 2 : 1);
        const size_t line = std::min<size_t>({bytes, static_cast<size_t>(std::abs(f->linesize[plane])), m.RowPitch});
        for (int y = 0; y < rows; y++) memcpy(static_cast<uint8_t*>(m.pData) + static_cast<size_t>(y) * m.RowPitch, f->data[plane] + static_cast<ptrdiff_t>(y) * f->linesize[plane], line);
        ctx->Unmap(to, 0);
    }
    return t;
}

// ---- O som (uma thread) ----

void Player::audioLoop() {
    CoInitializeEx(nullptr, COINIT_MULTITHREADED);
    if (shaped) host->soundThread(true);
    DWORD task = 0;
    HANDLE priority = AvSetMmThreadCharacteristicsW(L"Pro Audio", &task);
    bool stopped = false;
    // Num computador sem saída de som nenhuma (sem colunas, numa sessão remota) o canal tem de andar na mesma: converte-se para esta, que ninguém ouve.
    av_channel_layout_default(&resamplerLayout, outputChannels);
    while (running) {
        WaitForSingleObject(audioWake, 10);
        if (!running) break;
        if (soundFlushed.exchange(false)) dropSounds();
        watchOutput();
        if (!client && nowUs() >= outputRetryAt && !openOutput()) outputRetryAt = nowUs() + 1e6;
        // Um bocado já descodificado, para a placa nunca esperar por isso.
        while (running && soundFrames < static_cast<size_t>(outputRate) / 5 && decodeAudio()) {}
        if (!client) {
            // Sem saída de som (nenhuma ligada): o canal segue pelo relógio do sistema.
            const int64_t now = clockAt(nowUs());
            if (now == NO_TIME && ready()) {
                std::lock_guard<std::mutex> c(clockLock);
                clockMedia = hasVideo && firstPicture != NO_TIME ? firstPicture.load() : sounds.empty() ? 0 : sounds.front().pts;
                clockTime = nowUs();
                clockRate = rate;
                clockLimit = INT64_MAX;
                clockRunning = !paused;
                if (!hasVideo || hidden) tellStarted();
            }
            while (!sounds.empty() && now != NO_TIME && sounds.front().pts < now) {
                soundFrames -= sounds.front().samples.size() / static_cast<size_t>(outputChannels) - sounds.front().at / static_cast<size_t>(outputChannels);
                sounds.pop_front();
                if (!hasVideo || hidden) numbers.lastOutput = nowUs();
            }
            continue;
        }
        if (paused) {
            if (outputStarted && !stopped) client->Stop();
            stopped = true;
            continue;
        }
        if (!outputStarted) {
            if (!ready()) continue;
            int64_t from = clockAt(nowUs());
            if (from == NO_TIME) from = hasVideo && firstPicture != NO_TIME ? firstPicture.load() : sounds.front().pts;
            writtenPts = from - audioDelay;
            writtenFrames = 0;
            fillOutput();
            outputStarted = SUCCEEDED(client->Start());
            stopped = false;
            say("started at %lld ms, %lld ms ahead", static_cast<long long>(from / 1000), static_cast<long long>(bufferedUs() / 1000));
            if (!hasVideo || hidden) tellStarted();
        } else {
            if (stopped) {
                client->Start();
                stopped = false;
            }
            fillOutput();
        }
        readClock();
    }
    closeOutput();
    avcodec_free_context(&audioDecoder);
    swr_free(&resampler);
    swr_free(&floats);
    av_channel_layout_uninit(&resamplerLayout);
    if (priority) AvRevertMmThreadCharacteristics(priority);
    if (shaped) host->soundThread(false);
    CoUninitialize();
}

/** Há com que começar: a primeira imagem, som, e um pouco à frente (ou já se esperou demais por isso). */
bool Player::ready() {
    if (sounds.empty()) return false;
    if (!hasVideo || hidden) return true;
    const int64_t first = firstPicture;
    if (first == NO_TIME) return nowUs() - createdAt > 8e6;
    const int64_t have = std::min(lastVideoPts.load(), lastAudioPts.load()) - first;
    return have >= START_US || nowUs() - createdAt > START_PATIENCE_US;
}

namespace {

/** A saída de som escolhida no Windows, e o nome dela. */
bool defaultOutput(Com<IMMDevice>& device, std::wstring& id) {
    Com<IMMDeviceEnumerator> devices;
    if (FAILED(CoCreateInstance(__uuidof(MMDeviceEnumerator), nullptr, CLSCTX_ALL, IID_PPV_ARGS(devices.out())))) return false;
    if (FAILED(devices->GetDefaultAudioEndpoint(eRender, eMultimedia, device.out()))) return false;
    LPWSTR name = nullptr;
    if (FAILED(device->GetId(&name))) return false;
    id = name;
    CoTaskMemFree(name);
    return true;
}

}  // namespace

int Player::outputChannelCount() {
    const HRESULT entered = CoInitializeEx(nullptr, COINIT_MULTITHREADED);
    int channels = 0;
    {
        Com<IMMDevice> device;
        Com<IAudioClient> probe;
        std::wstring id;
        WAVEFORMATEX* mix = nullptr;
        if (defaultOutput(device, id) && SUCCEEDED(device->Activate(__uuidof(IAudioClient), CLSCTX_ALL, nullptr, reinterpret_cast<void**>(probe.out()))) && SUCCEEDED(probe->GetMixFormat(&mix))) channels = mix->nChannels;
        CoTaskMemFree(mix);
    }
    if (SUCCEEDED(entered)) CoUninitialize();
    return channels;
}

/** Escolheu-se outra saída no Windows (os auscultadores): o som passa para ela. */
void Player::watchOutput() {
    if (!client || nowUs() < outputCheckAt) return;
    outputCheckAt = nowUs() + 1e6;
    Com<IMMDevice> device;
    std::wstring id;
    if (!defaultOutput(device, id) || id == outputId) return;
    say("another sound output was chosen");
    closeOutput();
    outputRetryAt = 0;
}

bool Player::openOutput() {
    Com<IMMDevice> device;
    WAVEFORMATEX* mix = nullptr;
    const int oldRate = outputRate, oldChannels = outputChannels;
    HRESULT r = defaultOutput(device, outputId) ? S_OK : E_FAIL;
    if (SUCCEEDED(r)) r = device->Activate(__uuidof(IAudioClient), CLSCTX_ALL, nullptr, reinterpret_cast<void**>(client.out()));
    if (SUCCEEDED(r)) r = client->GetMixFormat(&mix);
    DWORD mask = 0;
    if (SUCCEEDED(r)) {
        outputRate = static_cast<int>(mix->nSamplesPerSec);
        outputChannels = mix->nChannels;
        if (mix->wFormatTag == WAVE_FORMAT_EXTENSIBLE) mask = reinterpret_cast<WAVEFORMATEXTENSIBLE*>(mix)->dwChannelMask;
        // O formato do misturador do Windows é sempre em vírgula flutuante.
        r = client->Initialize(AUDCLNT_SHAREMODE_SHARED, AUDCLNT_STREAMFLAGS_EVENTCALLBACK, OUTPUT_100NS, 0, mix, nullptr);
    }
    CoTaskMemFree(mix);
    if (SUCCEEDED(r)) r = client->SetEventHandle(audioWake);
    if (SUCCEEDED(r)) r = client->GetBufferSize(&outputFrames);
    if (SUCCEEDED(r)) r = client->GetService(__uuidof(IAudioRenderClient), reinterpret_cast<void**>(render.out()));
    if (SUCCEEDED(r)) r = client->GetService(__uuidof(IAudioClock), reinterpret_cast<void**>(deviceClock.out()));
    if (SUCCEEDED(r)) r = deviceClock->GetFrequency(&clockFrequency);
    // O que já estava pronto era para a saída antiga.
    if (outputRate != oldRate || outputChannels != oldChannels) {
        sounds.clear();
        soundFrames = 0;
        stretchSpeed = 0;
    }
    if (FAILED(r)) {
        if (!outputMissing) say("no sound output (0x%08lx)", static_cast<unsigned long>(r));
        outputMissing = true;
        closeOutput();
        return false;
    }
    av_channel_layout_uninit(&resamplerLayout);
    if (!mask || av_channel_layout_from_mask(&resamplerLayout, mask) < 0 || resamplerLayout.nb_channels != outputChannels) {
        av_channel_layout_uninit(&resamplerLayout);
        av_channel_layout_default(&resamplerLayout, outputChannels);
    }
    outputMissing = false;
    swr_free(&resampler);
    say("sound output %d Hz, %d channels, %u ms", outputRate, outputChannels, outputFrames * 1000 / static_cast<UINT32>(outputRate));
    return true;
}

void Player::closeOutput() {
    if (client && outputStarted) client->Stop();
    outputStarted = false;
    render.reset();
    deviceClock.reset();
    client.reset();
    std::lock_guard<std::mutex> hold(clockLock);
    // A saída desapareceu (tiraram os auscultadores): o relógio segue sozinho até haver outra.
    if (clockRunning) clockLimit = INT64_MAX;
}

/** Larga o som já descodificado (outra faixa, outro ponto do canal). */
void Player::dropSounds() {
    sounds.clear();
    // O que vem a seguir entra a subir: a meio de uma onda, ouvia-se um estalo.
    gainNow = 0;
    soundFrames = 0;
    stretchSpeed = 0;
    if (audioDecoder) avcodec_flush_buffers(audioDecoder);
    swr_free(&resampler);
}

void Player::openAudio(const Packet& p) {
    avcodec_free_context(&audioDecoder);
    swr_free(&resampler);
    const AVCodec* codec = avcodec_find_decoder(p.codec);
    if (!codec) {
        say("no decoder for %s", avcodec_get_name(p.codec));
        numbers.errors++;
        return;
    }
    audioDecoder = avcodec_alloc_context3(codec);
    audioDecoder->pkt_timebase = {1, 1'000'000};
    if (p.parameters) {
        avcodec_parameters_to_context(audioDecoder, p.parameters.get());
    } else {
        audioDecoder->sample_rate = p.rate;
        if (p.channels > 0) av_channel_layout_default(&audioDecoder->ch_layout, p.channels);
    }
    if (!p.data.empty()) {
        audioDecoder->extradata = static_cast<uint8_t*>(av_mallocz(p.data.size() + AV_INPUT_BUFFER_PADDING_SIZE));
        memcpy(audioDecoder->extradata, p.data.data(), p.data.size());
        audioDecoder->extradata_size = static_cast<int>(p.data.size());
    }
    if (avcodec_open2(audioDecoder, codec, nullptr) < 0) {
        say("%s did not open", codec->name);
        numbers.errors++;
        avcodec_free_context(&audioDecoder);
    }
}

/** Descodifica o bloco seguinte; false se não há nenhum à espera. */
bool Player::decodeAudio() {
    Packet p;
    {
        std::lock_guard<std::mutex> hold(audioLock);
        if (audioPackets.empty()) return false;
        p = std::move(audioPackets.front());
        audioPackets.pop_front();
    }
    if (p.format) {
        openAudio(p);
        return true;
    }
    if (!audioDecoder) return true;
    AVPacket* packet = av_packet_alloc();
    packet->data = p.data.data();
    packet->size = static_cast<int>(p.data.size()) - AV_INPUT_BUFFER_PADDING_SIZE;
    packet->pts = p.pts;
    if (avcodec_send_packet(audioDecoder, packet) < 0) numbers.errors++;
    av_packet_free(&packet);
    AVFrame* f = av_frame_alloc();
    int64_t next = p.pts;
    while (avcodec_receive_frame(audioDecoder, f) >= 0) {
        const int64_t pts = f->best_effort_timestamp != AV_NOPTS_VALUE ? f->best_effort_timestamp : next;
        next = pts + static_cast<int64_t>(f->nb_samples) * 1'000'000 / std::max(f->sample_rate, 1);
        takeSound(f, pts);
        av_frame_unref(f);
    }
    av_frame_free(&f);
    return true;
}

/** As vozes mais claras e o volume nivelado, no núcleo partilhado (ver SoundShaper); [channels]: com quantos canais ficou. */
bool Player::shape(const AVFrame* f, int& channels) {
    if (!floats || resamplerRate != f->sample_rate || resamplerFormat != f->format || numbers.audioChannels != f->ch_layout.nb_channels) {
        swr_free(&floats);
        const auto format = static_cast<AVSampleFormat>(f->format);
        if (swr_alloc_set_opts2(&floats, &f->ch_layout, AV_SAMPLE_FMT_FLT, f->sample_rate, &f->ch_layout, format, f->sample_rate, 0, nullptr) < 0 || swr_init(floats) < 0) {
            swr_free(&floats);
            return false;
        }
    }
    shapedSamples.resize(static_cast<size_t>(f->nb_samples) * static_cast<size_t>(f->ch_layout.nb_channels));
    uint8_t* out[] = {reinterpret_cast<uint8_t*>(shapedSamples.data())};
    if (swr_convert(floats, out, f->nb_samples, const_cast<const uint8_t**>(f->extended_data), f->nb_samples) != f->nb_samples) return false;
    channels = host->sound(shapedSamples.data(), f->nb_samples, f->sample_rate, f->ch_layout.nb_channels);
    return true;
}

/** Um bloco descodificado passa ao formato da saída (e à velocidade pedida) e fica à espera da vez. */
void Player::takeSound(const AVFrame* f, int64_t pts) {
    int channels = f->ch_layout.nb_channels;
    const bool changed = shaped && shape(f, channels);
    const AVSampleFormat format = changed ? AV_SAMPLE_FMT_FLT : static_cast<AVSampleFormat>(f->format);
    if (!resampler || resamplerRate != f->sample_rate || resamplerFormat != f->format || resamplerChannels != channels || numbers.audioChannels != f->ch_layout.nb_channels) {
        swr_free(&resampler);
        resamplerRate = f->sample_rate;
        resamplerFormat = static_cast<AVSampleFormat>(f->format);
        resamplerChannels = channels;
        numbers.audioRate = f->sample_rate;
        numbers.audioChannels = f->ch_layout.nb_channels;
        say("audio %s %d Hz, %d channels", avcodec_get_name(audioDecoder->codec_id), f->sample_rate, f->ch_layout.nb_channels);
        AVChannelLayout from{};
        if (channels == f->ch_layout.nb_channels) av_channel_layout_copy(&from, &f->ch_layout);
        else av_channel_layout_default(&from, channels);
        const bool ok = swr_alloc_set_opts2(&resampler, &resamplerLayout, AV_SAMPLE_FMT_FLT, outputRate, &from, format, f->sample_rate, 0, nullptr) >= 0 && swr_init(resampler) >= 0;
        av_channel_layout_uninit(&from);
        if (!ok) {
            swr_free(&resampler);
            numbers.errors++;
            return;
        }
    }
    Sound s;
    // O que o conversor ainda tem de antes é tempo anterior a este bloco.
    s.pts = pts - swr_get_delay(resampler, 1'000'000);
    const size_t width = static_cast<size_t>(outputChannels);
    const int room = swr_get_out_samples(resampler, f->nb_samples);
    s.samples.resize(static_cast<size_t>(std::max(room, 0)) * width);
    uint8_t* out[] = {reinterpret_cast<uint8_t*>(s.samples.data())};
    const uint8_t* mixed[] = {reinterpret_cast<const uint8_t*>(shapedSamples.data())};
    const int n = swr_convert(resampler, out, room, changed ? mixed : const_cast<const uint8_t**>(f->extended_data), f->nb_samples);
    if (n <= 0) return;
    s.samples.resize(static_cast<size_t>(n) * width);
    // Uma vez a mexer na velocidade, continua-se por aqui mesmo a 1×: ligar e desligar ouvia-se.
    const double want = rate;
    if (want != 1 || stretchSpeed > 0) {
        const bool cut = stretchSpeed <= 0 || std::llabs(s.pts - stretchNext) > GAP_US;
        if (cut) stretch.reset(outputRate, outputChannels);
        stretchSpeed = want;
        stretchNext = s.pts + static_cast<int64_t>(n) * 1'000'000 / outputRate;
        std::vector<float> stretched;
        int64_t at = 0;
        stretch.push(s.samples.data(), static_cast<size_t>(n), s.pts, want, stretched, at);
        if (stretched.empty()) return;
        s.samples = std::move(stretched);
        s.pts = at;
        s.speed = want;
    }
    soundFrames += s.samples.size() / width;
    sounds.push_back(std::move(s));
}

/** Enche a placa de som: o que há à espera, no sítio dele no tempo; um buraco leva silêncio. */
void Player::fillOutput() {
    UINT32 waiting = 0;
    if (FAILED(client->GetCurrentPadding(&waiting))) {
        say("the sound output is gone");
        closeOutput();
        return;
    }
    UINT32 room = outputFrames - waiting;
    const size_t channels = static_cast<size_t>(outputChannels);
    while (room > 0) {
        while (sounds.empty() && decodeAudio()) {}
        UINT32 n = 0;
        const Sound* from = nullptr;
        if (sounds.empty()) {
            // Só falta o som, e a imagem continua a chegar: silêncio, para ela não parar. Se falta tudo, é a rede: espera-se.
            const int64_t video = lastVideoPts;
            if (!hasVideo || video == NO_TIME || video - writtenPts < 300'000 || waiting + (outputFrames - waiting - room) > outputFrames / 4) break;
            n = std::min(room, static_cast<UINT32>(outputRate) / 100);
        } else {
            Sound& s = sounds.front();
            const int64_t pts = s.pts + static_cast<int64_t>(static_cast<double>(s.at / channels) * 1e6 / outputRate * s.speed);
            const int64_t gap = pts - writtenPts;
            const size_t left = s.samples.size() / channels - s.at / channels;
            if (gap >= JUMP_US || gap <= -JUMP_US) {
                writtenPts = pts;
            } else if (gap > GAP_US) {
                n = static_cast<UINT32>(std::min<int64_t>(room, gap * outputRate / 1'000'000));
            } else if (gap < -GAP_US) {
                // Som de antes da imagem por onde se começou (ou repetido): salta-se.
                const size_t skip = std::min<size_t>(left, static_cast<size_t>(static_cast<double>(-gap) * outputRate / 1e6 / s.speed));
                s.at += skip * channels;
                soundFrames -= skip;
                if (s.at >= s.samples.size()) sounds.pop_front();
                if (skip) continue;
            } else {
                writtenPts = pts;
            }
            if (!n) {
                n = static_cast<UINT32>(std::min<size_t>(room, left));
                from = &s;
            }
        }
        if (!n) {
            if (!sounds.empty()) sounds.pop_front();
            continue;
        }
        BYTE* data = nullptr;
        if (FAILED(render->GetBuffer(n, &data))) break;
#ifdef GOAT_DEBUG
        static std::vector<float> debugCopy;
        const float* debugSamples = nullptr;
#endif
        const double at = from ? from->speed : 1;
        auto* out = reinterpret_cast<float*>(data);
        if (from) {
            const float want = gain.load() * stage.volume();
            const float step = 1.f / (static_cast<float>(outputRate) * 0.02f);
            const float* in = &from->samples[from->at];
#ifdef GOAT_DEBUG
            debugCopy.assign(in, in + n * channels);
            debugSamples = debugCopy.data();
#endif
            for (UINT32 i = 0; i < n; i++) {
                gainNow = gainNow < want ? std::min(want, gainNow + step) : std::max(want, gainNow - step);
                for (size_t c = 0; c < channels; c++) *out++ = *in++ * gainNow;
            }
            Sound& s = sounds.front();
            s.at += n * channels;
            soundFrames -= n;
            if (s.at >= s.samples.size()) sounds.pop_front();
            if (!hasVideo || hidden) numbers.lastOutput = nowUs();
        }
#ifdef GOAT_DEBUG
        // Só para os testes: o que vai para as colunas (sem o volume), num ficheiro.
        static FILE* dump = [] { const char* f = getenv("GOAT_SOUND"); return f ? fopen(f, "wb") : nullptr; }();
        if (dump) {
            static const std::vector<float> nothing(48000 * 8);
            fwrite(debugSamples ? debugSamples : nothing.data(), sizeof(float) * channels, n, dump);
        }
#endif
        if (FAILED(render->ReleaseBuffer(n, from ? 0 : AUDCLNT_BUFFERFLAGS_SILENT))) break;
        writtenFrames += n;
        writtenPts += static_cast<int64_t>(static_cast<double>(n) * 1e6 / outputRate * at);
        writtenSpeed = at;
        room -= n;
    }
}

/** Onde vai o que se ouve agora, pelo relógio da própria placa de som. */
void Player::readClock() {
    if (!deviceClock || !outputStarted || !clockFrequency) return;
    UINT64 at = 0, when = 0;
    if (FAILED(deviceClock->GetPosition(&at, &when)) || !when) return;
    const double played = static_cast<double>(at) / static_cast<double>(clockFrequency);
    const double written = static_cast<double>(writtenFrames) / outputRate;
    numbers.playedFrames = static_cast<int64_t>(played * outputRate);
    // O atraso pedido: a imagem segue o som com esta diferença.
    double media = static_cast<double>(writtenPts) - (written - played) * 1e6 * writtenSpeed + static_cast<double>(audioDelay);
    const double time = static_cast<double>(when) / 10;
    std::lock_guard<std::mutex> hold(clockLock);
    if (clockRunning && clockMedia != NO_TIME && clockRate == writtenSpeed) {
        // Pequenas diferenças entre leituras alisam-se (a imagem segue este relógio); uma grande é um salto a sério.
        const double expected = static_cast<double>(clockMedia) + (time - clockTime) * clockRate;
        if (std::fabs(media - expected) < 40'000) media = expected + (media - expected) * 0.05;
    }
    clockMedia = static_cast<int64_t>(std::llround(media));
    clockTime = time;
    clockRate = writtenSpeed;
    clockLimit = writtenPts + audioDelay;
    clockRunning = !paused;
}
