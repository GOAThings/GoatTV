package android.text;

/** Ver Spanned. */
public interface Spannable extends Spanned {
    void setSpan(Object span, int start, int end, int flags);

    void removeSpan(Object span);
}
