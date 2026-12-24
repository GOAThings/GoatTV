package android.content.res;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** A língua e o tamanho da janela, em dp. */
public class Configuration {
    public static final int ORIENTATION_PORTRAIT = 1;
    public static final int ORIENTATION_LANDSCAPE = 2;

    public List<Locale> locales = List.of(Locale.getDefault());
    public int orientation = ORIENTATION_LANDSCAPE;
    public int screenWidthDp;
    public int screenHeightDp;
    public int smallestScreenWidthDp;
    public int densityDpi = 160;
    public float fontScale = 1f;

    public Configuration() {}

    public Configuration(Configuration from) {
        locales = from.locales;
        orientation = from.orientation;
        screenWidthDp = from.screenWidthDp;
        screenHeightDp = from.screenHeightDp;
        smallestScreenWidthDp = from.smallestScreenWidthDp;
        densityDpi = from.densityDpi;
        fontScale = from.fontScale;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Configuration c && c.locales.equals(locales) && c.orientation == orientation && c.screenWidthDp == screenWidthDp &&
            c.screenHeightDp == screenHeightDp && c.smallestScreenWidthDp == smallestScreenWidthDp && c.densityDpi == densityDpi && c.fontScale == fontScale;
    }

    @Override
    public int hashCode() {
        return Objects.hash(locales, orientation, screenWidthDp, screenHeightDp, smallestScreenWidthDp, densityDpi, fontScale);
    }
}
