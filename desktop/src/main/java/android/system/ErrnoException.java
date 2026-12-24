package android.system;

/** Um erro do sistema, com o número dele (no Windows o Java di-lo de outra maneira). */
public final class ErrnoException extends Exception {
    public final int errno;

    public ErrnoException(String function, int errno) {
        super(function + ": " + errno);
        this.errno = errno;
    }
}
