package android.text;

import android.view.View;
import java.util.Iterator;
import java.util.Locale;

/** Contas com textos. */
public final class TextUtils {
    private TextUtils() {}

    public static boolean isEmpty(CharSequence text) {
        return text == null || text.length() == 0;
    }

    public static boolean equals(CharSequence a, CharSequence b) {
        return a == b || (a != null && b != null && a.toString().contentEquals(b));
    }

    public static String join(CharSequence separator, Iterable<?> parts) {
        StringBuilder out = new StringBuilder();
        for (Iterator<?> i = parts.iterator(); i.hasNext(); ) {
            out.append(i.next());
            if (i.hasNext()) out.append(separator);
        }
        return out.toString();
    }

    public static String join(CharSequence separator, Object[] parts) {
        return join(separator, java.util.Arrays.asList(parts));
    }

    public static boolean isDigitsOnly(CharSequence text) {
        return text.chars().allMatch(Character::isDigit);
    }

    public static int getLayoutDirectionFromLocale(Locale locale) {
        return switch (locale.getLanguage()) {
            case "ar", "he", "iw", "fa", "ur" -> View.LAYOUT_DIRECTION_RTL;
            default -> View.LAYOUT_DIRECTION_LTR;
        };
    }
}
