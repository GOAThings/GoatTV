package android.util;

/** O tamanho do ecrã, em píxeis. */
public class DisplayMetrics {
    public static final int DENSITY_DEFAULT = 160;

    public int widthPixels;
    public int heightPixels;
    public float density = 1f;
    public int densityDpi = DENSITY_DEFAULT;
}
