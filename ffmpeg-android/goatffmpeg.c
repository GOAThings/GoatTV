// O FFmpeg da GoatTV no Android para o que nem o Media3 nem o FFmpeg do nextlib tocam: lê um contentor qualquer pelos
// bytes que o Kotlin lhe dá (nunca abre ligações nem ficheiros) e descodifica os formatos antigos (WMV, VC-1, Sorenson,
// RealVideo…). Ver GoatFfmpeg.kt, que é quem chama isto, e build.sh, que o compila.
#include <android/log.h>
#include <android/native_window_jni.h>
#include <jni.h>
#include <string.h>

#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libavutil/imgutils.h>
#include <libavutil/opt.h>
#include <libswresample/swresample.h>
#include <libswscale/swscale.h>

#define FN(name) JNICALL Java_cc_slokker_itv_ui_player_goatcore_GoatFfmpeg_##name
#define IO_SIZE 32768
// Os números à frente dos parâmetros de uma faixa (ver FfmpegParams em GoatFfmpeg.kt); depois vem o extradata.
#define PARAMS 16
#define WINDOW_YV12 0x32315659

static const AVRational MICROS = {1, 1000000};

// ---- Contentores ----

typedef struct {
    AVFormatContext *fmt;
    AVIOContext *io;
    AVPacket *pkt;
    JNIEnv *env;
    jobject source;
    jmethodID read;
    jbyteArray buffer;
} Input;

// O Kotlin guarda a exceção dele e devolve um número: 0 acabou, negativo falhou (ou mandaram parar).
static int read_source(void *opaque, uint8_t *buf, int size) {
    Input *in = opaque;
    if (size > IO_SIZE) size = IO_SIZE;
    jint n = (*in->env)->CallIntMethod(in->env, in->source, in->read, in->buffer, size);
    if ((*in->env)->ExceptionCheck(in->env)) {
        (*in->env)->ExceptionClear(in->env);
        return AVERROR_EXIT;
    }
    if (n == 0) return AVERROR_EOF;
    if (n < 0) return AVERROR_EXIT;
    (*in->env)->GetByteArrayRegion(in->env, in->buffer, 0, n, (jbyte *) buf);
    return n;
}

// Uma lista dentro do stream não abre mais nada (nem ficheiros do aparelho).
static int no_open(AVFormatContext *s, AVIOContext **pb, const char *url, int flags, AVDictionary **options) {
    return AVERROR(EPERM);
}

static void close_input(JNIEnv *env, Input *in) {
    if (!in) return;
    in->env = env;
    avformat_close_input(&in->fmt);
    if (in->io) {
        av_freep(&in->io->buffer);
        avio_context_free(&in->io);
    }
    av_packet_free(&in->pkt);
    if (in->source) (*env)->DeleteGlobalRef(env, in->source);
    if (in->buffer) (*env)->DeleteGlobalRef(env, in->buffer);
    av_free(in);
}

JNIEXPORT jlong FN(inputOpen)(JNIEnv *env, jclass c, jobject source) {
    Input *in = av_mallocz(sizeof(Input));
    if (!in) return 0;
    in->env = env;
    in->source = (*env)->NewGlobalRef(env, source);
    in->read = (*env)->GetMethodID(env, (*env)->GetObjectClass(env, source), "read", "([BI)I");
    jbyteArray local = (*env)->NewByteArray(env, IO_SIZE);
    if (local) in->buffer = (*env)->NewGlobalRef(env, local);
    uint8_t *buf = av_malloc(IO_SIZE);
    in->pkt = av_packet_alloc();
    in->fmt = avformat_alloc_context();
    if (buf) in->io = avio_alloc_context(buf, IO_SIZE, 0, in, read_source, NULL, NULL);
    if (!in->io) av_free(buf);
    if (!in->read || !in->buffer || !in->pkt || !in->fmt || !in->io) goto fail;
    in->fmt->pb = in->io;
    in->fmt->flags |= AVFMT_FLAG_CUSTOM_IO;
    in->fmt->io_open = no_open;
    in->fmt->probesize = 2000000;
    in->fmt->max_analyze_duration = 3 * AV_TIME_BASE;
    if (avformat_open_input(&in->fmt, "", NULL, NULL) < 0) goto fail;
    if (avformat_find_stream_info(in->fmt, NULL) < 0) goto fail;
    for (unsigned i = 0; i < in->fmt->nb_streams; i++) {
        AVStream *s = in->fmt->streams[i];
        int type = s->codecpar->codec_type;
        int wanted = (type == AVMEDIA_TYPE_VIDEO && !(s->disposition & AV_DISPOSITION_ATTACHED_PIC)) || type == AVMEDIA_TYPE_AUDIO;
        if (!wanted) s->discard = AVDISCARD_ALL;
    }
    return (jlong) (intptr_t) in;
fail:
    close_input(env, in);
    return 0;
}

