import GoatCore
import SwiftUI

/// O que se diz da ligação do canal a dar, igual em todas as apps.
extension NetVerdict {
    /// A cor do veredicto: verde se aguenta, âmbar se há um problema, neutro enquanto mede.
    var tone: Color {
        switch self {
        case .good: return Color(red: 0x4C / 255, green: 0xC3 / 255, blue: 0x8A / 255)
        case .slow, .gaps, .slowReply: return IslandColors.amber
        case .measuring: return Color.white.opacity(0.62)
        }
    }
}

extension Strings {
    func netTitle(_ st: NetState) -> String {
        switch st.verdict {
        case .measuring: return r("net_measuring")
        case .good: return r("net_good")
        case .slow: return r(st.link.wifi ? "net_slow_wifi" : "net_slow")
        case .gaps: return r("net_gaps")
        case .slowReply: return r("net_slow_reply")
        }
    }

    func netText(_ st: NetState) -> String {
        switch st.verdict {
        case .measuring: return r("net_measuring_sub")
        case .good: return r("net_good_sub", "\(st.bufferMs / 1000)")
        case .slow: return r("net_slow_sub", mbps(st.needsKbps ?? 0), mbps(st.gettingKbps ?? 0))
        case .gaps: return r("net_gaps_sub")
        case .slowReply: return r("net_slow_reply_sub", String(format: "%.1f", Double(st.replyMs ?? 0) / 1000))
        }
    }

    /// O veredicto numa palavra.
    func netShort(_ v: NetVerdict) -> String {
        switch v {
        case .measuring: return r("net_short_measuring")
        case .good: return r("net_short_good")
        case .slow: return r("net_short_slow")
        case .gaps: return r("net_short_gaps")
        case .slowReply: return r("net_short_reply")
        }
    }

    func netLink(_ l: NetLink) -> String {
        l.cable ? r("net_cable") : (l.wifi ? r("net_wifi_plain") : r("net_unknown"))
    }
}

extension NetLink {
    var icon: String { cable ? "cable.connector" : "wifi" }
}
