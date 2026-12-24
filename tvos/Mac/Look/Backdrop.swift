import GoatCore
import SwiftUI

/// O que está por trás de todos os ecrãs: a cor do fundo, o degradê do azul ou, nas cores do canal, a imagem dele desfocada.
struct RootBackdrop: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let looks = Looks.shared
        ZStack {
            LookFill(look: looks.now)
            if looks.choice == .channel, let picture = looks.picture {
                Image(decorative: picture, scale: 1).resizable().interpolation(.high)
                    .id(ObjectIdentifier(picture))
                    .transition(.opacity)
            }
        }
        .animation(.easeInOut(duration: 0.9), value: looks.picture.map { ObjectIdentifier($0) })
        .ignoresSafeArea()
        // A escolha está nas definições da conta; antes de elas chegarem, valem as da última vez.
        .onChange(of: model.content == nil ? nil : model.prefs.desktopColors, initial: true) { _, id in if let id { looks.use(id) } }
        // As cores do canal a dar (ou do último): a imagem que se guarda dele muda-as, e mudar de canal também. Um canal ainda sem
        // imagem fica com as do anterior: um instante de preto entre dois parecia um erro.
        .task(id: looks.choice == .channel ? "\(model.content?.playlist.id ?? "")|\(model.current?.key ?? "")|\(LastPictures.shared.version)" : nil) {
            guard looks.choice == .channel, let channel = model.current,
                  let picture = await LastPictures.shared.image(model.content?.playlist.id, channel)?.cgImage else { return }
            let made = await Task.detached(priority: .utility) { ChannelLook.of(picture) }.value
            if let made, !Task.isCancelled { looks.follow(made.look, picture: made.picture) }
        }
    }
}

/// O fundo de um conjunto de cores.
struct LookFill: View {
    let look: Look

    var body: some View {
        if let wash = look.wash {
            LinearGradient(stops: [.init(color: wash[0].color, location: 0), .init(color: wash[1].color, location: 0.45), .init(color: wash[2].color, location: 1)],
                           startPoint: .topLeading, endPoint: UnitPoint(x: 0.55, y: 1))
        } else {
            look.background.color
        }
    }
}
