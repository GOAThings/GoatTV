package android.text;

import java.lang.reflect.Array;

/** Ver Spanned: um texto sem estilos. */
public final class SpannedString implements Spanned {
    private final String text;

    public SpannedString(CharSequence text) {
        this.text = text.toString();
    }

    public static SpannedString valueOf(CharSequence text) {
        return new SpannedString(text);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T[] getSpans(int start, int end, Class<T> type) {
        return (T[]) Array.newInstance(type, 0);
    }

    @Override
    public int getSpanStart(Object span) {
        return -1;
    }

    @Override
    public int getSpanEnd(Object span) {
        return -1;
    }

    @Override
    public int getSpanFlags(Object span) {
        return 0;
    }

    @Override
    public int length() {
        return text.length();
    }

    @Override
    public char charAt(int index) {
        return text.charAt(index);
    }

    @Override
    public CharSequence subSequence(int start, int end) {
        return text.subSequence(start, end);
    }

    @Override
    public String toString() {
        return text;
    }
}
