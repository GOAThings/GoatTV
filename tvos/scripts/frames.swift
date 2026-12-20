// Conta as imagens diferentes numa gravação do simulador (simctl io recordVideo): imagens por segundo, por segundo
// de gravação, e as paragens (mais de 0,25 s sem nada mudar). Uso: frames <ficheiro.mov>
import AVFoundation
import CoreVideo

let asset = AVURLAsset(url: URL(fileURLWithPath: CommandLine.arguments[1]))
guard let track = asset.tracks(withMediaType: .video).first else { print("No video track"); exit(1) }
let reader = try AVAssetReader(asset: asset)
let output = AVAssetReaderTrackOutput(track: track, outputSettings: [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA])
reader.add(output)
reader.startReading()

let cols = 160, rows = 90
var previous: [UInt8] = []
var changes: [Double] = []
var first = -1.0, last = 0.0, written = 0
while let sample = output.copyNextSampleBuffer() {
    guard let image = CMSampleBufferGetImageBuffer(sample) else { continue }
    let t = CMSampleBufferGetPresentationTimeStamp(sample).seconds
    if first < 0 { first = t }
    last = t
    written += 1
    CVPixelBufferLockBaseAddress(image, .readOnly)
    let w = CVPixelBufferGetWidth(image), h = CVPixelBufferGetHeight(image), row = CVPixelBufferGetBytesPerRow(image)
    let base = CVPixelBufferGetBaseAddress(image)!.assumingMemoryBound(to: UInt8.self)
    var current = [UInt8]()
    current.reserveCapacity(cols * rows * 3)
    for y in 0..<rows {
        for x in 0..<cols {
            let p = base + (y * h / rows) * row + (x * w / cols) * 4
            current.append(p[0]); current.append(p[1]); current.append(p[2])
        }
    }
    CVPixelBufferUnlockBaseAddress(image, .readOnly)
    // Mudou se pelo menos 5 amostras mudaram mais de 10 (ignora o ruído da compressão).
    var moved = 0
    if !previous.isEmpty { for i in 0..<current.count where abs(Int(current[i]) - Int(previous[i])) > 10 { moved += 1 } }
    if previous.isEmpty || moved >= 5 { changes.append(t - first); previous = current }
}

let length = max(asset.duration.seconds, last - first)
print(String(format: "Length %.1f s, %d frames written, %d distinct = %.1f distinct fps", length, written, changes.count, Double(changes.count) / length))
var perSecond = [Int](repeating: 0, count: Int(length.rounded(.up)) + 1)
for t in changes { perSecond[Int(t)] += 1 }
print("Per second: " + perSecond.prefix(Int(length.rounded(.up))).map(String.init).joined(separator: " "))
var stalls: [String] = []
for (a, b) in zip(changes, changes.dropFirst()) where b - a > 0.25 { stalls.append(String(format: "%.1f s (%.2f s)", a, b - a)) }
if let end = changes.last, length - end > 0.25 { stalls.append(String(format: "%.1f s (%.2f s, to the end)", end, length - end)) }
print("Stalls over 0.25 s: " + (stalls.isEmpty ? "none" : stalls.joined(separator: ", ")))
