package android.util;

import java.util.ArrayList;
import java.util.TreeMap;

/** Um conjunto de números com um sim ou não cada, por ordem. */
public class SparseBooleanArray implements Cloneable {
    private TreeMap<Integer, Boolean> values = new TreeMap<>();

    public SparseBooleanArray() {}

    public SparseBooleanArray(int capacity) {}

    @Override
    public SparseBooleanArray clone() {
        SparseBooleanArray copy = new SparseBooleanArray();
        copy.values = new TreeMap<>(values);
        return copy;
    }

    public boolean get(int key) {
        return get(key, false);
    }

    public boolean get(int key, boolean missing) {
        return values.getOrDefault(key, missing);
    }

    public void put(int key, boolean value) {
        values.put(key, value);
    }

    public void append(int key, boolean value) {
        values.put(key, value);
    }

    public void delete(int key) {
        values.remove(key);
    }

    public int size() {
        return values.size();
    }

    public int keyAt(int index) {
        return new ArrayList<>(values.keySet()).get(index);
    }

    public boolean valueAt(int index) {
        return new ArrayList<>(values.values()).get(index);
    }

    public int indexOfKey(int key) {
        return values.containsKey(key) ? values.headMap(key).size() : ~values.headMap(key).size();
    }

    public void clear() {
        values.clear();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof SparseBooleanArray other && other.values.equals(values);
    }

    @Override
    public int hashCode() {
        return values.hashCode();
    }
}
