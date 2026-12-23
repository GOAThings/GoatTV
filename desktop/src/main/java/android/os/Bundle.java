package android.os;

import java.util.HashMap;
import java.util.Set;

/** Um saco de valores com nome. */
public final class Bundle {
    public static final Bundle EMPTY = new Bundle();

    private final HashMap<String, Object> values = new HashMap<>();

    public Bundle() {}

    public Bundle(Bundle from) {
        values.putAll(from.values);
    }

    public boolean isEmpty() {
        return values.isEmpty();
    }

    public int size() {
        return values.size();
    }

    public Set<String> keySet() {
        return values.keySet();
    }

    public boolean containsKey(String key) {
        return values.containsKey(key);
    }

    public Object get(String key) {
        return values.get(key);
    }

    public void put(String key, Object value) {
        values.put(key, value);
    }

    public String getString(String key) {
        return (String) values.get(key);
    }

    public void putString(String key, String value) {
        values.put(key, value);
    }
}
