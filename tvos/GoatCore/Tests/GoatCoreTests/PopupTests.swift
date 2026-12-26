import CoreGraphics
import Foundation
@testable import GoatCore

/// Os popups: os números e as molas são os do Kotlin, e é lá que se testam; aqui vê-se que chegam ao Swift no sítio certo (nenhum trocado com outro).
extension CoreTests {
    private static func near(_ a: CGFloat, _ b: CGFloat, _ by: CGFloat = 1.5, _ what: String = "") throws {
        guard abs(a - b) <= by else { throw Failure(description: "\(what): \(a), and not \(b)") }
    }

    /// As cores de destaque são para o escuro: no fundo claro escurecem até se lerem, com o mesmo tom. (O branco lá é o preto dos botões.)
    static func accentsInLight() throws {
        let light = AccentColours.rgb(0xF2F3F6)
        try expect(AccentColours.contrast(AccentColours.rgb(0xFDE68A), light) < 1.3, true, "gold is not readable as it is")
        try expect(Set(AccentColours.all.keys), ["violet", "mint", "sunset", "gold", "white"])
        for (id, colours) in AccentColours.all where id != "white" {
            for c in colours {
                let now = AccentColours.readable(c, on: light)
                try expect(AccentColours.contrast(now, light) >= 3.2, true, "\(id) \(now)")
                // O mesmo tom: a parte mais forte e a mais fraca são as mesmas.
                try expect([c.x, c.y, c.z].firstIndex(of: c.max()), [now.x, now.y, now.z].firstIndex(of: now.max()), "\(id): another hue")
            }
        }
        // O que já se lê fica como está.
        let blue = AccentColours.rgb(0x1668D8)
        try expect(AccentColours.readable(blue, on: light) == blue, true)
    }

    /// Um menu que cresce do botão para cima, até parar, e volta para ele.
    static func popupMenu() throws {
        let shape = GrowShape(GrowShape.Look(pitch: 48, pill: 46, side: 8, pad: 10, foot: 3, round: 30)), button = CGRect(x: 300, y: 500, width: 90, height: 42)
        shape.open(button, round: 21, left: 100, width: 290, up: true, room: 480, rows: 5, chosen: 2, now: 0)
        try near(shape.frame(0).box.midX, button.midX, 40, "starts at the button")
        let open = shape.frame(5)
        try expect(shape.rests(5), true)
        try near(open.box.minX, 100, 1.5, "left"); try near(open.box.width, 290, 1.5, "width"); try near(open.box.maxY, button.maxY + 3, 1.5, "foot")
        try near(open.box.height, 10 * 2 + 5 * 48 + 42 + 3, 6, "height")
        try near(open.pill.height, 46, 1.5, "pill"); try near(open.pill.width, 290 - 16, 1.5, "pill's width"); try near(open.pill.minY, shape.rowTop(2, 5), 1.5, "pill on the row")
        // (Para cima, a primeira linha é a mais perto do botão.)
        try expect(shape.rowTop(0, 5) > shape.rowTop(4, 5), true)
        shape.choose(4, now: 6)
        try near(shape.frame(9).pill.minY, shape.rowTop(4, 9), 1.5, "pill goes to the row")
        shape.close(left: button.minX, width: button.width, now: 10)
        try expect(shape.closed(14), true)
    }

    /// A imagem do telemóvel entre os dois sítios, com o dedo e sozinha.
    static func popupPull() throws {
        let big = CGRect(x: 0, y: 0, width: 390, height: 220), little = CGRect(x: 16, y: 700, width: 84, height: 47), pull = PlayerPull(small: false)
        try expect(pull.frame(big, little, 0).picture, big)
        try expect(PlayerPull.upright(CGSize(width: 3, height: 20)), true)
        try expect(PlayerPull.upright(CGSize(width: 20, height: 3)), false)
        let way = PlayerPull.way(big, little)
        pull.grab(1)
        pull.drag(way / 2, way: way)
        let half = pull.frame(big, little, 1)
        try near(half.value, 0.5, 0.02, "half the way")
        try near(half.picture.midY, (big.midY + little.midY) / 2, 30, "follows the finger")
        // Largada a mais de um quarto do caminho, fica pequena; e com um botão volta.
        try expect(pull.drop(0, way: way, now: 1.1), true)
        let small = pull.frame(big, little, 5)
        try near(small.picture.minX, little.minX, 1.5, "small, left"); try near(small.picture.width, little.width, 1.5, "small, width"); try near(CGFloat(small.bar), 1, 0.02, "bar")
        try near(CGFloat(small.page), 0, 0.02, "page")
        pull.go(small: false, now: 6)
        try near(pull.frame(big, little, 10).picture.width, big.width, 1.5, "big again")
        // Para um lado: o canal a seguir, e o de antes; em árabe ao contrário.
        try expect(PlayerPull.channel(-200, speed: -300, width: 390, rtl: false), 1)
        try expect(PlayerPull.channel(200, speed: 300, width: 390, rtl: false), -1)
        try expect(PlayerPull.channel(200, speed: 300, width: 390, rtl: true), 1)
        try expect(PlayerPull.channel(4, speed: 0, width: 390, rtl: false), 0)
    }

