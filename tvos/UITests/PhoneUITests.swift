import UIKit
import XCTest

/// A app do iPad e do iPhone usada com o dedo, no simulador, com uma imagem do que se vê em cada passo (ver scripts/phone-pictures.sh). Usa a
/// lista de demonstração de UITests/Demo, servida em :8765.
class TouchTests: XCTestCase {
    let app = XCUIApplication()
    /// Para onde vão as imagens. (O simulador escreve no disco do Mac.)
    let folder = ProcessInfo.processInfo.environment["SHOTS"] ?? NSTemporaryDirectory()

    override func setUp() {
        continueAfterFailure = true
        XCUIDevice.shared.appearance = .dark
        stand()
    }

    /// Abre a app e espera que ela mostre [until]; nil: uns segundos. (Os botões do leitor ficam à vista muito tempo: os passos daqui são lentos.)
    /// [list]: a lista que ela abre; nil: nenhuma, como da primeira vez.
    func open(_ arguments: [String] = [], until: String? = "Home screen", list: String? = "http://127.0.0.1:8765/demo.m3u") {
        app.terminate()
        app.launchArguments = (list.map { ["-UITestPlaylist", $0] } ?? []) + ["-HudSeconds", "120"] + arguments
        if !arguments.contains("-AppleLanguages") { app.launchArguments += ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"] }
        app.launch()
        if lying { turn(true) }
        guard let until else { return pause(16) }
        // (O primeiro pedido à rede num simulador acabado de ligar pode demorar quase um minuto.)
        if find(until, seconds: 100) == nil { XCTFail("the app does not show \"\(until)\"") }
        // (O guia e as imagens chegam a seguir.)
        pause(4)
    }

    func pause(_ seconds: TimeInterval) { Thread.sleep(forTimeInterval: seconds) }

    /// Deitado: também as vezes seguintes que a app abrir.
    private var lying = false

    func lie() { turn(true) }
    func stand() { turn(false) }

    private var wide: Bool {
        let size = XCUIScreen.main.screenshot().image.size
        return size.width > size.height
    }

    private func turn(_ lying: Bool) {
        self.lying = lying
        XCUIDevice.shared.orientation = lying ? .landscapeLeft : .portrait
        var tries = UIDevice.current.userInterfaceIdiom == .pad ? 2 : 8
        while wide != lying, tries > 0 {
            pause(1)
            tries -= 1
        }
        // (O iPad não liga à orientação que se lhe dá daqui: roda-o o Simulator, como uma pessoa.)
        tries = 4
        while wide != lying, tries > 0 {
            ask(lying ? "left" : "right")
            // (Num Mac lento leva uns segundos a ver-se: outra volta antes disso punha-o de pernas para o ar.)
            for _ in 0..<9 where wide != lying { pause(1) }
            tries -= 1
        }
        // (O resto do teste não diz nada com o aparelho ao contrário.)
        if wide != lying { continueAfterFailure = false; XCTFail("the device does not turn") }
        pause(1)
    }

    /// Pede ao script que corre no Mac o que daqui não se pode fazer, com um papel na pasta das imagens (ver phone-pictures.sh).
    func ask(_ what: String) {
        let left = paper(what)
        for _ in 0..<40 where FileManager.default.fileExists(atPath: left.path) { pause(0.5) }
        pause(2)
    }

    /// Só deixa o papel.
    @discardableResult
    func paper(_ what: String) -> URL {
        let paper = URL(fileURLWithPath: folder).appendingPathComponent("please-\(what)")
        try? Data().write(to: paper)
        return paper
    }

    // MARK: Tocar

    /// O que diz [text] e se pode tocar: um botão, se houver. ("Go live*": o que começa assim.)
    func find(_ text: String, seconds: TimeInterval = 10) -> XCUIElement? {
        let start = text.hasSuffix("*") ? String(text.dropLast()) : text + ","
        let says = NSPredicate(format: "label == %@ OR label BEGINSWITH %@ OR placeholderValue == %@", text, start, text)
        let until = Date().addingTimeInterval(seconds)
        repeat {
            for all in [app.buttons.matching(says), app.descendants(matching: .any).matching(says)] {
                // (Um botão que está a ir-se embora já não tem tamanho, e perguntar se se pode tocar nele é um erro.)
                if let hit = all.allElementsBoundByIndex.first(where: { !$0.frame.isEmpty && $0.isHittable }) { return hit }
            }
            pause(0.5)
        } while Date() < until
        return nil
    }

    func tap(_ text: String, wait: TimeInterval = 1.5, file: StaticString = #filePath, line: UInt = #line) {
        if let element = find(text) {
            element.tap()
            return pause(wait)
        }
        // Está à vista, mas o teste diz que há alguma coisa por cima: com o dedo no sítio dele, como uma pessoa. (O que lá está fica escrito.)
        shot("failed-\(text.filter(\.isLetter))")
        let says = NSPredicate(format: "label == %@ OR label BEGINSWITH %@", text, text + ","), whole = CGRect(origin: .zero, size: app.frame.size)
        guard let covered = app.buttons.matching(says).allElementsBoundByIndex.filter({ whole.contains(CGPoint(x: $0.frame.midX, y: $0.frame.midY)) })
            .max(by: { $0.frame.midY < $1.frame.midY }) else {
            return XCTFail("\"\(text)\" is not on screen", file: file, line: line)
        }
        print("== something covers \"\(text)\" at \(covered.frame)")
        try? app.debugDescription.write(toFile: folder + "/covered-\(text.filter(\.isLetter)).txt", atomically: true, encoding: .utf8)
        app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: covered.frame.midX, dy: covered.frame.midY)).tap()
        pause(wait)
    }

    func sees(_ text: String, file: StaticString = #filePath, line: UInt = #line) {
        guard find(text) == nil else { return }
        shot("failed-\(text.filter(\.isLetter))")
        XCTFail("\"\(text)\" is not on screen", file: file, line: line)
    }

    func gone(_ text: String, file: StaticString = #filePath, line: UInt = #line) {
        if find(text, seconds: 0.5) != nil { XCTFail("\"\(text)\" is still on screen", file: file, line: line) }
    }

    /// O nome do grupo por onde se anda (por cima da fila dos canais, ou da grelha do guia): o do canal a dar, ou o de todos.
    func tapGroup() { tap(find("Movies", seconds: 1) == nil ? "All" : "Movies") }

    /// Um sítio do ecrã, em partes dele.
    func at(_ x: CGFloat, _ y: CGFloat) -> XCUICoordinate { app.coordinate(withNormalizedOffset: CGVector(dx: x, dy: y)) }

    func touch(_ x: CGFloat, _ y: CGFloat, wait: TimeInterval = 1) {
        at(x, y).tap()
        pause(wait)
    }

    func swipe(_ from: (CGFloat, CGFloat), _ to: (CGFloat, CGFloat), _ speed: XCUIGestureVelocity = .default) {
        at(from.0, from.1).press(forDuration: 0.02, thenDragTo: at(to.0, to.1), withVelocity: speed, thenHoldForDuration: 0)
        pause(1.5)
    }

    /// Com um canal a dar, uma imagem de cada coisa que a ilha diz ([every]: quantos segundos fica cada uma, que as imagens daqui demoram).
    /// [behind]: o que se tem de poder tocar enquanto ela diz uma linha.
    func island(_ name: String, _ arguments: [String], every: Int = 10, behind: String? = nil) {
        open(["-UITestIsland", "1", "-UITestIslandEvery", "\(every)"] + arguments, until: nil)
        touch(0.45, 0.28, wait: 1)
        for i in 0..<13 {
            guard app.descendants(matching: .any)["island:d\(i)"].firstMatch.waitForExistence(timeout: i == 0 ? 30 : Double(every) + 8) else {
                XCTFail("the island does not show d\(i) in \(name)")
                break
            }
            pause(0.8)
            shot("\(name)-\(i < 10 ? "0" : "")\(i)")
            if i == 1, let behind, find(behind, seconds: 1) == nil { XCTFail("the island is in the way of \(behind)") }
        }
    }

    /// Os segundos que a pequena ilha [key] diz ("−0:08", "1:05"); nil se não está à vista.
    private func counted(_ key: String) -> Int? {
        let small = app.descendants(matching: .any)["island:small:\(key)"].firstMatch
        guard small.waitForExistence(timeout: 3) else { return nil }
        return small.label.filter { $0.isNumber || $0 == ":" }.split(separator: ":").compactMap { Int($0) }.reduce(0) { $0 * 60 + $1 }
    }

    private func near(_ key: String, since: Date, within: Int, file: StaticString = #filePath, line: UInt = #line) {
        let says = counted(key), clock = Int(Date().timeIntervalSince(since))
        print("== \(key): \(says.map(String.init) ?? "nothing") s, the clock says \(clock)")
        XCTAssertLessThanOrEqual(abs((says ?? 999) - clock), within, "\(key) says \(says ?? -1) s, the clock \(clock)", file: file, line: line)
    }

    /// Um canal ao ritmo do relógio: em pausa contam-se os segundos que passam, a gravar os que o ficheiro já tem (tudo desde que o canal
    /// abriu); e mudar de canal pergunta primeiro: um toque fora do cartão é ficar, e o botão muda.
    func counting(to other: String, inMore: Bool) {
        tap("Pause", wait: 0)
        let began = Date()
        pause(5)
        near("behind", since: began, within: 3); shot("c1-paused")
        tap(other, wait: 1.5)
        sees("Stay here"); shot("c2-behind-question")
        touch(0.5, 0.8)
        gone("Stay here")
        sees("Resume")
        tap(other, wait: 1.5)
        let changed = Date()
        tap("Change channel", wait: 8); shot("c3-changed")
        if inMore { tap("More") }
        tap("Record", wait: 5)
        near("recording", since: changed, within: 8); shot("c4-recording")
        tap("Orbit Movies", wait: 1.5)
        sees("Stop recording and switch"); shot("c5-recording-question")
        tap("Keep recording (stay on this channel)")
        gone("Stop recording and switch")
        tap("Orbit Movies", wait: 1.5)
        tap("Stop recording and switch", wait: 7)
        XCTAssertNil(counted("recording"), "still recording")
        // (Num iPhone ao alto, a imagem é só um quarto do ecrã.)
        moving("c6-after-the-question", least: 1)
        // (Os outros testes começam pelo último canal.)
        tap("Lumen Cinema", wait: 4)
    }

    /// Gravar programas que já deram, de um fornecedor que só deixa uma ligação (o canal do relógio, ver live-channels.py), do guia do canal (já aberto): um já,
    /// com quanto falta e o fim, e outro para quando ninguém estiver a ver. [guide]: volta a abri-lo; [mini]: toca no mini-leitor.
    func aired(_ guide: () -> Void, mini: () -> Void) {
        func ask(_ name: String) {
            swipe((0.5, 0.62), (0.5, 0.9)); shot("a-\(name)-guide")
            let marks = app.buttons.matching(NSPredicate(format: "label == 'Record'")).allElementsBoundByIndex.filter { !$0.frame.isEmpty && $0.isHittable }
            guard let mark = marks.dropFirst(name == "now" ? 0 : 1).first else { return XCTFail("nothing that aired can be recorded") }
            mark.tap(); pause(2); shot("a-\(name)-question")
        }
        ask("now")
        tap("Record now", wait: 3); shot("a-recording")
        let percent = app.staticTexts.matching(NSPredicate(format: "label ENDSWITH ' %'")).firstMatch
        XCTAssertTrue(percent.waitForExistence(timeout: 15), "it does not say how much is left")
        // Com o leitor minimizado, a app anda por onde se quiser.
        tap("Minimize player", wait: 2); shot("a-minimized")
        gone("Watch again")
        mini(); pause(3); shot("a-further")
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Recording saved'")).firstMatch.waitForExistence(timeout: 260), "the recording does not end")
        shot("a-saved")
        tap("Watch again", wait: 8); shot("a-watching")
        guide()
        ask("later")
        tap("Later", wait: 1); shot("a-later")
    }

    // MARK: O PIN

    /// A app está a pedir o PIN.
    var asksPin: Bool { app.buttons["pin:1"].firstMatch.exists }

    func type(pin: String) {
        guard app.buttons["pin:1"].firstMatch.waitForExistence(timeout: 5) else { return XCTFail("nothing asks for the PIN") }
        for digit in pin {
            app.buttons["pin:\(digit)"].firstMatch.tap()
            pause(0.2)
        }
        pause(1.5)
    }

    /// Sai da app por uns segundos, e volta. (O Mac do CI vê em que é que ela gasta os primeiros.)
    func leave(for seconds: TimeInterval) {
        XCUIDevice.shared.press(.home)
        pause(seconds)
        paper("sample")
        app.activate()
        pause(5)
    }

    // MARK: Imagens

    /// (Direita, também com o aparelho deitado.)
    private func picture(longest: CGFloat) -> UIImage {
        let image = XCUIScreen.main.screenshot().image, format = UIGraphicsImageRendererFormat()
        format.scale = longest / max(image.size.width, image.size.height)
        return UIGraphicsImageRenderer(size: image.size, format: format).image { _ in image.draw(in: CGRect(origin: .zero, size: image.size)) }
    }

    func shot(_ name: String) {
        let file = URL(fileURLWithPath: folder).appendingPathComponent("\(name).png")
        try? FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        do { try picture(longest: 1640).pngData()?.write(to: file) } catch { XCTFail("no picture \(name): \(error)") }
    }

    private func pixels(longest: CGFloat = 160, only: CGRect? = nil) -> [UInt8] {
        guard let whole = picture(longest: longest).cgImage else { return [] }
        let size = CGSize(width: whole.width, height: whole.height)
        let part = only.map { CGRect(x: $0.minX * size.width, y: $0.minY * size.height, width: $0.width * size.width, height: $0.height * size.height).integral }
        guard let image = part.map({ whole.cropping(to: $0) }) ?? whole else { return [] }
        var data = [UInt8](repeating: 0, count: image.width * image.height)
        let gray = CGContext(data: &data, width: image.width, height: image.height, bitsPerComponent: 8, bytesPerRow: image.width, space: CGColorSpaceCreateDeviceGray(),
                             bitmapInfo: CGImageAlphaInfo.none.rawValue)
        gray?.draw(image, in: CGRect(x: 0, y: 0, width: image.width, height: image.height))
        return data
    }

    /// O vídeo anda? Duas imagens com uns segundos no meio.
    /// [only]: só esta parte do ecrã (0 a 1). [times]: até quantas vezes três segundos (uma cena quase parada demora a mudar).
    func moving(_ name: String, least: Int = 5, only: CGRect? = nil, times: Int = 1, file: StaticString = #filePath, line: UInt = #line) {
        let before = pixels(longest: only == nil ? 160 : 800, only: only)
        var moved = 0, waited = 0
        while waited < times, moved <= least {
            pause(3)
            waited += 1
            let after = pixels(longest: only == nil ? 160 : 800, only: only)
            moved = before.count == after.count && !before.isEmpty ? zip(before, after).filter { abs(Int($0) - Int($1)) > 8 }.count * 100 / before.count : 0
        }
        shot(name)
        print("== \(name): the picture changed by \(moved) % in \(waited * 3) s")
        XCTAssertGreaterThan(moved, least, "\(name): the video does not move", file: file, line: line)
    }

    /// O ecrã é claro?
    var bright: Bool {
        let data = pixels()
        return data.reduce(0) { $0 + Int($1) } / max(1, data.count) > 128
    }
}

