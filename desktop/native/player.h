// Um canal a dar: recebe do Kotlin as imagens e o som ainda comprimidos (já separados pelo núcleo partilhado),
// descodifica-os (o vídeo na placa gráfica), toca o som e diz ao palco que imagem mostrar em cada instante. O som é o
// relógio, como no Android e na Apple; sem som, é o do sistema.
#pragma once
#include "goat.h"

class Stage;
struct IAudioClient;
struct IAudioRenderClient;
struct IAudioClock;

class Player {
  public:
    /** Para "Informação do stream", para o buffer e para os testes. */
    struct Numbers {
        std::atomic<int64_t> width{0}, height{0}, pixelNum{1}, pixelDen{1};
        std::atomic<int64_t> hardware{0};
        /** Imagens mostradas, saltadas por virem atrasadas, e vezes que não havia a seguinte à hora dela. */
        std::atomic<int64_t> shown{0}, late{0}, missing{0};
        std::atomic<int64_t> decoded{0}, errors{0};
        std::atomic<int64_t> shownUs{NO_TIME};
        std::atomic<int64_t> audioRate{0}, audioChannels{0};
        std::atomic<int64_t> interlaced{0};
        /** 1 se as imagens que se mostram agora são campos desentrelaçados. */
        std::atomic<int64_t> fields{0};
    };

    Player(Stage& stage, bool hasVideo, bool hasAudio);
    ~Player();
    void start();
    void close();

    /** O formato do vídeo que vem a seguir (muda a meio se o canal mudar). */
    void videoFormat(AVCodecID codec, const uint8_t* extra, int size);
    void video(const uint8_t* data, int size, int64_t pts, bool key);
    void audioFormat(AVCodecID codec, int rate, int channels, const uint8_t* extra, int size);
    void audio(const uint8_t* data, int size, int64_t pts);
    /** Larga o que está à espera (outro ponto do canal, outra faixa de som). */
    void flush(bool soundOnly);
    void pause(bool on);
    void volume(float level);

    /** Quanto vídeo (ou som, sem vídeo) já chegou e ainda não se viu, em µs, e os bytes à espera. */
    int64_t bufferedUs();
    int64_t queuedBytes() const { return videoBytes.load(); }
    /** O tempo do canal que se está a ver/ouvir agora, ou NO_TIME antes de começar. */
    int64_t positionUs() { return clockAt(nowUs()); }

    // ---- Só para a thread do palco ----

    /** Uma imagem já na placa: o brilho e a cor, cada um na sua textura. */
    struct Texture {
        Com<ID3D11Texture2D> luma, chroma;
        Com<ID3D11ShaderResourceView> lumaView, chromaView;
        /** Só nas que se desenham aqui (as desentrelaçadas). */
        Com<ID3D11RenderTargetView> lumaTarget, chromaTarget;
        int width = 0, height = 0;
        DXGI_FORMAT format = DXGI_FORMAT_UNKNOWN;
        bool software = false;
        AVColorSpace space = AVCOL_SPC_UNSPECIFIED;
        AVColorRange range = AVCOL_RANGE_UNSPECIFIED;
        AVColorTransferCharacteristic transfer = AVCOL_TRC_UNSPECIFIED;
        float aspect = 16.f / 9;
        int64_t pts = 0;
        bool interlaced = false, topFirst = true;
    };

    /** Escolhe a imagem para o refrescamento que se vê em [target] (o ecrã refresca de [period] em [period]); true se mudou. */
    bool advance(double target, double period);
    const Texture* texture() const { return shown; }

    /** O que fazer a um canal entrelaçado (media/Deinterlacing, no núcleo partilhado): 0 nada, 1 cada campo uma imagem, 2 os dois misturados. */
    void deinterlace(int mode) { deinterlacing = mode; }

    Numbers numbers;

