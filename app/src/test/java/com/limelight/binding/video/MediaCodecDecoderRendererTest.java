package com.limelight.binding.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Application;
import android.media.MediaCodec;
import android.os.Bundle;

import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.shadows.ShadowMoonBridge;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class,
        shadows = {ShadowMoonBridge.class, MediaCodecDecoderRendererTest.Codec.class})
public class MediaCodecDecoderRendererTest {
    /** Another thread may still write a frame into a buffer of the decoder, and flush() takes that buffer away. */
    @Test
    public void theEndOfAStreamDoesNotFlushTheDecoder() throws InterruptedException {
        Activity activity = Robolectric.buildActivity(Activity.class).get();
        MediaCodecHelper.initialize(activity, "");
        MediaCodecDecoderRenderer renderer = new MediaCodecDecoderRenderer(activity,
                PreferenceConfiguration.readPreferences(activity), error -> {}, 0, false, false, false, "", text -> {});
        ReflectionHelpers.setField(renderer, "videoDecoder", Shadow.newInstanceOf(MediaCodec.class));

        renderer.start();
        assertTrue("the renderer runs", Codec.ASKED.await(5, TimeUnit.SECONDS));
        Thread.sleep(1500); // a stream that lasted a moment
        renderer.stop();

        assertEquals(0, Codec.FLUSHES.get());
    }

    /** A decoder that never has a picture. */
    @Implements(MediaCodec.class)
    public static class Codec {
        static final CountDownLatch ASKED = new CountDownLatch(1);
        static final AtomicInteger FLUSHES = new AtomicInteger();

        @Implementation
        protected int dequeueOutputBuffer(MediaCodec.BufferInfo info, long timeoutUs) {
            ASKED.countDown();
            try {
                Thread.sleep(1);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
            return MediaCodec.INFO_TRY_AGAIN_LATER;
        }

        @Implementation
        protected void flush() {
            FLUSHES.incrementAndGet();
        }

        @Implementation
        protected void setParameters(Bundle parameters) {
        }
    }
}
