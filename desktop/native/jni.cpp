// A porta entre o Kotlin (ver player/GoatNative.kt) e as partes nativas. Cada "Long" de um palco ou de um canal é um número daqui (ver Open).
#include <jni.h>

#include "chrome.h"
#include "demux.h"
#include "media.h"
#include "player.h"
#include "stage.h"

#include <audioclient.h>
#include <shlobj.h>
#include <wincrypt.h>
#include <unordered_map>

#define FN(name) JNICALL Java_cc_slokker_itv_desktop_player_GoatNative_##name

namespace {

using StageRef = std::shared_ptr<Stage>;

/** O que o Kotlin quer saber dos canais: chega-lhe por uma thread que só faz isto, para nada do que se vê esperar por ele. */
class Teller {
  public:
    struct Message {
        jlong player;
        int what, a, b, c, d;
    };

    static Teller& one() {
        // Nunca se desfaz: ao fechar a app ainda há quem esteja à espera nela.
        static Teller& teller = *new Teller;
        return teller;
    }

    void open(JNIEnv* env, jclass type) {
        std::lock_guard<std::mutex> hold(lock);
        if (vm) return;
        env->GetJavaVM(&vm);
        natives = static_cast<jclass>(env->NewGlobalRef(type));
        onEvent = env->GetStaticMethodID(natives, "event", "(JIIIII)V");
        onSound = env->GetStaticMethodID(natives, "sound", "(J[FIII)I");
        std::thread([this] { loop(); }).detach();
    }

    void say(const Message& m) {
        std::lock_guard<std::mutex> hold(lock);
        messages.push_back(m);
        more.notify_one();
    }

    JNIEnv* enter(const char* name) {
        JNIEnv* env = nullptr;
        JavaVMAttachArgs args{JNI_VERSION_1_8, const_cast<char*>(name), nullptr};
        vm->AttachCurrentThreadAsDaemon(reinterpret_cast<void**>(&env), &args);
        return env;
    }

    void leave() { vm->DetachCurrentThread(); }

    jclass natives = nullptr;
    jmethodID onEvent = nullptr, onSound = nullptr;

  private:
    void loop() {
        JNIEnv* env = enter("goatcore-events");
        while (env) {
            Message m;
            {
                std::unique_lock<std::mutex> hold(lock);
                more.wait(hold, [this] { return !messages.empty(); });
                m = messages.front();
                messages.pop_front();
            }
            env->CallStaticVoidMethod(natives, onEvent, m.player, m.what, m.a, m.b, m.c, m.d);
            if (env->ExceptionCheck()) env->ExceptionDescribe(), env->ExceptionClear();
        }
    }

    JavaVM* vm = nullptr;
    std::mutex lock;
    std::condition_variable more;
    std::deque<Message> messages;
};

/** Quem ouve um canal, do lado do Kotlin (ver GoatNative.Events). */
class Listener : public Player::Host {
  public:
    jlong handle = 0;

    void event(Event what, int a, int b, int c, int d) override { Teller::one().say({handle, what, a, b, c, d}); }

    void soundThread(bool starts) override {
        Teller& t = Teller::one();
        if (starts) {
            env = t.enter("goatcore-sound");
            return;
        }
        if (samples) env->DeleteGlobalRef(samples);
        samples = nullptr;
        env = nullptr;
        t.leave();
    }

    int sound(float* data, int frames, int rate, int channels) override {
        const jsize n = frames * channels;
        if (!env) return channels;
        if (!samples || room < n) {
            if (samples) env->DeleteGlobalRef(samples);
            jfloatArray fresh = env->NewFloatArray(n);
            samples = static_cast<jfloatArray>(env->NewGlobalRef(fresh));
            env->DeleteLocalRef(fresh);
            room = n;
        }
        env->SetFloatArrayRegion(samples, 0, n, data);
        const jint out = env->CallStaticIntMethod(Teller::one().natives, Teller::one().onSound, handle, samples, frames, rate, channels);
        if (env->ExceptionCheck()) {
            env->ExceptionDescribe();
            env->ExceptionClear();
            return channels;
        }
        env->GetFloatArrayRegion(samples, 0, frames * out, data);
        return out;
    }

