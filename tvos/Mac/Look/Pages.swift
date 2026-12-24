import SwiftUI

/*
 * As páginas dos ecrãs partilhados: o título, os botões e a procura. No iPhone e no iPad são a barra de cima do sistema. A
 * janela do Mac não tem barra (os botões iam parar ao lado dos botões redondos dela), por isso é cada página que os escreve.
 */

private struct StackRootKey: EnvironmentKey {
    static let defaultValue = false
}

private struct PageButtonsKey: EnvironmentKey {
    static var defaultValue: [ToolbarItem] { [] }
}

extension EnvironmentValues {
    /// A primeira página de um NavigationStack (as que se abrem por cima dela têm o botão de voltar).
    fileprivate var stackRoot: Bool {
        get { self[StackRootKey.self] }
        set { self[StackRootKey.self] = newValue }
    }

    /// Os botões da página (ver toolbar), para o título os desenhar ao lado dele.
    fileprivate var pageButtons: [ToolbarItem] {
        get { self[PageButtonsKey.self] }
        set { self[PageButtonsKey.self] = newValue }
    }
}

/// O do SwiftUI, a dizer às páginas qual é a primeira e com um tamanho para quando está numa folha (na janela, conta o
/// espaço que lhe dão).
struct NavigationStack<Root: View>: View {
    @Environment(\.isPresented) private var presented
    @Environment(\.balloon) private var balloon
    @Environment(\.pageRoom) private var room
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
        // (Os de quem a abriu não são desta.)
        .environment(\.pageButtons, [])
        // (Uma folha não tem o mini-leitor por cima.)
        .environment(\.pageRoom, presented ? 0 : room)
        .scrollContentBackground(.hidden)
        .frame(idealWidth: SheetSize.width, idealHeight: SheetSize.height)
        .background(balloon != nil ? Theme.balloon : (presented ? Theme.sheet : Theme.page))
        .sheetLook()
    }

    // (O que se põe na primeira página não passa para as que se abrem por cima dela.)
    private var first: some View { root.environment(\.stackRoot, true) }
}

// MARK: Os botões de uma página

/// Um botão da página, e onde fica: à esquerda do título, ou à direita (o de confirmar em último).
struct ToolbarItem {
    enum Place: Int { case topBarLeading, automatic, topBarTrailing, cancellationAction, confirmationAction }

    let place: Place
    let view: AnyView

    init<Content: View>(placement: Place = .automatic, @ViewBuilder content: () -> Content) {
        place = placement
        view = AnyView(content())
    }

    /// Fecha a página (então não é preciso outro botão para isso).
    var closes: Bool { place.rawValue >= Place.topBarTrailing.rawValue }
}

/// Os botões que uma página pede. (É uma View, que não mostra nada, só para o Swift a preferir à que o SwiftUI pede no mesmo
/// sítio.)
struct PageButtons: View {
    var items: [ToolbarItem] = []
    var body: some View { EmptyView() }
}

@resultBuilder
enum PageButtonsBuilder {
    static func buildExpression(_ item: ToolbarItem) -> [ToolbarItem] { [item] }
    static func buildExpression<V: View>(_ view: V) -> [ToolbarItem] { [ToolbarItem { view }] }
    static func buildBlock(_ parts: [ToolbarItem]...) -> [ToolbarItem] { parts.flatMap { $0 } }
    static func buildOptional(_ part: [ToolbarItem]?) -> [ToolbarItem] { part ?? [] }
    static func buildFinalResult(_ items: [ToolbarItem]) -> PageButtons { PageButtons(items: items) }
}

/// Um botão ao lado do título: uma cápsula, cheia no que confirma. O Esc é o de cancelar e o Enter o de confirmar.
private struct PageButton: View {
    let item: ToolbarItem

    var body: some View {
        let button = item.view.buttonStyle(PageButtonStyle(strong: item.place == .confirmationAction))
        switch item.place {
        case .cancellationAction: button.keyboardShortcut(.cancelAction)
        case .confirmationAction: button.keyboardShortcut(.defaultAction)
        default: button
        }
    }
}

