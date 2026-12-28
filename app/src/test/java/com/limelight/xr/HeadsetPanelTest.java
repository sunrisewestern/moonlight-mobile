package com.limelight.xr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Color;

import com.limelight.shadows.ShadowMoonBridge;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** The menu in front of the stream and how it is operated. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 33, application = Application.class, shadows = ShadowMoonBridge.class)
public class HeadsetPanelTest {
    private final List<String> log = new ArrayList<>();
    private final HeadsetPanel panel = new HeadsetPanel();
    private final PanelInput input = new PanelInput(new PanelInput.Listener() {
        @Override
        public void onMove(int steps) {
            log.add("move " + steps);
        }

        @Override
        public void onChange(int steps) {
            log.add("change " + steps);
        }

        @Override
        public void onClick() {
            log.add("click");
        }

        @Override
        public void onBack() {
            log.add("back");
        }
    });

    private void expect(String... expected) {
        assertEquals(Arrays.asList(expected), log);
        log.clear();
    }

    @Test
    public void stickMovesOnceAndThenRepeats() {
        input.update(0, 0, false, false, 0);
        input.update(0, -1, false, false, 10);
        input.update(0, -1, false, false, 300);
        expect("move 1");
        input.update(0, -1, false, false, 470);
        input.update(0, -1, false, false, 500);
        input.update(0, -1, false, false, 610);
        expect("move 1", "move 1");
        input.update(0, -0.5f, false, false, 620);
        input.update(0, 0, false, false, 630);
        input.update(0, 0.5f, false, false, 640);
        expect();
        input.update(0.9f, 0.3f, false, false, 650);
        expect("change 1");
    }

    @Test
    public void whatIsHeldWhenTheMenuOpensDoesNotCount() {
        input.update(0, 1, true, true, 0);
        input.update(0, 1, true, true, 1000);
        expect();
        input.update(0, 0, false, false, 1010);
        input.update(0, 0, true, false, 1020);
        input.update(0, 0, true, false, 1030);
        expect("click");
        input.update(0, 0, false, true, 1040);
        expect("back");
        input.reset();
        input.update(0, 0, false, true, 1050);
        expect();
    }

    private void showMenu() {
        int[] size = {70};
        panel.show("头显菜单", "", "摇杆：选择和调整 · A：确定 · B：返回", Arrays.asList(
                new HeadsetPanel.Item("回到游戏", () -> log.add("resume")),
                new HeadsetPanel.Item("屏幕大小", new HeadsetPanel.Setting() {
                    @Override
                    public String value() {
                        return size[0] + "°";
                    }

                    @Override
                    public void change(int steps) {
                        size[0] += steps * 5;
                    }
                }),
                new HeadsetPanel.Item("退出游戏", () -> log.add("quit"))), () -> log.add("back"));
    }

    @Test
    public void menuGoesAroundAndChangesValues() {
        showMenu();
        panel.move(-1);
        panel.click();
        expect("quit");
        panel.move(1);
        panel.click();
        expect("resume");
        assertFalse("Not a setting", panel.change(1));
        panel.move(1);
        assertTrue(panel.change(1));
        assertEquals("75°", panel.items().get(panel.selected()).setting.value());
        panel.click(); // nothing to do
        panel.back();
        expect("back");
        panel.hide();
        panel.back();
        panel.click();
        expect();
    }

    private static void save(Bitmap picture, String name) throws IOException {
        File folder = new File("build/outputs/screens");
        folder.mkdirs();
        try (FileOutputStream out = new FileOutputStream(new File(folder, name))) {
            picture.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    @Test
    public void pictureHasTheSizeOfTheLayer() throws IOException {
        showMenu();
        Bitmap menu = panel.draw();
        save(menu, "headset-menu.png");
        assertEquals(HeadsetPanel.WIDTH, menu.getWidth());
        assertEquals(HeadsetPanel.HEIGHT, menu.getHeight());
        assertEquals("Transparent above", 0, Color.alpha(menu.getPixel(HeadsetPanel.WIDTH / 2, 5)));
        assertTrue(Color.alpha(menu.getPixel(HeadsetPanel.WIDTH / 2, HeadsetPanel.HEIGHT / 2)) > 200);
        panel.show("", "头显菜单：左握键 + 按下右摇杆", "", Collections.emptyList(), null);
        assertFalse(panel.hasChoices());
        save(panel.draw(), "headset-hint.png");
    }

    /** Explanations of the host can be long, and the choices must stay visible. */
    @Test
    public void longMessageLeavesRoomForTheChoices() throws IOException {
        StringBuilder message = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            message.append("The computer refuses the connection. ");
        }
        panel.show("Connection error", message.toString(), "Keys", Arrays.asList(
                new HeadsetPanel.Item("Try again", () -> {
                }), new HeadsetPanel.Item("Back", () -> {
                })), null);
        Bitmap picture = panel.draw();
        save(picture, "headset-error.png");
        int selected = 0;
        for (int y = 0; y < HeadsetPanel.HEIGHT; y++) {
            selected += picture.getPixel(60, y) == com.limelight.touchlayout.Ui.ACCENT ? 1 : 0;
        }
        assertTrue("The first choice is " + selected + " pixels high", selected > 50);
    }
}