// O nome do contentor, se [head] (o início do stream) é de certeza de um que se lê aqui.
JNIEXPORT jstring FN(probe)(JNIEnv *env, jclass c, jbyteArray head) {
    jsize size = (*env)->GetArrayLength(env, head);
    uint8_t *buf = av_mallocz((size_t) size + AVPROBE_PADDING_SIZE);
    if (!buf) return NULL;
    (*env)->GetByteArrayRegion(env, head, 0, size, (jbyte *) buf);
    AVProbeData data = {.filename = "", .buf = buf, .buf_size = size};
    int score = AVPROBE_SCORE_EXTENSION;
    const AVInputFormat *f = av_probe_input_format2(&data, 1, &score);
    av_free(buf);
    return f ? (*env)->NewStringUTF(env, f->name) : NULL;
}

JNIEXPORT void FN(inputClose)(JNIEnv *env, jclass c, jlong h) { close_input(env, (Input *) (intptr_t) h); }

JNIEXPORT jint FN(inputStreams)(JNIEnv *env, jclass c, jlong h) { return (jint) ((Input *) (intptr_t) h)->fmt->nb_streams; }

JNIEXPORT jstring FN(inputContainer)(JNIEnv *env, jclass c, jlong h) {
    return (*env)->NewStringUTF(env, ((Input *) (intptr_t) h)->fmt->iformat->name);
}

JNIEXPORT jbyteArray FN(inputParams)(JNIEnv *env, jclass c, jlong h, jint i) {
    Input *in = (Input *) (intptr_t) h;
    AVStream *s = in->fmt->streams[i];
    AVCodecParameters *p = s->codecpar;
    AVRational sar = av_guess_sample_aspect_ratio(in->fmt, s, NULL);
    int32_t v[PARAMS] = {
        s->discard == AVDISCARD_ALL ? -1 : p->codec_type, p->codec_id, (int32_t) p->codec_tag, p->width, p->height, sar.num, sar.den,
        p->sample_rate, p->ch_layout.nb_channels, p->block_align, p->bit_rate > INT32_MAX ? INT32_MAX : (int32_t) p->bit_rate,
        p->bits_per_coded_sample, p->profile, (s->disposition & AV_DISPOSITION_DEFAULT) ? 1 : 0, p->format, 0,
    };
    int extra = p->extradata ? p->extradata_size : 0;
    jbyteArray out = (*env)->NewByteArray(env, (jsize) sizeof(v) + extra);
    if (!out) return NULL;
    (*env)->SetByteArrayRegion(env, out, 0, sizeof(v), (const jbyte *) v);
    if (extra) (*env)->SetByteArrayRegion(env, out, sizeof(v), extra, (const jbyte *) p->extradata);
    return out;
}

JNIEXPORT jbyteArray FN(inputLanguage)(JNIEnv *env, jclass c, jlong h, jint i) {
    AVDictionaryEntry *e = av_dict_get(((Input *) (intptr_t) h)->fmt->streams[i]->metadata, "language", NULL, 0);
    if (!e) return NULL;
    // Em bytes: o NewStringUTF aborta a app com texto que não seja UTF-8.
    jsize n = (jsize) strlen(e->value);
    jbyteArray out = (*env)->NewByteArray(env, n);
    if (out) (*env)->SetByteArrayRegion(env, out, 0, n, (const jbyte *) e->value);
    return out;
}