struct PageButtonStyle: ButtonStyle {
    var strong = false
    @Environment(\.isEnabled) private var enabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.goat(size: 14, weight: .semibold)).lineLimit(1).fixedSize()
            .foregroundStyle(strong ? Theme.onSolid : Theme.text)
            .padding(.horizontal, 13).frame(minWidth: 32, minHeight: 30)
            .background(strong ? Theme.solid : Theme.ink.opacity(0.1), in: Capsule())
            .contentShape(Capsule())
            .opacity(configuration.isPressed ? 0.6 : (enabled ? 1 : 0.4))
    }
}

// MARK: O título e a procura

extension View {
    /// O título de uma página: aqui é ela que o escreve, em cima.
    func navigationTitle(_ title: String) -> some View { modifier(PageTitle(title: title)) }

    /// Os botões de uma página: ao lado do título.
    func toolbar(@PageButtonsBuilder content: () -> PageButtons) -> some View { environment(\.pageButtons, content().items) }

    /// A procura de uma página, por baixo do título.
    func searchable(text: Binding<String>, prompt: String) -> some View { modifier(PageSearch(text: text, prompt: prompt)) }
    func searchable(text: Binding<String>, placement: SearchFieldPlacement, prompt: String) -> some View { modifier(PageSearch(text: text, prompt: prompt)) }
}

/// O título por cima da página (e não por cima do que ela desliza: assim não precisa de fundo).
private struct PageTitle: ViewModifier {
    let title: String
    @Environment(\.dismiss) private var dismiss
    @Environment(\.stackRoot) private var root
    @Environment(\.sheet) private var sheet
    @Environment(\.pageButtons) private var asked
    @Environment(\.balloon) private var balloon

    /// (Num balão não é preciso um botão para o fechar.)
    private var buttons: [ToolbarItem] { balloon == nil ? asked : asked.filter { $0.place != .cancellationAction } }

    func body(content: Content) -> some View {
        VStack(spacing: 0) {
            HStack(spacing: 8) {
                if !root {
                    Button { dismiss() } label: {
                        Image(systemName: "chevron.left").font(.system(size: 16, weight: .semibold)).foregroundStyle(Theme.textDim)
                            .frame(width: 32, height: 34).contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .padding(.leading, -8)
                }
                row(buttons.filter { $0.place == .topBarLeading })
                Text(title).font(.goat(size: 20, weight: .bold)).lineLimit(1)
                Spacer(minLength: 8)
                row(buttons.filter { $0.place != .topBarLeading }.sorted { $0.place.rawValue < $1.place.rawValue })
                if sheet != nil, root, balloon == nil, !buttons.contains(where: \.closes) { SheetClose { dismiss() } }
            }
            .foregroundStyle(Theme.text)
            .padding(.horizontal, 20)
            .frame(height: 54)
            content.frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .navigationBarBackButtonHidden(true)
        .onAppear { sheet?.titled = true }
    }

    private func row(_ items: [ToolbarItem]) -> some View {
        ForEach(items.indices, id: \.self) { PageButton(item: items[$0]) }
    }
}

private struct PageSearch: ViewModifier {
    @Binding var text: String
    let prompt: String

    func body(content: Content) -> some View {
        VStack(spacing: 0) {
            HStack(spacing: 10) {
                Image(systemName: "magnifyingglass").font(.system(size: 14, weight: .semibold)).foregroundStyle(Theme.textFaint)
                TextField(prompt, text: $text).textFieldStyle(.plain).font(.goat(size: 15))
                if !text.isEmpty {
                    Button { text = "" } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(Theme.textFaint) }.buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 12).frame(height: 38)
            .background(Theme.ink.opacity(0.08), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            .padding(.horizontal, 20).padding(.bottom, 10)
            content.frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }
}