/// O iPad: os ecrãs largos, ao alto e deitado, nas cores todas, ao lado de outra app, e em alemão e árabe.
final class PadTests: TouchTests {
    /// Do início ao canal dele, em grande.
    private func watch(_ wait: TimeInterval = 6) {
        tap("Watch", wait: wait)
        // (Da primeira vez, com a lista ainda a chegar, o toque pode perder-se.)
        guard find("Audio", seconds: 3) == nil else { return }
        print("== the first tap on Watch did nothing")
        tap("Watch", wait: wait)
    }

    /// A primeira vez que a app abre (pelo nome, é o primeiro teste: ainda não há lista): a entrada, ligar a conta, e uma lista que não abre.
    func testAtFirst() {
        for look in ["light", "black"] {
            open(["-AppColors", look], until: "RECOMMENDED", list: nil)
            // (O teste fecha a app à força, e da vez seguinte ela pergunta se correu mal: aqui só tapava a entrada.)
            if let later = find("Not now", seconds: 3) {
                later.tap()
                pause(1.5)
            }
            shot("00-\(look)-welcome")
            tap("RECOMMENDED", wait: 5); shot("00-\(look)-sign-in")
        }
        for look in ["light", "black"] {
            open(["-AppColors", look], until: "Try again", list: "http://127.0.0.1:8765/nothing.m3u"); shot("00-\(look)-error")
        }
    }

    func testFollowsTheSystem() {
        open(["-PhoneTab", "menu"], until: "Appearance")
        tap("Appearance")
        shot("01-appearance-dark")
        XCTAssertFalse(bright, "dark system, bright app")
        XCUIDevice.shared.appearance = .light
        pause(3)
        shot("02-appearance-follows-light")
        XCTAssertTrue(bright, "the app does not follow the system to light")
        XCUIDevice.shared.appearance = .dark
        pause(3)
        XCTAssertFalse(bright, "the app does not follow the system back to dark")
        tap("Light")
        XCTAssertTrue(bright, "the chosen colours are not used")
        tap("Follow iPadOS")
        XCTAssertFalse(bright, "the system's colours are not used again")
    }

    func testPlayer() {
        lie()
        open(["-AppColors", "black"] + Self.lumen)
        shot("10-home")
        watch(8)
        tap("Favourite")
        shot("11-watching")
        tapGroup(); shot("11-groups"); touch(0.3, 0.85)
        // A barra passa ela a ser as escolhas; o título, com a seta, volta.
        tap("Audio"); shot("12-audio"); tap("Audio delay*"); shot("12-audio-delay"); tap("Audio delay*"); tap("Audio")
        // A imagem vai para o lado; tocar nela trá-la de volta.
        tap("Subtitles", wait: 2.5); shot("13-subtitles"); tap("Size, Large"); shot("13-subtitles-size"); tap("Size, Normal"); tap("Subtitles", wait: 2)
        // Um toque na imagem esconde os botões; outro mostra-os.
        touch(0.35, 0.25)
        gone("Subtitles")
        moving("14-no-buttons", times: 5)
        touch(0.35, 0.25)
        sees("Subtitles")
        tap("Full screen", wait: 2.5); shot("15-full-screen")
        tapLowest("Channels"); shot("16-row-of-channels")
        tap("Reel 24", wait: 8); shot("17-changed-in-the-row")
        tapGroup(); shot("18-groups-of-the-row")
        touch(0.5, 0.2)
        tapLowest("More"); shot("19-more")
        // Uma linha com escolhas abre-as no mesmo cartão.
        tap("Aspect ratio"); shot("19-more-aspect")
        touch(0.5, 0.2)
        tap("Exit full screen", wait: 2.5)
        tap("Favourite")
        tap("Search"); app.typeText("arena"); pause(2); shot("20-search-from-the-channel")
        tap("Arena Sport 1", wait: 8); shot("21-found")
        tap("Search"); app.typeText("static"); pause(2)
        tap("Static 99", wait: 8)
        // (Entre duas tentativas diz outra vez que está a sintonizar.)
        sees("Try again"); shot("21-does-not-open")
        // (O último canal é por onde os outros testes começam.)
        tap("Daily World", wait: 5)
    }

    /// A começar neste canal, seja qual for o que outro teste deixou.
    private static let lumen = ["-last.playlist", "demo", "-last.channel", "lumen"]

    func testPages() {
        lie()
        open(["-AppColors", "black"] + Self.lumen)
        watch()
        tap("Favourite")
        tap("Home screen", wait: 3); moving("22-home-live", least: 1)
        swipe((0.6, 0.85), (0.6, 0.35)); shot("23-home-scrolled")
        tap("Channels", wait: 2); shot("24-channels")
        // (Um canal em que nenhum outro teste mexe.)
        find("Nova Films")?.press(forDuration: 1.2); pause(1); shot("25-channel-menu")
        tap("Favourite")
        tap("List"); shot("26-channels-list")
        tap("Pictures")
        tap("TV guide", wait: 3); shot("27-guide")
        tapGroup(); shot("27-guide-groups"); tap("Movies")
        touch(0.62, 0.372); shot("28-guide-balloon")
        swipe((0.9, 0.6), (0.4, 0.6)); shot("29-guide-later")
        // Pelos nomes, com três canais (não há para onde ir) e com todos.
        tapGroup(); tap("Movies")
        swipe((0.17, 0.75), (0.17, 0.4)); shot("30-guide-by-the-names-of-three")
        tapGroup(); tap("All")
        sees("Orbit Movies")
        swipe((0.17, 0.75), (0.17, 0.4)); shot("30-guide-by-the-names")
        gone("Orbit Movies")
        // A parte clara da linha do dia, arrastada para mais tarde.
        tap("Now")
        swipe((0.137, 0.204), (0.5, 0.204)); shot("31-guide-by-the-day")
        tap("Favourites"); shot("32-favourites")
        tap("Reorder"); tap("Reorder ↓"); shot("33-favourites-order")
        tap("Done")
        tap("Recordings"); shot("34-recordings")
        tap("Settings"); shot("35-settings")
        tap("Channel or programme"); app.typeText("arena"); pause(2); shot("36-search")
    }

    // MARK: As listas

    private static let names = ["Lumen Cinema", "Orbit Movies", "Nova Films", "Reel 24", "Bright TV", "Atlas Plus", "Fable Kids", "Meadow", "Arena Sport 1", "Arena Sport 2",
                                "Pulse Sports", "Daily World", "Metro News", "Harbor 360", "Dusk TV", "Static 99"]

    private func walk(_ see: @escaping (any XCUIElementSnapshot) -> Void) {
        func all(_ s: any XCUIElementSnapshot) {
            see(s)
            s.children.forEach(all)
        }
        if let root = try? app.snapshot() { all(root) }
    }