// meta: a faixa (-1 acabou, -2 falhou), o tempo (µs; INT64_MIN = não se sabe) e se é uma imagem-chave.
JNIEXPORT jbyteArray FN(inputPacket)(JNIEnv *env, jclass c, jlong h, jlongArray meta) {
    Input *in = (Input *) (intptr_t) h;
    in->env = env;
    // Uma ligação que caiu e voltou: continua-se a ler.
    in->io->eof_reached = 0;
    in->io->error = 0;
    jlong m[3] = {-2, INT64_MIN, 0};
    jbyteArray out = NULL;
    int skipped = 0;
    for (;;) {
        int r = av_read_frame(in->fmt, in->pkt);
        if (r == AVERROR_EOF) m[0] = -1;
        if (r == AVERROR(EAGAIN) && ++skipped < 1000) continue;
        if (r < 0) break;
        AVStream *s = in->fmt->streams[in->pkt->stream_index];
        if (s->discard == AVDISCARD_ALL || in->pkt->size <= 0) {
            av_packet_unref(in->pkt);
            continue;
        }
        int64_t t = in->pkt->pts != AV_NOPTS_VALUE ? in->pkt->pts : in->pkt->dts;
        m[0] = in->pkt->stream_index;
        if (t != AV_NOPTS_VALUE) m[1] = av_rescale_q(t, s->time_base, MICROS);
        m[2] = (in->pkt->flags & AV_PKT_FLAG_KEY) != 0;
        out = (*env)->NewByteArray(env, in->pkt->size);
        if (out) (*env)->SetByteArrayRegion(env, out, 0, in->pkt->size, (const jbyte *) in->pkt->data);
        av_packet_unref(in->pkt);
        break;
    }
    if (!(*env)->ExceptionCheck(env)) (*env)->SetLongArrayRegion(env, meta, 0, 3, m);
    return out;
}

// ---- Descodificadores ----

typedef struct {
    AVCodecContext *ctx;
    AVPacket *pkt;
    AVFrame *frame;
    struct SwsContext *sws;
    SwrContext *swr;
    AVChannelLayout layout;
    int format, rate;
    // O ecrã não aceita o YV12 (ver frameRender): as imagens vão em RGB.
    int rgb;
} Decoder;

static void close_decoder(Decoder *d) {
    if (!d) return;
    avcodec_free_context(&d->ctx);
    av_packet_free(&d->pkt);
    av_frame_free(&d->frame);
    sws_freeContext(d->sws);
    swr_free(&d->swr);
    av_channel_layout_uninit(&d->layout);
    av_free(d);
}

JNIEXPORT jint FN(codecId)(JNIEnv *env, jclass c, jstring name) {
    const char *n = (*env)->GetStringUTFChars(env, name, NULL);
    if (!n) return 0;
    const AVCodecDescriptor *d = avcodec_descriptor_get_by_name(n);
    (*env)->ReleaseStringUTFChars(env, name, n);
    return d ? (jint) d->id : 0;
}

JNIEXPORT jstring FN(codecName)(JNIEnv *env, jclass c, jint id) { return (*env)->NewStringUTF(env, avcodec_get_name((enum AVCodecID) id)); }

JNIEXPORT jboolean FN(hasDecoder)(JNIEnv *env, jclass c, jint id) { return avcodec_find_decoder((enum AVCodecID) id) != NULL; }

JNIEXPORT jlong FN(decoderOpen)(JNIEnv *env, jclass c, jbyteArray params, jint threads) {
    int32_t v[PARAMS];
    jsize size = (*env)->GetArrayLength(env, params);
    if (size < (jsize) sizeof(v)) return 0;
    (*env)->GetByteArrayRegion(env, params, 0, sizeof(v), (jbyte *) v);
    int extra = size - (int) sizeof(v);
    const AVCodec *codec = avcodec_find_decoder((enum AVCodecID) v[1]);
    Decoder *d = codec ? av_mallocz(sizeof(Decoder)) : NULL;
    if (!d) return 0;
    d->ctx = avcodec_alloc_context3(codec);
    d->pkt = av_packet_alloc();
    d->frame = av_frame_alloc();
    if (!d->ctx || !d->pkt || !d->frame) goto fail;
    d->ctx->codec_tag = (uint32_t) v[2];
    d->ctx->pkt_timebase = MICROS;
    d->ctx->bit_rate = v[10];
    d->ctx->bits_per_coded_sample = v[11];
    if (codec->type == AVMEDIA_TYPE_VIDEO) {
        if (v[3] > 0 && v[4] > 0) {
            d->ctx->width = d->ctx->coded_width = v[3];
            d->ctx->height = d->ctx->coded_height = v[4];
        }
        d->ctx->thread_count = threads;
    } else {
        d->ctx->sample_rate = v[7];
        d->ctx->block_align = v[9];
        if (v[8] > 0) av_channel_layout_default(&d->ctx->ch_layout, v[8]);
    }
    if (extra > 0) {
        d->ctx->extradata = av_mallocz((size_t) extra + AV_INPUT_BUFFER_PADDING_SIZE);
        if (!d->ctx->extradata) goto fail;
        d->ctx->extradata_size = extra;
        (*env)->GetByteArrayRegion(env, params, sizeof(v), extra, (jbyte *) d->ctx->extradata);
    }
    if (avcodec_open2(d->ctx, codec, NULL) < 0) goto fail;
    return (jlong) (intptr_t) d;
fail:
    close_decoder(d);
    return 0;
}

