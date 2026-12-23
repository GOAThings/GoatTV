// A porta entre o Kotlin (ver player/GoatNative.kt) e as partes nativas. Cada "Long" do Kotlin é um shared_ptr daqui.
#include <jni.h>

#include "chrome.h"
#include "player.h"
#include "stage.h"

#include <audioclient.h>
#include <shlobj.h>
#include <wincrypt.h>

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
        static Teller teller;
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

StageRef& stageOf(jlong h) { return *reinterpret_cast<StageRef*>(static_cast<intptr_t>(h)); }
Player& playerOf(jlong h) { return *reinterpret_cast<Channel*>(static_cast<intptr_t>(h))->player; }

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

}  // namespace

extern "C" {

JNIEXPORT jlong FN(stageCreate)(JNIEnv*, jclass, jlong window, jboolean silent) {
    StageRef s = Stage::create(reinterpret_cast<HWND>(static_cast<intptr_t>(window)), silent);
    return s ? static_cast<jlong>(reinterpret_cast<intptr_t>(new StageRef(std::move(s)))) : 0;
}

JNIEXPORT void FN(stageDestroy)(JNIEnv*, jclass, jlong h) {
    auto* s = reinterpret_cast<StageRef*>(static_cast<intptr_t>(h));
    (*s)->close();
    delete s;
}

/** [rects]: por cada canal, x, y, largura, altura (em píxeis da janela), opacidade e como encaixa. */
JNIEXPORT void FN(stageLayout)(JNIEnv* env, jclass, jlong h, jlongArray players, jfloatArray rects) {
    const jsize n = env->GetArrayLength(players);
    std::vector<jlong> p(static_cast<size_t>(n));
    std::vector<jfloat> r(static_cast<size_t>(n) * 6);
    env->GetLongArrayRegion(players, 0, n, p.data());
    env->GetFloatArrayRegion(rects, 0, n * 6, r.data());
    std::vector<Tile> tiles(static_cast<size_t>(n));
    for (size_t i = 0; i < tiles.size(); i++) {
        const float* v = &r[i * 6];
        Tile& t = tiles[i];
        if (p[i]) t.player = reinterpret_cast<Channel*>(static_cast<intptr_t>(p[i]))->player;
        t.x = v[0];
        t.y = v[1];
        t.w = v[2];
        t.h = v[3];
        t.alpha = v[4];
        t.fit = static_cast<int>(v[5]);
    }
    stageOf(h)->layout(std::move(tiles));
}

JNIEXPORT void FN(stageVolume)(JNIEnv*, jclass, jlong h, jfloat level) { stageOf(h)->volume(level); }

JNIEXPORT void FN(stageBackground)(JNIEnv*, jclass, jlong h, jint rgb) { stageOf(h)->background(static_cast<uint32_t>(rgb)); }

JNIEXPORT jlongArray FN(stageNumbers)(JNIEnv* env, jclass, jlong h) {
    Stage::Numbers& n = stageOf(h)->numbers;
    return longs(env, {n.presents, n.gaps[0], n.gaps[1], n.gaps[2], n.gaps[3], n.refreshMilliHz, n.width, n.height, n.drawUs, n.worstDrawUs.exchange(0)});
}

/** A imagem do palco em BGRA; o tamanho vem em [size]. */
JNIEXPORT jbyteArray FN(stagePicture)(JNIEnv* env, jclass, jlong h, jintArray size) {
    std::vector<uint8_t> pixels;
    int wh[2] = {0, 0};
    if (!stageOf(h)->picture(pixels, wh[0], wh[1])) return nullptr;
    const jint s[2] = {wh[0], wh[1]};
    env->SetIntArrayRegion(size, 0, 2, s);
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

/** [small]: x, y, largura e altura da janela pequena; lê-se ao entrar nela e escreve-se ao sair. */
JNIEXPORT void FN(chromeMode)(JNIEnv* env, jclass, jlong h, jint mode, jintArray small) {
    jint at[4];
    env->GetIntArrayRegion(small, 0, 4, at);
    RECT r{at[0], at[1], at[0] + at[2], at[1] + at[3]};
    reinterpret_cast<Chrome*>(static_cast<intptr_t>(h))->mode(static_cast<Chrome::Mode>(mode), r);
    const jint after[4] = {r.left, r.top, r.right - r.left, r.bottom - r.top};
    env->SetIntArrayRegion(small, 0, 4, after);
}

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
    auto* c = new Channel{stageOf(stage), nullptr};
    const auto handle = static_cast<jlong>(reinterpret_cast<intptr_t>(c));
    auto listener = std::make_unique<Listener>();
    listener->handle = handle;
    c->player = std::make_shared<Player>(*c->stage, Player::Options{video == JNI_TRUE, audio == JNI_TRUE, software == JNI_TRUE, shaped == JNI_TRUE}, std::move(listener));
    c->player->start();
    return handle;
}

JNIEXPORT void FN(playerDestroy)(JNIEnv*, jclass, jlong h) {
    auto* c = reinterpret_cast<Channel*>(static_cast<intptr_t>(h));
    c->player->close();
    delete c;
}

JNIEXPORT void FN(playerVideoFormat)(JNIEnv* env, jclass, jlong h, jint codec, jbyteArray extra) {
    Bytes b(env, extra);
    playerOf(h).videoFormat(static_cast<AVCodecID>(codec), b.data, b.length);
}

JNIEXPORT void FN(playerVideo)(JNIEnv* env, jclass, jlong h, jbyteArray data, jlong pts, jboolean key) {
    Bytes b(env, data);
    playerOf(h).video(b.data, b.length, pts, key);
}

JNIEXPORT void FN(playerAudioFormat)(JNIEnv* env, jclass, jlong h, jint codec, jint rate, jint channels, jbyteArray extra) {
    Bytes b(env, extra);
    playerOf(h).audioFormat(static_cast<AVCodecID>(codec), rate, channels, b.data, b.length);
}

JNIEXPORT void FN(playerAudio)(JNIEnv* env, jclass, jlong h, jbyteArray data, jlong pts) {
    Bytes b(env, data);
    playerOf(h).audio(b.data, b.length, pts);
}

JNIEXPORT void FN(playerFlush)(JNIEnv*, jclass, jlong h, jboolean soundOnly) { playerOf(h).flush(soundOnly); }
JNIEXPORT void FN(playerPause)(JNIEnv*, jclass, jlong h, jboolean on) { playerOf(h).pause(on); }
JNIEXPORT void FN(playerVolume)(JNIEnv*, jclass, jlong h, jfloat level) { playerOf(h).volume(level); }
JNIEXPORT void FN(playerDeinterlace)(JNIEnv*, jclass, jlong h, jint mode) { playerOf(h).deinterlace(mode); }
JNIEXPORT void FN(playerSpeed)(JNIEnv*, jclass, jlong h, jfloat speed) { playerOf(h).speed(speed); }
JNIEXPORT void FN(playerDelay)(JNIEnv*, jclass, jlong h, jlong us) { playerOf(h).delay(us); }
JNIEXPORT void FN(playerVideoOff)(JNIEnv*, jclass, jlong h, jboolean off) { playerOf(h).videoOff(off); }

JNIEXPORT void FN(playerLook)(JNIEnv* env, jclass, jlong h, jfloatArray look) {
    Player::Look l;
    static_assert(sizeof l == sizeof(jfloat) * 10);
    env->GetFloatArrayRegion(look, 0, 10, reinterpret_cast<jfloat*>(&l));
    playerOf(h).look(l);
}

static jbyteArray captured(JNIEnv* env, jlong h, jint width, jint height, bool onlyLuma) {
    auto* c = reinterpret_cast<Channel*>(static_cast<intptr_t>(h));
    std::vector<uint8_t> pixels;
    if (!c->stage->capture(c->player, width, height, onlyLuma, pixels)) return nullptr;
    jbyteArray out = env->NewByteArray(static_cast<jsize>(pixels.size()));
    if (out) env->SetByteArrayRegion(out, 0, static_cast<jsize>(pixels.size()), reinterpret_cast<const jbyte*>(pixels.data()));
    return out;
}

JNIEXPORT jbyteArray FN(playerCapture)(JNIEnv* env, jclass, jlong h, jint width, jint height) { return captured(env, h, width, height, false); }
JNIEXPORT jbyteArray FN(playerLuma)(JNIEnv* env, jclass, jlong h, jint width, jint height) { return captured(env, h, width, height, true); }

JNIEXPORT jlongArray FN(playerNumbers)(JNIEnv* env, jclass, jlong h) {
    Player& p = playerOf(h);
    Player::Numbers& n = p.numbers;
    return longs(env, {n.width, n.height, n.pixelNum, n.pixelDen, n.hardware, n.shown, n.late, n.missing, n.decoded, n.errors, n.shownUs, n.audioRate, n.audioChannels,
                       n.interlaced, p.bufferedUs(), p.queuedBytes(), p.positionUs(), n.fields, p.starvedMs(), n.playedFrames, n.toneMapped, n.upscaled});
}

}  // extern "C"
