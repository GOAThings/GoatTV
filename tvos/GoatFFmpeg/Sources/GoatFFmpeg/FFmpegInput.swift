import AetherLibavcodec
import AetherLibavformat
import AetherLibavutil
import CoreMedia
import Foundation

/// Uma faixa de um stream aberto pelo FFmpeg (ver FFmpegInput).
public final class FFmpegStream: @unchecked Sendable {
    public enum Kind: Sendable { case video, audio }

    public let index: Int
    public let kind: Kind
    /// O nome do formato ("VP9", "DTS", "OPUS"…).
    public let codec: String
    public let language: String?
    public let channels: Int
    public let sampleRate: Int
    /// O H.264 e o HEVC que o hardware pode descodificar (progressivo, com a configuração à parte); nil = pelo FFmpeg.
    public let hardwareFormat: CMVideoFormatDescription?
    let parameters: UnsafeMutablePointer<AVCodecParameters>

    init?(_ s: UnsafeMutablePointer<AVStream>) {
        guard let from = s.pointee.codecpar, let copy = avcodec_parameters_alloc() else { return nil }
        parameters = copy
        avcodec_parameters_copy(copy, from)
        index = Int(s.pointee.index)
        kind = from.pointee.codec_type == AVMEDIA_TYPE_VIDEO ? .video : .audio
        codec = String(cString: avcodec_get_name(from.pointee.codec_id)).uppercased()
        language = av_dict_get(s.pointee.metadata, "language", nil, 0)
            .flatMap { $0.pointee.value }.map { String(cString: $0).lowercased() }.flatMap { $0 == "und" ? nil : $0 }
        channels = Int(from.pointee.ch_layout.nb_channels)
        sampleRate = Int(from.pointee.sample_rate)
        hardwareFormat = Self.hardware(from.pointee)
    }

    deinit {
        var p: UnsafeMutablePointer<AVCodecParameters>? = parameters
        avcodec_parameters_free(&p)
    }

    private static func hardware(_ p: AVCodecParameters) -> CMVideoFormatDescription? {
        let hevc = p.codec_id == AV_CODEC_ID_HEVC
        guard hevc || p.codec_id == AV_CODEC_ID_H264, let extra = p.extradata, p.extradata_size > 8, extra[0] == 1,
              p.field_order == AV_FIELD_UNKNOWN || p.field_order == AV_FIELD_PROGRESSIVE else { return nil }
        let atoms = [(hevc ? "hvcC" : "avcC"): Data(bytes: extra, count: Int(p.extradata_size))]
        let extensions = [kCMFormatDescriptionExtension_SampleDescriptionExtensionAtoms: atoms] as CFDictionary
        var format: CMVideoFormatDescription?
        let status = CMVideoFormatDescriptionCreate(allocator: nil, codecType: hevc ? kCMVideoCodecType_HEVC : kCMVideoCodecType_H264,
                                                    width: p.width, height: p.height, extensions: extensions, formatDescriptionOut: &format)
        return status == noErr ? format : nil
    }
}

/// Um pacote comprimido de uma faixa, com os tempos em 90 kHz.
public struct FFmpegPacket: Sendable {
    public let stream: Int
    public let data: Data
    public let pts: Int64
    public let dts: Int64
    public let keyframe: Bool

    /// O pacote para o descodificador da Apple.
    public func sample(_ format: CMVideoFormatDescription) -> CMSampleBuffer? {
        var block: CMBlockBuffer?
        guard CMBlockBufferCreateWithMemoryBlock(allocator: nil, memoryBlock: nil, blockLength: data.count, blockAllocator: nil,
                                                 customBlockSource: nil, offsetToData: 0, dataLength: data.count, flags: 0,
                                                 blockBufferOut: &block) == noErr, let block else { return nil }
        let copied = data.withUnsafeBytes {
            CMBlockBufferReplaceDataBytes(with: $0.baseAddress!, blockBuffer: block, offsetIntoDestination: 0, dataLength: data.count)
        }
        guard copied == noErr else { return nil }
        var timing = CMSampleTimingInfo(duration: .invalid, presentationTimeStamp: CMTime(value: pts, timescale: 90_000),
                                        decodeTimeStamp: CMTime(value: dts, timescale: 90_000))
        var size = data.count
        var out: CMSampleBuffer?
        guard CMSampleBufferCreateReady(allocator: nil, dataBuffer: block, formatDescription: format, sampleCount: 1,
                                        sampleTimingEntryCount: 1, sampleTimingArray: &timing, sampleSizeEntryCount: 1,
                                        sampleSizeArray: &size, sampleBufferOut: &out) == noErr, let out else { return nil }
        if !keyframe, let list = CMSampleBufferGetSampleAttachmentsArray(out, createIfNecessary: true) as? [NSMutableDictionary] {
            list.first?[kCMSampleAttachmentKey_NotSync] = true
            list.first?[kCMSampleAttachmentKey_DependsOnOthers] = true
        }
        return out
    }
}

/// O caminho geral do GoatCore: os contentores e formatos que o núcleo partilhado não lê (FLV, Matroska, AVI, ASF, Ogg,
/// um TS com DTS ou VC-1…) separados pelo FFmpeg. A ligação continua a ser da app: os bytes entram por [feed]. O FFmpeg
/// lê numa thread própria; tudo o que sai chega na [queue].
public final class FFmpegInput: @unchecked Sendable {
    /// As faixas de vídeo e de som (uma vez, antes dos pacotes).
    public var onStreams: (([FFmpegStream]) -> Void)?
    public var onPacket: ((FFmpegPacket) -> Void)?
    /// O stream acabou (nil), ou porque é que não se abre.
    public var onEnd: ((String?) -> Void)?
    /// true: já há muito à frente, espera-se.
    public var shouldWait: () -> Bool = { false }