  private:
    struct Packet {
        std::vector<uint8_t> data;
        int64_t pts = NO_TIME;
        bool key = false;
        /** Em vez de dados: passa a este formato. */
        bool format = false;
        AVCodecID codec = AV_CODEC_ID_NONE;
        int rate = 0, channels = 0;
        int generation = 0;
    };
    struct Picture {
        AVFrame* frame = nullptr;
        int64_t pts = 0;
    };
    struct Sound {
        std::vector<float> samples;
        size_t at = 0;
        int64_t pts = 0;
    };

    void videoLoop();
    void openVideo(const Packet& p, bool software);
    void closeVideo();
    void decodeVideo(const Packet& p);
    void takePictures(int generation);
    std::unique_ptr<Texture> upload(AVFrame* frame, int64_t pts);
    bool allocate(Texture& t, int width, int height, DXGI_FORMAT format, bool software, bool drawn);
    void bringNear();
    void prepare();
    int64_t halfFrame() const;

    void audioLoop();
    bool openOutput();
    void closeOutput();
    void openAudio(const Packet& p);
    bool decodeAudio();
    void fillOutput();
    void readClock();
    bool ready();
    int64_t clockAt(double when);

    Stage& stage;
    const bool hasVideo, hasAudio;
    std::atomic<bool> running{true};
    std::thread videoThread, audioThread;

    // As filas do que ainda está comprimido.
    std::mutex videoLock;
    std::condition_variable videoMore;
    std::deque<Packet> videoPackets;
    std::atomic<int64_t> videoBytes{0};
    std::atomic<int64_t> lastVideoPts{NO_TIME}, lastAudioPts{NO_TIME};
    std::atomic<int> generation{0};

    // As imagens descodificadas, à espera da hora.
    std::mutex pictureLock;
    std::condition_variable pictureRoom;
    std::deque<Picture> pictures;
    std::atomic<int64_t> firstPicture{NO_TIME};

    AVCodecContext* decoder = nullptr;
    AVCodecID videoCodec = AV_CODEC_ID_NONE;
    std::vector<uint8_t> videoExtra;
    bool softwareOnly = false;
    int hardwareFailures = 0;
    SwsContext* scaler = nullptr;

    // Só a thread do palco. Uma imagem entrelaçada desenha-se com a anterior e a seguinte à vista: [around] tem as três
    // ([at] é a que se mostra), e [field] diz qual dos dois campos dela.
    std::deque<std::unique_ptr<Texture>> around;
    std::vector<std::unique_ptr<Texture>> spare;
    size_t at = 0;
    int field = 0;
    Texture woven;
    const Texture* shown = nullptr;
    int nearGeneration = 0;
    bool fresh = true;
    int64_t missedAt = NO_TIME;
    int64_t frameUs = 40'000;
    std::atomic<int> deinterlacing{1};

    // O som.
    std::mutex audioLock;
    std::deque<Packet> audioPackets;
    HANDLE audioWake = nullptr;
    AVCodecContext* audioDecoder = nullptr;
    SwrContext* resampler = nullptr;
    AVChannelLayout resamplerLayout{};
    int resamplerRate = 0;
    AVSampleFormat resamplerFormat = AV_SAMPLE_FMT_NONE;
    std::deque<Sound> sounds;
    size_t soundFrames = 0;
    Com<IAudioClient> client;
    Com<IAudioRenderClient> render;
    Com<IAudioClock> deviceClock;
    UINT64 clockFrequency = 0;
    UINT32 outputFrames = 0;
    int outputRate = 48000, outputChannels = 2;
    bool outputStarted = false;
    double outputRetryAt = 0;
    int64_t writtenFrames = 0;
    int64_t writtenPts = NO_TIME;
    std::atomic<float> gain{1};
    float gainNow = 0;
    std::atomic<bool> paused{false};
    double createdAt = nowUs();

    // O relógio: a [clockMedia] no instante [clockTime]; nunca passa do que já foi para a placa de som.
    std::mutex clockLock;
    int64_t clockMedia = NO_TIME;
    double clockTime = 0;
    int64_t clockLimit = INT64_MAX;
    bool clockRunning = false;
};
