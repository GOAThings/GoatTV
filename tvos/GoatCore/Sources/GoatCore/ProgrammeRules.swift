import GoatShared

// O que se mostra dos programas e dos canais: as regras são as do núcleo partilhado (EpgInfoRules, ListDividers), as mesmas do Android e
// do Windows.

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

extension EpgInfo {
    /// A descrição para mostrar por baixo de [line]: sem o episódio, que já lá está, nem a data que alguns guias lhe põem à frente.
    public var text: String? {
        GoatShared.EpgInfoRules.shared.text(info: GoatShared.EpgInfo(summary: summary, category: category, episode: episode, image: nil))
    }
}

extension Channel {
    /// Um separador da lista ("##### SPORT #####"): tem endereço como um canal, mas não dá nada.
    public var isDivider: Bool { GoatShared.ListDividers.shared.isDivider(name: name) }
}
