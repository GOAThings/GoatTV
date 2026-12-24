import GoatShared

/// Que cantos tem cada zona da app, em todos os aparelhos: os redondos, como os da ilha dos avisos, ou os de sempre. Muda-se numa linha do
/// núcleo partilhado (shared/…/ui/theme/CornerChoice.kt).
public enum CornerChoice {
    /// O leitor.
    public static var playerRound: Bool { GoatShared.CornerChoice.shared.PLAYER_ROUND }
    /// O resto.
    public static var restRound: Bool { GoatShared.CornerChoice.shared.REST_ROUND }
}
