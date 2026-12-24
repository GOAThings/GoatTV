package android.util;

import java.util.Map;
import java.util.TreeMap;

/** Um mapa de números para objetos, por ordem. */
public class SparseArray<E> implements Cloneable {
    private TreeMap<Integer, E> values = new TreeMap<>();

    public SparseArray() {}

    public SparseArray(int capacity) {}

    @Override
    @SuppressWarnings("unchecked")
    public SparseArray<E> clone() {
        try {
            SparseArray<E> copy = (SparseArray<E>) super.clone();
            copy.values = new TreeMap<>(values);
            return copy;
        } catch (CloneNotSupportedException e) {
            throw new AssertionError(e);
        }
    }

    public boolean contains(int key) {
        return values.containsKey(key);
    }

    public E get(int key) {
        return values.get(key);
    }

    public E get(int key, E missing) {
        E value = values.get(key);
        return value != null || values.containsKey(key) ? value : missing;
    }

    public void put(int key, E value) {
        values.put(key, value);
    }

    public void set(int key, E value) {
        values.put(key, value);
    }

    public void append(int key, E value) {
        values.put(key, value);
    }

    public void delete(int key) {
        values.remove(key);
    }

    public void remove(int key) {
        values.remove(key);
    }

    public void removeAt(int index) {
        values.remove(keyAt(index));
    }

    public int size() {
        return values.size();
    }

    public int keyAt(int index) {
        return entry(index).getKey();
    }

    public E valueAt(int index) {
        return entry(index).getValue();
    }

    public void setValueAt(int index, E value) {
        values.put(keyAt(index), value);
    }

    public int indexOfKey(int key) {
        return values.containsKey(key) ? values.headMap(key).size() : ~values.headMap(key).size();
    }

    public void clear() {
        values.clear();
    }

    private Map.Entry<Integer, E> entry(int index) {
        int i = 0;
        for (Map.Entry<Integer, E> e : values.entrySet()) if (i++ == index) return e;
        throw new ArrayIndexOutOfBoundsException(index);
    }
}
