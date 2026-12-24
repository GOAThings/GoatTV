import CoreImage
import CoreImage.CIFilterBuiltins
import SwiftUI
import UIKit

/// Ligar a TV à conta: o endereço e o código, e um QR, para aprovar no telemóvel. O mesmo ecrã do GoatTV Android
/// (ActivationScreen.kt), num painel do tamanho do das boas-vindas, que é de onde se vem.
struct ActivationView: View {
    @Environment(AppModel.self) private var model
    @FocusState private var focused: Bool

    var body: some View {
        let s = model.strings
        let a = model.activation
        HStack(spacing: 100) {
            VStack(alignment: .leading, spacing: 0) {
                BrandMark(scale: 0.45)
                Text(s.r("activate_title")).font(.goat(size: 56, weight: .bold)).padding(.top, 18)
                Text(s.r("activate_go_to")).font(.goat(size: 30, weight: .semibold)).foregroundStyle(Theme.textDim).padding(.top, 34)
                // O endereço vem do servidor; até chegar fica o espaço dele, para nada saltar.
                Text(a.url ?? " ")
                    .font(.goat(size: 46, weight: .semibold))
                    .foregroundStyle(Theme.sky)
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
                    .padding(.top, 4)
                Text(s.r("activate_enter_code")).font(.goat(size: 30, weight: .semibold)).foregroundStyle(Theme.textDim).padding(.top, 26)
                Text(a.code ?? "· · ·")
                    .font(.goat(size: 128, weight: .bold))
                    .kerning(10)
                    .lineLimit(1)
                    .minimumScaleFactor(0.5)
                status(a)
                    .font(.goat(size: 27))
                    .foregroundStyle(a.error == nil ? Theme.textFaint : Theme.error)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.top, 16)
                // "Usar sem conta" da primeira vez, ou "Voltar" quando já há listas nesta TV.
                Button(s.r(model.isLocal ? "back_key_name" : "use_without_account")) { model.leaveActivation() }
                    .buttonStyle(PillButtonStyle())
                    .focused($focused)
                    .padding(.top, 34)
            }
            .frame(width: 880, alignment: .leading)

            VStack(spacing: 0) {
                RoundedRectangle(cornerRadius: Corners.side.panel, style: .continuous)
                    .fill(Color.white)
                    .frame(width: 480, height: 480)
                    .overlay {
                        if let qr = a.qrText.flatMap(QRCode.image) {
                            Image(uiImage: qr)
                                .interpolation(.none)
                                .resizable()
                                .frame(width: 416, height: 416)
                                .accessibilityLabel(s.r("activate_qr_description"))
                        }
                    }
                Text(s.r("activate_qr")).font(.goat(size: 26)).foregroundStyle(Theme.textDim).padding(.top, 26)
                Text(s.r("activate_no_account")).font(.goat(size: 26)).foregroundStyle(Theme.textFaint).padding(.top, 12)
            }
            .multilineTextAlignment(.center)
            .fixedSize(horizontal: false, vertical: true)
            .frame(width: 480)
        }
        .padding(64)
        .glass()
        .task {
            try? await Task.sleep(for: .milliseconds(80))
            focused = true
        }
    }

    /// O que está a acontecer: o erro, a pedir o código, ou "Expira em 9:42. Depois aparece um novo sozinho."
    @ViewBuilder
    private func status(_ a: AppModel.Activation) -> some View {
        if let error = a.error {
            Text(error)
        } else if a.code != nil, let expires = a.expires {
            TimelineView(.periodic(from: .now, by: 1)) { context in
                let left = max(0, Int(expires.timeIntervalSince(context.date)))
                Text(model.strings.r("activate_expires_text", "\(left / 60)").replacingOccurrences(of: "%2$02d", with: String(format: "%02d", left % 60)))
                    .monospacedDigit()
            }
        } else {
            Text(model.strings.r("activate_requesting"))
        }
    }
}

enum QRCode {
    static func image(_ text: String) -> UIImage? {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(text.utf8)
        filter.correctionLevel = "M"
        guard let output = filter.outputImage else { return nil }
        let scaled = output.transformed(by: CGAffineTransform(scaleX: 12, y: 12))
        guard let cg = CIContext().createCGImage(scaled, from: scaled.extent) else { return nil }
        return UIImage(cgImage: cg)
    }
}
