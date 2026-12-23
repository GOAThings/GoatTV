package android.content;

import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.util.Log;
import java.io.File;
import java.net.URI;
import java.util.concurrent.ConcurrentHashMap;

/** A app no computador: as pastas dela, os textos e o que se pede ao sistema. */
public class Context {
    public static final int MODE_PRIVATE = 0;
    public static final String ACTIVITY_SERVICE = "activity";
    public static final String AUDIO_SERVICE = "audio";
    public static final String CONNECTIVITY_SERVICE = "connectivity";
    public static final String DISPLAY_SERVICE = "display";
    public static final String NSD_SERVICE = "servicediscovery";
    public static final String WIFI_SERVICE = "wifi";
    public static final String WINDOW_SERVICE = "window";

    private static final ConcurrentHashMap<String, SharedPreferences> PREFERENCES = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Class<?>, Object> SERVICES = new ConcurrentHashMap<>();

    /** Um serviço do sistema que a app do Windows tem (ver getSystemService); os outros são null. */
    public static <T> void setService(Class<T> type, T service) {
        SERVICES.put(type, service);
    }

    private final File folder;
    private final Resources resources;

    /** @param folder a pasta da app, com tudo o que ela guarda */
    public Context(File folder, Configuration configuration) {
        this.folder = folder;
        this.resources = new Resources(configuration);
    }

    public final File getFolder() {
        return folder;
    }

    public Context getApplicationContext() {
        return this;
    }

    public Resources getResources() {
        return resources;
    }

    public Context createConfigurationContext(Configuration configuration) {
        return new Context(folder, configuration);
    }

    public SharedPreferences getSharedPreferences(String name, int mode) {
        File file = new File(folder, "preferences/" + name + ".json");
        return PREFERENCES.computeIfAbsent(file.getPath(), path -> new PreferencesFile(file));
    }

    public File getFilesDir() {
        return made("files");
    }

    public File getCacheDir() {
        return made("cache");
    }

    public File getExternalFilesDir(String type) {
        return made("files");
    }

    public File[] getExternalFilesDirs(String type) {
        return new File[] {getExternalFilesDir(type)};
    }

    private File made(String name) {
        File dir = new File(folder, name);
        dir.mkdirs();
        return dir;
    }

    public String getPackageName() {
        return "cc.slokker.itv";
    }

    public PackageManager getPackageManager() {
        return PackageManager.INSTANCE;
    }

    public ContentResolver getContentResolver() {
        return ContentResolver.INSTANCE;
    }

    @SuppressWarnings("unchecked")
    public <T> T getSystemService(Class<T> type) {
        return (T) SERVICES.get(type);
    }

    public Object getSystemService(String name) {
        return SERVICES.entrySet().stream().filter(e -> serviceName(e.getKey()).equals(name)).map(java.util.Map.Entry::getValue).findFirst().orElse(null);
    }

    private static String serviceName(Class<?> type) {
        return switch (type.getSimpleName()) {
            case "ActivityManager" -> ACTIVITY_SERVICE;
            case "ConnectivityManager" -> CONNECTIVITY_SERVICE;
            case "NsdManager" -> NSD_SERVICE;
            case "WifiManager" -> WIFI_SERVICE;
            case "WindowManager" -> WINDOW_SERVICE;
            default -> "";
        };
    }

    /** Só abre páginas da internet, no navegador do Windows. */
    public void startActivity(Intent intent) {
        String address = intent.getData() == null ? "" : intent.getData().toString();
        if (!Intent.ACTION_VIEW.equals(intent.getAction()) || !(address.startsWith("https://") || address.startsWith("http://"))) {
            throw new ActivityNotFoundException(intent.getAction());
        }
        try {
            java.awt.Desktop.getDesktop().browse(URI.create(address));
        } catch (Exception e) {
            Log.w("GoatTV", "browser: " + e.getMessage());
        }
    }
}
