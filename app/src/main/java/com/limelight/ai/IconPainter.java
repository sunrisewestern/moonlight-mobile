package com.limelight.ai;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.LruCache;

import androidx.annotation.Nullable;

import com.limelight.R;
import com.limelight.utils.AppLanguage;
import com.limelight.utils.Messages;

/**
 * Draws the icon of one button from the user's description. It goes on while the chooser of icons is closed or the
 * user is in another app, and the last picture is kept for a while, because it may have cost money.
 */
public final class IconPainter implements AiService.Job {
    private static final LruCache<String, IconPainter> PAINTERS = new LruCache<>(8);

    private final Work work = new Work();
    private String description, usual;
    @Nullable
    private Bitmap picture;
    private String pictureName = "";
    @Nullable
    private String failure;
    private Runnable listener;

    private IconPainter() {
    }

    /** @param usual the description until the user writes another one */
    public static IconPainter of(String buttonId, String usual) {
        IconPainter painter = PAINTERS.get(buttonId);
        if (painter == null) {
            painter = new IconPainter();
            PAINTERS.put(buttonId, painter);
        }
        if (painter.description == null || painter.description.equals(painter.usual)) {
            painter.description = usual;
        }
        painter.usual = usual;
        return painter;
    }

    /** What draws the icons at the moment, or null if there is no service. */
    @Nullable
    public static String describeModel(Context context) {
        Provider painter = Providers.painter(context), current = Providers.current(context);
        return painter != null ? Providers.describe(painter)
                : current == null ? null : context.getString(R.string.ai_painter_simple, Providers.describe(current));
    }

    public String description() {
        return description;
    }

    public void describe(String text) {
        description = text;
    }

    @Nullable
    public Bitmap picture() {
        return picture;
    }

    /** What {@link #picture} was made from. */
    public String pictureName() {
        return pictureName;
    }

    /** What went wrong the last time, or null. */
    @Nullable
    public String failure() {
        return failure;
    }

    public boolean isRunning() {
        return work.isRunning();
    }

    /** @param listener is called when something has changed */
    public void setListener(Runnable listener) {
        this.listener = listener;
    }

    public void removeListener(Runnable listener) {
        if (this.listener == listener) {
            this.listener = null;
        }
    }

    @Override
    public String status(Context context) {
        return context.getString(R.string.ai_drawing);
    }

    private void finish(@Nullable String newFailure) {
        failure = newFailure;
        if (!isRunning()) {
            AiService.finish(this);
        }
        if (listener != null) {
            listener.run();
        }
    }

    public void start(Context context) {
        Context app = AppLanguage.wrap(context.getApplicationContext());
        Provider painter = Providers.painter(app);
        Provider provider = painter != null ? painter : Providers.current(app);
        if (provider == null || provider.model.isEmpty()) {
            finish(app.getString(provider == null ? R.string.ai_no_service : R.string.ai_no_model));
            return;
        }
        String subject = description;
        work.start(Providers.connect(app, provider), client -> painter != null ? Painter.paint(client, subject)
                : Painter.sketch(client, subject), result -> {
                    picture = result;
                    pictureName = subject;
                    finish(null);
                }, exception -> finish(Messages.of(app, exception)));
        AiService.start(app, this);
        finish(null);
    }

    @Override
    public void stop() {
        work.cancel();
        finish(null);
    }
}
