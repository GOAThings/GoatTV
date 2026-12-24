package android.content;

/** Não há nada no computador que abra o que se pediu. */
public class ActivityNotFoundException extends RuntimeException {
    public ActivityNotFoundException(String action) {
        super(action);
    }
}
