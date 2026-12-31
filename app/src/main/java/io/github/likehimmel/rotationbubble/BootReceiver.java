package io.github.likehimmel.rotationbubble;

import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Log;

public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        boolean replaced = Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction());
        if (replaced) {
            try {
                context.getSystemService(NotificationManager.class).deleteNotificationChannel("glass_screen_share");
            } catch (SecurityException unavailable) {
                Log.i(RotationService.LOG_TAG, "Android deferred removal of the old Glass channel", unavailable);
            }
        }
        SharedPreferences preferences = RotationPreferences.open(context);
        if (!preferences.getBoolean(RotationPreferences.ENABLED, false)) return;
        boolean boot = Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())
                && preferences.getBoolean(RotationPreferences.START_AT_BOOT, false);
        if (!replaced && !boot) return;
        try {
            context.startForegroundService(RotationService.resumeIntent(context));
            Log.i(RotationService.LOG_TAG, "Requested rotation service resume: " + intent.getAction());
        } catch (IllegalStateException | SecurityException exception) {
            Log.i(RotationService.LOG_TAG, "Android deferred rotation service startup", exception);
        }
    }
}
