import CoreMedia
import Foundation
import GoatCore
import XCTest
@testable import GoatFFmpeg

/// Um canal curto (2 s a 25 imagens, som a 48 kHz, feitos com o ffmpeg) de cada formato que o núcleo partilhado não lê:
/// o que sai do caminho geral do GoatCore. Um formato novo que apareça num relatório ganha aqui uma amostra.
final class FormatTests: XCTestCase {
    private struct Result {
        var streams: [FFmpegStream] = []
        var packets: [FFmpegPacket] = []
        var end: String?
        var pictures: [CMSampleBuffer] = []
        var seconds = 0.0
    }

    private func bytes(_ name: String) throws -> Data {
        let url = try XCTUnwrap(Bundle.module.url(forResource: name, withExtension: nil, subdirectory: "Fixtures"), name)
        return try Data(contentsOf: url)
    }

    /// Abre os bytes aos bocados, como chegam da rede, e descodifica tudo.
    private func play(_ data: Data) -> Result {
        let queue = DispatchQueue(label: "test")
        let input = FFmpegInput(queue: queue)
        var r = Result()
        let done = expectation(description: "end")
        input.onStreams = { r.streams = $0 }
        input.onPacket = { r.packets.append($0) }
        input.onEnd = {
            r.end = $0
            done.fulfill()
        }
        input.start()
        var at = 0
        while at < data.count {
            let n = min(3_001, data.count - at)
            input.feed(data.subdata(in: at..<at + n))
            at += n
        }
        input.finish()
        wait(for: [done], timeout: 30)
        queue.sync {}
        if let v = r.streams.first(where: { $0.kind == .video }), let decoder = SoftwareVideo(deinterlace: "yadif2x", stream: v) {
            for p in r.packets where p.stream == v.index {
                r.pictures += decoder.decode(CodedVideo(data: p.data, pts: p.pts, dts: p.dts, keyframe: p.keyframe))
            }
        }
        if let a = r.streams.first(where: { $0.kind == .audio }) {
            let decoder = SoftwareAudio(stream: a)
            for p in r.packets where p.stream == a.index {
                for b in decoder.decode(p.data, time: CMTime(value: p.pts, timescale: 90_000)) ?? [] { r.seconds += CMSampleBufferGetDuration(b).seconds }
            }
        }
        return r
    }

    private func check(_ name: String, video: String?, audio: String, line: UInt = #line) throws {
        let r = play(try bytes(name))
        XCTAssertNil(r.end, name, line: line)
        XCTAssertEqual(r.streams.first { $0.kind == .video }?.codec, video, name, line: line)
        XCTAssertEqual(r.streams.first { $0.kind == .audio }?.codec, audio, name, line: line)
        if video != nil {
            // O descodificador guarda umas imagens até ao fim.
            XCTAssertGreaterThanOrEqual(r.pictures.count, 38, name, line: line)
            let times = r.pictures.map { CMSampleBufferGetPresentationTimeStamp($0).seconds }
            XCTAssertEqual(times, times.sorted(), name, line: line)
            let size = r.pictures.first.flatMap(CMSampleBufferGetFormatDescription).map(CMVideoFormatDescriptionGetDimensions)
            XCTAssertEqual(size?.width, 320, name, line: line)
            XCTAssertEqual(size?.height, 180, name, line: line)
        }
        XCTAssertEqual(r.seconds, 2, accuracy: 0.2, name, line: line)
    }

    func testFlv() throws { try check("h264_aac.flv", video: "H264", audio: "AAC") }
    func testMatroskaHevc() throws { try check("hevc_ac3.mkv", video: "HEVC", audio: "AC3") }
    func testWebm() throws { try check("vp9_opus.webm", video: "VP9", audio: "OPUS") }
    func testAv1() throws { try check("av1_flac.mkv", video: "AV1", audio: "FLAC") }
    func testMpeg4Ts() throws { try check("mpeg4_mp2.ts", video: "MPEG4", audio: "MP2") }
    func testDtsTs() throws { try check("h264_dts.ts", video: "H264", audio: "DTS") }
    func testProgramStream() throws { try check("mpeg2_mp2.mpg", video: "MPEG2VIDEO", audio: "MP2") }
    func testAsf() throws { try check("wmv2_wma2.asf", video: "WMV2", audio: "WMAV2") }
    func testAvi() throws { try check("mpeg4_mp3.avi", video: "MPEG4", audio: "MP3") }
    func testOgg() throws { try check("vorbis.ogg", video: nil, audio: "VORBIS") }

