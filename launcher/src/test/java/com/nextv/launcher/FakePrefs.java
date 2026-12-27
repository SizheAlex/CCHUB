package com.nextv.launcher;

import android.content.SharedPreferences;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** 内存版 SharedPreferences，给 SourceConfig / QuarkAccount 这类只用 getString/putString 的存储类做单测。 */
final class FakePrefs implements SharedPreferences {
    private final Map<String, Object> values = new HashMap<String, Object>();

    @Override
    public Map<String, ?> getAll() {
        return new HashMap<String, Object>(values);
    }

    @Override
    public String getString(String key, String defValue) {
        Object v = values.get(key);
        return v instanceof String ? (String) v : defValue;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Set<String> getStringSet(String key, Set<String> defValues) {
        Object v = values.get(key);
        return v instanceof Set ? (Set<String>) v : defValues;
    }

    @Override
    public int getInt(String key, int defValue) {
        Object v = values.get(key);
        return v instanceof Integer ? (Integer) v : defValue;
    }

    @Override
    public long getLong(String key, long defValue) {
        Object v = values.get(key);
        return v instanceof Long ? (Long) v : defValue;
    }

    @Override
    public float getFloat(String key, float defValue) {
        Object v = values.get(key);
        return v instanceof Float ? (Float) v : defValue;
    }

    @Override
    public boolean getBoolean(String key, boolean defValue) {
        Object v = values.get(key);
        return v instanceof Boolean ? (Boolean) v : defValue;
    }

    @Override
    public boolean contains(String key) {
        return values.containsKey(key);
    }

    @Override
    public Editor edit() {
        return new Editor() {
            private final Map<String, Object> staged = new HashMap<String, Object>();
            private boolean clearAll;

            @Override
            public Editor putString(String key, String value) {
                staged.put(key, value);
                return this;
            }

            @Override
            public Editor putStringSet(String key, Set<String> value) {
                staged.put(key, value);
                return this;
            }

            @Override
            public Editor putInt(String key, int value) {
                staged.put(key, value);
                return this;
            }

            @Override
            public Editor putLong(String key, long value) {
                staged.put(key, value);
                return this;
            }

            @Override
            public Editor putFloat(String key, float value) {
                staged.put(key, value);
                return this;
            }

            @Override
            public Editor putBoolean(String key, boolean value) {
                staged.put(key, value);
                return this;
            }

            @Override
            public Editor remove(String key) {
                staged.put(key, null);
                return this;
            }

            @Override
            public Editor clear() {
                clearAll = true;
                return this;
            }

            @Override
            public boolean commit() {
                if (clearAll) {
                    values.clear();
                }
                for (Map.Entry<String, Object> e : staged.entrySet()) {
                    if (e.getValue() == null) {
                        values.remove(e.getKey());
                    } else {
                        values.put(e.getKey(), e.getValue());
                    }
                }
                return true;
            }

            @Override
            public void apply() {
                commit();
            }
        };
    }

    @Override
    public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
    }

    @Override
    public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
    }
}
