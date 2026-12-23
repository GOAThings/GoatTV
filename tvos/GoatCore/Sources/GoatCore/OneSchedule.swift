import Foundation

/// Um programa com horas: um EpgEntry, ou um ainda por gravar no guia (PackedProgrammes.Builder).
protocol Airing {
    var startMs: Int64 { get }
    var endMs: Int64 { get set }
    func hasTitle(of other: Self) -> Bool
}

extension Airing {
    fileprivate var length: Int64 { endMs - startMs }

    fileprivate func ending(at end: Int64) -> Self {
        var p = self
        p.endMs = end
        return p
    }
}

extension EpgEntry: Airing {
    func hasTitle(of other: EpgEntry) -> Bool { title == other.title }
}

/// Um só horário por canal. Muitos fornecedores juntam no mesmo guia dois ou mais horários do mesmo canal, de origens
/// diferentes: vêm um a seguir ao outro no ficheiro, iguais ou com uns minutos de diferença, e na grelha os programas
/// ficavam uns por cima dos outros (num guia a sério, em 1354 de 3184 canais). O mesmo no Android, com os mesmos testes:
/// OneSchedule.kt.
enum OneSchedule {
    /// Dois programas que se pisam até este tanto são só horas mal acertadas: o primeiro acaba quando o outro começa.
    private static let slack: Int64 = 5 * 60_000
    /// Um programa deste tamanho para cima pode ser só um tapa-buracos ("Pausa na programação").
    private static let long: Int64 = 3 * 3_600_000

    /// Quanto se podem pisar estes dois: nos programas curtos, menos do que nos outros.
    private static func tolerance<P: Airing>(_ a: P, _ b: P) -> Int64 { min(slack, a.length / 4, b.length / 4) }

    /// O horário do canal, por ordem e sem programas ao mesmo tempo, a partir dos programas como vêm no guia: fica o
    /// primeiro horário, e os outros só enchem as horas que ele não tem.
    static func of<P: Airing>(_ list: [P]) -> [P] {
        if list.indices.dropFirst().allSatisfy({ list[$0].startMs > list[$0 - 1].startMs && list[$0].startMs >= list[$0 - 1].endMs }) { return list }
        let late = fillers(list)
        var out: [P] = []
        out.reserveCapacity(list.count)
        var run: [P] = []
        for (i, p) in list.enumerated() {
            // As horas voltaram atrás: começa outro horário.
            if i > 0, p.startMs < list[i - 1].startMs {
                join(&out, untangled(run))
                run.removeAll(keepingCapacity: true)
            }
            if p.length > 0, !late.contains(i) { run.append(p) }
        }
        join(&out, untangled(run))
        for i in late {
            let p = list[i]
            let at = firstAfter(out, p.startMs)
            if at > 0, out[at - 1].endMs > p.startMs { continue }
            let end = at < out.count ? min(p.endMs, out[at].startMs) : p.endMs
            if end - p.startMs >= slack { out.insert(p.ending(at: end), at: at) }
        }
        return out
    }

    /// Um horário só, sem os programas que se pisam dentro dele ([run], por ordem de início).
    private static func untangled<P: Airing>(_ run: [P]) -> [P] {
        var out: [P] = []
        out.reserveCapacity(run.count)
        for (i, p) in run.enumerated() {
            guard let k = out.last, p.startMs < k.endMs else {
                out.append(p)
                continue
            }
            let slack = tolerance(k, p)
            let endTogether = abs(p.endMs - k.endMs) <= slack
            if p.startMs - k.startMs <= slack {
                // Começam e acabam juntos: é o mesmo, dito por outra origem.
                if endTogether { continue }
                // Um curto e um comprido: o curto se o resto vem contado a seguir ("Programa 21:15–23:59" e depois cada um
                // dos que dão), senão o comprido.
                let (short, full) = p.endMs < k.endMs ? (p, k) : (k, p)
                let next = run[(i + 1)...].first { $0.startMs >= short.endMs - slack }
                out[out.count - 1] = next.map { $0.startMs < full.endMs - slack } == true ? short : full
                continue
            }
            let over = k.endMs - p.startMs
            if over > slack {
                // O mesmo outra vez, com a hora de outra origem.
                if p.hasTitle(of: k) || (endTogether && over * 4 > k.length * 3) { continue }
                // O que vem depois de [k] no horário dele. Se [p] o pisa, [p] é que é de outro horário.
                var next = i + 1
                while next < run.count, run[next].startMs < k.endMs - slack { next += 1 }
                if next < run.count, run[next].startMs < p.endMs - slack { continue }
                // [p] acaba a meio de [k]: só fica se ele e os que vêm até ao fim de [k] contam a maior parte dessas horas.
                if p.endMs < k.endMs - slack {
                    var covered: Int64 = 0
                    var until = p.startMs
                    for q in run[i..<next] {
                        let end = min(q.endMs, k.endMs)
                        if end > until {
                            covered += end - max(q.startMs, until)
                            until = end
                        }
                    }
                    if covered * 2 < over { continue }
                }
            }
            out[out.count - 1].endMs = p.startMs
            out.append(p)
        }
        return out
    }

    /// Junta a [out] os programas de outro horário que cabem nas horas vazias dele.
    private static func join<P: Airing>(_ out: inout [P], _ run: [P]) {
        if out.isEmpty {
            out = run
            return
        }
        for p in run {
            let at = firstAfter(out, p.startMs)
            let before = at > 0 ? out[at - 1] : nil
            let after = at < out.count ? out[at] : nil
            if before?.startMs == p.startMs { continue }
            if let before, before.endMs - p.startMs > tolerance(before, p) { continue }
            if let after, p.endMs - after.startMs > tolerance(after, p) { continue }
            if let before, before.endMs > p.startMs { out[at - 1].endMs = p.startMs }
            out.insert(p.ending(at: min(p.endMs, after?.startMs ?? p.endMs)), at: at)
        }
    }

    /// Os programas compridos que outros contam ao pormenor ("Pausa na programação" das 18 às 22, com o que dá em outro
    /// horário): só ficam nas horas em que mais ninguém diz nada.
    private static func fillers<P: Airing>(_ list: [P]) -> [Int] {
        guard list.contains(where: { $0.length >= long }) else { return [] }
        let sorted = list.sorted { $0.startMs < $1.startMs }
        return list.indices.filter { i in
            let q = list[i]
            guard q.length >= long else { return false }
            var count = 0
            var covered: Int64 = 0
            var until = q.startMs
            for p in sorted {
                if p.startMs < q.startMs { continue }
                if p.startMs >= q.endMs { break }
                if p.endMs > q.endMs + slack || p.length * 2 > q.length || p.endMs <= until { continue }
                count += 1
                covered += p.endMs - max(p.startMs, until)
                until = p.endMs
            }
            return count >= 3 && covered * 2 >= q.length
        }
    }

    /// A posição do primeiro que começa depois de [t] (a lista vem por ordem).
    private static func firstAfter<P: Airing>(_ list: [P], _ t: Int64) -> Int {
        var low = 0
        var high = list.count
        while low < high {
            let mid = (low + high) / 2
            if list[mid].startMs <= t { low = mid + 1 } else { high = mid }
        }
        return low
    }
}
