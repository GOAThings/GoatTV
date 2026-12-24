import SwiftUI

/*
 * As páginas com título, as folhas e a procura dos ecrãs partilhados. No iPhone e no iPad são a barra de cima e as folhas
 * do sistema; a janela do Mac não tem barra, por isso cada página escreve o título dela, com o botão de voltar, e uma
 * folha leva um tamanho e um botão para fechar (no Mac não se puxa para baixo).
 */

private struct StackRootKey: EnvironmentKey {
    static let defaultValue = false
}

private struct SheetKey: EnvironmentKey {
    static let defaultValue = false
}

extension EnvironmentValues {
    /// A primeira página de um NavigationStack (as que se abrem por cima dela têm o botão de voltar).
    fileprivate var stackRoot: Bool {
        get { self[StackRootKey.self] }
        set { self[StackRootKey.self] = newValue }
    }

    /// Dentro de uma folha com o botão de a fechar no canto.
    fileprivate var inSheet: Bool {
        get { self[SheetKey.self] }
        set { self[SheetKey.self] = newValue }
    }
}

enum SheetHeight { case medium, large }

/// O tamanho de uma folha: no Mac ela fica do tamanho do que tem dentro, e uma lista não tem nenhum.
@MainActor
private enum SheetSize {
    static let width: CGFloat = 560
    /// Nunca mais alta do que a janela.
    static var height: CGFloat { min(660, max(420, (NSApp.mainWindow?.frame.height ?? 820) - 90)) }
}

/// O do SwiftUI, a dizer às páginas qual é a primeira e com um tamanho para quando está numa folha (na janela, conta o
/// espaço que lhe dão).
struct NavigationStack<Root: View>: View {
    private let path: Binding<NavigationPath>?
    private let root: Root

    init(@ViewBuilder root: () -> Root) {
        path = nil
        self.root = root()
    }

    init(path: Binding<NavigationPath>, @ViewBuilder root: () -> Root) {
        self.path = path
        self.root = root()
    }

    var body: some View {
        Group {
            if let path {
                SwiftUI.NavigationStack(path: path) { first }
            } else {
                SwiftUI.NavigationStack { first }
            }
        }
        .scrollContentBackground(.hidden)
        .frame(idealWidth: SheetSize.width, idealHeight: SheetSize.height)
        .background(Theme.background)
        .modifier(SheetLook())
    }

    // (O que se põe na primeira página não passa para as que se abrem por cima dela.)
    private var first: some View { root.environment(\.stackRoot, true) }
}

/// A lista do SwiftUI, a dizer aos botões das linhas dela que valem pela linha toda, como no iPhone (ver MacButtonStyle).
struct List<Content: View>: View {
    private let content: Content

    init(@ViewBuilder content: () -> Content) { self.content = content() }

    init<Data: RandomAccessCollection, ID: Hashable, Row: View>(_ data: Data, id: KeyPath<Data.Element, ID>,
                                                               @ViewBuilder rowContent: @escaping (Data.Element) -> Row) where Content == ForEach<Data, ID, Row> {
        content = ForEach(data, id: id, content: rowContent)
    }

    var body: some View {
        SwiftUI.List { content }.environment(\.listRow, true)
    }
}

extension View {
    /// O título de uma página: aqui é ela que o escreve, em cima.
    func navigationTitle(_ title: String) -> some View { modifier(PageTitle(title: title)) }

    /// A procura de uma página, por baixo do título.
    func searchable(text: Binding<String>, prompt: String) -> some View { modifier(PageSearch(text: text, prompt: prompt)) }
    func searchable(text: Binding<String>, placement: SearchFieldPlacement, prompt: String) -> some View { modifier(PageSearch(text: text, prompt: prompt)) }

    /// No iPhone são as alturas de uma folha. Aqui é o que a folha precisa: o tamanho e como se fecha.
    /// (Com um tipo só daqui, o Swift não hesita entre este e o do SwiftUI.)
    func presentationDetents(_ heights: [SheetHeight]) -> some View { modifier(SheetFrame()) }
}

private struct PageTitle: ViewModifier {
    let title: String
    @Environment(\.dismiss) private var dismiss
    @Environment(\.stackRoot) private var root
    @Environment(\.inSheet) private var inSheet

    func body(content: Content) -> some View {
        content
            .safeAreaInset(edge: .top, spacing: 0) {
                HStack(spacing: 6) {
                    if !root {
                        Button { dismiss() } label: {
                            Image(systemName: "chevron.left").font(.system(size: 16, weight: .semibold)).foregroundStyle(Theme.textDim)
                                .frame(width: 32, height: 34).contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .padding(.leading, -8)
                    }
                    Text(title).font(.goat(size: 20, weight: .bold)).lineLimit(1)
                    Spacer(minLength: 0)
                }
                .foregroundStyle(Theme.text)
                // (À direita, numa folha, está o botão de a fechar.)
                .padding(.leading, 20).padding(.trailing, inSheet ? 56 : 20)
                .frame(height: 54)
                .background(Theme.background)
            }
            .navigationBarBackButtonHidden(true)
    }
}

private struct PageSearch: ViewModifier {
    @Binding var text: String
    let prompt: String

    func body(content: Content) -> some View {
        content.safeAreaInset(edge: .top, spacing: 0) {
            HStack(spacing: 10) {
                Image(systemName: "magnifyingglass").font(.system(size: 14, weight: .semibold)).foregroundStyle(Theme.textFaint)
                TextField(prompt, text: $text).textFieldStyle(.plain).font(.goat(size: 15))
                if !text.isEmpty {
                    Button { text = "" } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(Theme.textFaint) }.buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 12).frame(height: 38)
            .background(Color.white.opacity(0.08), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            .padding(.horizontal, 20).padding(.bottom, 10)
            .background(Theme.background)
        }
    }
}

/// O aspeto da app numa folha: ela é outra janela, e os estilos da raiz não chegam lá.
private struct SheetLook: ViewModifier {
    func body(content: Content) -> some View {
        content
            .macLook()
            .background(SheetWindow())
            .presentationBackground(Theme.background)
    }
}

/// A cor da janela da folha: vê-se por trás da faixa dos botões.
private struct SheetWindow: NSViewRepresentable {
    final class Finder: NSView {
        override func viewDidMoveToWindow() {
            super.viewDidMoveToWindow()
            window?.backgroundColor = NSColor(Theme.background)
        }
    }

    func makeNSView(context: Context) -> Finder { Finder() }
    func updateNSView(_ nsView: Finder, context: Context) {}
}

/// Uma folha do iPad, presa à janela da app: com um tamanho certo, um botão para a fechar e o Esc.
private struct SheetFrame: ViewModifier {
    @Environment(\.dismiss) private var dismiss

    func body(content: Content) -> some View {
        content
            .environment(\.inSheet, true)
            .frame(width: SheetSize.width, height: SheetSize.height)
            .background(Theme.background)
            .overlay(alignment: .topTrailing) {
                Button { dismiss() } label: {
                    Image(systemName: "xmark").font(.system(size: 13, weight: .bold)).foregroundStyle(Theme.textDim)
                        .frame(width: 30, height: 30)
                        .background(Color.white.opacity(0.1), in: Circle())
                        .contentShape(Circle())
                }
                .buttonStyle(.plain)
                .padding(12)
            }
            .onExitCommand { dismiss() }
            .modifier(SheetLook())
    }
}
