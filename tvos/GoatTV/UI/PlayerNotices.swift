import SwiftUI

/*
 * Os anéis da ilha dos avisos: à espera (enche-se, com os segundos no meio) e a ligar (roda).
 */

/// Quanto tempo o cartão de versão nova fica no ecrã (como no Android).
let updateCardSeconds = 12

/// À espera da próxima tentativa ([nextTryAt], ao fim de [waitSeconds]): o anel enche-se com os segundos no meio. A
/// tentar (nil ou já passou): o anel roda.
struct CountdownRing: View {
    let nextTryAt: Date?
    let waitSeconds: TimeInterval
    var lineWidth: CGFloat = 4.5
    var fontSize: CGFloat = 22
    /// O traço do anel (os segundos no meio ficam sempre brancos).
    var color: Color = .white

    var body: some View {
        TimelineView(.animation) { timeline in
            let left = nextTryAt.map { $0.timeIntervalSince(timeline.date) } ?? 0
            ZStack {
                if left > 0, waitSeconds > 0 {
                    ProgressRing(fraction: 1 - left / waitSeconds, lineWidth: lineWidth, color: AnyShapeStyle(color))
                    Text("\(Int(left.rounded(.up)))")
                        .font(.goat(size: fontSize, weight: .bold).monospacedDigit())
                        .foregroundStyle(.white)
                } else {
                    SpinnerRing(date: timeline.date, lineWidth: lineWidth, color: color)
                }
            }
        }
    }
}

/// Anel que se enche até [fraction] (0…1), a começar em cima.
struct ProgressRing: View {
    let fraction: Double
    var lineWidth: CGFloat = 4.5
    var color: AnyShapeStyle = AnyShapeStyle(Color.white)

    var body: some View {
        ZStack {
            Circle().stroke(Color.white.opacity(0.18), lineWidth: lineWidth)
            Circle()
                .trim(from: 0, to: min(1, max(0, fraction)))
                .stroke(color, style: StrokeStyle(lineWidth: lineWidth, lineCap: .round))
                .rotationEffect(.degrees(-90))
        }
        .padding(lineWidth / 2)
    }
}

/// Anel a rodar (uma volta a cada 0,9 s): a ligar, sem se saber quanto falta.
struct SpinnerRing: View {
    let date: Date
    var lineWidth: CGFloat = 4.5
    var color: Color = .white

    var body: some View {
        let turn = date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 0.9) / 0.9 * 360
        ZStack {
            Circle().stroke(Color.white.opacity(0.18), lineWidth: lineWidth)
            Circle()
                .trim(from: 0, to: 100.0 / 360)
                .stroke(color, style: StrokeStyle(lineWidth: lineWidth, lineCap: .round))
                .rotationEffect(.degrees(turn - 90))
        }
        .padding(lineWidth / 2)
    }
}