    /// Onde está cada linha (ou cartão) de um canal.
    private func rows() -> [String: CGRect] {
        var found: [String: CGRect] = [:]
        walk { s in
            guard s.elementType == .button, !s.frame.isEmpty, Self.names.contains(where: { s.label == $0 || s.label.hasPrefix($0 + ", ") }) else { return }
            found[s.label] = s.frame
        }
        return found
    }

    /// O canal que está a dar, pelo que está escrito: o título da página dele ([big]: as maiores letras), ou o nome no leitor pequeno, por baixo do X dele e à
    /// esquerda. (Os cartões que ele tapa também têm nomes, noutro sítio.)
    private func playing(big: Bool) -> String? {
        var names: [(name: String, frame: CGRect)] = [], close = CGRect.zero
        walk { s in
            if s.elementType == .staticText, Self.names.contains(s.label) { names.append((name: s.label, frame: s.frame)) }
            if s.elementType == .button, s.label == "Close", s.frame.maxY > close.maxY { close = s.frame }
        }
        if big { return names.max { $0.frame.height < $1.frame.height }?.name }
        return names.first { name, frame in
            let left = close.maxX - frame.minX, down = frame.midY - close.minY
            return left > 240 && left < 300 && down > 100 && down < 171
        }?.name
    }

    /// Uma lista: anda com o dedo a começar num canal, para cima e para baixo, e parado num deles abre-se o menu dele. O canal a dar fica o mesmo.
    /// [big]: ao lado da imagem, ou por baixo dela. [must]: tem mais do que cabe no ecrã. [on]: em que linhas se põe o dedo; [holds]: têm menu.
    private func list(_ name: String, big: Bool = false, must: Bool = true, holds: Bool = true, on kind: @escaping (String, CGRect) -> Bool = { _, _ in true }, line: UInt = #line) {
        let size = app.frame.size, corner = app.coordinate(withNormalizedOffset: .zero)
        // O canal (sem ser o que está a dar) mais perto desta altura do ecrã, fora do leitor pequeno e do que está escondido por cima da lista (ao alto, por
        // trás da imagem).
        func row(_ height: CGFloat) -> (name: String, at: CGVector)? {
            let highest = size.height * (big && size.height > size.width ? 0.68 : 0.27)
            let lowest = size.height * (big ? 0.95 : 0.76), right = size.width * (big ? 1 : 0.68), wanted = size.height * height
            var best: (name: String, at: CGVector)?
            for (label, frame) in rows() where !label.hasPrefix("Lumen Cinema") && kind(label, frame) {
                let x = frame.midX, y = frame.midY
                guard y > highest, y < lowest, x < right else { continue }
                if let old = best, abs(old.at.dy - wanted) <= abs(y - wanted) { continue }
                best = (name: label, at: CGVector(dx: x, dy: y))
            }
            return best
        }
        func same(_ when: String) {
            let now = playing(big: big)
            print("== \(name), \(when): \(now ?? "nothing") plays")
            XCTAssertEqual(now, "Lumen Cinema", "\(name), \(when): another channel plays, or it opened", line: line)
            XCTAssertNil(find("Watch", seconds: 0.3), "\(name), \(when): something opened", line: line)
        }
        for (up, speed) in [(true, XCUIGestureVelocity.default), (false, .slow)] {
            let before = rows(), way = up ? "up" : "down"
            guard let from = row(up ? 0.72 : 0.45) else { return XCTFail("\(name): no channel to put the finger on", line: line) }
            corner.withOffset(from.at).press(forDuration: 0.02, thenDragTo: corner.withOffset(CGVector(dx: from.at.dx, dy: from.at.dy + (up ? -220 : 220))), withVelocity: speed,
                                             thenHoldForDuration: 0)
            pause(1.8); shot("t-\(name)-\(way)")
            let after = rows(), steps = before.compactMap { label, frame in after[label].map { $0.minY - frame.minY } }.sorted()
            // (Nenhum dos de antes à vista: andou mais do que um ecrã.)
            let moved = steps.isEmpty ? (after.isEmpty ? 0 : (up ? -999 : 999)) : steps[steps.count / 2]
            print("== \(name): \(way) from \"\(from.name)\", the list moved by \(Int(moved)), \(after.count) channels in sight")
            if must { XCTAssertTrue(up ? moved < -40 : moved > 40, "\(name): the list does not go \(way), it moved by \(moved)", line: line) }
            same(way)
        }
        guard holds else { return }
        guard let held = row(0.5) else { return XCTFail("\(name): no channel to hold", line: line) }
        corner.withOffset(held.at).press(forDuration: 0.9)
        pause(2); shot("t-\(name)-held")
        // ("Add channel" também é um botão da página do canal; "Watch" só está no menu.)
        XCTAssertNotNil(find("Watch"), "\(name): holding \"\(held.name)\" does not open its menu", line: line)
        XCTAssertNotNil(find("Add channel"), "\(name): the menu of \"\(held.name)\" has no \"Add channel\"", line: line)
        if big { touch(0.3, 0.95, wait: 2) } else { touch(0.02, 0.98, wait: 2) }
        same("after holding")
    }

    /// Todas as listas de canais, com o iPad deitado: ao lado da imagem, os cartões, os favoritos, a tabela, e o guia (pelos nomes e pelos programas).
    /// (Pára-se o canal para gravar, minimiza-se o leitor, e a app continua a andar.)
    func testAired() {
        lie()
        open()
        tap("Channels", wait: 2)
        swipe((0.6, 0.8), (0.6, 0.3)); tap("Dusk TV", wait: 8); shot("a-channel")
        func guide() { find("Dusk TV")?.press(forDuration: 1.2); pause(1); shot("a-menu"); tap("TV guide", wait: 3) }
        guide()
        aired(guide) { touch(0.9, 0.85) }
        open(); tap("Recordings", wait: 2); shot("a-list")
    }

    func testListsScroll() {
        lie()
        open(["-AppColors", "black"] + Self.lumen + PhoneTests.stars)
        watch()
        tapGroup(); tap("All", wait: 2)
        list("beside-the-picture", big: true)
        tap("Channels", wait: 2); tap("All", wait: 2)
        list("cards")
        tap("Favourites", wait: 2)
        list("favourites")
        tap("Channels", wait: 2); tap("All", wait: 2); tap("List", wait: 2)
        list("table")
        tap("Pictures", wait: 2)
        tap("TV guide", wait: 3); tapGroup(); tap("All", wait: 2)
        // (Um programa que já vai a meio está em parte por baixo dos nomes: o dedo fica nos que têm o meio à vista.)
        let width = app.frame.width
        list("guide-names") { label, _ in Self.names.contains(label) }
        list("guide-programmes", holds: false) { label, frame in !Self.names.contains(label) && frame.midX > width * 0.3 }
    }

    /// E ao alto, onde a lista fica por baixo da imagem. (Nas outras páginas os canais daqui cabem quase todos no ecrã.)
    func testListsScrollStanding() {
        open(["-AppColors", "black"] + Self.lumen + PhoneTests.stars)
        watch()
        tapGroup(); tap("All", wait: 2)
        list("under-the-picture", big: true)
        tap("Channels", wait: 2)
        list("standing-cards", must: false)
    }

    // MARK: O vídeo a ir com o dedo

    /// Onde está o leitor pequeno: em que metade do ecrã, e se em baixo. nil: não há. (Pelo X dele, que está no canto de cima, à direita.)
    private func corner() -> (left: Bool, low: Bool, middle: CGVector)? {
        var close = CGRect.zero
        walk { s in if s.elementType == .button, s.label == "Close", s.frame.maxY > close.maxY { close = s.frame } }
        guard !close.isEmpty else { return nil }
        let size = app.frame.size
        return (left: close.midX < size.width / 2, low: close.midY > size.height / 2, middle: CGVector(dx: close.midX - 120, dy: close.midY + 62))
    }

    /// Puxa a imagem; e o que ficou: grande, ou num canto, com o canal que estava.
    private func pull(_ name: String, _ from: (CGFloat, CGFloat), _ to: (CGFloat, CGFloat), _ speed: XCUIGestureVelocity = .default, left: Bool?, line: UInt = #line) {
        swipe(from, to, speed); pause(1); shot("u-\(name)")
        let big = find("Audio", seconds: 1) != nil, at = corner(), now = playing(big: big)
        print("== \(name): \(now ?? "nothing") plays, \(big ? "big" : at.map { ($0.left ? "left" : "right") + ($0.low ? ", low" : ", high") } ?? "nowhere")")
        XCTAssertEqual(now, "Lumen Cinema", "\(name): another channel plays", line: line)
        XCTAssertEqual(big, left == nil, "\(name): the picture is \(big ? "still big" : "small")", line: line)
        if let left, !big {
            XCTAssertEqual(at?.left, left, "\(name): the other corner", line: line)
            XCTAssertEqual(at?.low, true, "\(name): not at the bottom", line: line)
        }
    }

    /// O vídeo do leitor pequeno anda.
    private func smallMoves(_ name: String) {
        guard let at = corner() else { return XCTFail("there is no small player") }
        let size = app.frame.size
        // (Os do meio dele: sem o X, o nome nem a pausa. Num Mac do GitHub ocupado o canal daqui chega atrasado e o leitor pára até juntar uns segundos: espera-se
        // por ele, e fica escrito quanto foi.)
        moving(name, least: 3, only: CGRect(x: (at.middle.dx - 110) / size.width, y: (at.middle.dy - 25) / size.height, width: 200 / size.width, height: 50 / size.height), times: 5)
    }

    /// Um toque no leitor pequeno: grande outra vez.
    private func enlarge() {
        guard let at = corner() else { return XCTFail("there is no small player") }
        app.coordinate(withNormalizedOffset: .zero).withOffset(at.middle).tap()
        pause(2.5)
        sees("Audio")
    }

    /// Puxado para baixo fica no canto para onde o levaram, por cima da página de onde se veio, e lá fica; pouco, ou para cima, volta ao sítio dele.
    func testPulledToACorner() {
        lie()
        open(["-AppColors", "black"] + Self.lumen + PhoneTests.stars)
        watch(); shot("u-big")
        pull("a-little", (0.38, 0.25), (0.38, 0.31), .slow, left: nil)
        pull("upwards", (0.38, 0.4), (0.38, 0.15), left: nil)
        pull("to-the-left", (0.38, 0.25), (0.2, 0.75), left: true)
        // No início o canal não passa para a imagem grande de lá: fica onde o dedo o pôs.
        sees("All channels")
        smallMoves("u-left-moves")
        XCTAssertEqual(corner()?.left, true, "it does not stay in the corner")
        enlarge()
        pull("flicked-to-the-right", (0.38, 0.2), (0.5, 0.42), 3_000, left: false)
        // Indo a outro lado e voltando, o início é outra vez como sempre.
        tap("TV guide", wait: 3); shot("u-guide")
        enlarge()
        pull("back-in-the-guide", (0.38, 0.25), (0.6, 0.75), left: false)
        // (O "Tonight" só lá está até às sete e meia da tarde.)
        sees("Tomorrow")
        tap("Home screen", wait: 3); shot("u-home-as-always")
        XCTAssertNil(corner(), "the channel is not in the big picture of the home page")
    }

