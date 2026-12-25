package android.view;

/** Ver DisplayManager. */
public abstract class Display {
    public static final int DEFAULT_DISPLAY = 0;

    public abstract HdrCapabilities getHdrCapabilities();

    public abstract Mode getMode();

    public abstract void getRealMetrics(android.util.DisplayMetrics into);

    public abstract static class HdrCapabilities {
        public static final int HDR_TYPE_DOLBY_VISION = 1;
        public static final int HDR_TYPE_HDR10 = 2;
        public static final int HDR_TYPE_HLG = 3;

        public abstract int[] getSupportedHdrTypes();
    }

    public abstract static class Mode {
        public abstract int[] getSupportedHdrTypes();
    }
}
