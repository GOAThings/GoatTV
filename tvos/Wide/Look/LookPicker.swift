import GoatCore
import SwiftUI

/// As linhas das Definições → Aspeto que o iPad e o Mac têm a mais: as cores da app. A primeira segue o modo do sistema. Cada uma mostra
/// uma janela pequena, e muda logo tudo.
struct LookRows: View {
    @Environment(AppModel.self) private var model

    var body: some View { if !Looks.phone { rows } }

    private var rows: some View {
        let s = model.strings
        return VStack(alignment: .leading, spacing: 12) {
            Text(s.r("colours")).foregroundStyle(Theme.text)
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 132, maximum: 160), spacing: 14, alignment: .topLeading)], alignment: .leading, spacing: 14) {
                ForEach(Looks.Choice.allCases, id: \.self) { choice in
                    LookChoice(choice: choice, name: name(choice, s))
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 16).padding(.vertical, 14)
    }

    private func name(_ choice: Looks.Choice, _ s: Strings) -> String {
        switch choice {
        case .black: s.r("guide_color_black")
        // (O nome do sistema é igual em todas as línguas.)
        case .system: s.r("look_system").replacingOccurrences(of: "macOS", with: Desktop.system)
        default: s.r("look_\(choice.rawValue)")
        }
    }
}

private struct LookChoice: View {
    @Environment(AppModel.self) private var model
    let choice: Looks.Choice
    let name: String

    var body: some View {
        let on = Looks.shared.choice == choice
        let shape = RoundedRectangle(cornerRadius: TouchCorners.rest.picture, style: .continuous)
        Button { model.setPref("app_colors", .string(choice.rawValue)) } label: {
            VStack(alignment: .leading, spacing: 8) {
                window
                    .aspectRatio(132 / 82, contentMode: .fit)
                    .clipShape(shape)
                    .overlay(shape.strokeBorder(on ? AnyShapeStyle(Theme.accent(model.prefs.accent)) : AnyShapeStyle(Theme.ink.opacity(0.14)), lineWidth: on ? 2.5 : 1))
                Text(name).font(.goat(size: 13.5, weight: on ? .semibold : .medium)).foregroundStyle(on ? Theme.text : Theme.textDim)
                    .lineLimit(2).multilineTextAlignment(.leading)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
    }

    @ViewBuilder private var window: some View {
        let looks = Looks.shared
        if choice == .system {
            // Metade de cada: escura à esquerda, clara à direita.
            LookWindow(look: .black).overlay(LookWindow(look: .light).mask(Slanted()))
        } else {
            LookWindow(look: looks.look(choice), picture: choice == .channel ? looks.picture : nil)
        }
    }
}

private struct Slanted: Shape {
    func path(in r: CGRect) -> Path {
        Path { p in
            p.move(to: CGPoint(x: r.width * 0.62, y: 0))
            p.addLine(to: CGPoint(x: r.width, y: 0))
            p.addLine(to: CGPoint(x: r.width, y: r.height))
            p.addLine(to: CGPoint(x: r.width * 0.38, y: r.height))
        }
    }
}

/// Uma janela pequena com estas cores: o menu, uma imagem e umas linhas.
private struct LookWindow: View {
    let look: Look
    var picture: CGImage?

    var body: some View {
        ZStack {
            LookFill(look: look)
            if let picture { Image(decorative: picture, scale: 1).resizable().interpolation(.high) }
            Canvas { c, size in
                let u = size.width / 120
                func bar(_ x: CGFloat, _ y: CGFloat, _ w: CGFloat, _ h: CGFloat, _ fill: GraphicsContext.Shading, _ r: CGFloat? = nil) {
                    c.fill(Path(roundedRect: CGRect(x: x * u, y: y * u, width: w * u, height: h * u), cornerRadius: (r ?? h / 2) * u), with: fill)
                }
                if let side = look.side { c.fill(Path(CGRect(x: 0, y: 0, width: 30 * u, height: size.height)), with: .color(side.color)) }
                for i in 0..<4 { bar(7, 12 + CGFloat(i) * 11, i % 2 == 0 ? 17 : 13, 4, .color(look.text.color.opacity(i == 0 ? 0.85 : 0.34))) }
                bar(38, 10, 74, 28, .linearGradient(Gradient(colors: look.accent.map(\.color)), startPoint: CGPoint(x: 38 * u, y: 0), endPoint: CGPoint(x: 112 * u, y: 0)), 5)
                bar(43, 27, 18, 6, .color(look.solid.color))
                for i in 0..<3 { bar(38 + CGFloat(i) * 25.5, 45, 23, 15, .color(look.plate.color), 4) }
            }
        }
    }
}
