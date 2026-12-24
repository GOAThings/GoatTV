import GoatShared

/// Que cantos tem cada zona da app: os redondos ou os de sempre. A escolha é a mesma em todas as apps (CornerChoice.kt).
public enum CornerChoice {
    public static let playerRound = GoatShared.CornerChoice.shared.PLAYER_ROUND
    public static let restRound = GoatShared.CornerChoice.shared.REST_ROUND
}