    /// Já no canto, a imagem continua a andar? Três filmes de oito idas: num ninguém pergunta nada à app; noutro também não, mas com o Mac muito ocupado; e no
    /// último lê-se o ecrã depois de cada uma, como os outros testes fazem. (Uma vez ficou parada uns segundos, num Mac lento: assim vê-se de quem é a culpa. O que
    /// a app sabe de cada ida está no registo dela, ver "Shown" e "Pull".)
    func testFilmedInTheCorners() {
        lie()
        open(["-AppColors", "black", "-LogShown", "YES"] + Self.lumen + PhoneTests.stars)
        watch()
        for how in ["alone", "busy", "read"] {
            if how == "busy" { ask("busy") }
            ask("film"); pause(7)
            print("== \(how): begins")
            for i in 0..<8 {
                let left = i % 2 == 0
                if how == "read", i == 1 { paper("sample"); pause(1) }
                swipe((0.38, 0.25), (left ? 0.2 : 0.6, 0.75)); pause(1)
                if how == "read" {
                    let began = Date(), at = corner()
                    print("== \(at?.left == left ? "in its corner" : "NOT in its corner"), read in \(Int(Date().timeIntervalSince(began) * 1000)) ms")
                }
                pause(5)
                touch(left ? 0.33 : 0.85, 0.86, wait: 3)
            }
            print("== \(how): ends")
            ask("cut")
            sees("Audio")
        }
    }

    /// Em ecrã inteiro, o da barra: o menu e os botões da página, tapados, dizem o mesmo e estão mais acima.
    private func tapLowest(_ text: String, line: UInt = #line) {
        _ = find(text)
        let all = app.buttons.matching(NSPredicate(format: "label == %@", text)).allElementsBoundByIndex.map(\.frame).filter { !$0.isEmpty }
        print("== \"\(text)\" at \(all.map { "\(Int($0.midX)),\(Int($0.midY))" })")
        guard let at = all.max(by: { $0.midY < $1.midY }) else { return XCTFail("\"\(text)\" is not on screen", line: line) }
        app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: at.midX, dy: at.midY)).tap()
        pause(1.5)
    }

    /// Os "Channels" que há para quem ouve o ecrã: a página de trás, e a do canal em ecrã inteiro, não contam. [wanted] nil: só se diz o que lá está.
    private func heard(_ name: String, _ wanted: Int?, line: UInt = #line) {
        var all: [CGRect] = [], fields = 0
        walk { s in
            if s.elementType == .button, s.label == "Channels", !s.frame.isEmpty { all.append(s.frame) }
            if s.elementType == .textField { fields += 1 }
        }
        print("== \(name): \"Channels\" at \(all.map { "\(Int($0.midX)),\(Int($0.midY))" }), \(fields) fields")
        guard let wanted else { return }
        XCTAssertEqual(all.count, wanted, "\(name): something behind is there for a screen reader", line: line)
        XCTAssertEqual(fields, 0, "\(name): the search behind is there for a screen reader", line: line)
    }

    /// Em ecrã inteiro puxá-lo sai dele. Com vários canais vão todos juntos, lado a lado ou um grande e os outros pequenos.
    func testPulledOutOfFullScreen() {
        lie()
        // Com um leitor de ecrã, o que está tapado não existe; e volta quando deixa de o estar.
        open(["-AppColors", "black", "-ScreenReader", "1"] + Self.lumen + PhoneTests.stars)
        watch(); shot("u-read-the-channel")
        heard("read, the channel's page", 1)
        tap("Full screen", wait: 2.5); shot("u-read-full-screen")
        heard("read, full screen", 1)
        tap("Exit full screen", wait: 2.5)
        heard("read, out of full screen", 1)
        tap("Home screen", wait: 2); shot("u-read-home"); sees("Your channels"); sees("Watch")
        print("== read, home: the menu can be touched: \(find("Channels", seconds: 3) != nil)")
        open(["-AppColors", "black"] + Self.lumen + PhoneTests.stars)
        watch()
        heard("the channel's page", nil)
        tap("Full screen", wait: 2.5)
        heard("full screen", nil)
        pull("full-a-little", (0.5, 0.2), (0.5, 0.27), .slow, left: nil)
        sees("Exit full screen")
        pull("out-of-full-screen", (0.5, 0.2), (0.45, 0.7), left: nil)
        sees("Full screen")
        // A fila dos canais é do dedo, em ecrã inteiro.
        tap("Full screen", wait: 2.5)
        tapLowest("Channels"); shot("u-row-open"); sees("Orbit Movies")
        // (À direita dos cartões: largado em cima de um, é carregar nele.)
        swipe((0.85, 0.84), (0.85, 0.985)); swipe((0.85, 0.86), (0.7, 0.86)); shot("u-row-of-channels")
        sees("Exit full screen")
        XCTAssertEqual(playing(big: true), "Lumen Cinema", "the finger on the row changed the channel")
        tap("Exit full screen", wait: 2.5)
        tap("Add channel", wait: 2); tap("Entertainment"); tap("Atlas Plus", wait: 8); shot("u-two")
        pull("two-to-the-left", (0.2, 0.25), (0.15, 0.75), left: true)
        smallMoves("u-two-move")
        enlarge(); shot("u-two-big-again")
    }

    /// Para um lado muda de canal, e ao contrário em árabe; para cima e para baixo já não.
    func testPulledSideways() {
        lie()
        open(["-AppColors", "black"] + Self.lumen + PhoneTests.stars)
        watch()
        func slide(_ name: String, _ left: Bool, _ wanted: String) {
            swipe((left ? 0.6 : 0.2, 0.25), (left ? 0.2 : 0.6, 0.25)); pause(5); shot("u-\(name)")
            let now = playing(big: true)
            print("== \(name): \(now ?? "nothing") plays")
            XCTAssertEqual(now, wanted, name)
        }
        slide("next", true, "Orbit Movies")
        slide("before", false, "Lumen Cinema")
        open(["-AppColors", "black", "-AppleLanguages", "(ar)", "-AppleLocale", "ar_AE"] + Self.lumen + PhoneTests.stars, until: nil)
        touch(0.75, 0.42, wait: 8); shot("u-arabic-big")
        swipe((0.5, 0.25), (0.85, 0.25)); pause(5); shot("u-arabic-next")
        print("== arabic, to the right: \(playing(big: true) ?? "nothing") plays")
        XCTAssertEqual(playing(big: true), "Orbit Movies", "in Arabic the next channel comes from the left")
        swipe((0.62, 0.25), (0.4, 0.75)); pause(1); shot("u-arabic-to-the-left")
        // (Em árabe não há "Audio": é a página de onde se veio que diz que ficou pequeno.)
        XCTAssertNil(find("الصوت", seconds: 1), "in Arabic the picture is still big")
        XCTAssertEqual(playing(big: true), "Orbit Movies", "in Arabic another channel plays")
    }

    func testPulledStanding() {
        open(["-AppColors", "black"] + Self.lumen + PhoneTests.stars)
        watch()
        pull("standing-to-the-right", (0.5, 0.2), (0.75, 0.75), left: false)
        enlarge()
        pull("standing-to-the-left", (0.5, 0.2), (0.25, 0.75), left: true)
    }

    /// A meio do caminho, para se ver o que aparece por trás; e um filme.
    func testPulledHalfWay() {
        lie()
        open(["-AppColors", "black", "-PullAt", "0.5,-200"] + Self.lumen + PhoneTests.stars)
        watch(9); shot("u-half-way")
        open(["-AppColors", "light", "-PullAt", "0.35,150"] + Self.lumen + PhoneTests.stars)
        watch(9); shot("u-a-third-of-the-way-in-light")
        open(["-AppColors", "black", "-PullAt", "0.5,-60,full"] + Self.lumen + PhoneTests.stars)
        watch(); tap("Full screen", wait: 9); shot("u-half-way-out-of-full-screen")
        stand()
        open(["-AppColors", "black", "-PullAt", "0.5,100"] + Self.lumen + PhoneTests.stars)
        watch(9); shot("u-half-way-standing")
        lie()
        open(["-AppColors", "black"] + Self.lumen + PhoneTests.stars)
        watch(); pause(3)
        // (O que grava o ecrã demora uns segundos a começar. E enquanto dura não se pergunta nada à app: ler o ecrã pára-a uns segundos, e via-se no filme.)
        let full = find("Full screen")?.frame ?? .zero, corner = app.coordinate(withNormalizedOffset: .zero)
        ask("film"); pause(7)
        swipe((0.38, 0.25), (0.2, 0.75)); pause(2)
        touch(0.33, 0.86, wait: 3)
        swipe((0.38, 0.2), (0.5, 0.42), 3_000); pause(2)
        touch(0.85, 0.86, wait: 3)
        swipe((0.38, 0.25), (0.38, 0.32), .slow); pause(1)
        corner.withOffset(CGVector(dx: full.midX, dy: full.midY)).tap(); pause(3)
        swipe((0.5, 0.2), (0.45, 0.7)); pause(2)
        ask("cut")
    }

    /// Os cantos ao contrário (o leitor com os de sempre, o resto redondo): cada zona muda toda.
    func testCornersTheOtherWay() {
        lie()
        open(["-AppColors", "black", "-Corners", "ours,round"]); shot("90-other-corners-home")
        watch(); tap("More"); shot("91-other-corners-more")
    }

    /// Os menus pretos, que crescem do que se carregou: o de um canal com o dedo parado nele, as listas de favoritos da estrela, os três pontos da página, o
    /// segundo canal escolhido com o nome, os números no canto da imagem, e os canais de reserva na ilha.
    func testMenus() {
        lie()
        open(["-AppColors", "black", "-UITestSettings", "favorite_lists_on=true", "-UITestSpare", "1"])
        watch()
        find("Orbit Movies")?.press(forDuration: 0.9); pause(2); shot("n0-out-of-a-channel")
        tap("Favourite", wait: 2); shot("n1-lists-of-a-channel")
        tap("New list", wait: 2); shot("n2-a-new-list")
        touch(0.3, 0.9); gone("New list")
        tap("Favourite", wait: 2); shot("n3-out-of-the-star")
        touch(0.3, 0.95)
        tap("Channels", wait: 2)
        find("Nova Films")?.press(forDuration: 0.9); pause(2); shot("n4-out-of-a-card")
        touch(0.02, 0.98)
        open(["-AppColors", "black", "-UITestSpare", "1"])
        watch()
        tap("Add channel", wait: 2); shot("n5-second-channel")
        tap("Demo", wait: 2); shot("n6-its-groups")
        tap("Search", wait: 2); app.typeText("atlas"); pause(2); shot("n7-search")
        tap("Atlas Plus", wait: 8); shot("n8-two-channels")
        tap("Close this channel", wait: 3)
        tap("Backup channel", wait: 3); shot("n9-backup-channels")
        tap("Add a channel", wait: 3); shot("n10-add-a-backup-channel")
        touch(0.3, 0.95, wait: 2); touch(0.3, 0.95, wait: 2)
        // Os da barra, deitado: o Mais, o áudio na própria barra, e as legendas com a imagem ao lado.
        tap("More", wait: 2); shot("n13-more-lying")
        touch(0.3, 0.95, wait: 1.5)
        // (O áudio e as legendas tomam o lugar da barra e da imagem: é tocar nela que os fecha.)
        tap("Audio", wait: 2.5); shot("n14-audio-lying")
        touch(0.3, 0.25, wait: 1.5)
        tap("Subtitles", wait: 2.5); shot("n15-subtitles-lying")
        tap("Size, Large", wait: 2); shot("n16-larger-letters-lying")
        touch(0.5, 0.3, wait: 2)
        // Em claro, com uma cor de destaque feita para o escuro.
        open(["-AppColors", "light", "-UITestSettings", "accent=gold", "-UITestSpare", "1"])
        shot("n17-gold-in-light-home")
        watch()
        tap("Favourite", wait: 2); shot("n18-gold-in-light-watching")
        tap("Subtitles", wait: 2.5); shot("n19-subtitles-in-light")
        touch(0.3, 0.95, wait: 2)
        tap("Favourites", wait: 2); shot("n20-gold-in-light-favourites")
        // E ao alto.
        stand()
        open(["-AppColors", "light", "-UITestSpare", "1"])
        watch(); tap("More", wait: 2); shot("n11-more-in-light")
        tap("Stream info", wait: 3); shot("n12-numbers-in-light")
    }

    func testSeveralChannels() {
        lie()
        open(["-AppColors", "black"])
        watch()
        for (name, channel) in [("two", "Atlas Plus"), ("three", "Fable Kids"), ("four", "Bright TV")] {
            tap("Add channel", wait: 2)
            tap("Entertainment")
            tap(channel, wait: 8)
            shot("40-\(name)-channels")
        }
        tap("Full screen", wait: 2.5); shot("41-four-full-screen")
        tap("Exit full screen", wait: 2.5)
        tap("TV guide", wait: 3); shot("42-four-in-the-corner")
    }

    func testStanding() {
        open(["-AppColors", "black"])
        shot("50-standing-home")
        tap("Groups"); shot("51-standing-menu")
        touch(0.9, 0.5)
        watch(); shot("52-standing-watching")
        tap("Full screen", wait: 2.5); shot("53-standing-full-screen")
        tapLowest("Channels"); shot("54-standing-row")
        tap("Exit full screen", wait: 2.5)
        tap("Home screen"); tap("Channels", wait: 2); shot("55-standing-channels")
        tap("TV guide", wait: 3); shot("56-standing-guide")
        tap("Settings"); shot("57-standing-settings")
    }

    func testColours() {
        lie()
        for look in ["light", "navy", "graphite", "channel", "warm"] {
            open(["-AppColors", look])
            shot("60-\(look)-home")
            watch(); shot("61-\(look)-watching")
            tap("TV guide", wait: 3); shot("62-\(look)-guide")
            guard look == "light" else { continue }
            tap("Channels", wait: 2); shot("63-light-channels")
            tap("Favourites"); shot("64-light-favourites")
            tap("Recordings"); shot("65-light-recordings")
            tap("Settings"); tap("Appearance"); shot("66-light-appearance")
            stand()
            tap("Home screen", wait: 3); shot("67-light-standing-home")
            lie(); shot("68-light-home-live")
        }
    }

    func testWords() {
        lie()
        open(["-AppColors", "black", "-AppleLanguages", "(de)", "-AppleLocale", "de_DE"], until: "Ansehen")
        shot("70-german-home")
        tap("Ansehen", wait: 6); shot("71-german-watching")
        let arabic = ["-AppleLanguages", "(ar)", "-AppleLocale", "ar_AE"]
        open(["-AppColors", "light"] + arabic, until: nil); shot("72-arabic-home")
        // (A imagem grande abre o canal.)
        touch(0.3, 0.3, wait: 6); shot("73-arabic-watching")
        tap("المزيد"); shot("73-arabic-more")
        open(["-AppColors", "black", "-PhoneTab", "guide"] + arabic, until: nil); shot("74-arabic-guide")
        open(["-AppColors", "black", "-PhoneTab", "menu"] + arabic, until: nil); shot("75-arabic-settings")
    }

    /// Quanto se está atrás do direto, quanto tem uma gravação, e os cartões que perguntam (ver counting).
    func testCounting() {
        lie()
        open(["-AppColors", "black"])
        watch(4)
        counting(to: "Reel 24", inMore: false)
    }

    /// A ilha dos avisos: um favorito, e cada coisa que ela diz (ver IslandDemo), deitado e em árabe ao alto.
    func testIsland() {
        lie()
        open(["-AppColors", "light"])
        watch()
        tap("Favourite", wait: 0.6); shot("i0-favourite")
        island("i1", ["-AppColors", "black"], every: 14, behind: "Settings")
        stand()
        island("i2-arabic", ["-AppColors", "light", "-AppleLanguages", "(ar)", "-AppleLocale", "ar_AE"], every: 14)
    }

    /// Ao lado de outra app (o desenho do iPhone), com as cores do iPad.
    func testNarrow() {
        for look in ["black", "light"] {
            open(["-PadWidth", "400", "-AppColors", look], until: "Groups")
            shot("80-narrow-\(look)-home")
            // (O cartão do último canal é um botão inteiro.)
            touch(0.24, 0.19, wait: 6); shot("81-narrow-\(look)-watching")
            tap("More"); shot("82-narrow-\(look)-more")
        }
    }
}

