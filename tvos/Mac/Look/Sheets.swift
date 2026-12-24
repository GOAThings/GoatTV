import SwiftUI

/*
 * As folhas dos ecrãs partilhados. No iPhone e no iPad puxam-se para baixo para fechar e têm alturas; no Mac ficam presas à
 * janela, do tamanho do que têm dentro (uma lista não tem nenhum), e fecham-se com um botão ou com o Esc.
 */

/// O que se sabe da folha onde se está: se a página dela tem título (e então é lá que está o botão de fechar).
@Observable
final class MacSheet {
    var titled = false
}

private struct MacSheetKey: EnvironmentKey {
    static var defaultValue: MacSheet? { nil }
}

extension EnvironmentValues {
    /// A folha onde se está; nil fora delas e nas que não pedem altura (essas trazem os botões delas).
    var sheet: MacSheet? {
        get { self[MacSheetKey.self] }
        set { self[MacSheetKey.self] = newValue }
    }
}

private struct BalloonKey: EnvironmentKey {
    static let defaultValue: CGSize? = nil
}

extension EnvironmentValues {
    /// Num balão preso a um botão (ver inBalloon): o tamanho dele.
    var balloon: CGSize? {
        get { self[BalloonKey.self] }
        set { self[BalloonKey.self] = newValue }
    }
}

/// O tamanho de uma folha.
@MainActor
enum SheetSize {
    static let width: CGFloat = 560
    /// Nunca mais alta do que a janela.
    static var height: CGFloat { min(660, max(420, (NSApp.mainWindow?.frame.height ?? 820) - 90)) }
}

enum SheetHeight { case medium, large }

extension View {
    /// No iPhone são as alturas de uma folha. Aqui é o que a folha precisa: o tamanho e como se fecha.
    /// (Com um tipo só daqui, o Swift não hesita entre este e o do SwiftUI.)
    func presentationDetents(_ heights: [SheetHeight]) -> some View { modifier(SheetFrame()) }

    /// O que seria uma folha, num balão preso a um botão. Fecha-se com um clique fora dele.
    func inBalloon(width: CGFloat, height: CGFloat) -> some View {
        environment(\.balloon, CGSize(width: width, height: height)).frame(width: width, height: height).balloonLook()
    }

    /// O fundo de um balão, também na seta dele.
    func balloonLook() -> some View { background(Theme.balloon.scaleEffect(1.6)).sheetLook() }

    /// O aspeto da app numa folha: ela é outra janela, e os estilos da raiz não chegam lá.
    func sheetLook() -> some View {
        macLook().foregroundStyle(Theme.text).presentationBackground(Theme.sheet).preferredColorScheme(Looks.shared.now.light ? .light : .dark)
    }
}

private struct SheetFrame: ViewModifier {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.balloon) private var balloon
    @State private var sheet = MacSheet()

    func body(content: Content) -> some View {
        content
            .environment(\.sheet, sheet)
            .environment(\.pageRoom, 0)
            .frame(width: balloon?.width ?? SheetSize.width, height: balloon?.height ?? SheetSize.height)
            .background(balloon == nil ? Theme.sheet : Theme.balloon)
            .overlay(alignment: .topTrailing) {
                if !sheet.titled, balloon == nil { SheetClose { dismiss() }.padding(12) }
            }
            .onExitCommand { dismiss() }
            .sheetLook()
    }
}

/// O X de uma folha.
struct SheetClose: View {
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: "xmark").font(.system(size: 13, weight: .bold)).foregroundStyle(Theme.textDim)
                .frame(width: 30, height: 30)
                .background(Theme.ink.opacity(0.1), in: Circle())
                .contentShape(Circle())
        }
        .buttonStyle(.plain)
    }
}
