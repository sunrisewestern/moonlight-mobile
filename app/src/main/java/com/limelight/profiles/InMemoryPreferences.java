package com.limelight.profiles;

import android.content.SharedPreferences;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Settings that are edited but not saved. */
public final class InMemoryPreferences implements SharedPreferences {
    private final Map<String, Object> values = new HashMap<>();
    private final Set<OnSharedPreferenceChangeListener> listeners = new LinkedHashSet<>();

    public InMemoryPreferences(Map<String, ?> initialValues) {
        if (initialValues != null) {
            values.putAll(initialValues);
        }
    }

    private <T> T get(String key, Class<T> type, T defaultValue) {
        Object value = values.get(key);
        return type.isInstance(value) ? type.cast(value) : defaultValue;
    }

    @Override
    public Map<String, ?> getAll() {
        return new HashMap<>(values);
    }

    @Override
    public String getString(String key, String defaultValue) {
        return get(key, String.class, defaultValue);
    }

    /** All numbers of a saved profile can have the same type. */
    @Override
    public int getInt(String key, int defaultValue) {
        return get(key, Number.class, defaultValue).intValue();
    }

    @Override
    public long getLong(String key, long defaultValue) {
        return get(key, Number.class, defaultValue).longValue();
    }

    @Override
    public float getFloat(String key, float defaultValue) {
        return get(key, Number.class, defaultValue).floatValue();
    }

    @Override
    public boolean getBoolean(String key, boolean defaultValue) {
        return get(key, Boolean.class, defaultValue);
    }

    @Override
    @SuppressWarnings("unchecked")
    public Set<String> getStringSet(String key, Set<String> defaultValues) {
        return (Set<String>) get(key, Set.class, defaultValues);
    }

    @Override
    public boolean contains(String key) {
        return values.containsKey(key);
    }

    @Override
    public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
        listeners.add(listener);
    }

    @Override
    public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
        listeners.remove(listener);
    }

    @Override
    public Editor edit() {
        return new InMemoryEditor();
    }

    private final class InMemoryEditor implements Editor {
        private final Map<String, Object> changes = new HashMap<>();
        private boolean clear;

        private Editor put(String key, Object value) {
            changes.put(key, value);
            return this;
        }

        @Override
        public Editor putString(String key, String value) {
            return put(key, value);
        }

        @Override
        public Editor putStringSet(String key, Set<String> value) {
            return put(key, value == null ? null : new HashSet<>(value));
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

        @Override
        public boolean commit() {
            apply();
            return true;
        }

        @Override
        public void apply() {
            if (clear) {
                values.clear();
            }
            Set<String> changed = new HashSet<>();
            for (Map.Entry<String, Object> change : changes.entrySet()) {
                Object before = change.getValue() == null ? values.remove(change.getKey())
                        : values.put(change.getKey(), change.getValue());
                if (before == null ? change.getValue() != null : !before.equals(change.getValue())) {
                    changed.add(change.getKey());
                }
            }
            clear = false;
            changes.clear();
            for (OnSharedPreferenceChangeListener listener : new HashSet<>(listeners)) {
                for (String key : changed) {
                    listener.onSharedPreferenceChanged(InMemoryPreferences.this, key);
                }
            }
        }
    }
}