JNIEXPORT void FN(decoderClose)(JNIEnv *env, jclass c, jlong h) { close_decoder((Decoder *) (intptr_t) h); }

JNIEXPORT void FN(decoderFlush)(JNIEnv *env, jclass c, jlong h) { avcodec_flush_buffers(((Decoder *) (intptr_t) h)->ctx); }

// 0 entrou, 1 está cheio (tirar imagens primeiro), negativo não se percebeu.
JNIEXPORT jint FN(decoderSend)(JNIEnv *env, jclass c, jlong h, jbyteArray data, jlong pts, jboolean key) {
    Decoder *d = (Decoder *) (intptr_t) h;
    jsize size = (*env)->GetArrayLength(env, data);
    if (av_new_packet(d->pkt, size) < 0) return -1;
    (*env)->GetByteArrayRegion(env, data, 0, size, (jbyte *) d->pkt->data);
    d->pkt->pts = pts;
    if (key) d->pkt->flags |= AV_PKT_FLAG_KEY;
    int r = avcodec_send_packet(d->ctx, d->pkt);
    av_packet_unref(d->pkt);
    return r == AVERROR(EAGAIN) ? 1 : r < 0 ? -1 : 0;
}

// A próxima imagem (0 = ainda não há): quem a recebe, larga-a (frameFree). meta: largura, altura, tempo, píxeis (n, d).
JNIEXPORT jlong FN(videoFrame)(JNIEnv *env, jclass c, jlong h, jlongArray meta) {
    Decoder *d = (Decoder *) (intptr_t) h;
    AVFrame *f = av_frame_alloc();
    if (!f) return 0;
    if (avcodec_receive_frame(d->ctx, f) < 0) {
        av_frame_free(&f);
        return 0;
    }
    jlong m[5] = {f->width & ~1, f->height & ~1, f->pts != AV_NOPTS_VALUE ? f->pts : INT64_MIN, f->sample_aspect_ratio.num, f->sample_aspect_ratio.den};
    (*env)->SetLongArrayRegion(env, meta, 0, 5, m);
    return (jlong) (intptr_t) f;
}

JNIEXPORT void FN(frameFree)(JNIEnv *env, jclass c, jlong frame) {
    AVFrame *f = (AVFrame *) (intptr_t) frame;
    av_frame_free(&f);
}

static void to_window(Decoder *d, AVFrame *f, int w, int h, enum AVPixelFormat format, uint8_t *dst[4], int lines[4]) {
    int full = f->color_range == AVCOL_RANGE_JPEG || f->format == AV_PIX_FMT_YUVJ420P || f->format == AV_PIX_FMT_YUVJ422P || f->format == AV_PIX_FMT_YUVJ444P;
    if (f->format == format && !full) {
        av_image_copy(dst, lines, (const uint8_t **) f->data, f->linesize, format, w, h);
        return;
    }
    d->sws = sws_getCachedContext(d->sws, w, h, f->format, w, h, format, SWS_BILINEAR, NULL, NULL, NULL);
    if (!d->sws) return;
    const int *table = sws_getCoefficients(h >= 720 ? SWS_CS_ITU709 : SWS_CS_ITU601);
    sws_setColorspaceDetails(d->sws, table, full, table, format == AV_PIX_FMT_RGBA, 0, 1 << 16, 1 << 16);
    sws_scale(d->sws, (const uint8_t *const *) f->data, f->linesize, 0, h, dst, lines);
}

