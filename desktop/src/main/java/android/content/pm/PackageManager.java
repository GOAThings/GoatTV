package android.content.pm;

/** O que o aparelho tem, pelos nomes do Android. */
public final class PackageManager {
    public static final PackageManager INSTANCE = new PackageManager();
    public static final int PERMISSION_GRANTED = 0;
    public static final String FEATURE_LEANBACK = "android.software.leanback";
    public static final String FEATURE_PICTURE_IN_PICTURE = "android.software.picture_in_picture";

    private PackageManager() {}

    /** Não há nenhuma app com esse nome. */
    public static class NameNotFoundException extends Exception {}

    public boolean hasSystemFeature(String name) {
        return FEATURE_PICTURE_IN_PICTURE.equals(name);
    }
}
