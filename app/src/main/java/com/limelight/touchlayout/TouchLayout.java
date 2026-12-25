package com.limelight.touchlayout;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** A complete set of controls, normally one per character. */
public class TouchLayout {
    /** What touching the picture does on the menu page. */
    public enum MenuTouch { tap, trackpad, keep }

    public String id = TouchElement.newId();
    public String name = "";
    public float opacity = 0.8f;
    public boolean haptics = true;
    /** Ignores touches between the controls on the combat page. */
    public boolean blockTouch = true;
    public boolean showLabels = true;
    public boolean showKeys = true;
    public MenuTouch menuTouch = MenuTouch.tap;
    /** Drawing order: later controls are on top. */
    public List<TouchElement> elements = new ArrayList<>();

    public TouchElement find(String elementId) {
        for (TouchElement element : elements) {
            if (element.id.equals(elementId)) {
                return element;
            }
        }
        return null;
    }

    /** The controls of one page in drawing order. */
    public List<TouchElement> visible(boolean menuPage) {
        List<TouchElement> visible = new ArrayList<>();
        for (TouchElement element : elements) {
            if (element.isOn(menuPage)) {
                visible.add(element);
            }
        }
        return visible;
    }

    /** A button that is aimed by dragging and ends with this output, or null. */
    TouchElement findSkill(Output action) {
        for (TouchElement element : elements) {
            if (!element.isStick() && element.trigger == TouchElement.Trigger.aim) {
                List<Output> chord = element.chord();
                if (!chord.isEmpty() && chord.get(chord.size() - 1).equals(action)) {
                    return element;
                }
            }
        }
        return null;
    }

    public boolean hasMenuPage() {
        for (TouchElement element : elements) {
            if (element.outputs.contains(Output.APP_MENU_PAGE)) {
                return true;
            }
        }
        return false;
    }

    void sanitize() {
        if (id == null || id.isEmpty()) id = TouchElement.newId();
        if (name == null) name = "";
        if (menuTouch == null) menuTouch = MenuTouch.tap;
        opacity = TouchElement.clamp(opacity, 0.05f, 1, 0.8f);
        List<TouchElement> valid = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        if (elements != null) {
            for (TouchElement element : elements) {
                if (element == null) continue;
                element.sanitize();
                if (!ids.add(element.id)) {
                    element.id = TouchElement.newId();
                    ids.add(element.id);
                }
                valid.add(element);
            }
        }
        elements = valid;
    }
}
