package android.os;

/** A prioridade das threads (as do Java, as mais próximas) e o número do processo. */
public final class Process {
    private Process() {}

    public static final int THREAD_PRIORITY_LOWEST = 19;
    public static final int THREAD_PRIORITY_BACKGROUND = 10;
    public static final int THREAD_PRIORITY_DEFAULT = 0;
    public static final int THREAD_PRIORITY_DISPLAY = -4;
    public static final int THREAD_PRIORITY_AUDIO = -16;

    public static int myPid() {
        return (int) ProcessHandle.current().pid();
    }

    public static void setThreadPriority(int priority) {
        Thread.currentThread().setPriority(priority >= THREAD_PRIORITY_BACKGROUND ? Thread.MIN_PRIORITY + 1 : priority < 0 ? Thread.MAX_PRIORITY - 1 : Thread.NORM_PRIORITY);
    }
}