  private:
    JNIEnv* env = nullptr;
    jfloatArray samples = nullptr;
    jsize room = 0;
};

/** O canal segura o palco: os descodificadores dele usam a placa que o palco abriu. */
struct Channel {
    StageRef stage;
    std::shared_ptr<Player> player;
};

/**
 * Os que o Kotlin tem abertos, pelo número que lhes deu. Um que já se fechou não é de ninguém: quem ainda o usar noutra thread (a imagem que se guarda
 * ao mudar de canal) não faz nada, e quem já o tinha na mão segura-o até acabar.
 */
template <class T> class Open {
  public:
    jlong number() {
        std::lock_guard<std::mutex> hold(lock);
        return ++last;
    }

    void put(jlong h, std::shared_ptr<T> one) {
        std::lock_guard<std::mutex> hold(lock);
        all[h] = std::move(one);
    }

    std::shared_ptr<T> find(jlong h) {
        std::lock_guard<std::mutex> hold(lock);
        const auto at = all.find(h);
        return at == all.end() ? nullptr : at->second;
    }

    std::shared_ptr<T> take(jlong h) {
        std::lock_guard<std::mutex> hold(lock);
        const auto at = all.find(h);
        if (at == all.end()) return nullptr;
        std::shared_ptr<T> one = std::move(at->second);
        all.erase(at);
        return one;
    }

  private:
    std::mutex lock;
    std::unordered_map<jlong, std::shared_ptr<T>> all;
    jlong last = 0;
};

Open<Stage>& stages() {
    static auto& all = *new Open<Stage>;
    return all;
}

Open<Channel>& channels() {
    static auto& all = *new Open<Channel>;
    return all;
}

/** Faz [what] ao canal [h], se ainda estiver aberto. */
template <class F> void with(jlong h, F what) {
    if (const auto c = channels().find(h)) what(*c->player);
}

/** Os bytes de um array do Kotlin, só para ler. */
class Bytes {
  public:
    Bytes(JNIEnv* env, jbyteArray a) : env(env), array(a), length(a ? env->GetArrayLength(a) : 0), data(a ? static_cast<uint8_t*>(env->GetPrimitiveArrayCritical(a, nullptr)) : nullptr) {}
    ~Bytes() { if (data) env->ReleasePrimitiveArrayCritical(array, data, JNI_ABORT); }
    Bytes(const Bytes&) = delete;
    Bytes& operator=(const Bytes&) = delete;

  private:
    JNIEnv* env;
    jbyteArray array;

  public:
    const int length;
    uint8_t* const data;
};

jlongArray longs(JNIEnv* env, const std::vector<jlong>& v) {
    jlongArray out = env->NewLongArray(static_cast<jsize>(v.size()));
    if (out) env->SetLongArrayRegion(out, 0, static_cast<jsize>(v.size()), v.data());
    return out;
}

/** Os bytes de um contentor, pedidos ao Kotlin (ver GoatNative.Source), sempre na thread que está a ler. */
class KotlinSource : public Demux::Source {
  public:
    KotlinSource(JNIEnv* env, jobject from) {
        env->GetJavaVM(&vm);
        source = env->NewGlobalRef(from);
        jclass type = env->GetObjectClass(from);
        onRead = env->GetMethodID(type, "read", "([BI)I");
        onSeek = env->GetMethodID(type, "seek", "(J)J");
    }

    ~KotlinSource() override {
        JNIEnv* env = here();
        if (buffer) env->DeleteGlobalRef(buffer);
        env->DeleteGlobalRef(source);
    }

