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
final class SoftwareAudio {
    private var codec: UnsafeMutablePointer<AVCodecContext>?
    private var packet: UnsafeMutablePointer<AVPacket>?
    private var frame: UnsafeMutablePointer<AVFrame>?
    private var source: CMFormatDescription?
    private var output: AVAudioFormat?
    /// Blocos seguidos sem sair som nenhum.
    private var silent = 0
    private static let maxSilent = 100

    init() {
        packet = av_packet_alloc()
        frame = av_frame_alloc()
    }

    deinit {
        avcodec_free_context(&codec)
        av_packet_free(&packet)
        av_frame_free(&frame)
    }

    /// O bloco comprimido [b] em PCM (vazio enquanto não sai nada); nil se este som também aqui não se descodifica.
    func decode(_ b: CMSampleBuffer) -> [CMSampleBuffer]? {
        guard let fd = CMSampleBufferGetFormatDescription(b) else { return [] }
        if source.map({ !CFEqual($0, fd) }) ?? true {
            source = fd
            silent = 0
            open(fd)
        }
        guard let codec, let packet, let frame else { return nil }
        guard let block = CMSampleBufferGetDataBuffer(b) else { return [] }
        let size = CMBlockBufferGetDataLength(block)
        guard size > 0, av_new_packet(packet, Int32(size)) >= 0 else { return [] }
        let copied = CMBlockBufferCopyDataBytes(block, atOffset: 0, dataLength: size, destination: packet.pointee.data)
        let sent = copied == noErr ? avcodec_send_packet(codec, packet) : -1
        av_packet_unref(packet)
        var out: [CMSampleBuffer] = []
        var time = CMSampleBufferGetPresentationTimeStamp(b)
        if sent >= 0 {
            while avcodec_receive_frame(codec, frame) >= 0 {
                if let pcm = interleaved(frame), let s = AudioLeveling.sampleBuffer(pcm, time: time) {
                    out.append(s)
                    time = time + CMTime(value: CMTimeValue(pcm.frameLength), timescale: CMTimeScale(pcm.format.sampleRate))
                }
                av_frame_unref(frame)
            }
        }
        silent = out.isEmpty ? silent + 1 : 0
        return silent >= Self.maxSilent ? nil : out
    }

    /// Outra faixa ou um salto: o que estava no descodificador já não serve.
    func reset() {
        if let codec { avcodec_flush_buffers(codec) }
        silent = 0
    }

    private func open(_ fd: CMFormatDescription) {
        avcodec_free_context(&codec)
        guard let asbd = CMAudioFormatDescriptionGetStreamBasicDescription(fd)?.pointee, let id = Self.codecId(asbd.mFormatID),
              let decoder = avcodec_find_decoder(id), let ctx = avcodec_alloc_context3(decoder) else { return }
        ctx.pointee.sample_rate = Int32(asbd.mSampleRate)
        // A configuração do AAC (o AudioSpecificConfig); os outros dizem tudo em cada bloco.
        var size = 0
        if let cookie = CMAudioFormatDescriptionGetMagicCookie(fd, sizeOut: &size), size > 0,
           let extra = av_mallocz(size + Int(AV_INPUT_BUFFER_PADDING_SIZE)) {
            memcpy(extra, cookie, size)
            ctx.pointee.extradata = extra.assumingMemoryBound(to: UInt8.self)
            ctx.pointee.extradata_size = Int32(size)
        }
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
        let format = f.format
        let planar = format == AV_SAMPLE_FMT_FLTP.rawValue || format == AV_SAMPLE_FMT_S16P.rawValue
        let float = format == AV_SAMPLE_FMT_FLTP.rawValue || format == AV_SAMPLE_FMT_FLT.rawValue
        guard float || format == AV_SAMPLE_FMT_S16P.rawValue || format == AV_SAMPLE_FMT_S16.rawValue else { return nil }
        for (to, from) in order.enumerated() {
            guard let plane = planes[planar ? from : 0] else { return nil }
            let start = planar ? 0 : from, step = planar ? 1 : inputs
            if float {
                plane.withMemoryRebound(to: Float.self, capacity: samples * step) { p in
                    for i in 0..<samples { target[i * order.count + to] = p[start + i * step] }
                }
            } else {
                plane.withMemoryRebound(to: Int16.self, capacity: samples * step) { p in
                    for i in 0..<samples { target[i * order.count + to] = Float(p[start + i * step]) / 32_768 }
                }
            }
        }
        return buffer
    }
}
