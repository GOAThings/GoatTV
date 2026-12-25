package android.content;

import android.util.Log;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** As {@link SharedPreferences} de um nome: um ficheiro JSON com o tipo de cada valor, trocado inteiro ao gravar. */
final class PreferencesFile implements SharedPreferences {
    /** Uma só thread a gravar: os ficheiros ficam pela ordem em que se pediram. */
    private static final ExecutorService DISK = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "preferences");
        thread.setDaemon(true);
        return thread;
    });

    static {
        // O que se pediu mesmo antes de fechar a app ainda vai para o disco.
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            DISK.shutdown();
            try {
                DISK.awaitTermination(2, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                // A fechar.
            }
        }));
    }

    private final File file;
    private final HashMap<String, Object> values = new HashMap<>();
    private final LinkedHashSet<OnSharedPreferenceChangeListener> listeners = new LinkedHashSet<>();

    PreferencesFile(File file) {
        this.file = file;
        if (!file.isFile()) return;
        try {
            JsonObject json = JsonParser.parseString(Files.readString(file.toPath(), StandardCharsets.UTF_8)).getAsJsonObject();
            json.entrySet().forEach(e -> values.put(e.getKey(), read(e.getValue().getAsJsonObject())));
        } catch (Exception e) {
            Log.w("GoatTV", file.getName() + ": " + e.getClass().getSimpleName());
        }
    }

    private static Object read(JsonObject typed) {
        String type = typed.keySet().iterator().next();
        JsonElement value = typed.get(type);
        return switch (type) {
            case "int" -> value.getAsInt();
            case "long" -> value.getAsLong();
            case "float" -> value.getAsFloat();
            case "bool" -> value.getAsBoolean();
            case "set" -> {
                HashSet<String> set = new HashSet<>();
                value.getAsJsonArray().forEach(v -> set.add(v.getAsString()));
                yield set;
            }
            default -> value.getAsString();
        };
    }

    private static JsonObject write(Object value) {
        JsonObject typed = new JsonObject();
        if (value instanceof Integer n) typed.addProperty("int", n);
        else if (value instanceof Long n) typed.addProperty("long", n);
        else if (value instanceof Float n) typed.addProperty("float", n);
        else if (value instanceof Boolean b) typed.addProperty("bool", b);
        else if (value instanceof Set<?> set) {
            JsonArray all = new JsonArray();
            set.forEach(v -> all.add((String) v));
            typed.add("set", all);
        } else typed.addProperty("string", (String) value);
        return typed;
    }

    private boolean save(Map<String, Object> snapshot) {
        JsonObject json = new JsonObject();
        snapshot.forEach((key, value) -> json.add(key, write(value)));
        try {
            Files.createDirectories(file.getParentFile().toPath());
            File part = new File(file.getPath() + ".tmp");
            Files.writeString(part.toPath(), json.toString(), StandardCharsets.UTF_8);
            Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            Log.w("GoatTV", file.getName() + ": " + e.getMessage());
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private <T> T value(String key, T missing) {
        synchronized (values) {
            Object value = values.get(key);
            return value == null ? missing : (T) value;
        }
    }

    @Override
    public Map<String, ?> getAll() {
        synchronized (values) {
            return new HashMap<>(values);
        }
    }

    @Override
    public String getString(String key, String missing) {
        return value(key, missing);
    }

    @Override
    public Set<String> getStringSet(String key, Set<String> missing) {
        return value(key, missing);
    }

    @Override
    public int getInt(String key, int missing) {
        return value(key, missing);
    }

    @Override
    public long getLong(String key, long missing) {
        return value(key, missing);
    }

    @Override
    public float getFloat(String key, float missing) {
        return value(key, missing);
    }

    @Override
    public boolean getBoolean(String key, boolean missing) {
        return value(key, missing);
    }

    @Override
    public boolean contains(String key) {
        synchronized (values) {
            return values.containsKey(key);
        }
    }

    @Override
    public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
        synchronized (values) {
            listeners.add(listener);
        }
    }

    @Override
    public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
        synchronized (values) {
            listeners.remove(listener);
        }
    }

    @Override
    public Editor edit() {
        return new Changes();
    }

    private final class Changes implements Editor {
        private final HashMap<String, Object> changed = new HashMap<>();
        private boolean clear;

        private Editor put(String key, Object value) {
            changed.put(key, value);
            return this;
        }

        @Override
        public Editor putString(String key, String value) {
            return put(key, value);
        }

        @Override
        public Editor putStringSet(String key, Set<String> set) {
            return put(key, set == null ? null : new HashSet<>(set));
        }

        @Override
        public Editor putInt(String key, int value) {
            return put(key, value);
        }

        @Override
        public Editor putLong(String key, long value) {
            return put(key, value);
        }

        @Override
        public Editor putFloat(String key, float value) {
            return put(key, value);
        }

        @Override
        public Editor putBoolean(String key, boolean value) {
            return put(key, value);
        }

        @Override
        public Editor remove(String key) {
            return put(key, null);
        }

        @Override
        public Editor clear() {
            clear = true;
            return this;
        }

        /** Muda já em memória e devolve o que há a gravar. */
        private Map<String, Object> change() {
            List<OnSharedPreferenceChangeListener> told;
            Map<String, Object> snapshot;
            synchronized (values) {
                if (clear) values.clear();
                changed.forEach((key, value) -> {
                    if (value == null) values.remove(key);
                    else values.put(key, value);
                });
                snapshot = new HashMap<>(values);
                told = new ArrayList<>(listeners);
            }
            for (OnSharedPreferenceChangeListener l : told) for (String key : changed.keySet()) l.onSharedPreferenceChanged(PreferencesFile.this, key);
            return snapshot;
        }

        @Override
        public boolean commit() {
            Map<String, Object> snapshot = change();
            try {
                return DISK.submit(() -> save(snapshot)).get();
            } catch (Exception e) {
                return false;
            }
        }

        @Override
        public void apply() {
            Map<String, Object> snapshot = change();
            DISK.execute(() -> save(snapshot));
        }
    }
}