    int read(uint8_t* to, int size) override {
        JNIEnv* env = here();
        if (!buffer || size > room) {
            if (buffer) env->DeleteGlobalRef(buffer);
            jbyteArray fresh = env->NewByteArray(size);
            buffer = static_cast<jbyteArray>(env->NewGlobalRef(fresh));
            env->DeleteLocalRef(fresh);
            room = size;
        }
        const jint n = env->CallIntMethod(source, onRead, buffer, size);
        if (failed(env)) return -1;
        if (n > 0) env->GetByteArrayRegion(buffer, 0, n, reinterpret_cast<jbyte*>(to));
        return n;
    }

    int64_t seek(int64_t position) override {
        JNIEnv* env = here();
        const jlong at = env->CallLongMethod(source, onSeek, static_cast<jlong>(position));
        return failed(env) ? -1 : at;
    }

  private:
    JNIEnv* here() {
        JNIEnv* env = nullptr;
        vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_8);
        return env;
    }

    static bool failed(JNIEnv* env) {
        if (!env->ExceptionCheck()) return false;
        env->ExceptionClear();
        return true;
    }

    JavaVM* vm = nullptr;
    jobject source = nullptr;
    jmethodID onRead = nullptr, onSeek = nullptr;
    jbyteArray buffer = nullptr;
    int room = 0;
};

Demux& demuxOf(jlong h) { return *reinterpret_cast<Demux*>(static_cast<intptr_t>(h)); }

/** Um texto qualquer em UTF-8: o NewStringUTF aborta a app com um que não o seja. */
jbyteArray text(JNIEnv* env, const char* s) {
    if (!s) return nullptr;
    const jsize n = static_cast<jsize>(strlen(s));
    jbyteArray out = env->NewByteArray(n);
    if (out) env->SetByteArrayRegion(out, 0, n, reinterpret_cast<const jbyte*>(s));
    return out;
}

}  // namespace

