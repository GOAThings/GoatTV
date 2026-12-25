package android.os;

/** Os discos do Android; no Windows a app usa sempre a pasta de vídeos (ver Context.getExternalFilesDirs). */
public final class Environment {
    private Environment() {}

    public static final String MEDIA_MOUNTED = "mounted";
    public static final String DIRECTORY_MOVIES = "Movies";

    public static String getExternalStorageState(java.io.File path) {
        return MEDIA_MOUNTED;
    }

    public static boolean isExternalStorageRemovable(java.io.File path) {
        return false;
    }
}
