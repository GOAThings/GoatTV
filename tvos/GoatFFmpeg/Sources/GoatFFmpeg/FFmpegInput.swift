import AetherLibavcodec
import AetherLibavformat
import AetherLibavutil
import CoreMedia
import Foundation
import GoatCore

/// Uma faixa de um stream aberto pelo FFmpeg (ver FFmpegInput).
public final class FFmpegStream: @unchecked Sendable {
    /// [text]: legendas em texto (SRT, ASS, WebVTT, as do MP4); as em imagens não saem.
    public enum Kind: Sendable { case video, audio, text }

    public let index: Int
    public let kind: Kind
    /// O nome do formato ("VP9", "DTS", "OPUS"…).
    public let codec: String
    public let language: String?
    public let channels: Int
    public let sampleRate: Int
    /// Legendas para surdos.
    public let hearingImpaired: Bool
    /// O H.264 e o HEVC que o hardware pode descodificar (progressivo, com a configuração à parte); nil = pelo FFmpeg.
    public let hardwareFormat: CMVideoFormatDescription?
    let parameters: UnsafeMutablePointer<AVCodecParameters>

    init?(_ s: UnsafeMutablePointer<AVStream>) {
        guard let from = s.pointee.codecpar, let copy = avcodec_parameters_alloc() else { return nil }
        parameters = copy
        avcodec_parameters_copy(copy, from)
        index = Int(s.pointee.index)
        kind = switch from.pointee.codec_type {
        case AVMEDIA_TYPE_VIDEO: .video
        case AVMEDIA_TYPE_SUBTITLE: .text
        default: .audio
        }
        hearingImpaired = s.pointee.disposition & AV_DISPOSITION_HEARING_IMPAIRED != 0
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

    /// Os formatos de legendas em texto que [text] lê.
    static func isText(_ id: AVCodecID) -> Bool {
        [AV_CODEC_ID_SUBRIP, AV_CODEC_ID_TEXT, AV_CODEC_ID_WEBVTT, AV_CODEC_ID_ASS, AV_CODEC_ID_SSA, AV_CODEC_ID_MOV_TEXT].contains(id)
    }

    /// O texto de um pacote de uma faixa [Kind.text], sem a formatação.
    public func text(_ p: FFmpegPacket) -> String {
        var data = p.data
        let id = parameters.pointee.codec_id
        if id == AV_CODEC_ID_MOV_TEXT {
            // 2 bytes com o tamanho do texto; a formatação vem depois dele.
            guard data.count >= 2 else { return "" }
            let b = [UInt8](data.prefix(2))
            data = Data(data.dropFirst(2).prefix(Int(b[0]) << 8 | Int(b[1])))
        }
        var s = String(decoding: data, as: UTF8.self)
        if id == AV_CODEC_ID_ASS || id == AV_CODEC_ID_SSA {
            // "ordem,camada,estilo,nome,margens (3),efeito,texto"
            let parts = s.split(separator: ",", maxSplits: 8, omittingEmptySubsequences: false)
            s = parts.count == 9 ? String(parts[8]) : s
            s = s.replacingOccurrences(of: "\\N", with: "\n").replacingOccurrences(of: "\\n", with: "\n").replacingOccurrences(of: "\\h", with: " ")
        }
        // As etiquetas do SRT e do WebVTT ("<i>") e as ordens do ASS ("{\an8}").
        s = s.replacingOccurrences(of: "<[^>]*>|\\{\\\\[^}]*\\}", with: "", options: .regularExpression)
        for (from, to) in [("&lt;", "<"), ("&gt;", ">"), ("&nbsp;", " "), ("&amp;", "&"), ("\r", ""), ("\0", "")] { s = s.replacingOccurrences(of: from, with: to) }
        return s.trimmingCharacters(in: .whitespacesAndNewlines)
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
    /// 0 = não diz.
    public let duration: Int64

    public init(stream: Int, data: Data, pts: Int64, dts: Int64, keyframe: Bool, duration: Int64 = 0) {
        self.stream = stream
        self.data = data
        self.pts = pts
        self.dts = dts
        self.keyframe = keyframe
        self.duration = duration
    }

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

/// O caminho geral do GoatCore: os contentores e formatos que o núcleo partilhado não lê (Matroska, MP4 inteiro, AVI, ASF,
/// Ogg, um TS com DTS ou VC-1…) separados pelo FFmpeg. A ligação continua a ser da app: os bytes entram por [feed], ou,
/// num ficheiro, leem-se de um [ByteSource] (um MP4 com o índice no fim só assim se abre). O FFmpeg lê numa thread
/// própria; tudo o que sai chega na [queue].
public final class FFmpegInput: @unchecked Sendable {
    /// Num ficheiro aberto a meio: o tempo do início dele (90 kHz), antes das faixas.
    public var onOrigin: ((Int64) -> Void)?
    /// As faixas de vídeo, de som e de legendas em texto (uma vez, antes dos pacotes).
    public var onStreams: (([FFmpegStream]) -> Void)?
    public var onPacket: ((FFmpegPacket) -> Void)?
    /// O stream acabou (nil), ou porque é que não se abre.
    public var onEnd: ((String?) -> Void)?
    /// As faixas que interessam: as outras nem se leem (de um TS com DTS, o núcleo partilhado toca a imagem).
    public var wants: (FFmpegStream.Kind) -> Bool = { _ in true }
    /// true: já há muito à frente, espera-se.
    public var shouldWait: () -> Bool = { false }

    private let queue: DispatchQueue
    private let lock = NSCondition()
    private var chunks: [Data] = []
    private var offset = 0
    private var ended = false
    private var stopped = false

    /// O ficheiro, quando se pode ler de onde se quiser, e onde se vai nele (só na thread do FFmpeg).
    private let source: ByteSource?
    private var position: Int64 = 0
    private let startMs: Int64
    private var failure: String?

    /// [source]: lê daqui em vez de esperar pelo [feed], a começar em [startMs].
    public init(queue: DispatchQueue, source: ByteSource? = nil, startMs: Int64 = 0) {
        self.queue = queue
        self.source = source
        self.startMs = startMs
    }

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
        source?.close()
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
        if let source {
            guard !isStopped else { return Self.eof }
            do {
                let data = try source.read(at: position, count: size)
                guard !data.isEmpty else { return Self.eof }
                data.copyBytes(to: target, count: data.count)
                position += Int64(data.count)
                return Int32(data.count)
            } catch {
                failure = "\(error)"
                return Self.eof
            }
        }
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

    /// O FFmpeg quer ir para outro ponto do ficheiro ([whence]: do início, daqui, do fim, ou só saber o tamanho).
    private func seek(_ offset: Int64, _ whence: Int32) -> Int64 {
        guard let source else { return -1 }
        // AVSEEK_SIZE; o AVSEEK_FORCE (0x20000) pode vir junto.
        if whence & 0x10000 != 0 { return source.length }
        let target: Int64
        switch whence & 0xFFFF {
        case SEEK_SET: target = offset
        case SEEK_CUR: target = position + offset
        case SEEK_END: target = source.length + offset
        default: return -1
        }
        guard target >= 0 else { return -1 }
        position = target
        return target
    }

    private func emit(_ work: @escaping () -> Void) {
        queue.async { if !self.isStopped { work() } }
    }

    private func run() {
        let why = demux()
        let network = failure
        source?.close()
        emit { self.onEnd?(network ?? why) }
    }

    private func demux() -> String? {
        av_log_set_level(AV_LOG_QUIET)
        guard let buffer = av_malloc(Self.bufferSize) else { return "memory" }
        let opaque = Unmanaged.passUnretained(self).toOpaque()
        var io = avio_alloc_context(buffer.assumingMemoryBound(to: UInt8.self), Int32(Self.bufferSize), 0, opaque, { opaque, target, size in
            guard let opaque, let target else { return -541_478_725 }
            return Unmanaged<FFmpegInput>.fromOpaque(opaque).takeUnretainedValue().read(target, Int(size))
        }, nil, { opaque, offset, whence in
            guard let opaque else { return -1 }
            return Unmanaged<FFmpegInput>.fromOpaque(opaque).takeUnretainedValue().seek(offset, whence)
        })
        guard io != nil else {
            av_free(buffer)
            return "memory"
        }
        defer {
            // O FFmpeg pode ter trocado o buffer: liberta-se o que lá está.
            av_free(io?.pointee.buffer)
            avio_context_free(&io)
        }
        io?.pointee.seekable = source == nil ? 0 : AVIO_SEEKABLE_NORMAL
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
            guard type == AVMEDIA_TYPE_AUDIO || type == AVMEDIA_TYPE_VIDEO && s.pointee.disposition & AV_DISPOSITION_ATTACHED_PIC == 0
                    || type == AVMEDIA_TYPE_SUBTITLE && FFmpegStream.isText(p.pointee.codec_id),
                  let stream = FFmpegStream(s), wants(stream.kind) else {
                s.pointee.discard = AVDISCARD_ALL
                continue
            }
            bases[i] = s.pointee.time_base
            list.append(stream)
        }
        guard list.contains(where: { $0.kind != .text }) else { return "no picture or sound" }
        if source != nil, startMs > 0 {
            // Em microssegundos (AV_TIME_BASE), desde o início do ficheiro.
            let first = opened.pointee.start_time == Int64.min ? 0 : opened.pointee.start_time
            if av_seek_frame(opened, -1, first + startMs * 1000, AVSEEK_FLAG_BACKWARD) >= 0 {
                let origin = first * 9 / 100
                emit { self.onOrigin?(origin) }
            }
        }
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
                                   dts: av_rescale_q(p.dts != Int64.min ? p.dts : at, base, ticks), keyframe: p.flags & AV_PKT_FLAG_KEY != 0,
                                   duration: p.duration > 0 ? av_rescale_q(p.duration, base, ticks) : 0)
            emit { self.onPacket?(out) }
        }
        return nil
    }
}
