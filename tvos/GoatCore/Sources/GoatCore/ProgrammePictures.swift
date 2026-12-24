import GoatShared

/// As imagens que o guia traz dos programas: as regras são as do núcleo partilhado (EpgInfoRules), as mesmas do Android e do Windows.
extension EpgEntry {
    /// Um filme: a imagem dele costuma ser o cartaz, ao alto.
    public var isFilm: Bool {
        let episode = info?.episode
        return GoatShared.EpgInfoRules.shared.isFilm(entry: GoatShared.EpgEntry(title: title, startMs: startMs, endMs: endMs,
                                                                     info: episode.map { GoatShared.EpgInfo(summary: nil, category: nil, episode: $0, image: nil) }))
    }

    /// A forma verdadeira da imagem deste programa (largura ÷ altura), que chegou com estas medidas: há guias que as mandam apertadas.
    public func pictureRatio(width: Int, height: Int) -> Double {
        Double(GoatShared.EpgInfoRules.shared.pictureRatio(width: Int32(width), height: Int32(height), film: isFilm))
    }
}
