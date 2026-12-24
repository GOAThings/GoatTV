package android.util;

/** O registo da app: no fim de cada linha, no terminal de quem a está a testar. Numa versão publicada só ficam os avisos. */
public final class Log {
    private Log() {}

    public static final int VERBOSE = 2;
    public static final int DEBUG = 3;
    public static final int INFO = 4;
    public static final int WARN = 5;
    public static final int ERROR = 6;

    private static final boolean QUIET = Boolean.getBoolean("goat.quiet");

    /** As últimas linhas, para o relatório que a pessoa envia (aqui não há logcat). */
    private static final int KEPT = 4_000;
    private static final java.util.ArrayDeque<String> LINES = new java.util.ArrayDeque<>();

    public static String recent() {
        synchronized (LINES) {
            return String.join("\n", LINES);
        }
    }

    public static int v(String tag, String text) {
        return write('V', tag, text, null);
    }

    public static int d(String tag, String text) {
        return write('D', tag, text, null);
    }

    public static int d(String tag, String text, Throwable error) {
        return write('D', tag, text, error);
    }

    public static int i(String tag, String text) {
        return write('I', tag, text, null);
    }

    public static int i(String tag, String text, Throwable error) {
        return write('I', tag, text, error);
    }

    public static int w(String tag, String text) {
        return write('W', tag, text, null);
    }

    public static int w(String tag, Throwable error) {
        return write('W', tag, "", error);
    }

    public static int w(String tag, String text, Throwable error) {
        return write('W', tag, text, error);
    }

    public static int e(String tag, String text) {
        return write('E', tag, text, null);
    }

    public static int e(String tag, String text, Throwable error) {
        return write('E', tag, text, error);
    }

    public static boolean isLoggable(String tag, int level) {
        return !QUIET || level >= WARN;
    }

    public static String getStackTraceString(Throwable error) {
        if (error == null) return "";
        java.io.StringWriter text = new java.io.StringWriter();
        error.printStackTrace(new java.io.PrintWriter(text));
        return text.toString();
    }

    private static int write(char level, String tag, String text, Throwable error) {
        java.time.LocalTime now = java.time.LocalTime.now();
        String line = String.format("%02d:%02d:%02d.%03d %c/%s: %s", now.getHour(), now.getMinute(), now.getSecond(), now.getNano() / 1_000_000, level, tag, text);
        if (error != null) line += "\n" + getStackTraceString(error).stripTrailing();
        synchronized (LINES) {
            LINES.addLast(line);
            if (LINES.size() > KEPT) LINES.removeFirst();
        }
        if (!QUIET || level == 'W' || level == 'E') System.out.println(line);
        return line.length();
    }
}
