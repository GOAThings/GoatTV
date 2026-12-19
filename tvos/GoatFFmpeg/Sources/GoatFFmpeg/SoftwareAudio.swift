import AetherLibavcodec
import AetherLibavutil
import AVFoundation
import CoreMedia
import Foundation
import GoatCore

/// O som do GoatCore descodificado pela app (o FFmpeg que ela já traz para o MPEG-2), quando o leitor de som da Apple
/// não o toca: ele recebe o som comprimido, e um bloco de que não gosta põe-no em falha de vez. O FFmpeg salta os
/// blocos estragados e segue; ao leitor só chega PCM.
///
/// Não é seguro entre threads: quem usa chama tudo da mesma fila.
public final class SoftwareAudio {
    private var codec: UnsafeMutablePointer<AVCodecContext>?
    private var packet: UnsafeMutablePointer<AVPacket>?
    private var frame: UnsafeMutablePointer<AVFrame>?
    private var source: CMFormatDescription?
    private var output: AVAudioFormat?
    /// Blocos seguidos sem sair som nenhum.
    private var silent = 0
    /// Onde acabou o último bloco.
    private var next: CMTime?
    private static let maxSilent = 100

    /// O som comprimido do MediaPipeline: o descodificador abre-se pelo formato dos blocos.
    public init() {
        packet = av_packet_alloc()
        frame = av_frame_alloc()
    }

    /// Uma faixa que o FFmpeg separou (ver FFmpegInput).
    public convenience init(stream: FFmpegStream) {
        self.init()
        open(stream.parameters.pointee.codec_id) { avcodec_parameters_to_context($0, stream.parameters) }
    }

    deinit {
        avcodec_free_context(&codec)
        av_packet_free(&packet)
        av_frame_free(&frame)
    }

    /// O bloco comprimido [b] em PCM (vazio enquanto não sai nada); nil se este som também aqui não se descodifica.
    public func decode(_ b: CMSampleBuffer) -> [CMSampleBuffer]? {
        guard let fd = CMSampleBufferGetFormatDescription(b) else { return [] }
        if source.map({ !CFEqual($0, fd) }) ?? true {
            source = fd
            silent = 0
            open(fd)
        }
        guard codec != nil else { return nil }
        guard let block = CMSampleBufferGetDataBuffer(b) else { return [] }
        var data = Data(count: CMBlockBufferGetDataLength(block))
        let copied = data.withUnsafeMutableBytes { raw in
            raw.baseAddress.map { CMBlockBufferCopyDataBytes(block, atOffset: 0, dataLength: raw.count, destination: $0) } ?? -1
        }
        return copied == noErr ? decode(data, time: CMSampleBufferGetPresentationTimeStamp(b)) : []
    }

    /// O mesmo, com os bytes de um pacote e o tempo dele.
    public func decode(_ data: Data, time start: CMTime) -> [CMSampleBuffer]? {
        guard let codec, let packet, let frame else { return nil }
        guard !data.isEmpty, av_new_packet(packet, Int32(data.count)) >= 0 else { return [] }
        data.copyBytes(to: packet.pointee.data, count: data.count)
        let sent = avcodec_send_packet(codec, packet)
        av_packet_unref(packet)
        var out: [CMSampleBuffer] = []
        // Os tempos de um contentor são arredondados: um bloco a menos de 40 ms do fim do anterior segue-o sem buraco.
        var time = start
        if let next, start.isValid, abs((start - next).seconds) < 0.04 { time = next }
        if sent >= 0 {
            while avcodec_receive_frame(codec, frame) >= 0 {
                if let pcm = interleaved(frame), let s = AudioLeveling.sampleBuffer(pcm, time: time) {
                    out.append(s)
                    time = time + CMTime(value: CMTimeValue(pcm.frameLength), timescale: CMTimeScale(pcm.format.sampleRate))
                    next = time
                }
                av_frame_unref(frame)
            }
        }
        silent = out.isEmpty ? silent + 1 : 0
        return silent >= Self.maxSilent ? nil : out
    }

    /// Outra faixa ou um salto: o que estava no descodificador já não serve.
    public func reset() {
        if let codec { avcodec_flush_buffers(codec) }
        silent = 0
        next = nil
    }

