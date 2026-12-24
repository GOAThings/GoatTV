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

/// O tamanho de uma folha.
@MainActor
enum SheetSize {
    /// Nunca maior do que a janela. [scale]: o tamanho dos menus.
    static func of(_ scale: CGFloat) -> CGSize {
        let window = NSApp.mainWindow?.frame.size ?? CGSize(width: 1360, height: 820)
        return CGSize(width: min(560 * scale, max(560, window.width - 60)), height: min(660 * scale, max(420, window.height - 90)))
    }
}

enum SheetHeight { case medium, large }

extension View {
    /// No iPhone são as alturas de uma folha. Aqui é o que a folha precisa: o tamanho e como se fecha.
    /// (Com um tipo só daqui, o Swift não hesita entre este e o do SwiftUI.)
    func presentationDetents(_ heights: [SheetHeight]) -> some View { SheetFrame(content: self) }

    /// O fundo de um balão, também na seta dele.
    func balloonLook() -> some View { menuScaled().background(Theme.balloon.scaleEffect(1.6)).sheetLook() }

    /// O aspeto da app numa folha: ela é outra janela, e os estilos da raiz não chegam lá.
    func sheetLook() -> some View {
        macLook().foregroundStyle(Theme.text).presentationBackground(Theme.sheet).preferredColorScheme(Looks.shared.now.light ? .light : .dark)
    }
}

/// (Uma vista, e não um ViewModifier: o conteúdo de um destes não se pode levar para dentro de outra vista do AppKit.)
private struct SheetFrame<Content: View>: View {
    @Environment(\.dismiss) private var dismiss
    @State private var sheet = MacSheet()
    /// (Uma folha fica no tamanho com que abriu: mudá-lo a meio apagava o que lá se escreveu.)
    @State private var scale = MenuSize.shared.scale
    let content: Content

    var body: some View {
        let size = SheetSize.of(scale)
        Group {
            if scale == 1 { inside } else { MenuScaled(scale: scale) { inside } }
        }
        .frame(width: size.width, height: size.height)
        .onExitCommand { dismiss() }
        .sheetLook()
    }

    private var inside: some View {
        content
            .environment(\.sheet, sheet)
            .environment(\.pageRoom, 0)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Theme.sheet)
            .overlay(alignment: .topTrailing) {
                if !sheet.titled { SheetClose { dismiss() }.padding(12) }
            }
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
