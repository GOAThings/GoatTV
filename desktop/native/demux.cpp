#include "demux.h"

namespace {
constexpr int IO_SIZE = 64 * 1024;
constexpr AVRational MICROS = {1, 1'000'000};

/** Uma lista dentro do stream não abre mais nada (nem ficheiros do computador). */
int openNothing(AVFormatContext*, AVIOContext**, const char*, int, AVDictionary**) { return AVERROR(EPERM); }

/** Vai num ficheiro com os comprimentos à frente de cada parte (avcC, hvcC). */
bool lengthPrefixed(const AVCodecParameters* p) {
    return (p->codec_id == AV_CODEC_ID_H264 || p->codec_id == AV_CODEC_ID_HEVC) && p->extradata_size > 8 && p->extradata[0] == 1;
}
}  // namespace

Demux::Demux(std::unique_ptr<Source> source, bool seekable) : source(std::move(source)), seekable(seekable) {}

Demux::~Demux() {
    for (AVBSFContext*& f : filters) av_bsf_free(&f);
    avformat_close_input(&fmt);
    if (io) {
        av_freep(&io->buffer);
        avio_context_free(&io);
    }
    av_packet_free(&packet);
}

int Demux::readBytes(void* self, uint8_t* to, int size) {
    auto* d = static_cast<Demux*>(self);
    const int n = d->source->read(to, size);
    if (n == 0) return AVERROR_EOF;
    if (n < 0) return AVERROR_EXIT;
    d->position += n;
    return n;
}

int64_t Demux::seekBytes(void* self, int64_t offset, int whence) {
    auto* d = static_cast<Demux*>(self);
    const int64_t size = d->source->seek(-1);
    switch (whence & ~AVSEEK_FORCE) {
        case AVSEEK_SIZE: return size >= 0 ? size : AVERROR(ENOSYS);
        case SEEK_CUR: offset += d->position; break;
        case SEEK_END:
            if (size < 0) return AVERROR(ENOSYS);
            offset += size;
            break;
        default: break;
    }
    if (offset < 0) return AVERROR(EINVAL);
    const int64_t at = d->source->seek(offset);
    if (at < 0) return AVERROR(EIO);
    d->position = at;
    return at;
}

bool Demux::open() {
    auto* buffer = static_cast<uint8_t*>(av_malloc(IO_SIZE));
    io = avio_alloc_context(buffer, IO_SIZE, 0, this, readBytes, nullptr, seekable ? seekBytes : nullptr);
    fmt = avformat_alloc_context();
    packet = av_packet_alloc();
    if (!io || !fmt || !packet) return false;
    io->seekable = seekable ? AVIO_SEEKABLE_NORMAL : 0;
    fmt->pb = io;
    fmt->flags |= AVFMT_FLAG_CUSTOM_IO | AVFMT_FLAG_GENPTS;
    fmt->io_open = openNothing;
    fmt->probesize = 2'000'000;
    fmt->max_analyze_duration = 3 * AV_TIME_BASE;
    // (Se falhar, larga ela o contexto.)
    if (avformat_open_input(&fmt, "", nullptr, nullptr) < 0) return false;
    if (avformat_find_stream_info(fmt, nullptr) < 0) return false;
    filters.assign(fmt->nb_streams, nullptr);
    bool any = false;
    for (unsigned i = 0; i < fmt->nb_streams; i++) {
        AVStream* s = fmt->streams[i];
        const AVMediaType type = s->codecpar->codec_type;
        const bool picture = type == AVMEDIA_TYPE_VIDEO && !(s->disposition & AV_DISPOSITION_ATTACHED_PIC);
        if (!picture && type != AVMEDIA_TYPE_AUDIO && type != AVMEDIA_TYPE_SUBTITLE) {
            s->discard = AVDISCARD_ALL;
            continue;
        }
        any = any || picture || type == AVMEDIA_TYPE_AUDIO;
        if (!lengthPrefixed(s->codecpar)) continue;
        const AVBitStreamFilter* f = av_bsf_get_by_name(s->codecpar->codec_id == AV_CODEC_ID_H264 ? "h264_mp4toannexb" : "hevc_mp4toannexb");
        if (!f || av_bsf_alloc(f, &filters[i]) < 0) continue;
        avcodec_parameters_copy(filters[i]->par_in, s->codecpar);
        filters[i]->time_base_in = s->time_base;
        if (av_bsf_init(filters[i]) < 0) av_bsf_free(&filters[i]);
    }
    return any;
}

Demux::Packet Demux::read() {
    Packet out;
    // Uma ligação que caiu e voltou: continua-se a ler.
    io->eof_reached = 0;
    io->error = 0;
    int again = 0;
    for (;;) {
        av_packet_unref(packet);
        int index = pendingStream;
        if (pending) {
            if (av_bsf_receive_packet(pending, packet) < 0) {
                pending = nullptr;
                continue;
            }
        } else {
            const int r = av_read_frame(fmt, packet);
            if (r == AVERROR(EAGAIN) && ++again < 1000) continue;
            if (r == AVERROR_EOF) out.stream = -1;
            if (r < 0) return out;
            index = packet->stream_index;
            if (index < 0 || index >= static_cast<int>(filters.size()) || fmt->streams[index]->discard == AVDISCARD_ALL || packet->size <= 0) continue;
            if (filters[static_cast<size_t>(index)]) {
                if (av_bsf_send_packet(filters[static_cast<size_t>(index)], packet) < 0) continue;
                pending = filters[static_cast<size_t>(index)];
                pendingStream = index;
                continue;
            }
        }
        const AVRational base = fmt->streams[index]->time_base;
        const int64_t start = fmt->start_time != AV_NOPTS_VALUE ? fmt->start_time : 0;
        const int64_t t = packet->pts != AV_NOPTS_VALUE ? packet->pts : packet->dts;
        out.stream = index;
        if (t != AV_NOPTS_VALUE) out.pts = av_rescale_q(t, base, MICROS) - start;
        out.duration = packet->duration > 0 ? av_rescale_q(packet->duration, base, MICROS) : 0;
        out.key = (packet->flags & AV_PKT_FLAG_KEY) != 0;
        return out;
    }
}

bool Demux::seek(int64_t us) {
    if (!seekable) return false;
    const int64_t start = fmt->start_time != AV_NOPTS_VALUE ? fmt->start_time : 0;
    if (avformat_seek_file(fmt, -1, INT64_MIN, us + start, us + start, 0) < 0) return false;
    for (AVBSFContext* f : filters) if (f) av_bsf_flush(f);
    pending = nullptr;
    return true;
}