/// O iPhone: o leitor ao alto e deitado, a folha do "Mais", a fila dos canais, dois canais, e em alemão e árabe.
final class PhoneTests: TouchTests {
    /// O início, e o último canal. (O cartão dele é um botão inteiro.)
    private func watch(_ arguments: [String] = []) {
        // (O canal em pequeno começa sempre no mesmo canto, e não naquele onde o teste de antes o deixou.)
        open(arguments + ["-phone_mini_left", "NO", "-phone_mini_top", "NO"], until: arguments.isEmpty ? "Groups" : nil)
        touch(0.45, 0.28, wait: 8)
        // (Às vezes o início ainda está a chegar.)
        if arguments.isEmpty, find("Subtitles", seconds: 3) == nil { touch(0.45, 0.28, wait: 8) }
    }

    func testStanding() {
        open(until: "Groups"); shot("01-home")
        touch(0.45, 0.28, wait: 8); shot("02-standing")
        moving("03-standing-moves", least: 1)
        // Um toque na imagem esconde os botões; outro mostra-os. Dois seguidos num dos lados saltam 30 segundos.
        touch(0.5, 0.19)
        gone("Subtitles")
        touch(0.5, 0.19)
        sees("Subtitles")
        at(0.12, 0.19).doubleTap()
        shot("04-two-taps-on-the-left")
        pause(3); shot("05-after-the-jump")
        tap("Go live*", wait: 2.5)
        tap("Entertainment"); shot("06-another-group")
        tap("Channels"); shot("07-list-at-the-channel")
        tap("More"); shot("08-more")
        // (Um toque fora fecha-o.)
        touch(0.02, 0.6); gone("Sleep timer")
        tap("Audio"); shot("10-audio")
        touch(0.02, 0.6)
        tap("More"); tap("Aspect ratio"); shot("11-aspect-ratio")
        touch(0.02, 0.6)
        tap("Favourite")
        tap("Back", wait: 2.5); shot("12-small-player")
        mini.tap(); pause(2)
        swipe((0.9, 0.515), (0.2, 0.515))
        tap("News"); tap("Static 99", wait: 8)
        // (Entre duas tentativas diz outra vez que está a sintonizar.)
        sees("Try again"); shot("13-does-not-open")
        // (O último canal é por onde os outros testes começam.)
        tap("Daily World", wait: 5)
    }

    /// Quanto se está atrás do direto, quanto tem uma gravação, e os cartões que perguntam (ver counting).
    func testCounting() {
        watch()
        counting(to: "Reel 24", inMore: true)
    }

    func testAired() {
        watch()
        tap("Entertainment", wait: 2); tap("Dusk TV", wait: 8); shot("a-channel")
        func guide() { find("Dusk TV")?.press(forDuration: 1.2); pause(1); tap("TV guide", wait: 3) }
        guide()
        aired(guide) { mini.tap() }
        swipe((0.5, 0.53), (0.5, 0.98))
        open(["-PhoneTab", "recordings"], until: nil); shot("a-list")
        open(["-PhoneTab", "menu"], until: nil); tap("Playback", wait: 2)
        for _ in 0..<4 { swipe((0.5, 0.8), (0.5, 0.2)) }
        shot("a-setting")
        tap("Delete old recordings", wait: 2); shot("a-setting-days")
    }

