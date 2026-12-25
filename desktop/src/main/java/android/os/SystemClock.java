package android.os;

/** O tempo desde que o computador arrancou, que nunca anda para trás. */
public final class SystemClock {
    private SystemClock() {}

    public static long elapsedRealtimeNanos() {
        return System.nanoTime() - ORIGIN;
    }

    public static long elapsedRealtime() {
        return elapsedRealtimeNanos() / 1_000_000;
    }

    public static long uptimeMillis() {
        return elapsedRealtime();
    }

    public static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** O nanoTime pode começar em qualquer número; conta-se de uma hora antes, que há quem use o 0 para "nunca". */
    private static final long ORIGIN = System.nanoTime() - 3_600_000_000_000L;
}
