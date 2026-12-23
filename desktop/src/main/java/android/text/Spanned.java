package android.text;

/** Um texto com estilos dentro. Aqui as legendas são sempre texto simples. */
public interface Spanned extends CharSequence {
    <T> T[] getSpans(int start, int end, Class<T> type);

    int getSpanStart(Object span);

    int getSpanEnd(Object span);

    int getSpanFlags(Object span);
}
