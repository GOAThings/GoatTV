// As janelas de uma app, o rato e o teclado, para as imagens e as provas da app do Mac (ver mac-pictures.sh).
//   mac-window allowed -                     o que o sistema deixa fazer (ver o ecrã, o rato, ler as janelas)
//   mac-window screen <largura> <altura>     muda o tamanho do ecrã (o do CI é pequeno)
//   mac-window id <app>                      o número da janela principal (para o screencapture -l)
//   mac-window list <app>                    todas as janelas dela, com o sítio e o tamanho
//   mac-window click|double|right|move <app> <x> <y>    um clique (ou só o rato), a contar do canto de cima da janela
//   mac-window tap <app> <texto> [dx]        um clique no que tem este texto, ou [dx] pontos à direita dele (point: só o rato)
//   mac-window sees <app> <texto>            está à vista? (diz onde)
//   mac-window resize <app> <largura> <altura>    o tamanho da janela
//   mac-window say <app>                     tudo o que a janela diz, e onde
//   mac-window read <app> <identificador>   o que diz a coisa com este nome para as provas
//   mac-window drag <app> <x> <y> <x2> <y2>  arrastar
//   mac-window scroll <app> <x> <y> <linhas> a roda do rato (para baixo é negativo)
//   mac-window key <código> [cmd,shift,ctrl,alt]        uma tecla
//   mac-window type <texto>                  escrever
//   mac-window media play|next|previous      as teclas de media do teclado
//   mac-window diff <a.png> <b.png> [x y largura altura]    quantos por cento mudaram de uma imagem para a outra
//   mac-window scenes <pasta>                oito imagens de programas, para o guia de demonstração
import AppKit
import CoreGraphics
import ImageIO
import VideoToolbox

let args = CommandLine.arguments

func fail(_ why: String) -> Never {
    FileHandle.standardError.write(Data((why + "\n").utf8))
    exit(1)
}

func number(_ i: Int) -> CGFloat {
    guard args.count > i, let v = Double(args[i]) else { fail("missing number") }
    return CGFloat(v)
}

// MARK: Janelas

struct Shown {
    let id: Int
    let layer: Int
    let frame: CGRect
    let title: String
}

func windows(_ app: String) -> [Shown] {
    let all = CGWindowListCopyWindowInfo([.optionOnScreenOnly, .excludeDesktopElements], kCGNullWindowID) as? [[String: Any]] ?? []
    return all.compactMap { w in
        guard w[kCGWindowOwnerName as String] as? String == app, let id = w[kCGWindowNumber as String] as? Int,
              let box = w[kCGWindowBounds as String] as? NSDictionary, let frame = CGRect(dictionaryRepresentation: box) else { return nil }
        return Shown(id: id, layer: w[kCGWindowLayer as String] as? Int ?? 0, frame: frame, title: w[kCGWindowName as String] as? String ?? "")
    }
}

/// A janela principal: a maior das normais.
func mainWindow(_ app: String) -> Shown {
    let normal = windows(app).filter { $0.layer == 0 }
    guard let w = normal.max(by: { $0.frame.width * $0.frame.height < $1.frame.width * $1.frame.height }) else { fail("no window of \(app)") }
    return w
}

func point(_ app: String, _ i: Int) -> CGPoint {
    let frame = mainWindow(app).frame
    return CGPoint(x: frame.minX + number(i), y: frame.minY + number(i + 1))
}

// MARK: Rato e teclado

func post(_ type: CGEventType, _ at: CGPoint, _ button: CGMouseButton = .left, clicks: Int64 = 1) {
    let e = CGEvent(mouseEventSource: nil, mouseType: type, mouseCursorPosition: at, mouseButton: button)
    e?.setIntegerValueField(.mouseEventClickState, value: clicks)
    e?.post(tap: .cghidEventTap)
    usleep(40_000)
}

func press(_ code: CGKeyCode, _ flags: CGEventFlags, text: String? = nil) {
    for down in [true, false] {
        let e = CGEvent(keyboardEventSource: nil, virtualKey: code, keyDown: down)
        e?.flags = flags
        if let text {
            let units = Array(text.utf16)
            e?.keyboardSetUnicodeString(stringLength: units.count, unicodeString: units)
        }
        e?.post(tap: .cghidEventTap)
        usleep(30_000)
    }
}

// MARK: O que está escrito no ecrã (pela acessibilidade)