    /// A ilha dos avisos: um favorito, e cada coisa que ela diz (ver IslandDemo), ao alto, deitado e em árabe.
    func testIsland() {
        watch()
        tap("Favourite", wait: 0.6); shot("i0-favourite")
        island("i1", [], behind: "Settings")
        lie()
        island("i2-lying", ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"])
        stand()
        island("i3-arabic", ["-AppleLanguages", "(ar)", "-AppleLocale", "ar_AE"])
    }

    /// Num iPhone com a ilha verdadeira a nossa sai dela: um favorito, o canal que se muda, um que não abre, a gravação que pergunta, e o PIN; as horas saem da
    /// frente enquanto ela lá está, e depois voltam.
    func testRealIsland() {
        watch(); shot("r0-nothing")
        tap("Favourite", wait: 0.8); shot("r1-favourite")
        pause(4); shot("r2-gone-again")
        tap("Orbit Movies", wait: 0.4); shot("r3-opening")
        pause(6)
        tap("More"); tap("Record", wait: 1); shot("r4-recording-starts")
        pause(6); shot("r5-small-one")
        tap("Reel 24", wait: 1.5); shot("r6-question")
        tap("Stop recording and switch", wait: 8)
        swipe((0.9, 0.515), (0.1, 0.515))
        tap("News"); tap("Static 99", wait: 9); shot("r7-does-not-open")
    }

    /// Um filme dela com os movimentos vinte vezes mais devagar (depois acelera-se), por cima de uma imagem parada: um aviso e uma pergunta.
    func testRealIslandFilm() {
        watch(); shot("still")
        let still = URL(fileURLWithPath: folder).appendingPathComponent("still.png").path
        open(["-IslandSlow", "20", "-UITestIsland", "1", "-UITestIslandEvery", "44", "-UITestIslandOnly", "2 4", "-UITestIslandStill", still], until: nil)
        touch(0.45, 0.28, wait: 1)
        ask("film")
        pause(250)
        ask("cut")
    }

    func testLying() {
        watch()
        tap("Full screen", wait: 3); shot("20-lying")
        moving("21-lying-moves")
        tap("Channels", wait: 3); shot("22-row-of-channels")
        tap("Reel 24", wait: 8); shot("23-changed-in-the-row")
        tapGroup(); shot("24-groups-of-the-row")
        touch(0.9, 0.2)
        // Voltar fecha primeiro a fila.
        tap("Exit full screen")
        gone("Orbit Movies")
        sees("Subtitles")
        tap("More"); shot("25-more")
        touch(0.3, 0.5)
        at(0.9, 0.4).doubleTap()
        shot("26-two-taps-on-the-right")
        tap("Exit full screen", wait: 3); shot("27-standing-again")
    }

    /// A imagem puxada para baixo fica pequena, por cima da página de onde se veio; puxada para cima volta a ser grande. Pouco, volta ao sítio. Para um lado
    /// muda de canal. Deitado, sai primeiro do ecrã inteiro.
    func testPulledDown() {
        watch(); shot("q0-big")
        // (Puxar esconde os botões; a página continua a ser a do canal.)
        swipe((0.5, 0.17), (0.5, 0.22), .slow); shot("q1-a-little")
        gone("Groups")
        touch(0.5, 0.17)
        sees("Subtitles")
        swipe((0.5, 0.17), (0.5, 0.55)); shot("q2-small")
        gone("Subtitles")
        sees("Groups")
        pause(3); shot("q3-small-later")

        mini.tap(); pause(2); shot("q4-big-again")
        sees("Subtitles")
        moving("q5-moves", least: 0)
        // Um piparote chega.
        app.descendants(matching: .any)["player:picture"].firstMatch.swipeDown(velocity: 2_500)
        pause(1.5); shot("q6-flicked")
        gone("Subtitles")
        mini.tap(); pause(2)
        sees("Subtitles")
        swipe((0.85, 0.17), (0.2, 0.17)); pause(6); shot("q7-next-channel")
        swipe((0.2, 0.17), (0.85, 0.17)); pause(6); shot("q8-channel-before")
        // Do guia volta-se ao guia.
        tap("Guide", wait: 2.5); shot("q9-guide")
        mini.tap(); pause(2)
        swipe((0.5, 0.17), (0.5, 0.55)); shot("q10-back-in-the-guide")
        mini.tap(); pause(2)
        tap("Full screen", wait: 3)
        swipe((0.5, 0.3), (0.5, 0.85)); pause(2); shot("q11-out-of-full-screen")
        sees("Subtitles")
        swipe((0.5, 0.17), (0.5, 0.55)); shot("q12-and-small")
        gone("Subtitles")
        // Largada quase em baixo e ainda a assentar (aqui dez vezes mais devagar): já se abre com um toque, e já se leva para outro canto.
        watch(["-PopSlow", "10"])
        pause(6)
        for name in ["tap", "carry"] {
            at(0.5, 0.17).press(forDuration: 0.02, thenDragTo: at(0.5, 0.8), withVelocity: .default, thenHoldForDuration: 0.1)
            shot("q15-\(name)-before")
            if name == "tap" {
                mini.tap(); pause(9); shot("q15-tap-at-once")
                gone("Groups")
            } else {
                carry(0, -500, wait: 9); isAt("q15-carry-at-once", left: false, top: true)
            }
        }
        // Parada a meio do caminho, e em árabe.
        for (name, words) in [("q13-on-the-way", [String]()), ("q14-on-the-way-arabic", ["-AppleLanguages", "(ar)", "-AppleLocale", "ar_AE"])] {
            open(["-PullAt", "0.45"] + words, until: nil)
            touch(words.isEmpty ? 0.45 : 0.55, 0.28, wait: 8); shot(name)
        }
    }

    // MARK: O canal em pequeno, nos quatro cantos

    private var mini: XCUIElement { app.descendants(matching: .any)["mini:player"].firstMatch }

    /// O dedo leva-o [dx], [dy], a partir do meio dele (por baixo dos botões).
    private func carry(_ dx: CGFloat, _ dy: CGFloat, _ speed: XCUIGestureVelocity = .default, wait: TimeInterval = 1.5) {
        let from = mini.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.65))
        from.press(forDuration: 0.02, thenDragTo: from.withOffset(CGVector(dx: dx, dy: dy)), withVelocity: speed, thenHoldForDuration: 0)
        pause(wait)
    }

    /// Está nesse canto, encostado à margem.
    private func isAt(_ name: String, left: Bool, top: Bool, line: UInt = #line) {
        shot(name)
        let size = app.frame.size, at = mini.frame
        print("== \(name): the small picture is at \(Int(at.minX)), \(Int(at.minY)), \(Int(at.width)) by \(Int(at.height)), on \(Int(size.width)) by \(Int(size.height))")
        guard !at.isEmpty else { return XCTFail("\(name): there is no small picture", line: line) }
        XCTAssertEqual(left ? at.minX : size.width - at.maxX, 14, accuracy: 2, "\(name): not at that side", line: line)
        XCTAssertEqual(at.midY < size.height / 2, top, "\(name): not at that end", line: line)
        XCTAssertEqual(at.width / at.height, 16 / 9, accuracy: 0.05, line: line)
    }

    /// Puxado para baixo fica num canto, e o dedo leva-o para os outros; o menu a encolher, a procura, a pausa, o X, e o canto de que se lembra.
    func testMiniCorners() {
        watch(); swipe((0.5, 0.17), (0.5, 0.55)); isAt("n1-pulled-down", left: false, top: false)
        gone("Subtitles"); sees("Groups")
        carry(-180, 0); isAt("n2-low-left", left: true, top: false)
        carry(0, -450); isAt("n3-high-left", left: true, top: true)
        carry(180, 20); isAt("n4-high-right", left: false, top: true)
        // Um piparote chega, e pouco volta ao sítio.
        carry(-60, 160, 2_000); isAt("n5-flicked", left: true, top: false)
        carry(40, -40, .slow); isAt("n6-a-little", left: true, top: false)
        let still = mini.frame
        moving("n7-moves", least: 0, only: CGRect(x: still.minX / app.frame.width + 0.05, y: (still.minY + 50) / app.frame.height, width: 0.3, height: 0.05), times: 5)
        // Em baixo anda com o menu: do lado do botão por cima dele, do outro ao lado.
        tap("Guide", wait: 2); tap("All", wait: 1.5)
        swipe((0.7, 0.65), (0.7, 0.4)); isAt("n8-over-the-button", left: true, top: false)
        shrunk()
        carry(180, 0); isAt("n9-beside-the-button", left: false, top: false)
        XCTAssertGreaterThan(mini.frame.maxY, app.frame.height - 24, "it does not come down when the menu shrinks")
        // Em cima não tapa a procura.
        foot(0.1, 47).tap(); pause(1.2); tap("Search", wait: 2)
        carry(0, -450); isAt("n10-search", left: false, top: true)
        XCTAssertGreaterThan(mini.frame.minY, app.textFields.firstMatch.frame.maxY, "it covers the search")
        // A pausa, e grande outra vez a partir de cima.
        tap("Pause", wait: 1.5); shot("n11-paused"); tap("Resume", wait: 1.5)
        mini.tap(); pause(2.5); shot("n12-big-again"); sees("Subtitles")
        // O botão devolve-o ao canto onde estava; puxado para baixo e para um lado, vai para esse, em baixo.
        tap("Back", wait: 2.5); isAt("n13-back-at-the-top", left: false, top: true)
        mini.tap(); pause(2.5)
        swipe((0.8, 0.17), (0.25, 0.6)); isAt("n14-pulled-to-the-left", left: true, top: false)
        // Da próxima vez está onde ficou.
        carry(0, -450); isAt("n15-left-there", left: true, top: true)
        open(until: "Groups"); touch(0.45, 0.28, wait: 8)
        if find("Subtitles", seconds: 3) == nil { touch(0.45, 0.28, wait: 8) }
        tap("Back", wait: 2.5); isAt("n16-remembered", left: true, top: true)
        tap("Close", wait: 1.5); shot("n17-closed")
        XCTAssertFalse(mini.exists, "the X does not close it")
    }

    /// Em árabe começa do outro lado; com dois canais tem a forma dos dois; e por cima de uma página clara.
    func testMiniLooks() {
        watch(Self.stars); tap("More"); tap("Second channel", wait: 2); tap("Movies", wait: 2); tap("Orbit Movies", wait: 8); shot("o0-two")
        swipe((0.5, 0.17), (0.5, 0.6)); pause(2); shot("o0-two-small")
        carry(0, -450); shot("o0-two-high"); mini.tap(); pause(2.5); shot("o0-two-big")
        open(["-AppleLanguages", "(ar)", "-AppleLocale", "ar_AE"], until: nil); touch(0.55, 0.28, wait: 9)
        swipe((0.5, 0.17), (0.5, 0.55)); pause(1); shot("o1-arabic")
        watch(Self.stars); swipe((0.5, 0.17), (0.5, 0.55)); tap("Favourites", wait: 2.5); shot("o5-favourites")
        carry(0, -450); shot("o6-favourites-high")
        for (name, part) in [("o7", "0.3"), ("o8", "0.75")] {
            watch(["-PullAt", part]); pause(4); shot("\(name)-on-the-way")
        }
    }

    /// Um filme: puxado para baixo, pelos quatro cantos, a ler o guia, e grande outra vez. (Seis vezes mais devagar; depois acelera-se.)
    func testMiniFilm() {
        watch(["-PopSlow", "6"] + Self.stars); pause(4)
        ask("film")
        swipe((0.5, 0.17), (0.5, 0.6), 160); pause(4)
        carry(0, -430, 160, wait: 4); carry(-190, 0, 100, wait: 4); carry(0, 430, 160, wait: 4); carry(190, 0, 100, wait: 4)
        mini.tap(); pause(5)
        ask("cut")
    }

    /// Um sítio do menu, contado do fim do ecrã: o meio da barra está a 52, e encolhido fica a 47.
    private func foot(_ x: CGFloat, _ up: CGFloat) -> XCUICoordinate { app.coordinate(withNormalizedOffset: CGVector(dx: x, dy: 1)).withOffset(CGVector(dx: 0, dy: -up)) }

    /// O separador [name] do menu, como o ouve quem não vê o ecrã. (O teste também encontra o que está escrito nele, que essa pessoa não ouve.)
    private func menu(_ name: String) -> XCUIElement { app.descendants(matching: .any)["menu:" + name].firstMatch }

    /// Só o botão redondo, ou a barra toda.
    private func shrunk(line: UInt = #line) { XCTAssertFalse(menu("menu").waitForExistence(timeout: 0.5), "the menu did not shrink", line: line) }
    private func whole(line: UInt = #line) { XCTAssertTrue(menu("menu").waitForExistence(timeout: 3), "the menu is not whole", line: line) }
    private func on(_ name: String, _ says: String, line: UInt = #line) { XCTAssertTrue(menu(name).isSelected, says, line: line) }

    /// O menu de vidro (desenho 95): com e sem o leitor pequeno; a encolher a ler para baixo, e a voltar para cima, no cimo, ao tocar no botão e noutra página; a
    /// lente com o dedo; e o leitor pequeno ao lado do botão, a tocar e a puxar.
    func testGlassMenu() {
        open(until: "Groups"); shot("g0-home-nothing-playing")
        tap("Guide", wait: 2); tap("All", wait: 1.5); shot("g1-at-rest-nothing-playing")
        on("guide", "the page of now is not the selected one")
        swipe((0.5, 0.75), (0.5, 0.5)); shot("g2-shrunk-nothing-playing")
        shrunk()
        // Tocar no botão só a abre: a página fica a mesma.
        foot(0.1, 47).tap(); pause(1.2); shot("g3-opened-by-its-button")
        whole()
        on("guide", "the button changed the page")
        swipe((0.5, 0.75), (0.5, 0.5)); shrunk()
        swipe((0.5, 0.45), (0.5, 0.62)); shot("g4-opened-by-going-up")
        whole()
        // Com um canal a dar.
        tap("TV", wait: 2)
        touch(0.45, 0.28, wait: 8)
        if find("Subtitles", seconds: 3) == nil { touch(0.45, 0.28, wait: 8) }
        swipe((0.5, 0.17), (0.5, 0.55)); shot("g5-home-with-the-player")
        tap("Guide", wait: 2); tap("All", wait: 1.5); shot("g6-at-rest-with-the-player")
        swipe((0.5, 0.7), (0.5, 0.45)); shot("g7-shrunk-with-the-player")
        shrunk()
        // Outra página abre-a.
        foot(0.1, 47).tap(); pause(1); tap("Favourites", wait: 1.5); shot("g8-favourites"); whole()
        tap("Guide", wait: 2); tap("All", wait: 1.5)
        swipe((0.5, 0.7), (0.5, 0.45)); shrunk()
        // Ao lado do botão, o canal em pequeno ainda se toca, e puxado para baixo volta a pousar lá.
        mini.tap(); pause(2); shot("g9-big-again"); sees("Subtitles")
        swipe((0.5, 0.75), (0.5, 0.5)); shot("g10-shrunk-under-the-channel")
        swipe((0.5, 0.17), (0.5, 0.6)); shot("g11-small-again")
        gone("Subtitles")
        // A lente: parada e a andar, larga-se noutro separador; para cima, não escolhe nada.
        let guide = foot(0.3, 52)
        guide.press(forDuration: 0.6, thenDragTo: foot(0.7, 52), withVelocity: .slow, thenHoldForDuration: 0.4)
        pause(1.5); shot("g12-the-lens-chose-search")
        on("search", "letting go does not choose the page under the lens")
        foot(0.7, 52).press(forDuration: 0.5, thenDragTo: foot(0.3, 220), withVelocity: .default, thenHoldForDuration: 0.1)
        pause(1.5)
        on("search", "leaving the bar upwards chooses a page")
        // A escrever, o teclado tapa-o.
        app.textFields.firstMatch.tap(); app.typeText("arena"); pause(2); shot("g13-typing")
    }

    /// O vidro e a lente por cima do que tem cor; e um filme de encolher e da lente.
    func testGlassFilm() {
        open(Self.stars, until: nil); pause(4); shot("c-home")
        open(["-PhoneTab", "favorites"] + Self.stars, until: nil); pause(4); shot("c-favourites")
        for at in ["1", "1.45", "2.2"] {
            open(["-PhoneTab", "favorites", "-MenuHold", at] + Self.stars, until: nil); pause(4); shot("c-lens-\(at)")
        }
        open(["-MenuHold", "0.4"] + Self.stars, until: nil); pause(4); shot("c-lens-home")
        watch(Self.stars); swipe((0.5, 0.17), (0.5, 0.6)); pause(3); shot("c-home-with-the-player")
        tap("Guide", wait: 3); tap("All", wait: 2); shot("c-guide-with-the-player")
        ask("film")
        swipe((0.5, 0.7), (0.5, 0.5)); pause(2.5)
        swipe((0.5, 0.45), (0.5, 0.62)); pause(2.5)
        swipe((0.5, 0.7), (0.5, 0.4)); pause(2.5)
        foot(0.1, 47).tap(); pause(2.5)
        foot(0.3, 52).press(forDuration: 0.7, thenDragTo: foot(0.7, 52), withVelocity: .slow, thenHoldForDuration: 0.6)
        pause(2.5)
        foot(0.7, 52).press(forDuration: 0.5, thenDragTo: foot(0.12, 52), withVelocity: .slow, thenHoldForDuration: 0.6)
        pause(2.5)
        foot(0.5, 52).tap(); pause(2.5)
        ask("cut")
    }

    /// O mesmo filme com os movimentos seis vezes mais devagar: o Mac do GitHub não desenha todas as imagens de um movimento com vidro. (Depois acelera-se.)
    func testGlassFilmSlowly() {
        watch(["-PopSlow", "6"] + Self.stars); pause(4)
        swipe((0.5, 0.17), (0.5, 0.8)); pause(6)
        tap("Guide", wait: 5); tap("All", wait: 3)
        ask("film")
        swipe((0.5, 0.7), (0.5, 0.5)); pause(6)
        swipe((0.5, 0.45), (0.5, 0.62)); pause(6)
        swipe((0.5, 0.7), (0.5, 0.4)); pause(6)
        foot(0.1, 47).tap(); pause(6)
        foot(0.3, 52).press(forDuration: 3, thenDragTo: foot(0.7, 52), withVelocity: 60, thenHoldForDuration: 3)
        pause(6)
        ask("cut")
    }

    /// Como ele fica: a lente a meio de dois separadores, em árabe, com letras grandes, e com a transparência reduzida.
    func testGlassMenuLooks() {
        let guide = ["-PhoneTab", "guide"], hold = ["-MenuHold", "1.45"]
        open(guide + hold, until: nil); shot("l1-lens")
        open(guide + ["-AppleLanguages", "(ar)", "-AppleLocale", "ar_AE"], until: nil); tap("الكل", wait: 1.5); shot("l2-arabic")
        swipe((0.5, 0.75), (0.5, 0.5)); shot("l3-arabic-shrunk")
        open(guide + ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE", "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityL"], until: nil)
        shot("l4-large-letters-german")
        open(guide + ["-PlainMenu", "YES"], until: nil); tap("All", wait: 1.5); shot("l5-reduced-transparency")
        swipe((0.5, 0.75), (0.5, 0.5)); shot("l6-reduced-transparency-shrunk")
        open(guide + hold + ["-PlainMenu", "YES"], until: nil); shot("l7-reduced-transparency-lens")
        open(["-PhoneTab", "menu"], until: nil); swipe((0.5, 0.75), (0.5, 0.35)); swipe((0.5, 0.75), (0.5, 0.1)); shot("l8-end-of-the-settings")
        // A meio de encolher, dez vezes mais devagar, com o leitor pequeno.
        watch(["-PopSlow", "10"]); pause(6)
        swipe((0.5, 0.17), (0.5, 0.8)); pause(8)
        tap("Guide", wait: 7); tap("All", wait: 2)
        swipe((0.5, 0.7), (0.5, 0.4)); shot("l9-shrinking")
        // Muito mais devagar: depois de um tempo parado vai para o sítio dele, sem saltar para lá.
        open(guide + ["-PopSlow", "60"], until: nil); tap("All", wait: 3)
        let rest = menu("guide").frame.midX
        swipe((0.5, 0.7), (0.5, 0.4))
        let x = menu("guide").frame.midX; shot("l10-on-the-way")
        XCTAssertTrue(x > 44 && x < rest - 1, "the menu jumps to its small shape instead of going there: from \(rest) it is already at \(x)")
    }

    // MARK: O fim de cada página

    private struct Thing: Equatable {
        let says: String
        let frame: CGRect
    }

    /// O que está escrito e se pode tocar no ecrã, tirando o menu e o canal em pequeno.
    private func things() -> [Thing] {
        guard let root = try? app.snapshot() else { return [] }
        let whole = root.frame, kinds: Set<XCUIElement.ElementType> = [.button, .staticText, .switch, .textField, .secureTextField, .link, .image]
        var all: [Thing] = []
        // (Com o teclado aberto há botões dele por baixo das teclas, que não são da página.)
        let keys = ["Emoji", "Dictate", "Next keyboard"]
        func walk(_ s: any XCUIElementSnapshot) {
            guard !s.identifier.hasPrefix("menu:"), s.identifier != "mini:player", s.elementType != .keyboard, !keys.contains(s.label) else { return }
            if kinds.contains(s.elementType), !s.label.isEmpty || s.elementType == .textField, s.frame.height > 0, s.frame.height < 400, s.frame.intersects(whole) {
                all.append(Thing(says: s.label, frame: s.frame))
            }
            s.children.forEach(walk)
        }
        walk(root)
        return all
    }

    /// Até ao fim da página: a última linha, ou o último botão, tem de ficar toda acima do menu (e do leitor pequeno), também com ele encolhido.
    /// [over]: quanto do fundo do ecrã está tapado; nil: o menu e, se houver, o leitor pequeno.
    private func end(_ name: String, over: CGFloat? = nil, line: UInt = #line) {
        var before: [Thing] = []
        for _ in 0..<16 {
            let now = things()
            if !before.isEmpty, now == before { break }
            before = now
            let from = app.keyboards.firstMatch.exists ? 0.55 : 0.68
            at(0.5, from).press(forDuration: 0.01, thenDragTo: at(0.5, 0.3), withVelocity: 2_500, thenHoldForDuration: 0)
            pause(0.9)
        }
        shot("e-\(name)")
        let high = app.frame.height, keys = app.keyboards.firstMatch, small = !menu("menu").exists
        // (Com o canal em grande o leitor pequeno está lá, por ver.)
        let player = mini.exists && find("Subtitles", seconds: 0.3) == nil ? mini.frame.height + 10 : 0
        guard let last = things().filter({ $0.frame.minY < high - 4 }).max(by: { $0.frame.maxY < $1.frame.maxY }) else { return XCTFail("\(name): nothing on the page", line: line) }
        // Encolhido tapa menos do que aberto: conta-se com ele aberto, que é como volta a ficar.
        let covered = over ?? (keys.exists && keys.frame.height > 0 ? high - keys.frame.minY : 84 + player)
        print("== \(name): \"\(last.says.prefix(40))\" ends at \(Int(last.frame.maxY)), free until \(Int(high - covered))\(small ? ", the menu had shrunk" : "")")
        if last.frame.maxY > high - covered + 1 { XCTFail("\(name): \"\(last.says)\" ends at \(last.frame.maxY), under what starts at \(high - covered)", line: line) }
    }

    fileprivate static let stars = ["-UITestFavorites", "lumen|orbit|nova|reel|bright|atlas|fable|meadow|arena1|arena2|pulse|daily|harbor|dusk"]

    /// As páginas todas, uma a uma. [player]: com um canal no leitor pequeno.
    private func ends(_ kind: String, _ arguments: [String] = [], player: Bool) {
        func page(_ tab: String?) {
            if player {
                watch(arguments + Self.stars)
                swipe((0.5, 0.17), (0.5, 0.6)); pause(2)
            } else {
                open(arguments + Self.stars, until: nil)
            }
            if let tab { app.descendants(matching: .any)["menu:" + tab].firstMatch.tap(); pause(2) }
        }
        page(nil); end("\(kind)-home")
        touch(0.75, 0.55, wait: 2); end("\(kind)-group")
        page("guide"); tap("All", wait: 1.5); end("\(kind)-guide")
        page("guide"); tap("Movies", wait: 1.5); end("\(kind)-guide-short")
        page("favorites"); end("\(kind)-favourites")
        page("favorites"); tap("Reorder", wait: 1.5); end("\(kind)-favourites-order")
        page("search"); end("\(kind)-search")
    }

    func testEndOfThePages() { ends("plain", player: false) }
    func testEndOfThePagesWithThePlayer() { ends("player", player: true) }

    /// A procura com o que se encontrou, com o teclado e sem ele; o canal em grande com a lista por baixo; e as folhas por cima da página.
    func testEndOfSearchChannelAndSheets() {
        open(["-PhoneTab", "search"], until: nil)
        app.textFields.firstMatch.tap(); app.typeText("te"); pause(3); shot("e-search-typing")
        end("search-found")
        for (tab, group) in [("All", "all"), ("Movies", "short")] {
            watch(Self.stars); tap(tab, wait: 1.5); end("channel-\(group)")
        }
        watch(Self.stars); swipe((0.5, 0.17), (0.5, 0.6)); pause(1)
        tap("Recordings", wait: 2); end("sheet-recordings", over: 0)
        open(["-PhoneTab", "menu"], until: nil); tap("Add playlist", wait: 2); end("sheet-add-playlist", over: 0)
        tap("Xtream", wait: 1); app.textFields.firstMatch.tap(); pause(2); end("sheet-add-playlist-typing")
        open(["-PhoneTab", "menu"], until: nil); tap("Appearance", wait: 2); tap("Language*", wait: 2); end("sheet-languages", over: 0)
    }

    /// As Definições, e cada página dentro delas.
    func testEndOfTheSettings() {
        open(["-PhoneTab", "menu"], until: nil); end("settings")
        for name in ["Playback", "Channels", "TV guide", "Appearance", "Parental controls", "Playback history"] {
            open(["-PhoneTab", "menu"], until: nil)
            for _ in 0..<4 where find(name, seconds: 1) == nil { swipe((0.5, 0.65), (0.5, 0.45)) }
            tap(name, wait: 2)
            end("settings-\(name.lowercased().replacingOccurrences(of: " ", with: "-"))")
        }
        open(["-PhoneTab", "menu"], until: nil); tap("Channels", wait: 2)
        for _ in 0..<4 where find("Visible groups", seconds: 1) == nil { swipe((0.5, 0.65), (0.5, 0.45)) }
        tap("Visible groups", wait: 2); end("sheet-visible-groups", over: 0)
    }

    /// As listas de canais andam com o dedo a começar numa linha; e parado nela, abre-se o menu dela.
    func testListsScroll() {
        for (name, words) in [("favourites", ["-PhoneTab", "favorites"]), ("guide", ["-PhoneTab", "guide"])] {
            open(words + Self.stars, until: nil)
            if name == "guide" { tap("All") }
            let before = things()
            swipe((0.4, 0.66), (0.4, 0.45)); shot("s-\(name)")
            XCTAssertNotEqual(before, things(), "\(name) does not scroll")
            XCTAssertNil(find("Subtitles", seconds: 0.5), "a swipe opened a channel")
        }
        watch(Self.stars); tap("Entertainment", wait: 2)
        hold("Atlas Plus"); shot("s-held"); sees("Add channel")
        touch(0.5, 0.17); gone("Add channel")
        tap("All")
        // (Para baixo, para trás, e para baixo devagar: a lista não chega ao fim.)
        for (n, speed) in [XCUIGestureVelocity.fast, .default, .slow].enumerated() {
            let before = things()
            swipe((0.4, n == 1 ? 0.62 : 0.8), (0.4, n == 1 ? 0.78 : 0.66), speed); shot("s-channel-\(n)")
            XCTAssertNotEqual(before, things(), "the list does not scroll")
        }
    }

    /// O início, as Definições e o formulário de uma lista, com letras grandes e em árabe.
    func testEndWithLargeTextAndInArabic() {
        for (kind, words) in [("large", ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityL"]), ("arabic", ["-AppleLanguages", "(ar)", "-AppleLocale", "ar_AE"])] {
            open(words + Self.stars, until: nil); end("\(kind)-home")
            watch(words + Self.stars); swipe((0.5, 0.17), (0.5, 0.6)); pause(1); end("\(kind)-home-player")
            open(["-PhoneTab", "menu"] + words, until: nil); end("\(kind)-settings")
            open(["-PhoneTab", "menu"] + words, until: nil)
            // (A linha "Adicionar lista", que é a última da primeira secção.)
            if let add = things().first(where: { $0.says.contains("Add playlist") || $0.says.contains("قائمة تشغيل") }) {
                at(0.5, add.frame.midY / app.frame.height).tap(); pause(2); end("\(kind)-sheet-add-playlist", over: 0)
            } else {
                XCTFail("no row to add a playlist in \(kind)")
            }
        }
    }

    /// Os menus pretos, que crescem do que se carregou: o de um canal com o dedo parado nele, as listas de favoritos da estrela, o "Mais" e as páginas dele, o
    /// áudio, as legendas por baixo da imagem (e ao lado dela, deitado), os números no canto, e os canais de reserva na ilha.
    func testMenus() {
        watch(["-UITestSettings", "favorite_lists_on=true", "-UITestSpare", "1"])
        tap("Entertainment", wait: 2)
        hold("Atlas Plus"); shot("m0-out-of-a-channel")
        tap("Favourite", wait: 2); shot("m1-lists-of-a-channel")
        tap("New list", wait: 2); shot("m2-a-new-list")
        touch(0.5, 0.17); gone("New list")
        tap("Favourite", wait: 2); shot("m3-out-of-the-star")
        touch(0.5, 0.17)
        tap("More", wait: 2); shot("m4-more")
        tap("Sleep timer", wait: 2); shot("m5-sleep-timer")
        touch(0.02, 0.6)
        tap("Subtitles", wait: 2.5); shot("m6-subtitles-below")
        tap("Size, Large", wait: 2); shot("m7-larger-letters")
        touch(0.5, 0.17, wait: 2); shot("m8-picture-back")
        tap("More"); tap("Stream info", wait: 3); shot("m9-numbers")
        touch(0.1, 0.9, wait: 2); shot("m10-numbers-small")
        tap("More"); tap("Backup channel", wait: 3); shot("m11-backup-channels")
        tap("Add a channel", wait: 3); shot("m12-add-a-backup-channel")
        touch(0.5, 0.97, wait: 2); shot("m13-back-in-the-list")
        touch(0.5, 0.97, wait: 2)
        tap("Full screen", wait: 3)
        tap("Audio", wait: 2.5); shot("m14-audio-lying")
        touch(0.5, 0.3, wait: 2)
        tap("Subtitles", wait: 2.5); shot("m15-subtitles-lying")
        touch(0.75, 0.4, wait: 2)
        tap("Exit full screen", wait: 3)
        // Em árabe, ao contrário.
        open(["-AppleLanguages", "(ar)", "-AppleLocale", "ar_AE"], until: nil)
        touch(0.55, 0.28, wait: 8)
        at(0.05, 0.085).tap(); pause(2); shot("m16-more-arabic")
    }

    /// O "Mais" deitado, onde não cabe todo: deslizar com o dedo numa linha só desliza (devagar, de repente, e a parar antes de largar); tocar nela abre-a.
    /// O mesmo nas escolhas da barra, que deslizam para o lado.
    func testMoreScrolls() {
        watch()
        tap("Full screen", wait: 3)
        tap("More", wait: 2); shot("s0-more")
        let row = "Aspect ratio", inside = "Stretch"
        for (name, up, speed, rest) in [("slowly", 90.0, XCUIGestureVelocity.slow, 0.0), ("resting", -90.0, .slow, 0.6), ("flick", 70.0, .fast, 0.0)] {
            guard let element = find(row) else { return XCTFail("\(row) is not on screen before \(name)") }
            let was = element.frame, from = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: was.midX, dy: was.midY))
            from.press(forDuration: 0.05, thenDragTo: from.withOffset(CGVector(dx: 0, dy: -up)), withVelocity: speed, thenHoldForDuration: rest)
            pause(1.5); shot("s1-\(name)")
            XCTAssertNil(find(inside, seconds: 1), "scrolling (\(name)) opened the row under the finger")
            print("== \(name): \(row) from \(was.midY) to \(find(row, seconds: 2)?.frame.midY ?? -1)")
        }
        tap(row, wait: 2); shot("s2-tapped")
        sees(inside)
    }

    /// Mantém o dedo no que diz [text].
    private func hold(_ text: String) {
        guard let element = find(text) else { return XCTFail("\"\(text)\" is not on screen") }
        element.press(forDuration: 0.9)
        pause(2)
    }

    /// O controlo parental: um grupo bloqueado abre-se com o PIN, e volta a pedi-lo a quem volta à app muito depois (aqui, 25 segundos). Fica outro canal no
    /// lugar do que estava a dar, com a pergunta por cima. Voltar logo não pede nada.
    func testLockedAgain() {
        open(["-UITestSettings", "pin=1234,locked_groups=[demo:Movies]", "-RelockSeconds", "25"], until: "Groups"); shot("p0-home")
        touch(0.45, 0.28, wait: 8)
        tap("🔒 Movies"); shot("p1-asks-for-the-group")
        // Um PIN que não serve: as bolas ficam vermelhas, a ilha abana a cabeça, e espera por outro.
        type(pin: "9999"); shot("p1-wrong")
        XCTAssertTrue(asksPin, "a wrong PIN is accepted")
        type(pin: "1234")
        tap("Orbit Movies", wait: 8); shot("p2-watching")
        XCTAssertFalse(asksPin, "the open group asks for the PIN again")
        leave(for: 3); shot("p3-back-soon")
        XCTAssertFalse(asksPin, "asks for the PIN after a few seconds")
        leave(for: 28); shot("p4-asks-again")
        XCTAssertTrue(app.buttons["pin:1"].firstMatch.waitForExistence(timeout: 12), "does not ask for the PIN after a long time away")
        shot("p4-asks-again-later")

        type(pin: "1234")
        pause(8); shot("p5-watching-again")
        XCTAssertFalse(asksPin, "the right PIN does not open the channel")
    }

    func testTwoChannels() {
        watch()
        tap("More"); tap("Second channel", wait: 2); shot("30-pick-a-channel")
        tap("Entertainment"); tap("Atlas Plus", wait: 8); shot("31-two-standing")
        tap("Full screen", wait: 3); shot("32-two-lying")
        tap("Exit full screen", wait: 3)
        tap("Close this channel")
        gone("Close this channel")
        shot("33-one-again")
    }

    func testWords() {
        watch(["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]); shot("40-german-standing")
        lie(); shot("41-german-lying"); stand()
        let arabic = ["-AppleLanguages", "(ar)", "-AppleLocale", "ar_AE"]
        open(arabic, until: nil); shot("42-arabic-home")
        touch(0.55, 0.28, wait: 8); shot("43-arabic-standing")
        // Em árabe a barra anda da direita para a esquerda: perto da ponta direita é o princípio do programa.
        touch(0.85, 0.247, wait: 4); shot("43-arabic-back-in-the-line")
        lie(); shot("44-arabic-lying")
        tap("القنوات"); shot("44-arabic-row"); stand()
        for tab in ["guide", "menu", "search"] {
            open(arabic + ["-PhoneTab", tab], until: nil)
            shot("45-arabic-\(tab)")
        }
    }
}
