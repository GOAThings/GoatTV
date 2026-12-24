package android.content;

/** Só para as chamadas que o pedem; não guarda nada. */
public final class ContentResolver {
    static final ContentResolver INSTANCE = new ContentResolver();

    private ContentResolver() {}
}
