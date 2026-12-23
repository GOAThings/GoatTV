import Compression
import Foundation
import GoatCore

/// Descomprime gzip (guias `.xml.gz`) com o Compression da Apple, que só sabe DEFLATE puro: salta-se o
/// cabeçalho do gzip à mão. Um resultado maior do que [maxOutput] é um guia falhado (nil), sem o guardar todo. Um guia
/// descomprimido são centenas de MB: vai para um ficheiro temporário e lê-se de lá (ver Spool).
enum Gzip {
    static func decompress(_ data: Data, maxOutput: Int = SafeInput.maxGuideBytes) -> Data? {
        decompress(data, maxOutput: maxOutput, sink: nil)
    }

    /// Descomprime sem guardar o resultado: cada bocado sai para [sink] ("Testar esta lista" conta os programas do
    /// guia). true se leu até ao fim (ou até onde o ficheiro deixou).
    static func scan(_ data: Data, maxOutput: Int = SafeInput.maxGuideBytes, sink: @escaping (Data) -> Void) -> Bool {
        decompress(data, maxOutput: maxOutput, sink: sink) != nil
    }

    private static func decompress(_ data: Data, maxOutput: Int, sink: ((Data) -> Void)?) -> Data? {
        data.withUnsafeBytes { decompress($0.bindMemory(to: UInt8.self), maxOutput: maxOutput, sink: sink) }
    }

    private static func decompress(_ bytes: UnsafeBufferPointer<UInt8>, maxOutput: Int, sink: ((Data) -> Void)?) -> Data? {
        guard bytes.count > 18, bytes[0] == 0x1F, bytes[1] == 0x8B, bytes[2] == 8 else { return nil }
        let flags = bytes[3]
        var pos = 10
        if flags & 0x04 != 0 { // FEXTRA
            guard pos + 2 <= bytes.count else { return nil }
            pos += 2 + (Int(bytes[pos]) | Int(bytes[pos + 1]) << 8)
        }
        if flags & 0x08 != 0 { // FNAME
            while pos < bytes.count, bytes[pos] != 0 { pos += 1 }
            pos += 1
        }
        if flags & 0x10 != 0 { // FCOMMENT
            while pos < bytes.count, bytes[pos] != 0 { pos += 1 }
            pos += 1
        }
        if flags & 0x02 != 0 { pos += 2 } // FHCRC
        guard pos < bytes.count else { return nil }
        return inflate(UnsafeBufferPointer(rebasing: bytes[pos...]), maxOutput: maxOutput, sink: sink)
    }

    private static func inflate(_ input: UnsafeBufferPointer<UInt8>, maxOutput: Int, sink: ((Data) -> Void)?) -> Data? {
        let stream = UnsafeMutablePointer<compression_stream>.allocate(capacity: 1)
        defer { stream.deallocate() }
        guard compression_stream_init(stream, COMPRESSION_STREAM_DECODE, COMPRESSION_ZLIB) == COMPRESSION_STATUS_OK else { return nil }
        defer { compression_stream_destroy(stream) }

        let chunk = 1 << 18
        let buffer = UnsafeMutablePointer<UInt8>.allocate(capacity: chunk)
        defer { buffer.deallocate() }
        let output = sink == nil ? Spool() : nil
        var total = 0

        guard let base = input.baseAddress else { return nil }
        stream.pointee.src_ptr = base
        stream.pointee.src_size = input.count
        while true {
            stream.pointee.dst_ptr = buffer
            stream.pointee.dst_size = chunk
            let inputBefore = stream.pointee.src_size
            let status = compression_stream_process(stream, Int32(COMPRESSION_STREAM_FINALIZE.rawValue))
            let produced = chunk - stream.pointee.dst_size
            if total + produced > maxOutput { return nil }
            total += produced
            let part = Data(bytes: buffer, count: produced)
            if let output { output.append(part) } else { sink?(part) }
            // Sem avançar nada (entrada cortada) não vale a pena continuar: é como um erro.
            if status == COMPRESSION_STATUS_OK, produced > 0 || stream.pointee.src_size != inputBefore { continue }
            guard status == COMPRESSION_STATUS_END || total > 0 else { return nil }
            return output?.finish() ?? Data()
        }
    }
}
