import Foundation
import GoatShared

/// A imagem que o guia traz de um programa, com a regra do Android (EpgInfoRules, no código partilhado).
public enum ProgrammeImage {
    /// Um filme: sem episódio e com hora e um quarto ou mais. A imagem dele costuma ser o cartaz, ao alto.
    public static func isFilm(_ entry: EpgEntry) -> Bool {
        let info = entry.info?.episode.map { GoatShared.EpgInfo(summary: nil, category: nil, episode: $0, image: nil) }
        return GoatShared.EpgInfoRules.shared.isFilm(entry: GoatShared.EpgEntry(title: entry.title, startMs: entry.startMs, endMs: entry.endMs, info: info))
    }

    /// A forma verdadeira da imagem (largura ÷ altura): há guias que as mandam todas apertadas em 840×1040.
    public static func ratio(width: Int, height: Int, film: Bool) -> Double {
        Double(GoatShared.EpgInfoRules.shared.pictureRatio(width: Int32(clamping: width), height: Int32(clamping: height), film: film))
    }
}