    /// O H.264 e o HEVC com a configuração à parte vão para o hardware; os de um TS não a trazem assim.
    func testHardwareFormats() throws {
        XCTAssertNotNil(play(try bytes("h264_aac.flv")).streams.first { $0.kind == .video }?.hardwareFormat)
        XCTAssertNotNil(play(try bytes("hevc_ac3.mkv")).streams.first { $0.kind == .video }?.hardwareFormat)
        XCTAssertNil(play(try bytes("h264_dts.ts")).streams.first { $0.kind == .video }?.hardwareFormat)
    }

    /// O vídeo que o descodificador da Apple recusa passa para o FFmpeg com a configuração do formato dele.
    func testRejectedVideoDecodesFromItsFormat() throws {
        let r = play(try bytes("h264_aac.flv"))
        let v = try XCTUnwrap(r.streams.first { $0.kind == .video })
        let decoder = try XCTUnwrap(SoftwareVideo(deinterlace: "off", format: try XCTUnwrap(v.hardwareFormat)))
        var count = 0
        for p in r.packets where p.stream == v.index {
            count += decoder.decode(CodedVideo(data: p.data, pts: p.pts, dts: p.dts, keyframe: p.keyframe)).count
        }
        XCTAssertGreaterThanOrEqual(count, 38)
    }

    /// Os formatos que o núcleo partilhado entrega ao FFmpeg dizem-se não suportados; os que ele toca, não.
    func testPipelineHandsOver() throws {
        for (name, handed) in [("h264_aac.flv", false), ("vorbis.ogg", true), ("wmv2_wma2.asf", true), ("mpeg2_mp2.mpg", true),
                               ("mpeg4_mp3.avi", true), ("mpeg4_mp2.ts", true), ("h264_dts.ts", true), ("aac51.ts", false)] {
            let pipeline = MediaPipeline()
            var why: String?
            pipeline.onUnsupported = { why = $0 }
            pipeline.feed(try bytes(name))
            pipeline.flush()
            XCTAssertEqual(why != nil, handed, "\(name): \(why ?? "-")")
        }
    }

    /// O som que o leitor da Apple recusa: os blocos do MediaPipeline em PCM, com os canais todos, mesmo com blocos
    /// estragados pelo meio.
    func testPipelineAudioInSoftware() throws {
        let pipeline = MediaPipeline()
        var blocks: [CMSampleBuffer] = []
        pipeline.onAudio = { blocks.append($0) }
        pipeline.feed(try bytes("aac51.ts"))
        pipeline.flush()
        XCTAssertGreaterThan(blocks.count, 80)
        for i in stride(from: 10, to: blocks.count, by: 10) {
            let block = try XCTUnwrap(CMSampleBufferGetDataBuffer(blocks[i]))
            CMBlockBufferFillDataBytes(with: 0x55, blockBuffer: block, offsetIntoDestination: 0, dataLength: CMBlockBufferGetDataLength(block))
        }
        let decoder = SoftwareAudio()
        var seconds = 0.0
        var channels: UInt32 = 0
        for b in blocks {
            for pcm in try XCTUnwrap(decoder.decode(b)) {
                seconds += CMSampleBufferGetDuration(pcm).seconds
                channels = CMSampleBufferGetFormatDescription(pcm).flatMap(CMAudioFormatDescriptionGetStreamBasicDescription)?.pointee.mChannelsPerFrame ?? 0
            }
        }
        XCTAssertEqual(channels, 6)
        XCTAssertGreaterThan(seconds, 1.5)
    }

    /// Um stream com bocados estragados: acaba sem ficar preso e dá o que está bom.
    func testDamagedStream() throws {
        var data = try bytes("mpeg4_mp2.ts")
        for at in stride(from: 20_000, to: data.count - 400, by: 15_000) {
            data.replaceSubrange(at..<at + 400, with: [UInt8](repeating: 0xA5, count: 400))
        }
        let r = play(data)
        XCTAssertNil(r.end)
        XCTAssertGreaterThan(r.pictures.count, 10)
    }

    func testGarbageIsRefused() {
        XCTAssertNotNil(play(Data((0..<300_000).map { UInt8(truncatingIfNeeded: $0 &* 7919 >> 3) })).end)
    }

    /// Fechar a meio não deixa nada preso nem manda mais nada.
    func testStopEndsTheThread() throws {
        let input = FFmpegInput(queue: DispatchQueue(label: "test"))
        let none = expectation(description: "nothing after stop")
        none.isInverted = true
        input.onEnd = { _ in none.fulfill() }
        input.start()
        input.feed(try bytes("h264_aac.flv").prefix(2_000))
        input.stop()
        wait(for: [none], timeout: 0.5)
    }
}