    private let queue: DispatchQueue
    private let lock = NSCondition()
    private var chunks: [Data] = []
    private var offset = 0
    private var ended = false
    private var stopped = false

    public init(queue: DispatchQueue) { self.queue = queue }

    public func start() {
        let t = Thread { self.run() }
        t.name = "cc.slokker.goattv.ffmpeg"
        t.stackSize = 2 << 20
        t.qualityOfService = .userInteractive
        t.start()
    }

    public func feed(_ data: Data) {
        guard !data.isEmpty else { return }
        lock.lock()
        chunks.append(data)
        lock.signal()
        lock.unlock()
    }

    /// Não vem mais nada: o que falta lê-se até ao fim.
    public func finish() {
        lock.lock()
        ended = true
        lock.broadcast()
        lock.unlock()
    }

    /// Fecha: não sai mais nada.
    public func stop() {
        lock.lock()
        stopped = true
        chunks = []
        lock.broadcast()
        lock.unlock()
    }

    private var isStopped: Bool {
        lock.lock()
        defer { lock.unlock() }
        return stopped
    }

    /// AVERROR_EOF (a macro não passa para o Swift).
    private static let eof: Int32 = -541_478_725
    private static let bufferSize = 64 * 1024

    /// Espera pelos bytes seguintes (na thread do FFmpeg).
    private func read(_ target: UnsafeMutablePointer<UInt8>, _ size: Int) -> Int32 {
        lock.lock()
        defer { lock.unlock() }
        while chunks.isEmpty, !ended, !stopped { lock.wait() }
        guard !stopped, let first = chunks.first else { return Self.eof }
        let n = min(size, first.count - offset)
        first.copyBytes(to: target, from: (first.startIndex + offset)..<(first.startIndex + offset + n))
        offset += n
        if offset == first.count {
            chunks.removeFirst()
            offset = 0
        }
        return Int32(n)
    }

    private func emit(_ work: @escaping () -> Void) {
        queue.async { if !self.isStopped { work() } }
    }

    private func run() {
        let why = demux()
        emit { self.onEnd?(why) }
    }

    private func demux() -> String? {
        av_log_set_level(AV_LOG_QUIET)
        guard let buffer = av_malloc(Self.bufferSize) else { return "memory" }
        let opaque = Unmanaged.passUnretained(self).toOpaque()
        var io = avio_alloc_context(buffer.assumingMemoryBound(to: UInt8.self), Int32(Self.bufferSize), 0, opaque, { opaque, target, size in
            guard let opaque, let target else { return -541_478_725 }
            return Unmanaged<FFmpegInput>.fromOpaque(opaque).takeUnretainedValue().read(target, Int(size))
        }, nil, nil)
        guard io != nil else {
            av_free(buffer)
            return "memory"
        }
        defer {
            // O FFmpeg pode ter trocado o buffer: liberta-se o que lá está.
            av_free(io?.pointee.buffer)
            avio_context_free(&io)
        }
        io?.pointee.seekable = 0
        var context = avformat_alloc_context()
        guard let c = context else { return "memory" }
        c.pointee.pb = io
        c.pointee.flags |= AVFMT_FLAG_CUSTOM_IO
        // Um direto: não se espera pelos 5 s do costume para saber as faixas.
        c.pointee.probesize = 2_000_000
        c.pointee.max_analyze_duration = 3_000_000
        // Se não abrir, o próprio FFmpeg liberta o contexto.
        guard avformat_open_input(&context, nil, nil, nil) >= 0, let opened = context else { return "container" }
        defer { avformat_close_input(&context) }
        guard avformat_find_stream_info(opened, nil) >= 0 else { return "container" }
        var bases: [Int: AVRational] = [:]
        var list: [FFmpegStream] = []
        for i in 0..<Int(opened.pointee.nb_streams) {
            guard let s = opened.pointee.streams[i], let p = s.pointee.codecpar else { continue }
            let type = p.pointee.codec_type
            // A capa de um ficheiro de som também é uma faixa de vídeo: não conta.
            guard type == AVMEDIA_TYPE_AUDIO || type == AVMEDIA_TYPE_VIDEO && s.pointee.disposition & AV_DISPOSITION_ATTACHED_PIC == 0,
                  let stream = FFmpegStream(s) else {
                s.pointee.discard = AVDISCARD_ALL
                continue
            }
            bases[i] = s.pointee.time_base
            list.append(stream)
        }
        guard !list.isEmpty else { return "no picture or sound" }
        let streams = list
        emit { self.onStreams?(streams) }

        var packet = av_packet_alloc()
        defer { av_packet_free(&packet) }
        guard let packet else { return "memory" }
        let ticks = AVRational(num: 1, den: 90_000)
        while !isStopped {
            if shouldWait() {
                Thread.sleep(forTimeInterval: 0.05)
                continue
            }
            let status = av_read_frame(opened, packet)
            if status < 0 { break }
            defer { av_packet_unref(packet) }
            let p = packet.pointee
            let at = p.pts != Int64.min ? p.pts : p.dts
            guard let base = bases[Int(p.stream_index)], at != Int64.min, let bytes = p.data, p.size > 0 else { continue }
            let out = FFmpegPacket(stream: Int(p.stream_index), data: Data(bytes: bytes, count: Int(p.size)), pts: av_rescale_q(at, base, ticks),
                                   dts: av_rescale_q(p.dts != Int64.min ? p.dts : at, base, ticks), keyframe: p.flags & AV_PKT_FLAG_KEY != 0)
            emit { self.onPacket?(out) }
        }
        return nil
    }
}
