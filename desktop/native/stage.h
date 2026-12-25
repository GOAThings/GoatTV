// O palco: uma janela filha por baixo dos menus onde se veem todos os canais abertos (um a quatro), num só ecrã do
// Direct3D 11. Os menus (Compose) desenham-se por cima, transparentes no sítio de cada vídeo.
#pragma once
#include "goat.h"

#include <algorithm>

#include "player.h"

/** Onde se vê um canal, em píxeis da janela. */
struct Tile {
    std::shared_ptr<Player> player;
    float x = 0, y = 0, w = 0, h = 0;
    float alpha = 1;
    /** 0 = ajustar (barras pretas), 1 = encher (corta), 2 = esticar. */
    int fit = 0;
    /** O quadro inteiro, mesmo com as barras pretas cortadas (para as medir). */
    bool whole = false;
};

class Stage {
  public:
    /** O que se mede para saber se a imagem está fluida. */
    struct Numbers {
        std::atomic<int64_t> presents{0};
        /** Refrescamentos do ecrã entre cada imagem mostrada e a anterior: [1], [2], [3], [4 ou mais]. */
        std::atomic<int64_t> gaps[4]{};
        /** A cadência do ecrã medida (mHz). */
        std::atomic<int64_t> refreshMilliHz{0};
        std::atomic<int64_t> width{0}, height{0};
        /** O tempo a desenhar de cada vez (µs): a média e o pior desde a última leitura. */
        std::atomic<int64_t> drawUs{0}, worstDrawUs{0};
    };

    static std::shared_ptr<Stage> create(HWND parent, bool silent);
    ~Stage();

    void layout(std::vector<Tile> tiles);
    void background(uint32_t rgb);
    /** A imagem que está no ecrã (BGRA), para guardar ou para os testes. */
    bool picture(std::vector<uint8_t>& pixels, int& width, int& height);
    void close();
    bool capture(const std::shared_ptr<Player>& player, int w, int h, bool onlyLuma, std::vector<uint8_t>& pixels);

    /**
     * Desenha em [out] o campo de [now] (o primeiro no tempo, com [first]; as linhas dele são as pares com [parity] 0) com as
     * linhas do outro campo refeitas a partir da imagem de antes e da de depois. Chama-se com a placa já presa.
     */
    void deinterlace(const Player::Texture& before, const Player::Texture& now, const Player::Texture& after, Player::Texture& out, bool first, int parity, int mode);

    ID3D11Device* device() const { return dev.get(); }
    ID3D11DeviceContext* context() const { return ctx.get(); }
    AVBufferRef* decoderDevice() const { return hwDevice; }
    CRITICAL_SECTION& gpu() { return gpuSection; }
    /** O volume da app, por cima do de cada canal (0..1). */
    void volume(float level) { master = std::clamp(level, 0.f, 1.f); }
    float volume() const { return mute ? 0 : master.load(); }

    Numbers numbers;

  private:
    Stage(HWND parent, bool silent);
    bool open();
    bool openDevice();
    bool openShaders();
    bool openWindow();
    bool openSwapChain();
    bool resize(int width, int height);
    void windowLoop();
    void renderLoop();
    void begin(ID3D11RenderTargetView* to, int w, int h);
    void draw(const std::vector<Tile>& tiles);
    void drawTile(const Tile& tile, ID3D11PixelShader* with);
    bool onStage(std::function<void()> work);
    void runJobs();
    void measure();
    double nextVsync(double now);
    void waitVsync();

    HWND parent = nullptr, window = nullptr;
    bool mute = false;
    std::atomic<float> master{1};
    std::thread windowThread, renderThread;
    std::atomic<bool> running{true};
    HANDLE windowReady = nullptr;

    CRITICAL_SECTION gpuSection;
    Com<ID3D11Device> dev;
    Com<ID3D11DeviceContext> ctx;
    AVBufferRef* hwDevice = nullptr;
    Com<IDXGISwapChain2> chain;
    HANDLE frameReady = nullptr;
    Com<ID3D11RenderTargetView> target;
    Com<ID3D11VertexShader> vertex;
    Com<ID3D11PixelShader> pixel, fields, lumaOnly;
    Com<ID3D11Buffer> constants;
    Com<ID3D11SamplerState> sampler;
    Com<ID3D11BlendState> blend;
    int width = 0, height = 0;
    /** O tamanho daquilo onde se está a desenhar. */
    float canvasWidth = 1, canvasHeight = 1;

    struct Job {
        std::function<void()> work;
        bool done = false;
    };
    std::mutex jobLock;
    std::condition_variable jobDone;
    std::deque<std::shared_ptr<Job>> jobs;

    std::mutex layoutLock;
    std::vector<Tile> wanted;
    bool layoutChanged = true;
    std::condition_variable layoutMoved;
    double layoutAt = 0;
    float clear[4] = {0, 0, 0, 1};

    // A imagem pedida por fora ([picture]).
    std::mutex pictureLock;
    std::condition_variable pictureDone;
    bool pictureWanted = false;
    std::vector<uint8_t> pictureData;
    int pictureWidth = 0, pictureHeight = 0;

    // O ritmo do ecrã, medido pelas estatísticas do próprio DXGI.
    double period = 1e6 / 60;
    double vsyncAt = 0;
    double baseTime = 0;
    UINT baseRefresh = 0;
    UINT lastPresentCount = 0, lastPresentRefresh = 0;
};
