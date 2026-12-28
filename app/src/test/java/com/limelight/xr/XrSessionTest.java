package com.limelight.xr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.view.Surface;

import com.limelight.shadows.ShadowMoonBridge;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.concurrent.TimeUnit;

/** The order in which the headset and the stream start and end. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class, shadows = ShadowMoonBridge.class)
public class XrSessionTest implements XrSession.Listener {
    interface Condition {
        boolean isMet();
    }

    private final FakeDriver driver = new FakeDriver();
    private final XrSession session = new XrSession(Robolectric.buildActivity(Activity.class).get(),
            () -> driver, 1920, 1080, 60, this);
    private int inputs;

    @After
    public void close() throws InterruptedException {
        session.close();
        session.join();
    }

    static void waitUntil(String what, Condition condition) {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.isMet() && System.nanoTime() < end) {
            shadowOf(Looper.getMainLooper()).idle();
            try {
                Thread.sleep(2);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        }
        assertTrue(what, condition.isMet());
    }

    private void waitFor(String entry) {
        waitUntil(entry + " in " + driver.log, () -> driver.log.contains(entry));
    }

    @Test
    public void streamEndsBeforeTheSession() throws InterruptedException {
        session.start();
        assertFalse(session.isRunning());
        driver.flags = XrDriver.RUNNING | XrDriver.FOCUSED;
        waitFor("focus true");
        assertTrue(session.isRunning());
        waitUntil("input", () -> inputs > 2);
        driver.flags = XrDriver.STOPPING;
        waitFor("end");
        waitFor("focus false");
        assertFalse(session.isRunning());
        assertEquals(Arrays.asList("create", "rate 120.0", "stream 1920x1080", "running", "focus true"), driver.log.subList(0, 5));
        assertTrue("Nothing may draw any more: " + driver.log, driver.log.indexOf("stopping") < driver.log.indexOf("end"));

        // The headset is put on again
        driver.log.clear();
        driver.flags = XrDriver.RUNNING;
        waitFor("running");
        session.close();
        session.join();
        assertEquals(Arrays.asList("running", "exit", "stopping", "end", "stopping", "destroy"), driver.log);
    }

    @Test
    public void failureIsReported() throws InterruptedException {
        driver.failure = "xrCreateInstance: XR_ERROR_RUNTIME_UNAVAILABLE";
        session.start();
        waitFor("failed " + driver.failure);
        session.join();
        assertTrue(driver.log.contains("destroy"));
        assertFalse(session.isRunning());
    }

    @Test
    public void systemEndsTheSession() throws InterruptedException {
        session.start();
        driver.flags = XrDriver.RUNNING;
        waitFor("running");
        driver.flags = XrDriver.ENDED;
        waitFor("closed");
        session.join();
        assertTrue(driver.log.indexOf("stopping") < driver.log.indexOf("destroy"));
    }

    /** xrBeginSession has failed. */
    @Test
    public void sessionThatNeverRunsIsAFailure() throws InterruptedException {
        driver.flags = XrDriver.ENDED;
        session.start();
        waitFor("failed ");
        session.join();
        assertFalse(driver.log.contains("closed"));
    }

    @Test
    public void streamOfAnotherSizeGetsAnotherSurface() {
        session.start();
        driver.flags = XrDriver.RUNNING;
        waitFor("running");
        driver.log.clear();
        session.setFormat(2560, 1440, 90);
        assertFalse(session.isRunning());
        waitFor("running");
        assertEquals("The session goes on", Arrays.asList("stopping", "rate 90.0", "stream 2560x1440", "running"), driver.log);
        assertTrue(session.isRunning());
    }

    @Test
    public void nextSessionWaitsForTheLastOne() throws InterruptedException {
        session.start();
        driver.flags = XrDriver.RUNNING;
        waitFor("running");
        FakeDriver nextDriver = new FakeDriver();
        XrSession next = new XrSession(Robolectric.buildActivity(Activity.class).get(), () -> nextDriver, 1280, 720, 60, this);
        next.start();
        Thread.sleep(50);
        assertTrue(nextDriver.log.isEmpty());
        session.close();
        waitUntil("the next one", () -> nextDriver.log.contains("stream 1280x720"));
        assertTrue(driver.log.contains("destroy"));
        next.close();
        next.join();
    }

    @Test
    public void refreshRateShowsEveryFrameEquallyLong() {
        float[] quest = {72, 80, 90, 120};
        assertEquals(120, XrSession.pickRefreshRate(quest, 60), 0);
        assertEquals(120, XrSession.pickRefreshRate(quest, 59.94f), 0);
        assertEquals(90, XrSession.pickRefreshRate(quest, 30), 0);
        assertEquals(90, XrSession.pickRefreshRate(quest, 90), 0);
        assertEquals(72, XrSession.pickRefreshRate(quest, 72), 0);
        assertEquals(120, XrSession.pickRefreshRate(quest, 120), 0);
        assertEquals("None fits", 120, XrSession.pickRefreshRate(quest, 100), 0);
        assertEquals(0, XrSession.pickRefreshRate(new float[0], 60), 0);
    }

    @Override
    public void onRunning(Surface stream) {
        driver.log.add("running");
    }

    @Override
    public void onStopping() {
        driver.log.add("stopping");
    }

    @Override
    public void onFocus(boolean focused) {
        driver.log.add("focus " + focused);
    }

    @Override
    public void onInput(float[] state) {
        inputs++;
    }

    @Override
    public void onRecentred() {
        driver.log.add("recentred");
    }

    @Override
    public void onFailed(String reason) {
        driver.log.add("failed " + reason);
    }

    @Override
    public void onClosed() {
        driver.log.add("closed");
    }
}