extern "C" {

JNIEXPORT jlong FN(stageCreate)(JNIEnv*, jclass, jlong window, jboolean silent) {
    StageRef s = Stage::create(reinterpret_cast<HWND>(static_cast<intptr_t>(window)), silent);
    if (!s) return 0;
    const jlong h = stages().number();
    stages().put(h, std::move(s));
    return h;
}

JNIEXPORT void FN(stageDestroy)(JNIEnv*, jclass, jlong h) {
    if (const StageRef s = stages().take(h)) s->close();
}

/** [rects]: por cada canal, x, y, largura, altura (em píxeis da janela), opacidade e como encaixa. */
JNIEXPORT void FN(stageLayout)(JNIEnv* env, jclass, jlong h, jlongArray players, jfloatArray rects) {
    const StageRef s = stages().find(h);
    if (!s) return;
    const jsize n = env->GetArrayLength(players);
    std::vector<jlong> p(static_cast<size_t>(n));
    std::vector<jfloat> r(static_cast<size_t>(n) * 6);
    env->GetLongArrayRegion(players, 0, n, p.data());
    env->GetFloatArrayRegion(rects, 0, n * 6, r.data());
    std::vector<Tile> tiles(static_cast<size_t>(n));
    for (size_t i = 0; i < tiles.size(); i++) {
        const float* v = &r[i * 6];
        Tile& t = tiles[i];
        if (const auto c = channels().find(p[i])) t.player = c->player;
        t.x = v[0];
        t.y = v[1];
        t.w = v[2];
        t.h = v[3];
        t.alpha = v[4];
        t.fit = static_cast<int>(v[5]);
    }
    s->layout(std::move(tiles));
}

JNIEXPORT void FN(stageVolume)(JNIEnv*, jclass, jlong h, jfloat level) {
    if (const StageRef s = stages().find(h)) s->volume(level);
}

JNIEXPORT void FN(stageBackground)(JNIEnv*, jclass, jlong h, jint rgb) {
    if (const StageRef s = stages().find(h)) s->background(static_cast<uint32_t>(rgb));
}

JNIEXPORT jlongArray FN(stageNumbers)(JNIEnv* env, jclass, jlong h) {
    const StageRef s = stages().find(h);
    if (!s) return longs(env, {0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
    Stage::Numbers& n = s->numbers;
    return longs(env, {n.presents, n.gaps[0], n.gaps[1], n.gaps[2], n.gaps[3], n.refreshMilliHz, n.width, n.height, n.drawUs, n.worstDrawUs.exchange(0)});
}

/** A imagem do palco em BGRA; o tamanho vem em [size]. */
JNIEXPORT jbyteArray FN(stagePicture)(JNIEnv* env, jclass, jlong h, jintArray size) {
    std::vector<uint8_t> pixels;
    int wh[2] = {0, 0};
    const StageRef s = stages().find(h);
    if (!s || !s->picture(pixels, wh[0], wh[1])) return nullptr;
    const jint both[2] = {wh[0], wh[1]};
    env->SetIntArrayRegion(size, 0, 2, both);
    jbyteArray out = env->NewByteArray(static_cast<jsize>(pixels.size()));
    if (out) env->SetByteArrayRegion(out, 0, static_cast<jsize>(pixels.size()), reinterpret_cast<const jbyte*>(pixels.data()));
    return out;
}

// ---- A janela ----

JNIEXPORT jlong FN(chromeInstall)(JNIEnv* env, jclass c, jlong window) {
    auto* chrome = new Chrome(reinterpret_cast<HWND>(static_cast<intptr_t>(window)));
    JavaVM* vm = nullptr;
    env->GetJavaVM(&vm);
    static jclass natives = static_cast<jclass>(env->NewGlobalRef(c));
    static jmethodID hover = env->GetStaticMethodID(natives, "maximizeHover", "(Z)V");
    // Vem da thread das janelas do Java, que já é uma thread dele.
    chrome->onMaximizeHover = [vm](bool on) {
        JNIEnv* e = nullptr;
        if (vm->GetEnv(reinterpret_cast<void**>(&e), JNI_VERSION_1_8) == JNI_OK) e->CallStaticVoidMethod(natives, hover, static_cast<jboolean>(on));
    };
    return static_cast<jlong>(reinterpret_cast<intptr_t>(chrome));
}

JNIEXPORT void FN(chromeRemove)(JNIEnv*, jclass, jlong h) { delete reinterpret_cast<Chrome*>(static_cast<intptr_t>(h)); }

/** [controls]: esquerda, cima, direita e baixo de cada sítio da faixa que é dos menus; [maximize]: o mesmo, do botão de maximizar. */
JNIEXPORT void FN(chromeLayout)(JNIEnv* env, jclass, jlong h, jint caption, jintArray controls, jintArray maximize) {
    const jsize n = env->GetArrayLength(controls) / 4;
    std::vector<jint> v(static_cast<size_t>(n) * 4);
    env->GetIntArrayRegion(controls, 0, n * 4, v.data());
    jint m[4];
    env->GetIntArrayRegion(maximize, 0, 4, m);
    std::vector<RECT> places;
    for (size_t i = 0; i + 3 < v.size(); i += 4) places.push_back({v[i], v[i + 1], v[i + 2], v[i + 3]});
    reinterpret_cast<Chrome*>(static_cast<intptr_t>(h))->layout(caption, std::move(places), {m[0], m[1], m[2], m[3]});
}

JNIEXPORT void FN(chromeLook)(JNIEnv*, jclass, jlong h, jboolean dark, jint line) { if (h) reinterpret_cast<Chrome*>(h)->look(dark, static_cast<uint32_t>(line)); }

/** Os efeitos de animação estão desligados no Windows (Definições → Acessibilidade → Efeitos visuais). */
JNIEXPORT jboolean FN(animationsOff)(JNIEnv*, jclass) {
    BOOL on = TRUE;
    return SystemParametersInfoW(SPI_GETCLIENTAREAANIMATION, 0, &on, 0) && !on;
}

/** [small]: x, y, largura e altura da janela pequena; lê-se ao entrar nela e escreve-se ao sair. */
JNIEXPORT void FN(chromeMode)(JNIEnv* env, jclass, jlong h, jint mode, jintArray small) {
    jint at[4];
    env->GetIntArrayRegion(small, 0, 4, at);
    RECT r{at[0], at[1], at[0] + at[2], at[1] + at[3]};
    reinterpret_cast<Chrome*>(static_cast<intptr_t>(h))->mode(static_cast<Chrome::Mode>(mode), r);
    const jint after[4] = {r.left, r.top, r.right - r.left, r.bottom - r.top};
    env->SetIntArrayRegion(small, 0, 4, after);
}

// ---- Os botões de média ----

static std::wstring wide(JNIEnv* env, jstring text) {
    const jchar* s = env->GetStringChars(text, nullptr);
    std::wstring out(reinterpret_cast<const wchar_t*>(s), static_cast<size_t>(env->GetStringLength(text)));
    env->ReleaseStringChars(text, s);
    return out;
}

JNIEXPORT jlong FN(mediaOpen)(JNIEnv* env, jclass c, jlong window) {
    JavaVM* vm = nullptr;
    env->GetJavaVM(&vm);
    static jclass natives = static_cast<jclass>(env->NewGlobalRef(c));
    static jmethodID button = env->GetStaticMethodID(natives, "mediaButton", "(I)V");
    // Vem de uma thread do Windows, que o Java não conhece.
    auto keys = MediaKeys::create(reinterpret_cast<HWND>(static_cast<intptr_t>(window)), [vm](int which) {
        JNIEnv* e = nullptr;
        const bool known = vm->GetEnv(reinterpret_cast<void**>(&e), JNI_VERSION_1_8) == JNI_OK;
        if (!known && vm->AttachCurrentThreadAsDaemon(reinterpret_cast<void**>(&e), nullptr) != JNI_OK) return;
        e->CallStaticVoidMethod(natives, button, static_cast<jint>(which));
        if (!known) vm->DetachCurrentThread();
    });
    return static_cast<jlong>(reinterpret_cast<intptr_t>(keys.release()));
}

JNIEXPORT void FN(mediaShow)(JNIEnv* env, jclass, jlong h, jint state, jstring title, jstring subtitle) {
    reinterpret_cast<MediaKeys*>(static_cast<intptr_t>(h))->show(static_cast<MediaKeys::State>(state), wide(env, title), wide(env, subtitle));
}

JNIEXPORT void FN(mediaClose)(JNIEnv*, jclass, jlong h) { delete reinterpret_cast<MediaKeys*>(static_cast<intptr_t>(h)); }

/** Cifra (ou decifra) uns bytes com a chave que o Windows tem para este utilizador do PC; null se não deu. */
static jbyteArray guard(JNIEnv* env, jbyteArray data, bool encrypt) {
    std::vector<BYTE> in(static_cast<size_t>(env->GetArrayLength(data)));
    env->GetByteArrayRegion(data, 0, static_cast<jsize>(in.size()), reinterpret_cast<jbyte*>(in.data()));
    DATA_BLOB from{static_cast<DWORD>(in.size()), in.data()}, to{};
    const BOOL ok = encrypt ? CryptProtectData(&from, L"GoatTV", nullptr, nullptr, nullptr, CRYPTPROTECT_UI_FORBIDDEN, &to) : CryptUnprotectData(&from, nullptr, nullptr, nullptr, nullptr, CRYPTPROTECT_UI_FORBIDDEN, &to);
    SecureZeroMemory(in.data(), in.size());
    if (!ok) return nullptr;
    jbyteArray out = env->NewByteArray(static_cast<jsize>(to.cbData));
    if (out) env->SetByteArrayRegion(out, 0, static_cast<jsize>(to.cbData), reinterpret_cast<const jbyte*>(to.pbData));
    SecureZeroMemory(to.pbData, to.cbData);
    LocalFree(to.pbData);
    return out;
}

JNIEXPORT jbyteArray FN(protect)(JNIEnv* env, jclass, jbyteArray data) { return guard(env, data, true); }
JNIEXPORT jbyteArray FN(unprotect)(JNIEnv* env, jclass, jbyteArray data) { return guard(env, data, false); }

/** O ecrã não se apaga (nem o computador adormece) enquanto [on]. */
JNIEXPORT void FN(keepAwake)(JNIEnv*, jclass, jboolean on) {
    static HANDLE request = [] {
        REASON_CONTEXT why{};
        why.Version = POWER_REQUEST_CONTEXT_VERSION;
        why.Flags = POWER_REQUEST_CONTEXT_SIMPLE_STRING;
        why.Reason.SimpleReasonString = const_cast<LPWSTR>(L"GoatTV is playing a channel");
        return PowerCreateRequest(&why);
    }();
    if (request == INVALID_HANDLE_VALUE) return;
    for (const POWER_REQUEST_TYPE what : {PowerRequestDisplayRequired, PowerRequestSystemRequired}) on ? PowerSetRequest(request, what) : PowerClearRequest(request, what);
}

JNIEXPORT jint FN(outputChannels)(JNIEnv*, jclass) { return Player::outputChannelCount(); }

/** As pastas "Pictures" e "Videos" de quem abriu a app (podem estar no OneDrive ou noutro disco). */
JNIEXPORT jstring FN(knownFolder)(JNIEnv* env, jclass, jstring name) {
    const char* s = env->GetStringUTFChars(name, nullptr);
    const KNOWNFOLDERID& id = s && !strcmp(s, "Videos") ? FOLDERID_Videos : FOLDERID_Pictures;
    if (s) env->ReleaseStringUTFChars(name, s);
    PWSTR path = nullptr;
    jstring out = nullptr;
    if (SUCCEEDED(SHGetKnownFolderPath(id, 0, nullptr, &path))) out = env->NewString(reinterpret_cast<const jchar*>(path), static_cast<jsize>(wcslen(path)));
    CoTaskMemFree(path);
    return out;
}

/** O número de um formato no FFmpeg, pelo nome ("h264", "hevc", "aac"…), ou 0. */
JNIEXPORT jint FN(codecId)(JNIEnv* env, jclass, jstring name) {
    const char* s = env->GetStringUTFChars(name, nullptr);
    const AVCodecDescriptor* d = s ? avcodec_descriptor_get_by_name(s) : nullptr;
    const jint id = d && avcodec_find_decoder(d->id) ? d->id : 0;
    if (s) env->ReleaseStringUTFChars(name, s);
    return id;
}

JNIEXPORT jlong FN(playerCreate)(JNIEnv* env, jclass type, jlong stage, jboolean video, jboolean audio, jboolean software, jboolean shaped) {
    Teller::one().open(env, type);
    auto c = std::make_shared<Channel>(Channel{stages().find(stage), nullptr});
    if (!c->stage) return 0;
    const jlong handle = channels().number();
    auto listener = std::make_unique<Listener>();
    listener->handle = handle;
    c->player = std::make_shared<Player>(*c->stage, Player::Options{video == JNI_TRUE, audio == JNI_TRUE, software == JNI_TRUE, shaped == JNI_TRUE}, std::move(listener));
    channels().put(handle, c);
    c->player->start();
    return handle;
}

JNIEXPORT void FN(playerDestroy)(JNIEnv*, jclass, jlong h) {
    if (const auto c = channels().take(h)) c->player->close();
}

JNIEXPORT void FN(playerVideoFormat)(JNIEnv* env, jclass, jlong h, jint codec, jbyteArray extra) {
    Bytes b(env, extra);
    with(h, [&](Player& p) { p.videoFormat(static_cast<AVCodecID>(codec), b.data, b.length); });
}

JNIEXPORT void FN(playerVideo)(JNIEnv* env, jclass, jlong h, jbyteArray data, jlong pts, jboolean key) {
    Bytes b(env, data);
    with(h, [&](Player& p) { p.video(b.data, b.length, pts, key); });
}

JNIEXPORT void FN(playerAudioFormat)(JNIEnv* env, jclass, jlong h, jint codec, jint rate, jint count, jbyteArray extra) {
    Bytes b(env, extra);
    with(h, [&](Player& p) { p.audioFormat(static_cast<AVCodecID>(codec), rate, count, b.data, b.length); });
}

JNIEXPORT void FN(playerAudio)(JNIEnv* env, jclass, jlong h, jbyteArray data, jlong pts) {
    Bytes b(env, data);
    with(h, [&](Player& p) { p.audio(b.data, b.length, pts); });
}

JNIEXPORT void FN(playerFlush)(JNIEnv*, jclass, jlong h, jboolean soundOnly) { with(h, [&](Player& p) { p.flush(soundOnly); }); }
JNIEXPORT void FN(playerPause)(JNIEnv*, jclass, jlong h, jboolean on) { with(h, [&](Player& p) { p.pause(on); }); }
JNIEXPORT void FN(playerVolume)(JNIEnv*, jclass, jlong h, jfloat level) { with(h, [&](Player& p) { p.volume(level); }); }
JNIEXPORT void FN(playerDeinterlace)(JNIEnv*, jclass, jlong h, jint mode) { with(h, [&](Player& p) { p.deinterlace(mode); }); }
JNIEXPORT void FN(playerSpeed)(JNIEnv*, jclass, jlong h, jfloat speed) { with(h, [&](Player& p) { p.speed(speed); }); }
JNIEXPORT void FN(playerDelay)(JNIEnv*, jclass, jlong h, jlong us) { with(h, [&](Player& p) { p.delay(us); }); }
JNIEXPORT void FN(playerVideoOff)(JNIEnv*, jclass, jlong h, jboolean off) { with(h, [&](Player& p) { p.videoOff(off); }); }

JNIEXPORT void FN(playerLook)(JNIEnv* env, jclass, jlong h, jfloatArray look) {
    Player::Look l;
    static_assert(sizeof l == sizeof(jfloat) * 10);
    env->GetFloatArrayRegion(look, 0, 10, reinterpret_cast<jfloat*>(&l));
    with(h, [&](Player& p) { p.look(l); });
}

static jbyteArray captured(JNIEnv* env, jlong h, jint width, jint height, bool onlyLuma) {
    const auto c = channels().find(h);
    std::vector<uint8_t> pixels;
    if (!c || !c->stage->capture(c->player, width, height, onlyLuma, pixels)) return nullptr;
    jbyteArray out = env->NewByteArray(static_cast<jsize>(pixels.size()));
    if (out) env->SetByteArrayRegion(out, 0, static_cast<jsize>(pixels.size()), reinterpret_cast<const jbyte*>(pixels.data()));
    return out;
}

JNIEXPORT jbyteArray FN(playerCapture)(JNIEnv* env, jclass, jlong h, jint width, jint height) { return captured(env, h, width, height, false); }
JNIEXPORT jbyteArray FN(playerLuma)(JNIEnv* env, jclass, jlong h, jint width, jint height) { return captured(env, h, width, height, true); }

JNIEXPORT jlongArray FN(playerNumbers)(JNIEnv* env, jclass, jlong h) {
    const auto c = channels().find(h);
    if (!c) return longs(env, {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
    Player& p = *c->player;
    Player::Numbers& n = p.numbers;
    return longs(env, {n.width, n.height, n.pixelNum, n.pixelDen, n.hardware, n.shown, n.late, n.missing, n.decoded, n.errors, n.shownUs, n.audioRate, n.audioChannels,
                       n.interlaced, p.bufferedUs(), p.queuedBytes(), p.positionUs(), n.fields, p.starvedMs(), n.playedFrames, n.toneMapped, n.upscaled});
}

// ---- Os contentores que o núcleo partilhado não lê ----

JNIEXPORT jlong FN(demuxOpen)(JNIEnv* env, jclass, jobject source, jboolean seekable) {
    auto d = std::make_unique<Demux>(std::make_unique<KotlinSource>(env, source), seekable);
    return d->open() ? static_cast<jlong>(reinterpret_cast<intptr_t>(d.release())) : 0;
}

JNIEXPORT void FN(demuxClose)(JNIEnv*, jclass, jlong h) { delete &demuxOf(h); }
JNIEXPORT jboolean FN(demuxSeek)(JNIEnv*, jclass, jlong h, jlong us) { return demuxOf(h).seek(us); }
JNIEXPORT jint FN(demuxStreams)(JNIEnv*, jclass, jlong h) { return static_cast<jint>(demuxOf(h).format()->nb_streams); }
JNIEXPORT jbyteArray FN(demuxContainer)(JNIEnv* env, jclass, jlong h) { return text(env, demuxOf(h).format()->iformat->name); }

/** Uma faixa em números (a ordem é a de GoatNative.StreamInfo). */
JNIEXPORT jlongArray FN(demuxStream)(JNIEnv* env, jclass, jlong h, jint i) {
    AVFormatContext* f = demuxOf(h).format();
    AVStream* s = f->streams[i];
    const AVCodecParameters* p = s->codecpar;
    const AVRational sar = av_guess_sample_aspect_ratio(f, s, nullptr);
    const AVRational fps = av_guess_frame_rate(f, s, nullptr);
    const AVPixFmtDescriptor* d = p->codec_type == AVMEDIA_TYPE_VIDEO ? av_pix_fmt_desc_get(static_cast<AVPixelFormat>(p->format)) : nullptr;
    return longs(env, {s->discard == AVDISCARD_ALL ? -1 : p->codec_type, p->codec_id, p->width, p->height, sar.num, sar.den, fps.num, fps.den, p->sample_rate,
                       p->ch_layout.nb_channels, s->disposition, p->color_primaries, p->color_trc, p->color_space, p->color_range, d ? d->comp[0].depth : 8,
                       avcodec_find_decoder(p->codec_id) != nullptr});
}

/** [what]: 0 o nome do codec, 1 a língua, 2 o título, 3 os dados do início (o extradata). */
JNIEXPORT jbyteArray FN(demuxText)(JNIEnv* env, jclass, jlong h, jint i, jint what) {
    AVStream* s = demuxOf(h).format()->streams[i];
    if (what == 0) return text(env, avcodec_get_name(s->codecpar->codec_id));
    if (what == 3) {
        jbyteArray out = env->NewByteArray(s->codecpar->extradata_size);
        if (out && s->codecpar->extradata_size > 0) env->SetByteArrayRegion(out, 0, s->codecpar->extradata_size, reinterpret_cast<const jbyte*>(s->codecpar->extradata));
        return out;
    }
    const AVDictionaryEntry* e = av_dict_get(s->metadata, what == 1 ? "language" : "title", nullptr, 0);
    return e ? text(env, e->value) : nullptr;
}

/** A unidade seguinte; [meta]: a faixa (−1 acabou, −2 falhou), o tempo (µs, ou Long.MIN_VALUE), a duração e se é uma imagem-chave. */
JNIEXPORT jbyteArray FN(demuxRead)(JNIEnv* env, jclass, jlong h, jlongArray meta) {
    Demux& d = demuxOf(h);
    const Demux::Packet p = d.read();
    const jlong m[4] = {p.stream, p.pts, p.duration, p.key};
    env->SetLongArrayRegion(meta, 0, 4, m);
    if (p.stream < 0) return nullptr;
    jbyteArray out = env->NewByteArray(d.data()->size);
    if (out) env->SetByteArrayRegion(out, 0, d.data()->size, reinterpret_cast<const jbyte*>(d.data()->data));
    return out;
}

/** O canal passa a este formato: o da faixa [i] do contentor, com tudo o que ele diz dela. */
JNIEXPORT void FN(playerStreamFormat)(JNIEnv*, jclass, jlong h, jlong demux, jint i) { with(h, [&](Player& p) { p.format(demuxOf(demux).parameters(i)); }); }

}  // extern "C"
