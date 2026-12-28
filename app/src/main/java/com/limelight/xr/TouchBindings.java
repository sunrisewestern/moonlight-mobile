package com.limelight.xr;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.limelight.LimeLog;
import com.limelight.touchlayout.Output;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** What the buttons of the Touch controllers do. Only changes to the defaults are stored. */
final class TouchBindings {
    static final String PREFERENCE = "headset_touch_buttons";
    private static final String NORMAL = "normal";
    private static final String WITH_GRIP = "with_grip";

    private final SharedPreferences prefs;
    private final Map<TouchControl, List<Output>> normal = new EnumMap<>(TouchControl.class);
    private final Map<TouchControl, List<Output>> withGrip = new EnumMap<>(TouchControl.class);

    private TouchBindings(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    static TouchBindings load(Context context) {
        TouchBindings bindings = new TouchBindings(PreferenceManager.getDefaultSharedPreferences(context));
        bindings.read();
        return bindings;
    }

    private void read() {
        String stored = prefs.getString(PREFERENCE, "");
        if (stored.isEmpty()) {
            return;
        }
        try {
            JsonObject json = JsonParser.parseString(stored).getAsJsonObject();
            for (TouchControl control : TouchControl.values()) {
                if (json.has(control.key)) {
                    JsonObject changes = json.getAsJsonObject(control.key);
                    if (changes.has(NORMAL)) {
                        normal.put(control, parse(changes.getAsJsonArray(NORMAL)));
                    }
                    if (changes.has(WITH_GRIP)) {
                        withGrip.put(control, parse(changes.getAsJsonArray(WITH_GRIP)));
                    }
                }
            }
        } catch (JsonParseException | IllegalStateException | ClassCastException | UnsupportedOperationException e) {
            LimeLog.warning("Ignoring the buttons of the Touch controllers: " + e);
            normal.clear();
            withGrip.clear();
        }
    }

    private static List<Output> parse(JsonArray codes) {
        List<Output> outputs = new ArrayList<>();
        for (JsonElement code : codes) {
            Output output = Output.parse(code.getAsString());
            if (output != null) { // otherwise it is from a newer version
                outputs.add(output);
            }
        }
        return outputs;
    }

    List<Output> get(TouchControl control, boolean grip) {
        List<Output> changed = (grip ? withGrip : normal).get(control);
        return changed != null ? changed
                : Collections.singletonList(Output.parse(grip ? control.withGrip : control.normal));
    }

    void set(TouchControl control, boolean grip, List<Output> outputs) {
        List<Output> sorted = new ArrayList<>(outputs);
        Output.sortForChord(sorted);
        (grip ? withGrip : normal).put(control, sorted);
        save();
    }

    boolean isChanged() {
        return !normal.isEmpty() || !withGrip.isEmpty();
    }

    void reset() {
        normal.clear();
        withGrip.clear();
        save();
    }

    private void save() {
        if (!isChanged()) {
            prefs.edit().remove(PREFERENCE).apply();
            return;
        }
        JsonObject json = new JsonObject();
        for (TouchControl control : TouchControl.values()) {
            JsonObject changes = new JsonObject();
            add(changes, NORMAL, normal.get(control));
            add(changes, WITH_GRIP, withGrip.get(control));
            if (changes.size() > 0) {
                json.add(control.key, changes);
            }
        }
        prefs.edit().putString(PREFERENCE, json.toString()).apply();
    }

    private static void add(JsonObject changes, String name, List<Output> outputs) {
        if (outputs != null) {
            JsonArray codes = new JsonArray();
            for (Output output : outputs) {
                codes.add(output.code);
            }
            changes.add(name, codes);
        }
    }
}
