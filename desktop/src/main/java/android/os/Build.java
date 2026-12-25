package android.os;

/** O computador, com os nomes que o Android usa para o aparelho. */
public final class Build {
    private Build() {}

    public static final String MANUFACTURER = "Windows";
    public static final String BRAND = "Windows";
    public static final String MODEL = "PC";
    public static final String DEVICE = "pc";
    public static final String PRODUCT = "pc";
    public static final String HARDWARE = "pc";
    public static final String ID = "";
    public static final String[] SUPPORTED_ABIS = {"x86_64"};

    /** O que a app faz conforme a versão do Android: aqui é o mais recente que ela conhece (as animações e o vidro). */
    public static final class VERSION {
        public static final int SDK_INT = VERSION_CODES.TIRAMISU;
        public static final String RELEASE = System.getProperty("os.name", "Windows").replace("Windows ", "") + " (" + System.getProperty("os.version", "") + ")";
        public static final String CODENAME = "REL";
    }

    public static final class VERSION_CODES {
        public static final int M = 23;
        public static final int N = 24;
        public static final int N_MR1 = 25;
        public static final int O = 26;
        public static final int P = 28;
        public static final int Q = 29;
        public static final int R = 30;
        public static final int S = 31;
        public static final int TIRAMISU = 33;
        public static final int UPSIDE_DOWN_CAKE = 34;
        public static final int VANILLA_ICE_CREAM = 35;
    }
}