    /// O vídeo do iPad puxado para um canto: vai com o dedo, e largado acaba no sítio, com o embalo dele.
    static func popupCornerPull() throws {
        let big = CGRect(x: 76, y: 24, width: 792, height: 446), small = CGRect(x: 888, y: 640, width: 304, height: 171), way = CornerPull.way(big, small)
        try near(way, small.midY - big.midY, 1, "way")
        try near(CornerPull.wayOut(800), 360, 1, "way out of the full screen")
        let half = CornerPull.picture(big, small, by: CGSize(width: -120, height: way / 2), way: way)
        try near(CornerPull.done(way / 2, way: way), 0.5, 0.01, "half")
        try near(half.midX, big.midX - 120, 1.5, "goes with the finger to the side"); try near(half.midY, big.midY + way / 2, 1.5, "and down")
        try near(half.width, (big.width + small.width) / 2, 1.5, "width")
        try expect(CornerPull.stays(way / 2, speed: 0, way: way), true)
        try expect(CornerPull.stays(way / 10, speed: 0, way: way), false)
        try expect(CornerPull.left(300, speed: 0, from: 76, to: 1210), true)
        try expect(CornerPull.left(900, speed: 0, from: 76, to: 1210), false)
        try near(CGFloat(CornerPull.page(CornerPull.turned(0))), 1, 0.01, "page"); try near(CGFloat(CornerPull.page(CornerPull.turned(1))), 0, 0.01, "page at the end")
        try near(CGFloat(CornerPull.behind(CornerPull.turned(0))), 0, 0.01, "behind"); try near(CGFloat(CornerPull.behind(CornerPull.turned(1))), 1, 0.01, "behind at the end")

        let flight = CornerFlight()
        flight.go(half, to: small, speed: CGSize(width: 900, height: 400), done: 0.5, end: 1, now: 10)
        try near(flight.rect(to: small, now: 10).midX, half.midX, 1, "leaves from where it is")
        // Continua para onde ia: logo a seguir já andou, para esse lado.
        try expect(flight.rect(to: small, now: 10.02).midX > half.midX + 10, true)
        try expect(flight.rests(10.02), false)
        let there = flight.rect(to: small, now: 14)
        try near(there.minX, small.minX, 1, "lands, left"); try near(there.minY, small.minY, 1, "lands, top"); try near(there.width, small.width, 1, "lands, width")
        try near(flight.done(14), 1, 0.01, "done"); try near(flight.turned(10.25), 1, 0.01, "the pages change first"); try expect(flight.rests(14), true)
        // O sítio mudou pelo caminho: acaba no novo.
        try near(flight.rect(to: small.offsetBy(dx: -50, dy: 0), now: 14).minX, small.minX - 50, 1, "another place")
    }

    /// O canal em pequeno: o dedo leva-o, e larga-se num dos quatro cantos.
    static func popupMini() throws {
        let menu = PhoneMenu(count: 5), window = MiniWindow(), page = CGSize(width: 390, height: 780), size = CGSize(width: 187, height: 105)
        menu.place(width: page.width, bottom: 794, rtl: false)
        func home(_ now: Double) -> CGRect { menu.corner(left: window.left, top: window.top, size: size, now: now) }
        try expect(home(0), CGRect(x: 390 - 14 - 187, y: 794 - 64 - PhoneMenu.gap - 105, width: 187, height: 105))
        // Levada para cima e para a esquerda, larga-se dali e acaba no canto.
        window.grab(1)
        window.drag(CGSize(width: -160, height: -400))
        let from = window.at(home(1), 1)
        try near(from.minX, 29, 1, "follows the finger")
        window.drop(from, speed: .zero, page: page)
        try expect(window.left && window.top, true)
        window.go(from, to: home(1), now: 1)
        try near(window.at(home(1), 1).minX, from.minX, 1, "leaves from there")
        try near(window.at(home(5), 5).minY, PhoneMenu.head, 1, "ends in the corner")
        try expect(window.rests(5), true)
        try expect(PhoneMenu.room(window: 105) - PhoneMenu.room(window: 0), 105 + PhoneMenu.gap)
    }

    /// Os números no canto: a linha pequena, o cartão, e outra vez a linha.
    static func popupCorner() throws {
        let card = CornerCard(small: CGSize(width: 222, height: 42), round: 30)
        card.show(0)
        try near(card.frame(4).width, 222, 1.5, "line, width"); try near(card.frame(4).height, 42, 1.5, "line, height"); try near(CGFloat(card.frame(4).line), 1, 0.02, "line is written")
        card.open(CGSize(width: 322, height: 400), now: 5)
        let open = card.frame(9)
        try near(open.width, 322, 1.5, "card, width"); try near(open.height, 400, 1.5, "card, height"); try near(open.round, 30, 1.5, "card, corners"); try near(CGFloat(open.card), 1, 0.02, "card is written")
        card.shrink(10)
        try near(card.frame(14).height, 42, 1.5, "small again")
        card.hide(15)
        try expect(card.closed(19), true)
    }

    /// Pegar numa linha e mudá-la de sítio: a pílula vai com ela.
    static func popupLift() throws {
        let list = LiftList()
        list.lay(["a", "b", "c"], now: 0)
        list.choose(1, now: 1)
        try near(list.pill(4), 1, 0.02, "pill on b"); try near(list.place("c", 4), 2, 0.02, "c is third")
        list.lift(true, now: 5)
        list.lay(["a", "c", "b"], now: 5.5)
        try expect(list.lifted, true)
        try near(list.place("b", 9), 2, 0.02, "b goes down"); try near(list.place("c", 9), 1, 0.02, "c makes room"); try near(list.pill(9), 2, 0.02, "the pill goes with b"); try near(list.held(9), 1, 0.05, "held")
        list.lift(false, now: 10)
        try near(list.held(14), 0, 0.02, "put down")
        try expect(list.rests(14), true)
    }
}