// Desenha em YV12 (o que a GPU converte sem custo); num aparelho que não o dê com linhas que sirvam, em RGB.
JNIEXPORT jboolean FN(frameRender)(JNIEnv *env, jclass c, jlong h, jlong frame, jobject surface) {
    Decoder *d = (Decoder *) (intptr_t) h;
    AVFrame *f = (AVFrame *) (intptr_t) frame;
    int w = f->width & ~1, height = f->height & ~1;
    ANativeWindow *win = ANativeWindow_fromSurface(env, surface);
    if (!win) return JNI_FALSE;
    jboolean ok = JNI_FALSE;
    for (int tries = 0; tries < 2 && !ok; tries++) {
        int format = d->rgb ? WINDOW_FORMAT_RGBX_8888 : WINDOW_YV12;
        ANativeWindow_Buffer b;
        int locked = ANativeWindow_setBuffersGeometry(win, w, height, format) >= 0 && ANativeWindow_lock(win, &b, NULL) >= 0;
        // Uma superfície já largada também não se tranca: isso não é culpa do formato.
        if (!locked && d->rgb) break;
        if (locked && b.bits && b.format == format && b.stride >= w && b.height >= height) {
            if (d->rgb) {
                uint8_t *dst[4] = {b.bits, NULL, NULL, NULL};
                int lines[4] = {b.stride * 4, 0, 0, 0};
                to_window(d, f, w, height, AV_PIX_FMT_RGBA, dst, lines);
            } else {
                // Y, V, U, com as linhas da cor alinhadas a 16.
                int chroma = FFALIGN(b.stride / 2, 16);
                uint8_t *y = b.bits, *v = y + b.stride * b.height, *u = v + chroma * (b.height / 2);
                uint8_t *dst[4] = {y, u, v, NULL};
                int lines[4] = {b.stride, chroma, chroma, 0};
                to_window(d, f, w, height, AV_PIX_FMT_YUV420P, dst, lines);
            }
            ok = JNI_TRUE;
        } else if (!d->rgb) {
            __android_log_print(ANDROID_LOG_INFO, "GoatCore", "ffmpeg: no YV12 window (locked %d, format %d, %dx%d, stride %d), RGB instead",
                                locked, locked ? b.format : 0, locked ? b.width : 0, locked ? b.height : 0, locked ? b.stride : 0);
            d->rgb = 1;
        }
        if (locked) ANativeWindow_unlockAndPost(win);
    }
    ANativeWindow_release(win);
    return ok;
}

// O próximo som já descodificado, em 16 bits intercalados, ou null. meta: frequência e canais.
JNIEXPORT jbyteArray FN(audioFrame)(JNIEnv *env, jclass c, jlong h, jlongArray meta) {
    Decoder *d = (Decoder *) (intptr_t) h;
    AVFrame *f = d->frame;
    if (avcodec_receive_frame(d->ctx, f) < 0) return NULL;
    jbyteArray out = NULL;
    if (f->ch_layout.order == AV_CHANNEL_ORDER_UNSPEC) {
        int n = f->ch_layout.nb_channels;
        av_channel_layout_uninit(&f->ch_layout);
        av_channel_layout_default(&f->ch_layout, n);
    }
    if (!d->swr || d->format != f->format || d->rate != f->sample_rate || av_channel_layout_compare(&d->layout, &f->ch_layout)) {
        swr_free(&d->swr);
        if (swr_alloc_set_opts2(&d->swr, &f->ch_layout, AV_SAMPLE_FMT_S16, f->sample_rate, &f->ch_layout, f->format, f->sample_rate, 0, NULL) < 0 ||
            swr_init(d->swr) < 0) {
            swr_free(&d->swr);
            av_frame_unref(f);
            return NULL;
        }
        d->format = f->format;
        d->rate = f->sample_rate;
        av_channel_layout_uninit(&d->layout);
        av_channel_layout_copy(&d->layout, &f->ch_layout);
    }
    int channels = f->ch_layout.nb_channels;
    uint8_t *pcm = av_malloc((size_t) f->nb_samples * channels * 2 + 64);
    if (pcm) {
        int n = swr_convert(d->swr, &pcm, f->nb_samples, (const uint8_t **) f->extended_data, f->nb_samples);
        if (n >= 0) {
            out = (*env)->NewByteArray(env, n * channels * 2);
            if (out) {
                (*env)->SetByteArrayRegion(env, out, 0, n * channels * 2, (const jbyte *) pcm);
                jlong m[2] = {f->sample_rate, channels};
                (*env)->SetLongArrayRegion(env, meta, 0, 2, m);
            }
        }
        av_free(pcm);
    }
    av_frame_unref(f);
    return out;
}

JNIEXPORT jint JNI_OnLoad(JavaVM *vm, void *reserved) {
    av_log_set_level(AV_LOG_QUIET);
    return JNI_VERSION_1_6;
}
