// Os contentores que o núcleo partilhado não lê (Matroska, AVI, ASF, MP4 inteiro, MPEG-PS…), lidos pelo FFmpeg com os bytes que
// o Kotlin lhe dá: nunca abre ligações nem ficheiros. (No Android é o goatffmpeg.c, com as mesmas regras.)
#pragma once
#include "goat.h"

extern "C" {
#include <libavformat/avformat.h>
#include <libavcodec/bsf.h>
}

class Demux {
  public:
    /** De onde vêm os bytes. */
    class Source {
      public:
        virtual ~Source() = default;
        /** Lê até [size]; 0 acabou, negativo falhou (ou mandaram parar). */
        virtual int read(uint8_t* to, int size) = 0;
        /** Salta para [position], ou com −1 diz o tamanho; −1 se não dá. */
        virtual int64_t seek(int64_t position) = 0;
    };

    struct Packet {
        /** A faixa; −1 acabou, −2 falhou. */
        int stream = -2;
        int64_t pts = AV_NOPTS_VALUE;
        int64_t duration = 0;
        bool key = false;
    };

    Demux(std::unique_ptr<Source> source, bool seekable);
    ~Demux();
    /** false: não é um contentor que se conheça, ou não traz nada que se toque. */
    bool open();
    /** Lê a unidade seguinte; os dados estão em [data] até à próxima leitura. */
    Packet read();
    const AVPacket* data() const { return packet; }
    /** Vai para [us] (a contar do princípio), na imagem-chave antes. */
    bool seek(int64_t us);
    AVFormatContext* format() const { return fmt; }
    /** O formato em que as unidades da faixa [i] saem daqui. */
    const AVCodecParameters* parameters(int i) const { return filters[static_cast<size_t>(i)] ? filters[static_cast<size_t>(i)]->par_out : fmt->streams[i]->codecpar; }

  private:
    static int readBytes(void* self, uint8_t* to, int size);
    static int64_t seekBytes(void* self, int64_t offset, int whence);

    std::unique_ptr<Source> source;
    const bool seekable;
    AVFormatContext* fmt = nullptr;
    AVIOContext* io = nullptr;
    AVPacket* packet = nullptr;
    /** Por faixa: o H.264 e o HEVC dos ficheiros passam à forma dos canais (códigos de início, e os parâmetros nas imagens-chave). */
    std::vector<AVBSFContext*> filters;
    /** O que ainda está dentro de um filtro. */
    AVBSFContext* pending = nullptr;
    int pendingStream = -1;
    int64_t position = 0;
};
