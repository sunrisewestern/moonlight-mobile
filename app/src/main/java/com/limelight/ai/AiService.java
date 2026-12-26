package com.limelight.ai;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.ServiceCompat;

import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.utils.AppLanguage;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Keeps the app running while the user waits for a model. Shortly after the user has left an app, Android would
 * otherwise stop it and close its connections. Everything here belongs to the main thread.
 */
public final class AiService extends Service {
    /** Something that the user is waiting for. */
    interface Job {
        /** What it is doing at the moment, for the user. */
        String status(Context context);

        void stop();
    }

    static final int RUNNING_ID = 2, ANSWER_ID = 3; // 1 is the second screen
    private static final String RUNNING_CHANNEL = "ai_running", ANSWER_CHANNEL = "ai_answers";
    static final String ACTION_STOP = "stop";
    /** Only in case something goes wrong. The lock is released when the last job ends. */
    private static final long MAX_WAKE_MS = 60 * 60 * 1000;

    private static final Set<Job> JOBS = new LinkedHashSet<>();
    @SuppressLint("StaticFieldLeak") // only while it is running
    private static AiService instance;

    private PowerManager.WakeLock wakeLock;
    private boolean inForeground;
    private String shownStatus;

    /** Has to be called while the app is visible. */
    static void start(Context context, Job job) {
        JOBS.add(job);
        if (instance != null) {
            instance.show();
            return;
        }
        try {
            // Not startForegroundService, because the job may end before the service has started
            context.startService(new Intent(context, AiService.class));
        } catch (IllegalStateException e) {
            LimeLog.warning("The AI only answers while the app is open: " + e);
        }
    }

    /** The status of a job may have changed. */
    static void update() {
        if (instance != null) {
            instance.show();
        }
    }

    static void finish(Job job) {
        if (JOBS.remove(job) && instance != null) {
            if (JOBS.isEmpty()) {
                instance.end();
            } else {
                instance.show();
            }
        }
    }

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(AppLanguage.wrap(base));
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            for (Job job : JOBS.toArray(new Job[0])) {
                job.stop(); // it may still have something to finish
            }
        }
        if (JOBS.isEmpty()) {
            end();
        } else {
            instance = this;
            show();
        }
        return START_NOT_STICKY;
    }

    private void end() {
        if (instance == this) {
            instance = null; // the next job needs a new one, even if this one is not destroyed yet
        }
        stopSelf();
    }

    @Override
    public void onDestroy() {
        if (instance == this) {
            instance = null;
        }
        if (wakeLock != null) {
            wakeLock.release();
        }
        super.onDestroy();
    }

    @SuppressLint("MissingPermission") // without the permission, only the notification is missing
    private void show() {
        String status = JOBS.iterator().next().status(this);
        if (inForeground) {
            if (!status.equals(shownStatus)) {
                NotificationManagerCompat.from(this).notify(RUNNING_ID, runningNotification(status));
            }
        } else {
            try {
                ServiceCompat.startForeground(this, RUNNING_ID, runningNotification(status),
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ? ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC : 0);
                inForeground = true;
            } catch (IllegalStateException e) { // the user has left the app in this moment
                LimeLog.warning("The AI only answers while the app is open: " + e);
                return;
            }
            // The answer would have to wait if the phone went to sleep
            wakeLock = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MoonlightMobile:ai");
            wakeLock.setReferenceCounted(false);
            wakeLock.acquire(MAX_WAKE_MS);
        }
        shownStatus = status;
    }

    /** The user has left the app. The notification appears now if it was not allowed to do so before. */
    static void showAgain() {
        if (instance != null) {
            instance.shownStatus = null;
            instance.show();
        }
    }

    // Notifications

    private static void createChannel(Context context, String id, int name, int importance) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(id, context.getString(name), importance);
            channel.setShowBadge(false);
            context.getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }

    private static NotificationCompat.Builder notification(Context context, String channel) {
        return new NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_notification_ai)
                .setContentIntent(PendingIntent.getActivity(context, 0, AssistantActivity.intent(context),
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
    }

    private Notification runningNotification(String status) {
        createChannel(this, RUNNING_CHANNEL, R.string.ai_channel_running, NotificationManager.IMPORTANCE_LOW);
        PendingIntent stop = PendingIntent.getService(this, 0, new Intent(this, AiService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return notification(this, RUNNING_CHANNEL).setContentTitle(getString(R.string.ai_assistant)).setContentText(status)
                .setOngoing(true).setPriority(NotificationCompat.PRIORITY_LOW).setProgress(0, 0, true)
                .addAction(0, getString(R.string.ai_stop), stop)
                // Most answers are there before the user leaves, so it does not have to appear at once
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED).build();
    }

    /** Tells the user, who is somewhere else, that there is an answer. */
    @SuppressLint("MissingPermission")
    static void showAnswer(Context app, int title, CharSequence text) {
        Context context = AppLanguage.wrap(app);
        createChannel(context, ANSWER_CHANNEL, R.string.ai_channel_answers, NotificationManager.IMPORTANCE_DEFAULT);
        NotificationManagerCompat.from(context).notify(ANSWER_ID, notification(context, ANSWER_CHANNEL)
                .setContentTitle(context.getString(title)).setContentText(text)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text)).setAutoCancel(true).build());
    }

    static void hideAnswer(Context context) {
        NotificationManagerCompat.from(context).cancel(ANSWER_ID);
    }
}