    private func open(_ fd: CMFormatDescription) {
        avcodec_free_context(&codec)
        guard let asbd = CMAudioFormatDescriptionGetStreamBasicDescription(fd)?.pointee, let id = Self.codecId(asbd.mFormatID) else { return }
        open(id) { ctx in
            ctx.pointee.sample_rate = Int32(asbd.mSampleRate)
            // A configuração do AAC (o AudioSpecificConfig); os outros dizem tudo em cada bloco.
            var size = 0
            if let cookie = CMAudioFormatDescriptionGetMagicCookie(fd, sizeOut: &size), size > 0,
               let extra = av_mallocz(size + Int(AV_INPUT_BUFFER_PADDING_SIZE)) {
                memcpy(extra, cookie, size)
                ctx.pointee.extradata = extra.assumingMemoryBound(to: UInt8.self)
                ctx.pointee.extradata_size = Int32(size)
            }
        }
    }

    private func open(_ id: AVCodecID, setUp: (UnsafeMutablePointer<AVCodecContext>) -> Void) {
        guard let decoder = avcodec_find_decoder(id), let ctx = avcodec_alloc_context3(decoder) else { return }
        setUp(ctx)
        ctx.pointee.pkt_timebase = AVRational(num: 1, den: 90_000)
        var c: UnsafeMutablePointer<AVCodecContext>? = ctx
        guard avcodec_open2(ctx, decoder, nil) >= 0 else {
            avcodec_free_context(&c)
            return
        }
        codec = ctx
    }

    private static func codecId(_ format: AudioFormatID) -> AVCodecID? {
        switch format {
        case kAudioFormatMPEG4AAC: return AV_CODEC_ID_AAC
        case kAudioFormatAC3: return AV_CODEC_ID_AC3
        case kAudioFormatEnhancedAC3: return AV_CODEC_ID_EAC3
        case kAudioFormatMPEGLayer1, kAudioFormatMPEGLayer2: return AV_CODEC_ID_MP2
        case kAudioFormatMPEGLayer3: return AV_CODEC_ID_MP3
        default: return nil
        }
    }

    /// A imagem de som do FFmpeg em PCM float intercalado, com os canais pela ordem do Android (ver AudioLeveling.layout).
    /// Uma disposição que não se conhece (4 ou 7 canais) fica com os dois da frente.
    private func interleaved(_ frame: UnsafeMutablePointer<AVFrame>) -> AVAudioPCMBuffer? {
        let f = frame.pointee
        let inputs = Int(f.ch_layout.nb_channels), samples = Int(f.nb_samples), rate = Double(f.sample_rate)
        guard inputs > 0, samples > 0, rate > 0, let planes = f.extended_data else { return nil }
        let layout = AudioLeveling.layout(channels: inputs)
        // No 7.1 o FFmpeg dá os de trás antes dos do lado; o leitor espera os do lado primeiro.
        let order = inputs == 8 ? [0, 1, 2, 3, 6, 7, 4, 5] : Array(0..<(inputs <= 2 || layout != nil ? inputs : 2))
        if output?.sampleRate != rate || output.map({ Int($0.channelCount) }) != order.count {
            output = order.count > 2
                ? layout.map { AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: rate, interleaved: true, channelLayout: $0) }
                : AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: rate, channels: AVAudioChannelCount(order.count), interleaved: true)
        }
        guard let output, let buffer = AVAudioPCMBuffer(pcmFormat: output, frameCapacity: AVAudioFrameCount(samples)),
              let target = buffer.floatChannelData?[0] else { return nil }
        buffer.frameLength = AVAudioFrameCount(samples)
        let format = AVSampleFormat(f.format)
        let planar = av_sample_fmt_is_planar(format) != 0
        let packed = av_get_packed_sample_fmt(format)
        func copy<T>(_ type: T.Type, _ value: (T) -> Float) -> Bool {
            for (to, from) in order.enumerated() {
                guard let plane = planes[planar ? from : 0] else { return false }
                let start = planar ? 0 : from, step = planar ? 1 : inputs
                plane.withMemoryRebound(to: T.self, capacity: samples * step) { p in
                    for i in 0..<samples { target[i * order.count + to] = value(p[start + i * step]) }
                }
            }
            return true
        }
        let copied: Bool
        switch packed {
        case AV_SAMPLE_FMT_FLT: copied = copy(Float.self) { $0 }
        case AV_SAMPLE_FMT_DBL: copied = copy(Double.self) { Float($0) }
        case AV_SAMPLE_FMT_S16: copied = copy(Int16.self) { Float($0) / 32_768 }
        case AV_SAMPLE_FMT_S32: copied = copy(Int32.self) { Float($0) / 2_147_483_648 }
        case AV_SAMPLE_FMT_U8: copied = copy(UInt8.self) { (Float($0) - 128) / 128 }
        default: copied = false
        }
        guard copied else { return nil }
        return buffer
    }
}
