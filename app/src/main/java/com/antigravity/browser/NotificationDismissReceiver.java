package com.antigravity.browser;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class NotificationDismissReceiver extends BroadcastReceiver {
    static final String ACTION_NOTIFICATION_DISMISSED = BuildConfig.APPLICATION_ID + ".ACTION_NOTIFICATION_DISMISSED";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        if (!ACTION_NOTIFICATION_DISMISSED.equals(intent.getAction())) return;
        String tagKey = intent.getStringExtra(AntigravityApp.EXTRA_NOTIFICATION_TAG);
        if (tagKey != null && !tagKey.isEmpty()) {
            AntigravityApp.handleNotificationDismissed(tagKey);
        }
    }
}