func attribute(_ e: AXUIElement, _ name: String) -> AnyObject? {
    var value: AnyObject?
    return AXUIElementCopyAttributeValue(e, name as CFString, &value) == .success ? value : nil
}

func box(_ e: AXUIElement) -> CGRect? {
    guard let p = attribute(e, kAXPositionAttribute), let s = attribute(e, kAXSizeAttribute) else { return nil }
    var origin = CGPoint.zero, size = CGSize.zero
    AXValueGetValue(p as! AXValue, .cgPoint, &origin)
    AXValueGetValue(s as! AXValue, .cgSize, &size)
    return CGRect(origin: origin, size: size)
}

struct Seen {
    let role: String
    let texts: [String]
    let frame: CGRect
    /// Dentro de uma folha, de um balão ou de um menu aberto.
    let modal: Bool
}

func windowElements(_ app: String) -> [AXUIElement] {
    guard let running = NSWorkspace.shared.runningApplications.first(where: { $0.localizedName == app }) else { fail("\(app) is not running") }
    return attribute(AXUIElementCreateApplication(running.processIdentifier), kAXWindowsAttribute) as? [AXUIElement] ?? []
}

/// Tudo o que a janela mostra: o que é, o que diz e onde está (no ecrã). Com uma folha, um balão ou um menu aberto, só isso.
func seen(_ app: String) -> [Seen] {
    var all: [Seen] = []
    func walk(_ e: AXUIElement, _ depth: Int, _ inside: Bool) {
        guard depth < 60, all.count < 20_000 else { return }
        let texts = [kAXTitleAttribute, kAXDescriptionAttribute, kAXValueAttribute, kAXHelpAttribute, kAXPlaceholderValueAttribute]
            .compactMap { attribute(e, $0) as? String }.filter { !$0.isEmpty }
        let role = attribute(e, kAXRoleAttribute) as? String ?? ""
        let modal = inside || [kAXSheetRole, "AXPopover", kAXMenuRole].contains(role)
        if let frame = box(e) { all.append(Seen(role: role, texts: texts, frame: frame, modal: modal)) }
        for child in attribute(e, kAXChildrenAttribute) as? [AXUIElement] ?? [] { walk(child, depth + 1, modal) }
    }
    for window in windowElements(app) { walk(window, 0, false) }
    let modal = all.filter(\.modal)
    return modal.isEmpty ? all : modal
}

/// O sítio do texto [asked] (o elemento mais pequeno que o diz, dos que estão à vista; os botões primeiro). "More@450,526": dos que o dizem, o que está mais
/// perto desse ponto da janela.
func place(_ app: String, _ asked: String) -> Seen {
    let window = mainWindow(app).frame, parts = asked.components(separatedBy: "@"), wanted = parts[0]
    let near = parts.count > 1 ? parts[1].split(separator: ",").compactMap { Double($0) } : []
    func away(_ e: Seen) -> CGFloat { hypot(e.frame.midX - window.minX - near[0], e.frame.midY - window.minY - near[1]) }
    // ("Go live*": o que começa assim.)
    let start = wanted.hasSuffix("*") ? String(wanted.dropLast()) : wanted + ","
    let hits = seen(app).filter { e in
        e.texts.contains { $0 == wanted || $0.hasPrefix(start) } && e.frame.width > 1
            && (e.modal || window.contains(CGPoint(x: e.frame.midX, y: e.frame.midY)))
    }
    guard let best = hits.min(by: { a, b in
        let first = a.role == kAXButtonRole, second = b.role == kAXButtonRole
        if first == second, near.count == 2 { return away(a) < away(b) }
        return first == second ? a.frame.width * a.frame.height < b.frame.width * b.frame.height : first
    }) else { fail("\"\(wanted)\" is not on screen") }
    return best
}

// MARK: Comparar duas imagens

