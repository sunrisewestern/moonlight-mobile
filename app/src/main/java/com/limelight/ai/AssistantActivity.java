package com.limelight.ai;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.Nullable;

import com.limelight.Game;
import com.limelight.PcView;
import com.limelight.touchlayout.TouchOverlay;
import com.limelight.ui.LocalizedActivity;

/** Opens the conversation from a notification, on top of what the user was doing in the app. */
public final class AssistantActivity extends LocalizedActivity {
    private AssistantDialog dialog;

    static Intent intent(Context context) {
        return new Intent(context, AssistantActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    @Override
    protected void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        if (Assistant.get(this).isOpen()) {
            finish(); // the app is back in front, where the window is still open
            return;
        }
        TouchOverlay overlay = Game.instance == null ? null : Game.instance.getTouchOverlay();
        if (overlay != null) {
            overlay.openAssistant(); // there it can also change the layout that is in use
            finish();
            return;
        }
        dialog = AssistantDialog.show(this, null, new AssistantDialog.Host() {
            @Override
            public void onClosed() {
                close();
            }
        });
    }

    private void close() {
        if (!isFinishing() && !isDestroyed()) {
            if (isTaskRoot()) { // the app was not open any more
                startActivity(new Intent(this, PcView.class));
            }
            finish();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (dialog != null) {
            dialog.dismiss();
        }
    }
}
