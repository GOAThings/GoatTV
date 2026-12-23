import SwiftUI

/*
 * O que o SwiftUI só tem no iPhone e no iPad e os ecrãs partilhados pedem. Num Mac não há teclado no ecrã, nem barra das
 * horas, nem modo de edição: não fazem nada, ou fazem o que faz sentido numa janela.
 */

enum PhoneKeyboard { case numberPad, URL }
enum PhoneCapitals { case never, characters }
enum PhoneBarTitle { case inline }

extension View {
    func keyboardType(_ type: PhoneKeyboard) -> some View { self }
    func textInputAutocapitalization(_ capitals: PhoneCapitals) -> some View { self }
    func navigationBarTitleDisplayMode(_ mode: PhoneBarTitle) -> some View { self }
    func statusBarHidden(_ hidden: Bool) -> some View { self }
}

/// A arrumar uma lista: no Mac as linhas arrastam-se sempre, sem um modo para isso.
enum EditMode { case active, inactive }

private struct EditModeKey: EnvironmentKey {
    static let defaultValue: Binding<EditMode>? = nil
}

extension EnvironmentValues {
    var editMode: Binding<EditMode>? {
        get { self[EditModeKey.self] }
        set { self[EditModeKey.self] = newValue }
    }
}

extension ContentShapeKinds {
    /// (O menu do botão direito não levanta a linha.)
    static var contextMenuPreview: ContentShapeKinds { [] }
}

extension ToolbarItemPlacement {
    static var topBarLeading: ToolbarItemPlacement { .navigation }
    static var topBarTrailing: ToolbarItemPlacement { .confirmationAction }
}

extension SearchFieldPlacement {
    enum Drawer { case always }
    static func navigationBarDrawer(displayMode: Drawer) -> SearchFieldPlacement { .automatic }
}

extension Color {
    /// Misturar duas cores (o do SwiftUI é só do macOS 15).
    func mix(with other: Color, by fraction: Double) -> Color {
        guard let mixed = NSColor(self).usingColorSpace(.sRGB)?.blended(withFraction: fraction, of: NSColor(other)) else { return self }
        return Color(nsColor: mixed)
    }
}
