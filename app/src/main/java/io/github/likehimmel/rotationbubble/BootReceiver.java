package io.github.likehimmel.rotationbubble;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        SharedPreferences preferences = RotationPreferences.open(context);
        if (!preferences.getBoolean(RotationPreferences.ENABLED, false)) return;
        boolean replaced = Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction());
        boolean boot = Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())
                && preferences.getBoolean(RotationPreferences.START_AT_BOOT, false);
        if (!replaced && !boot) return;
        if (!RotationService.hasRequiredPermissions(context)) return;
        try {
            context.startForegroundService(RotationService.resumeIntent(context));
        } catch (IllegalStateException | SecurityException exception) {
            android.util.Log.i("RotationBubble", "Android deferred rotation service startup", exception);
        }
    }
}
