package io.github.likehimmel.rotationbubble;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.provider.Settings;

public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        SharedPreferences preferences = RotationPreferences.open(context);
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction()) || !Settings.canDrawOverlays(context)
                || !Settings.System.canWrite(context)
                || !preferences.getBoolean(RotationPreferences.ENABLED, false)
                || !preferences.getBoolean(RotationPreferences.START_AT_BOOT, false)) {
            return;
        }
        try {
            context.startForegroundService(new Intent(context, RotationService.class));
        } catch (IllegalStateException | SecurityException exception) {
            android.util.Log.i("RotationBubble", "Android deferred startup after reboot", exception);
        }
    }
}