func pixels(_ path: String) -> (data: [UInt8], width: Int, height: Int) {
    guard let source = CGImageSourceCreateWithURL(URL(fileURLWithPath: path) as CFURL, nil),
          let image = CGImageSourceCreateImageAtIndex(source, 0, nil) else { fail("cannot read \(path)") }
    let w = image.width, h = image.height
    var data = [UInt8](repeating: 0, count: w * h * 4)
    data.withUnsafeMutableBytes { buffer in
        let ctx = CGContext(data: buffer.baseAddress, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
                            space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        ctx?.draw(image, in: CGRect(x: 0, y: 0, width: w, height: h))
    }
    return (data, w, h)
}

/// A parte que mudou (0 a 100), a contar um píxel em cada nove.
func changed(_ first: String, _ second: String, in area: CGRect?) -> Int {
    let a = pixels(first), b = pixels(second)
    guard a.width == b.width, a.height == b.height else { fail("different sizes") }
    let area = area ?? CGRect(x: 0, y: 0, width: a.width, height: a.height)
    var seen = 0, moved = 0
    for y in stride(from: Int(area.minY), to: min(a.height, Int(area.maxY)), by: 3) {
        for x in stride(from: Int(area.minX), to: min(a.width, Int(area.maxX)), by: 3) {
            let i = (y * a.width + x) * 4
            seen += 1
            if (0..<3).contains(where: { abs(Int(a.data[i + $0]) - Int(b.data[i + $0])) > 12 }) { moved += 1 }
        }
    }
    return seen == 0 ? 0 : moved * 100 / seen
}


// MARK: Imagens de programas a fingir

/// Oito paisagens desenhadas, para o guia de demonstração. A 3 vem apertada em 840×1040 (como alguns guias as mandam) e a 6 é um cartaz ao alto.
func scenes(_ folder: String) {
    let skies: [(UInt32, UInt32, UInt32)] = [(0x1B2A5E, 0xE8896B, 0x2B1B3D), (0x0F3B57, 0x8FD3E8, 0x123524), (0x3B1D4F, 0xF2A65A, 0x25122E), (0x2F7FC1, 0xDDF1FF, 0x2F6B3A),
                                             (0x7A1F2B, 0xF7C873, 0x3A0F18), (0x14506B, 0xF5E6C8, 0x0D2F3F), (0x101A3A, 0x4E7BD9, 0x0A0F22), (0x5B3A1E, 0xF3D9A4, 0x2A1A0C)]
    func color(_ v: UInt32, _ alpha: CGFloat = 1) -> CGColor {
        CGColor(srgbRed: CGFloat((v >> 16) & 255) / 255, green: CGFloat((v >> 8) & 255) / 255, blue: CGFloat(v & 255) / 255, alpha: alpha)
    }
    for (n, sky) in skies.enumerated() {
        let size = n == 3 ? CGSize(width: 840, height: 1040) : (n == 6 ? CGSize(width: 800, height: 1200) : CGSize(width: 1280, height: 720))
        guard let c = CGContext(data: nil, width: Int(size.width), height: Int(size.height), bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpace(name: CGColorSpace.sRGB)!,
                                bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { fail("no picture") }
        // (A 3 desenha-se como uma cena e sai apertada: os círculos ficam ovais, até a app lhe dar a forma dela.)
        let w: CGFloat = n == 6 ? 800 : 1280, h: CGFloat = n == 6 ? 1200 : 720
        c.scaleBy(x: size.width / w, y: size.height / h)
        let gradient = CGGradient(colorsSpace: nil, colors: [color(sky.1), color(sky.0)] as CFArray, locations: [0, 1])!
        c.drawLinearGradient(gradient, start: CGPoint(x: 0, y: h * 0.2), end: CGPoint(x: 0, y: h), options: [.drawsBeforeStartLocation, .drawsAfterEndLocation])
        c.setFillColor(color(0xFFF4D6, 0.9))
        let sun = h * 0.13, x = w * (0.25 + CGFloat(n) * 0.075)
        c.fillEllipse(in: CGRect(x: x - sun, y: h * 0.58 - sun, width: sun * 2, height: sun * 2))
        for layer in 0..<4 {
            let base = h * (0.46 - CGFloat(layer) * 0.12)
            c.setFillColor(color(sky.2, 0.45 + CGFloat(layer) * 0.18))
            c.move(to: .zero)
            for i in 0...40 {
                let t = CGFloat(i) / 40, at = Double(t)
                let long = sin(at * (5 + Double(layer) * 2.3) + Double(n) * 1.7 + Double(layer)), short = sin(at * 13 + Double(n + layer))
                c.addLine(to: CGPoint(x: t * w, y: base + CGFloat(long + 0.5 * short) * h * 0.06))
            }
            c.addLine(to: CGPoint(x: w, y: 0))
            c.fillPath()
        }
        let url = URL(fileURLWithPath: folder).appendingPathComponent("\(n).jpg")
        guard let image = c.makeImage(), let to = CGImageDestinationCreateWithURL(url as CFURL, "public.jpeg" as CFString, 1, nil) else { fail("cannot write \(url.path)") }
        CGImageDestinationAddImage(to, image, [kCGImageDestinationLossyCompressionQuality: 0.85] as CFDictionary)
        CGImageDestinationFinalize(to)
    }
}

// MARK: O que se pediu

guard args.count > 2 else { fail("usage: mac-window <what> <app> …") }
let what = args[1], app = args[2]

switch what {
case "allowed":
    // O que este processo pode fazer: ver o ecrã, mexer no rato, ler as janelas dos outros.
    print("screen \(CGPreflightScreenCaptureAccess()) mouse \(CGPreflightPostEventAccess()) windows \(AXIsProcessTrusted())")
    // Um Mac virtual pode não ter o descodificador de vídeo: aí os números do processador não dizem nada sobre um a sério.
    print("hardware video: H.264 \(VTIsHardwareDecodeSupported(kCMVideoCodecType_H264)) HEVC \(VTIsHardwareDecodeSupported(kCMVideoCodecType_HEVC))")
case "screen":
    // O ecrã do CI é pequeno: o modo com pelo menos este tamanho, o mais parecido (os que há ficam escritos).
    let display = CGMainDisplayID()
    let all = CGDisplayCopyAllDisplayModes(display, [kCGDisplayShowDuplicateLowResolutionModes: true] as CFDictionary) as? [CGDisplayMode] ?? []
    print("modes: " + all.map { "\($0.width)x\($0.height)" + ($0.pixelWidth > $0.width ? "@2x" : "") }.joined(separator: " "))
    let width = Int(number(2)), height = Int(number(3))
    let fit = all.filter { $0.width >= width && $0.height >= height }
    if let mode = fit.min(by: { ($0.width * $0.height, -$0.pixelWidth) < ($1.width * $1.height, -$1.pixelWidth) }) {
        let result = CGDisplaySetDisplayMode(display, mode, nil)
        print("screen: \(mode.width)x\(mode.height) (\(mode.pixelWidth)x\(mode.pixelHeight) pixels), result \(result.rawValue)")
    } else {
        print("screen: no mode that big, stays at \(CGDisplayPixelsWide(display))x\(CGDisplayPixelsHigh(display))")
    }
case "id":
    print(mainWindow(app).id)
case "list":
    for w in windows(app) {
        print("\(w.id) layer \(w.layer) \(Int(w.frame.minX)),\(Int(w.frame.minY)) \(Int(w.frame.width))x\(Int(w.frame.height)) \(w.title)")
    }
case "move":
    let p = point(app, 3)
    post(.mouseMoved, CGPoint(x: p.x - 3, y: p.y - 3))
    post(.mouseMoved, p)
case "click", "double":
    let p = point(app, 3)
    post(.mouseMoved, p)
    post(.leftMouseDown, p)
    post(.leftMouseUp, p)
    if what == "double" {
        post(.leftMouseDown, p, clicks: 2)
        post(.leftMouseUp, p, clicks: 2)
    }
case "right":
    let p = point(app, 3)
    post(.mouseMoved, p)
    post(.rightMouseDown, p, .right)
    post(.rightMouseUp, p, .right)
case "tap", "point", "menu":
    // (Com o rato mesmo, e não pela acessibilidade: é o que uma pessoa faz.)
    guard args.count > 3 else { fail("missing text") }
    let hit = place(app, args[3]), corner = mainWindow(app).frame.origin
    let p = CGPoint(x: args.count > 4 ? hit.frame.maxX + number(4) : hit.frame.midX, y: hit.frame.midY)
    print("\(what) \"\(args[3])\" at \(Int(p.x - corner.x)),\(Int(p.y - corner.y)) (\(hit.role) \(Int(hit.frame.width))x\(Int(hit.frame.height)))")
    post(.mouseMoved, p)
    if what == "tap" {
        post(.leftMouseDown, p)
        post(.leftMouseUp, p)
    } else if what == "menu" {
        post(.rightMouseDown, p, .right)
        post(.rightMouseUp, p, .right)
    }
case "sees":
    guard args.count > 3 else { fail("missing text") }
    let hit = place(app, args[3])
    print("sees \"\(args[3])\" at \(Int(hit.frame.minX)),\(Int(hit.frame.minY)) \(Int(hit.frame.width))x\(Int(hit.frame.height)) (\(hit.role))")
case "resize":
    // (Com uma folha a fechar, a primeira janela da app pode ainda ser ela: tenta-se na maior, umas vezes.)
    var size = CGSize(width: number(3), height: number(4))
    for _ in 0..<5 {
        guard let window = windowElements(app).max(by: { (box($0)?.width ?? 0) < (box($1)?.width ?? 0) }) else { fail("no window of \(app)") }
        AXUIElementSetAttributeValue(window, kAXSizeAttribute as CFString, AXValueCreate(.cgSize, &size)!)
        usleep(400_000)
        if abs(mainWindow(app).frame.width - size.width) < 2 { break }
    }
    let now = mainWindow(app).frame
    print("window \(Int(now.minX)),\(Int(now.minY)) \(Int(now.width))x\(Int(now.height))")
case "read":
    func find(_ e: AXUIElement, _ depth: Int) -> String? {
        guard depth < 60 else { return nil }
        if attribute(e, kAXIdentifierAttribute) as? String == args[3] {
            let texts = [kAXTitleAttribute, kAXDescriptionAttribute, kAXValueAttribute].compactMap { attribute(e, $0) as? String }
            if let text = texts.first(where: { !$0.isEmpty }) { return text }
        }
        for child in attribute(e, kAXChildrenAttribute) as? [AXUIElement] ?? [] {
            if let text = find(child, depth + 1) { return text }
        }
        return nil
    }
    guard args.count > 3 else { fail("missing name") }
    guard let text = windowElements(args[2]).lazy.compactMap({ find($0, 0) }).first else { fail("\(args[3]) is not on screen") }
    print(text)
case "say":
    for e in seen(app) where !e.texts.isEmpty {
        print("\(e.role) \(Int(e.frame.minX)),\(Int(e.frame.minY)) \(Int(e.frame.width))x\(Int(e.frame.height)) \(e.texts.joined(separator: " | "))")
    }
case "drag":
    let a = point(app, 3), b = point(app, 5)
    post(.mouseMoved, a)
    post(.leftMouseDown, a)
    for i in 1...20 {
        let t = CGFloat(i) / 20
        post(.leftMouseDragged, CGPoint(x: a.x + (b.x - a.x) * t, y: a.y + (b.y - a.y) * t))
    }
    post(.leftMouseUp, b)
case "scroll":
    post(.mouseMoved, point(app, 3))
    let lines = Int(number(5))
    for _ in 0..<abs(lines) {
        CGEvent(scrollWheelEvent2Source: nil, units: .line, wheelCount: 1, wheel1: lines > 0 ? 1 : -1, wheel2: 0, wheel3: 0)?.post(tap: .cghidEventTap)
        usleep(30_000)
    }
case "key":
    guard let code = CGKeyCode(app) else { fail("missing key code") }
    var flags: CGEventFlags = []
    for name in (args.count > 3 ? args[3] : "").split(separator: ",") {
        switch name {
        case "cmd": flags.insert(.maskCommand)
        case "shift": flags.insert(.maskShift)
        case "ctrl": flags.insert(.maskControl)
        case "alt": flags.insert(.maskAlternate)
        default: break
        }
    }
    press(code, flags)
case "media":
    guard let key = ["play": 16, "next": 17, "previous": 18][app] else { fail("unknown media key") }
    for state in [0xA, 0xB] {
        let e = NSEvent.otherEvent(with: .systemDefined, location: .zero, modifierFlags: NSEvent.ModifierFlags(rawValue: UInt(state << 8)), timestamp: 0,
                                   windowNumber: 0, context: nil, subtype: 8, data1: key << 16 | state << 8, data2: -1)
        e?.cgEvent?.post(tap: .cghidEventTap)
        usleep(30_000)
    }
case "scenes":
    scenes(app)
case "type":
    for c in app { press(0, [], text: String(c)) }
case "diff":
    guard args.count > 3 else { fail("usage: mac-window diff <a.png> <b.png> [x y width height]") }
    print(changed(app, args[3], in: args.count > 7 ? CGRect(x: number(4), y: number(5), width: number(6), height: number(7)) : nil))
default:
    fail("unknown: \(what)")
}
