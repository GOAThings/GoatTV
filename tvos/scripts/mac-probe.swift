// Prova passageira: que letra fica nas linhas de uma lista do macOS, posta de várias maneiras.
import AppKit
import SwiftUI

struct Fonted: ButtonStyle {
    let font: Font
    func makeBody(configuration: Configuration) -> some View { configuration.label.font(font) }
}

struct Forced: ButtonStyle {
    let font: Font
    func makeBody(configuration: Configuration) -> some View { configuration.label.transformEnvironment(\.font) { $0 = font } }
}

struct Rows: View {
    let big = Font(CTFontCreateWithName("Georgia" as CFString, 20, nil))
    var body: some View {
        Button {} label: { HStack { Text("1 style, system 20"); Spacer() } }.buttonStyle(Fonted(font: .system(size: 20)))
        Button {} label: { HStack { Text("2 style, CTFont 20"); Spacer() } }.buttonStyle(Fonted(font: big))
        Button {} label: { HStack { Text("3 style, environment"); Spacer() } }.buttonStyle(Forced(font: big))
        Button {} label: { HStack { Text("4 font on the label's stack"); Spacer() }.font(big) }
        Button {} label: { Text("5 font on the text").font(big) }
        HStack { Text("6 plain row, font on the stack") }.font(big)
        Text("7 plain text")
        Button {} label: { HStack { Text("8 style, foreground"); Spacer() }.foregroundStyle(.primary) }.buttonStyle(Fonted(font: big))
        Button {} label: { VStack { HStack { Text("9 no style, font outside"); Spacer() } } }.font(big)
        Toggle(isOn: .constant(true)) { Text("10 toggle, font outside") }.font(big)
    }
}

struct Probe: View {
    var body: some View {
        HStack(spacing: 0) {
            VStack { Text("List"); List { Rows() } }
            VStack { Text("List, font outside"); List { Rows() }.font(.system(size: 20)) }
            VStack { Text("plain style"); List { Rows() }.listStyle(.plain) }
            VStack { Text("scroll content hidden"); List { Rows() }.scrollContentBackground(.hidden).environment(\.font, .system(size: 20)) }
        }
        .frame(width: 1500, height: 620)
    }
}

let app = NSApplication.shared
app.setActivationPolicy(.regular)
let window = NSWindow(contentRect: CGRect(x: 40, y: 40, width: 1500, height: 620), styleMask: [.titled], backing: .buffered, defer: false)
window.contentView = NSHostingView(rootView: Probe())
window.makeKeyAndOrderFront(nil)
app.activate(ignoringOtherApps: true)
DispatchQueue.main.asyncAfter(deadline: .now() + 3) {
    let shot = Process()
    shot.executableURL = URL(fileURLWithPath: "/usr/sbin/screencapture")
    shot.arguments = ["-x", "-o", "-l\(window.windowNumber)", CommandLine.arguments[1]]
    try? shot.run()
    shot.waitUntilExit()
    exit(0)
}
app.run()
