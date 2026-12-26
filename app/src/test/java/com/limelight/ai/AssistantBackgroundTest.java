package com.limelight.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.app.Dialog;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.PcView;
import com.limelight.R;
import com.limelight.preferences.StreamSettings;
import com.limelight.shadows.ShadowGameManager;
import com.limelight.shadows.ShadowMoonBridge;
import com.limelight.touchlayout.LayoutStore;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowPowerManager;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

/** Leaves the app while the model is still thinking. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {ShadowMoonBridge.class, ShadowGameManager.class}, qualifiers = "zh-rCN-w412dp-h915dp-port-420dpi")
public class AssistantBackgroundTest {
    private final MockWebServer server = new MockWebServer();
    /** The model answers when this is open. */
    private final CountDownLatch thinking = new CountDownLatch(1);
    private MockResponse response = new MockResponse().setBody(
            "data: {\"choices\":[{\"delta\":{\"content\":\"把**码率**调低。\"}}]}\n\ndata: [DONE]\n\n");
    private Application app;
    private NotificationManager notifications;
    private ActivityController<StreamSettings> settings;
    private Assistant assistant;
    private Provider provider;
    private ServiceController<AiService> service;

    @Before
    public void setUp() throws Exception {
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) throws InterruptedException {
                thinking.await(20, TimeUnit.SECONDS);
                return response;
            }
        });
        server.start();
        for (Class<?> type : new Class<?>[]{Assistant.class, LayoutStore.class, AiService.class}) { // they belong to the app of another test
            Field instance = type.getDeclaredField("instance");
            instance.setAccessible(true);
            instance.set(null, null);
        }
        app = ApplicationProvider.getApplicationContext();
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        notifications = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
        provider = new Provider();
        provider.name = "DeepSeek";
        provider.url = server.url("/v1").toString();
        provider.model = "deepseek-chat";
        Providers.save(app, provider, "secret");
        settings = Robolectric.buildActivity(StreamSettings.class).setup();
        assistant = Assistant.get(app);
    }

    @After
    public void tearDown() throws IOException {
        thinking.countDown();
        assistant.clear();
        if (service != null) {
            service.destroy();
        }
        server.shutdown();
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS);
    }

    private static void waitUntil(BooleanSupplier condition) throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!condition.getAsBoolean() && System.nanoTime() < end) {
            idle();
            Thread.sleep(5);
        }
        assertTrue("Nothing happened", condition.getAsBoolean());
        idle();
    }

    private AssistantDialog open() {
        AssistantDialog dialog = AssistantDialog.show(settings.get(), null, new AssistantDialog.Host());
        idle();
        return dialog;
    }

    private void ask() {
        assistant.ask(settings.get(), provider, "手机发热怎么办？", null, null, Collections.emptySet());
        Intent started = shadowOf(app).getNextStartedService();
        assertEquals(AiService.class.getName(), started.getComponent().getClassName());
        service = Robolectric.buildService(AiService.class, started).create().startCommand(0, 1);
        idle();
    }

    private Notification running() {
        return shadowOf(service.get()).getLastForegroundNotification();
    }

    private Notification answer() {
        return shadowOf(notifications).getNotification(AiService.ANSWER_ID);
    }

    private static String extra(Notification notification, String name) {
        return String.valueOf(notification.extras.getCharSequence(name));
    }

    private static boolean shows(View view, String text) {
        if (view instanceof TextView && ((TextView) view).getText().toString().contains(text)) {
            return true;
        }
        for (int i = 0; view instanceof ViewGroup && i < ((ViewGroup) view).getChildCount(); i++) {
            if (shows(((ViewGroup) view).getChildAt(i), text)) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void theAnswerArrivesAfterLeavingTheApp() throws Exception {
        open();
        ask();
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, service.get().getForegroundServiceType());
        assertEquals(app.getString(R.string.ai_thinking), extra(running(), Notification.EXTRA_TEXT));
        assertTrue("The phone must not go to sleep", ShadowPowerManager.getLatestWakeLock().isHeld());

        settings.pause().stop();
        idle();
        assertTrue(assistant.isRunning());
        assertFalse(shadowOf(service.get()).isStoppedBySelf());
        assertNull(answer());

        thinking.countDown();
        waitUntil(() -> !assistant.isRunning());
        assertTrue("Nothing is left to do", shadowOf(service.get()).isStoppedBySelf());
        assertEquals(app.getString(R.string.ai_answered), extra(answer(), Notification.EXTRA_TITLE));
        assertEquals("把码率调低。", extra(answer(), Notification.EXTRA_TEXT));
        service.destroy();
        assertFalse(ShadowPowerManager.getLatestWakeLock().isHeld());
        service = null;

        // The window is still open, so the app only has to come back
        Dialog window = ShadowDialog.getLatestDialog();
        Intent tapped = shadowOf(answer().contentIntent).getSavedIntent();
        assertEquals(AssistantActivity.class.getName(), tapped.getComponent().getClassName());
        assertTrue(Robolectric.buildActivity(AssistantActivity.class, tapped).create().get().isFinishing());
        settings.start().resume();
        idle();
        assertNull("It has been seen", answer());
        assertTrue(window.isShowing());
        assertTrue(shows(window.getWindow().getDecorView(), "把码率调低。"));
    }

    @Test
    public void theAnswerIsOpenedIfTheAppWasClosed() throws Exception {
        open();
        ask();
        settings.pause().stop().destroy();
        ShadowDialog.getLatestDialog().dismiss();
        assertFalse(assistant.isOpen());
        thinking.countDown();
        waitUntil(() -> !assistant.isRunning());
        assertNotNull(answer());

        AssistantActivity activity = Robolectric.buildActivity(AssistantActivity.class, shadowOf(answer().contentIntent).getSavedIntent()).setup().get();
        idle();
        assertNull(answer());
        Dialog window = ShadowDialog.getLatestDialog();
        assertTrue(window.isShowing() && shows(window.getWindow().getDecorView(), "把码率调低。"));
        window.dismiss();
        idle();
        assertTrue(activity.isFinishing());
        assertEquals(PcView.class.getName(), shadowOf(activity).getNextStartedActivity().getComponent().getClassName());
    }

    @Test
    public void nobodyIsDisturbedWhileLooking() throws Exception {
        open();
        ask();
        thinking.countDown();
        waitUntil(() -> !assistant.isRunning());
        assertNull(answer());
        assertTrue(shadowOf(service.get()).isStoppedBySelf());
    }

    @Test
    public void failuresAreReportedAsWell() throws Exception {
        response = new MockResponse().setResponseCode(429).setBody("{\"error\":{\"message\":\"no credit\"}}");
        open().dismiss();
        ask();
        thinking.countDown();
        waitUntil(() -> !assistant.isRunning());
        assertEquals(app.getString(R.string.ai_not_answered), extra(answer(), Notification.EXTRA_TITLE));
        assertTrue(extra(answer(), Notification.EXTRA_TEXT).contains("no credit"));
    }

    @Test
    public void theNotificationCanStopIt() throws Exception {
        open();
        ask();
        settings.pause().stop();
        assertEquals(1, running().actions.length);
        Intent stop = shadowOf(running().actions[0].actionIntent).getSavedIntent();
        service.withIntent(stop).startCommand(0, 2);
        idle();
        assertFalse(assistant.isRunning());
        assertTrue(shadowOf(service.get()).isStoppedBySelf());
        assertNull(answer());
    }

    /** The first answer is given up, which must not end the service of the second one. */
    @Test
    public void anotherQuestionStartsTheServiceAgain() {
        open();
        ask();
        ServiceController<AiService> first = service;
        ask();
        assertTrue(shadowOf(first.get()).isStoppedBySelf());
        first.destroy();
        assertFalse(shadowOf(service.get()).isStoppedBySelf());
        assertNotNull(running());
        AiService.update();
        assertTrue(assistant.isRunning());
    }
}
