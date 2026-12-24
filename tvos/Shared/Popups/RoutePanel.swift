import GoatCore
import SwiftUI

/// Uma das fontes de um canal: como se chama lá, e em que lista está.
struct RouteStop: Equatable {
    let name: String
    let list: String
    var label: String { list.isEmpty ? name : "\(name) · \(list)" }
}

/// O caminho de fonte em fonte, enquanto se procura uma que dê: por onde já se passou, e onde se está. (A luz a correr: ver SourceRoute.)
@MainActor @Observable
final class RouteShow {
    let clock = PopClock()
    @ObservationIgnored let route = SourceRoute()
    private(set) var stops: [RouteStop] = []
    private(set) var marks: [SourceRoute.Mark] = []

    init() { clock.tick = { [weak self] now in self.map { !$0.route.rests(now) } ?? false } }

    /// A fonte em que se está.
    var at: Int { marks.lastIndex { $0 == .trying || $0 == .on } ?? 0 }
    var label: String? { stops.indices.contains(at) ? stops[at].label : nil }
    var on: Bool { marks.contains(.on) }

    /// O caminho do canal a dar: a fonte que está a abrir ou, com [on], a que já dá.
    func follow(_ model: AppModel, on: Bool) {
        guard let now = model.failoverNow else { return }
        let s = model.strings
        func stop(_ stream: FailoverStream) -> RouteStop { RouteStop(name: stream.channel.name, list: stream.sameList ? s.r("backup_this_playlist") : stream.playlist.name) }
        // (Escolhida à mão, a do canal não falhou: não está no caminho.)
        let main = model.failoverByHand ? [] : [RouteStop(name: model.current?.name ?? "", list: (model.proMode ? model.proFailedFrom : nil) ?? model.content?.playlist.name ?? "")]
        let gone = main + model.failoversTried.map(stop), all = gone + [stop(now)] + model.failoverQueue.map(stop)
        show(all, all.indices.map { $0 < gone.count ? .failed : $0 > gone.count ? .waiting : on ? .on : .trying })
    }

    func show(_ next: [RouteStop], _ now: [SourceRoute.Mark]) {
        guard next != stops || now != marks else { return }
        (stops, marks) = (next, now)
        route.mark(now, now: clock.start())
    }
}

/// A linha alargada com o caminho por baixo: uma pílula para cada fonte, e uma luz a correr da que falhou para a seguinte.
struct RoutePanel: View {
    @Environment(AppModel.self) private var model
    @Environment(\.islandFit) private var fit
    let show: RouteShow
    let channel: Channel

    var body: some View {
        let s = model.strings, title = show.on ? s.r("source_on", channel.name) : s.r("backup_connecting").withoutDots
        VStack(alignment: .leading, spacing: 0) {
            IslandLine(part: IslandPart(key: "route", title: title, sub: show.label, channel: channel))
            way
        }
        .frame(width: max(fit(660), min(fit.line, widths.reduce(0, +) + 2 * fit(42))), alignment: .leading)
    }

    /// Cada fonte, com o que a separa da anterior.
    private var widths: [CGFloat] {
        show.stops.enumerated().map { i, stop in RouteStopView.width(stop, fit) + (i == 0 ? 0 : fit(RouteWay.room)) }
    }

    /// Se não couberem todas, vê-se a parte onde se está.
    private var way: some View {
        let widths = self.widths, whole = widths.reduce(0, +), seen = min(fit.line, max(fit(660), whole + 2 * fit(42))) - 2 * fit(42)
        let before = widths.prefix(show.at).reduce(0, +), middle = before + (widths.indices.contains(show.at) ? widths[show.at] / 2 : 0)
        let left = min(max(0, middle - seen / 2), max(0, whole - seen))
        return HStack(spacing: 0) {
            ForEach(Array(show.stops.enumerated()), id: \.offset) { i, stop in
                if i > 0 { RouteWay(show: show, after: i - 1) }
                RouteStopView(show: show, at: i, stop: stop)
            }
        }
        .fixedSize()
        .offset(x: model.strings.lang == "ar" ? left : -left)
        .frame(width: seen, alignment: .leading)
        .clipped()
        .animation(.smooth(duration: 0.4), value: left)
        .padding(.horizontal, fit(42))
        .padding(.top, fit(12))
        .padding(.bottom, fit(30))
    }
}

private struct RouteStopView: View {
    @Environment(\.islandFit) private var fit
    let show: RouteShow
    let at: Int
    let stop: RouteStop

    static func width(_ stop: RouteStop, _ fit: IslandFit) -> CGFloat {
        (min(fit(240), GoatFont.width(stop.name, size: fit(25.5), weight: .semibold)) + fit(15 + 40 + 15 + 26) + 2).rounded(.up)
    }

    var body: some View {
        let now = show.clock.now
        // (Só passa a tentar quando a luz chega a ela.)
        let mark = show.marks.isEmpty ? .waiting : show.route.shown(at, now), lit = mark == .trying || mark == .on
        HStack(spacing: fit(15)) {
            Group {
                switch mark {
                case .waiting: Circle().fill(Color.white.opacity(0.34)).frame(width: fit(16), height: fit(16))
                case .trying: SpinningRing(color: IslandColors.blue, size: fit(40))
                case .failed: sign("xmark", IslandColors.failed).scaleEffect(show.route.pop(at, now))
                case .on: sign("checkmark", IslandColors.green).scaleEffect(show.route.pop(at, now))
                }
            }
            .frame(width: fit(40), height: fit(40))
            Text(stop.name).font(.goat(size: fit(25.5), weight: .semibold)).lineLimit(1).foregroundStyle(Color.white.opacity(lit ? 1 : mark == .failed ? 0.52 : 0.62))
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.leading, fit(15))
        .padding(.trailing, fit(26))
        .frame(width: Self.width(stop, fit), height: fit(69))
        .background(Color.white.opacity(lit ? 0.16 : 0.075), in: Capsule())
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(stop.label)
        .accessibilityIdentifier("route:\(at):\(mark.rawValue.lowercased())")
    }

    private func sign(_ icon: String, _ color: Color) -> some View {
        Image(systemName: icon).font(.system(size: fit(19), weight: .bold)).foregroundStyle(color).frame(width: fit(40), height: fit(40)).background(color.opacity(0.21), in: Circle())
    }
}

/// Entre duas fontes: a luz que corre da que falhou para a seguinte.
private struct RouteWay: View {
    @Environment(\.islandFit) private var fit
    let show: RouteShow
    let after: Int

    static let room: CGFloat = 12 + 46 + 12

    var body: some View {
        let long = show.route.light(after, show.clock.now)
        Capsule().fill(Color.white.opacity(0.16))
            .overlay(alignment: .leading) { Capsule().fill(IslandColors.blue).frame(width: fit(46) * long).opacity(long > 0 ? 1 : 0) }
            .frame(width: fit(46), height: fit(4.5))
            .padding(.horizontal, fit(12))
    }
}
