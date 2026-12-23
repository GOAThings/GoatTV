import Foundation

/// O trabalho pesado que pode esperar: ler um guia de centenas de MB, comparar e gravar uma lista de dezenas de milhares de
/// canais. Corre fora da thread principal e com prioridade baixa, para não tirar tempo ao vídeo nem ao que está no ecrã.
/// Quem o espera deve correr também com prioridade baixa (`Task(priority: .utility)`), senão o sistema sobe a dele.
public enum Calm {
    /// Ao abrir uma lista que já se tem guardada, renovar os canais e o guia espera este tanto: é o canal a arrancar e a
    /// abertura a acabar (o mesmo que RefreshPolicy.SETTLE_MS no Android).
    public static let settle = Duration.seconds(12)

    public static func run<T: Sendable>(_ work: @escaping @Sendable () async throws -> T) async throws -> T {
        let task = Task.detached(priority: .utility, operation: work)
        return try await withTaskCancellationHandler { try await task.value } onCancel: { task.cancel() }
    }
}
